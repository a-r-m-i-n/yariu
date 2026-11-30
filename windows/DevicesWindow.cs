using System.Security.Cryptography.X509Certificates;

namespace Burble.Windows;

internal sealed class DevicesWindow : Form
{
    private readonly Label status = new() { AutoSize = true, Dock = DockStyle.Fill, Text = "Starting Burble…" };
    private readonly Label legacyHint = new()
    {
        Text = "For older pairings, scan a new QR code for each connection you use to record it here.",
        AutoSize = true, Dock = DockStyle.Fill, Visible = false,
    };
    private readonly Button add = new() { AutoSize = true, Text = "Pair Android phone…", Enabled = false };
    private readonly Button remove = new() { AutoSize = true, Text = "Remove access…", Enabled = false };
    private readonly DataGridView phones = new()
    {
        AccessibleName = "Allowed phones",
        Dock = DockStyle.Fill,
        ReadOnly = true,
        AllowUserToAddRows = false,
        AllowUserToDeleteRows = false,
        AllowUserToResizeRows = false,
        AutoSizeColumnsMode = DataGridViewAutoSizeColumnsMode.Fill,
        MultiSelect = false,
        RowHeadersVisible = false,
        SelectionMode = DataGridViewSelectionMode.FullRowSelect,
    };

    private Pairing? pairing;
    private X509Certificate2? identity;
    private PairingDialog? pairingDialog;
    private int port;
    private string? bluetoothAddress;
    private string bluetoothStatus = "Checking Bluetooth…";

    public DevicesWindow()
    {
        Text = "Allowed phones · Burble";
        AutoScaleMode = AutoScaleMode.Dpi;
        StartPosition = FormStartPosition.CenterScreen;
        ClientSize = new Size(600, 380);
        MinimumSize = new Size(530, 320);
        phones.Columns.AddRange(
            new DataGridViewTextBoxColumn { HeaderText = "Phone", FillWeight = 46, MinimumWidth = 145 },
            new DataGridViewTextBoxColumn { HeaderText = "Local network", FillWeight = 27, MinimumWidth = 110 },
            new DataGridViewTextBoxColumn { HeaderText = "Bluetooth", FillWeight = 27, MinimumWidth = 110 });
        phones.SelectionChanged += (_, _) => remove.Enabled = SelectedPhone != null;

        var content = new TableLayoutPanel { ColumnCount = 1, RowCount = 5, Dock = DockStyle.Fill, Padding = new Padding(16) };
        content.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.Controls.Add(new Label
        {
            Text = "These phones can send text and control the keyboard and mouse.",
            AutoSize = true, Dock = DockStyle.Fill,
        }, 0, 0);
        content.Controls.Add(status, 0, 1);
        content.Controls.Add(phones, 0, 2);
        content.Controls.Add(legacyHint, 0, 3);
        var buttons = new FlowLayoutPanel { AutoSize = true, Dock = DockStyle.Fill, WrapContents = false };
        buttons.Controls.AddRange([add, remove]);
        content.Controls.Add(buttons, 0, 4);
        Controls.Add(content);

        add.Click += (_, _) => ShowPairing();
        remove.Click += (_, _) => RemovePhone();
    }

    public string StartupStatus => status.Text;

    public void SetStatus(string message) => status.Text = message;

    public void ReceiverReady(Pairing activePairing, X509Certificate2 certificate, int port)
    {
        pairing = activePairing;
        identity = certificate;
        this.port = port;
        add.Enabled = true;
        UpdatePhones();
    }

    public void StartupFailed(string message)
    {
        ClosePairing();
        pairing = null;
        identity = null;
        add.Enabled = false;
        UpdatePhones();
        SetStatus(message);
    }

    public void ShowPairing()
    {
        if (pairing == null || identity == null) return;
        if (pairingDialog != null)
        {
            pairingDialog.Activate();
            return;
        }

        var dialog = new PairingDialog(pairing, identity, port, bluetoothAddress, bluetoothStatus) { Icon = Icon };
        pairingDialog = dialog;
        dialog.PhonePaired += (_, _) => UpdatePhones();
        dialog.FormClosed += (_, _) =>
        {
            pairingDialog = null;
            UpdatePhones();
        };
        dialog.Show(this);
    }

    public void ClosePairing() => pairingDialog?.Close();

    public void BluetoothReady(string address)
    {
        bluetoothAddress = address;
        bluetoothStatus = "For Bluetooth, pair the phone and PC in system settings first.";
        pairingDialog?.UpdateBluetooth(bluetoothAddress, bluetoothStatus);
    }

    public void BluetoothUnavailable(string reason)
    {
        bluetoothStatus = $"Bluetooth unavailable. Turn it on and restart Burble to try again.\n{reason}";
        pairingDialog?.UpdateBluetooth(bluetoothAddress, bluetoothStatus);
    }

    public void BluetoothTrackpadUnavailable(string reason)
    {
        bluetoothStatus += $"\nBluetooth trackpad unavailable: {reason}";
        pairingDialog?.UpdateBluetooth(bluetoothAddress, bluetoothStatus);
    }

    private Pairing.PhoneInfo? SelectedPhone =>
        phones.SelectedRows.Count == 0 ? null : phones.SelectedRows[0].Tag as Pairing.PhoneInfo;

    private void UpdatePhones()
    {
        var selected = SelectedPhone?.Id;
        var allowed = pairing?.Phones ?? [];
        legacyHint.Visible = allowed.Any(phone =>
            phone.Legacy && phone.Connections != (Pairing.Links.LocalNetwork | Pairing.Links.Bluetooth));
        phones.Rows.Clear();
        DataGridViewRow? nextSelection = null;
        foreach (var phone in allowed)
        {
            int rowIndex = phones.Rows.Add(
                $"{phone.Name} ({phone.Id.ToString("N")[..6]})",
                ConnectionStatus(phone, Pairing.Links.LocalNetwork),
                ConnectionStatus(phone, Pairing.Links.Bluetooth));
            var row = phones.Rows[rowIndex];
            row.Tag = phone;
            if (phone.Id == selected) nextSelection = row;
        }
        if (nextSelection == null && phones.Rows.Count > 0) nextSelection = phones.Rows[0];
        if (nextSelection != null) phones.CurrentCell = nextSelection.Cells[0];
        remove.Enabled = nextSelection != null;
        if (pairing != null)
        {
            status.Text = allowed.Length switch
            {
                0 => "No phones allowed yet.",
                1 => "1 phone allowed.",
                int count => $"{count} phones allowed.",
            };
        }
    }

    private static string ConnectionStatus(Pairing.PhoneInfo phone, Pairing.Links connection) =>
        phone.Connections.HasFlag(connection) ? "Paired" : phone.Legacy ? "Not recorded" : "Not paired";

    private void RemovePhone()
    {
        if (pairing == null || SelectedPhone is not { } phone ||
            MessageBox.Show(this, $"Remove access for {phone.Name}? It will lose access to text, keyboard and mouse input.",
                "Burble", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return;
        try
        {
            pairing.ForgetPhone(phone.Id);
            UpdatePhones();
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException)
        {
            MessageBox.Show(this, $"Could not remove access.\n\n{error.Message}", "Burble",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }
}
