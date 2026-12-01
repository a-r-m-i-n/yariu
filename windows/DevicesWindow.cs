using System.Security.Cryptography.X509Certificates;

namespace Yariu.Windows;

internal sealed class DevicesWindow : Form
{
    private readonly Label status = new() { AutoSize = true, Dock = DockStyle.Fill, Text = "Starting Yariu…" };
    private readonly Label firewallWarning = new() { AutoSize = true, Dock = DockStyle.Fill, Visible = false };
    private readonly Label legacyHint = new()
    {
        Text = "For older pairings, scan a new QR code for each connection you use to record it here.",
        AutoSize = true, Dock = DockStyle.Fill, Visible = false,
    };
    private readonly Button add = new()
    {
        AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink, Text = "Pair Device…", Enabled = false,
    };
    private readonly Button remove = new()
    {
        AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink, Text = "Remove access…", Enabled = false,
    };
    private readonly DataGridView devices = new()
    {
        AccessibleName = "Allowed devices",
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

    private readonly CancellationToken stopping;
    private Pairing? pairing;
    private X509Certificate2? identity;
    private PairingDialog? pairingDialog;
    private SettingsDialog? settingsDialog;
    private int port;
    private bool configuringFirewall;
    private string? firewallResult;
    private string? bluetoothAddress;
    private string bluetoothStatus = "Checking Bluetooth…";

    public DevicesWindow(CancellationToken stopping)
    {
        this.stopping = stopping;
        SuspendLayout();
        Text = "Allowed devices · Yariu";
        AutoScaleDimensions = new SizeF(96, 96);
        AutoScaleMode = AutoScaleMode.Dpi;
        StartPosition = FormStartPosition.CenterScreen;
        ClientSize = new Size(600, 380);
        devices.Columns.AddRange(
            new DataGridViewTextBoxColumn { HeaderText = "Device", FillWeight = 46, MinimumWidth = 145 },
            new DataGridViewTextBoxColumn { HeaderText = "Local network", FillWeight = 27, MinimumWidth = 110 },
            new DataGridViewTextBoxColumn { HeaderText = "Bluetooth", FillWeight = 27, MinimumWidth = 110 });
        devices.SelectionChanged += (_, _) => remove.Enabled = SelectedDevice != null;

        var content = new TableLayoutPanel { ColumnCount = 1, RowCount = 6, Dock = DockStyle.Fill, Padding = new Padding(16) };
        content.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.Controls.Add(new Label
        {
            Text = "These devices can send text and control the keyboard and mouse.",
            AutoSize = true, Dock = DockStyle.Fill,
        }, 0, 0);
        content.Controls.Add(status, 0, 1);
        content.Controls.Add(firewallWarning, 0, 2);
        content.Controls.Add(devices, 0, 3);
        content.Controls.Add(legacyHint, 0, 4);
        var settings = new Button { AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink, Text = "Settings…" };
        var buttons = new FlowLayoutPanel { AutoSize = true, Dock = DockStyle.Fill, WrapContents = false };
        buttons.Controls.AddRange([add, remove, settings]);
        content.Controls.Add(buttons, 0, 5);
        Controls.Add(content);

        add.Click += (_, _) => ShowPairing();
        remove.Click += (_, _) => RemoveDevice();
        settings.Click += (_, _) => ShowSettings();
        ResumeLayout(false);
    }

    protected override void OnLoad(EventArgs e)
    {
        FitToWorkingArea();
        base.OnLoad(e);
    }

    protected override void OnDpiChanged(DpiChangedEventArgs e)
    {
        base.OnDpiChanged(e);
        if (!e.Cancel) FitToWorkingArea();
    }

    private void FitToWorkingArea()
    {
        Rectangle workArea = Screen.FromControl(this).WorkingArea;
        MinimumSize = new Size(Math.Min(LogicalToDeviceUnits(530), workArea.Width),
            Math.Min(LogicalToDeviceUnits(320), workArea.Height));
        if (WindowState != FormWindowState.Normal ||
            (Width <= workArea.Width && Height <= workArea.Height)) return;

        int width = Math.Min(Width, workArea.Width);
        int height = Math.Min(Height, workArea.Height);
        Bounds = new Rectangle(Math.Clamp(Left, workArea.Left, workArea.Right - width),
            Math.Clamp(Top, workArea.Top, workArea.Bottom - height), width, height);
    }

    private void ShowSettings()
    {
        using var dialog = new SettingsDialog { Icon = Icon };
        settingsDialog = dialog;
        dialog.ConfigureFirewallRequested += (_, _) => _ = ConfigureFirewallAsync();
        UpdateFirewallSettings();
        try
        {
            dialog.ShowDialog(this);
        }
        finally
        {
            settingsDialog = null;
        }
    }

    private void UpdateFirewallSettings()
    {
        settingsDialog?.SetFirewallStatus(port == 0 ? "The local network receiver is unavailable."
            : configuringFirewall ? $"Checking Windows Defender Firewall for TCP port {port}…"
            : firewallResult ?? $"Windows Defender Firewall is configured for TCP port {port} on private networks.",
            port != 0 && !configuringFirewall);
    }

    public string StartupStatus => status.Text;

    public void SetStatus(string message) => status.Text = message;

    public async Task<string?> ConfigureFirewallAsync()
    {
        if (port == 0 || configuringFirewall || stopping.IsCancellationRequested) return null;

        int receiverPort = port;
        configuringFirewall = true;
        UpdateFirewallSettings();
        try
        {
            string? warning = await Task.Run(() => ReceiverFirewall.EnsureAsync(receiverPort, stopping), stopping);
            if (IsDisposed || stopping.IsCancellationRequested || port != receiverPort) return null;

            firewallResult = warning;
            firewallWarning.Text = warning ?? "";
            firewallWarning.Visible = warning is not null;
            return warning;
        }
        catch (OperationCanceledException) when (stopping.IsCancellationRequested)
        {
            return null;
        }
        finally
        {
            configuringFirewall = false;
            if (!IsDisposed && !stopping.IsCancellationRequested) UpdateFirewallSettings();
        }
    }

    public void ReceiverReady(Pairing activePairing, X509Certificate2 certificate, int port)
    {
        pairing = activePairing;
        identity = certificate;
        this.port = port;
        add.Enabled = true;
        UpdateDevices();
    }

    public void StartupFailed(string message)
    {
        ClosePairing();
        pairing = null;
        identity = null;
        port = 0;
        firewallResult = null;
        firewallWarning.Visible = false;
        UpdateFirewallSettings();
        add.Enabled = false;
        UpdateDevices();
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
        dialog.FormClosed += (_, _) =>
        {
            pairingDialog = null;
            UpdateDevices();
        };
        dialog.Show(this);
    }

    public void ClosePairing() => pairingDialog?.Close();

    public void BluetoothReady(string address)
    {
        bluetoothAddress = address;
        bluetoothStatus = "For Bluetooth, pair the device and PC in system settings first.";
        pairingDialog?.UpdateBluetooth(bluetoothAddress, bluetoothStatus);
    }

    public void BluetoothUnavailable(string reason)
    {
        bluetoothStatus = $"Bluetooth unavailable. Turn it on and restart Yariu to try again.\n{reason}";
        pairingDialog?.UpdateBluetooth(bluetoothAddress, bluetoothStatus);
    }

    public void BluetoothTrackpadUnavailable(string reason)
    {
        bluetoothStatus += $"\nBluetooth trackpad unavailable: {reason}";
        pairingDialog?.UpdateBluetooth(bluetoothAddress, bluetoothStatus);
    }

    private Pairing.PhoneInfo? SelectedDevice =>
        devices.SelectedRows.Count == 0 ? null : devices.SelectedRows[0].Tag as Pairing.PhoneInfo;

    private void UpdateDevices()
    {
        var selected = SelectedDevice?.Id;
        var allowed = pairing?.Phones ?? [];
        legacyHint.Visible = allowed.Any(device =>
            device.Legacy && device.Connections != (Pairing.Links.LocalNetwork | Pairing.Links.Bluetooth));
        devices.Rows.Clear();
        DataGridViewRow? nextSelection = null;
        foreach (var device in allowed)
        {
            int rowIndex = devices.Rows.Add(
                $"{device.Name} ({device.Id.ToString("N")[..6]})",
                ConnectionStatus(device, Pairing.Links.LocalNetwork),
                ConnectionStatus(device, Pairing.Links.Bluetooth));
            var row = devices.Rows[rowIndex];
            row.Tag = device;
            if (device.Id == selected) nextSelection = row;
        }
        if (nextSelection == null && devices.Rows.Count > 0) nextSelection = devices.Rows[0];
        if (nextSelection != null) devices.CurrentCell = nextSelection.Cells[0];
        remove.Enabled = nextSelection != null;
        if (pairing != null)
        {
            status.Text = allowed.Length switch
            {
                0 => "No devices allowed yet.",
                1 => "1 device allowed.",
                int count => $"{count} devices allowed.",
            };
        }
    }

    private static string ConnectionStatus(Pairing.PhoneInfo device, Pairing.Links connection) =>
        device.Connections.HasFlag(connection) ? "Paired" : device.Legacy ? "Not recorded" : "Not paired";

    private void RemoveDevice()
    {
        if (pairing == null || SelectedDevice is not { } device ||
            MessageBox.Show(this, $"Remove access for {device.Name}? It will lose access to text, keyboard and mouse input.",
                "Yariu", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return;
        try
        {
            pairing.ForgetPhone(device.Id);
            UpdateDevices();
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException)
        {
            MessageBox.Show(this, $"Could not remove access.\n\n{error.Message}", "Yariu",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }
}
