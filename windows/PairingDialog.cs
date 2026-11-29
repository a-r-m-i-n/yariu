using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography.X509Certificates;
using QRCoder;

namespace Burble.Windows;

internal sealed class PairingDialog : Form
{
    private const int QrSize = 336;
    private readonly PictureBox picture = new() { Width = QrSize, Height = QrSize, SizeMode = PictureBoxSizeMode.CenterImage };
    private readonly ComboBox addresses = new() { Width = 340, DropDownStyle = ComboBoxStyle.DropDownList, Enabled = false };
    private readonly Label status = new() { AutoSize = true, MaximumSize = new Size(340, 0), Text = "Starting Burble…" };
    private readonly Label bluetoothStatus = new() { AutoSize = true, MaximumSize = new Size(340, 0), Visible = false };
    private readonly Button refresh = new() { AutoSize = true, Text = "New code", Enabled = false };
    private readonly Button hide = new() { AutoSize = true, Text = "Hide window", Enabled = false };
    private readonly System.Windows.Forms.Timer timer = new() { Interval = 500 };
    private Pairing? pairing;
    private X509Certificate2? identity;
    private string? bluetoothAddress;
    private int port;
    private bool loadingAddresses;
    private Pairing.OfferStatus shown;

    public event EventHandler? ExitRequested;

    public PairingDialog()
    {
        Text = "Pair Android phone · Burble";
        StartPosition = FormStartPosition.CenterScreen;
        AutoScaleMode = AutoScaleMode.Dpi;
        AutoSize = true;
        AutoSizeMode = AutoSizeMode.GrowAndShrink;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        ShowInTaskbar = true;

        var content = new FlowLayoutPanel
        {
            AutoSize = true,
            AutoSizeMode = AutoSizeMode.GrowAndShrink,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            Padding = new Padding(16),
        };
        var instructions = new Label
        {
            AutoSize = true, MaximumSize = new Size(340, 0),
            Text = "Choose the connection below. On Android, open Sync transcript and scan the code.",
        };
        var exit = new Button { AutoSize = true, Text = "Exit Burble" };
        exit.Click += (_, _) => ExitRequested?.Invoke(this, EventArgs.Empty);
        hide.Click += (_, _) => Hide();
        var buttons = new FlowLayoutPanel { AutoSize = true, WrapContents = false };
        buttons.Controls.AddRange([refresh, hide, exit]);
        content.Controls.AddRange([instructions, addresses, bluetoothStatus, picture, status, buttons]);
        Controls.Add(content);
        CancelButton = hide;

        addresses.SelectionChangeCommitted += (_, _) => ShowCode();
        refresh.Click += (_, _) => _ = RefreshAddressesAsync();
        timer.Tick += (_, _) => UpdateCodeStatus();
        VisibleChanged += (_, _) =>
        {
            if (pairing == null || IsDisposed || Disposing) return;
            if (Visible) _ = RefreshAddressesAsync();
            else
            {
                timer.Stop();
                pairing.CancelOffer();
                SetImage(null);
            }
        };
    }

    public void SetStatus(string message) => status.Text = message;
    public string StartupStatus => status.Text;

    public void ReceiverReady(Pairing activePairing, X509Certificate2 certificate, int port)
    {
        pairing = activePairing;
        identity = certificate;
        this.port = port;
        hide.Enabled = true;
        bluetoothStatus.Text = "Checking Bluetooth…";
        bluetoothStatus.Visible = true;
        if (Visible) _ = RefreshAddressesAsync();
    }

    public void BluetoothReady(string address)
    {
        bluetoothAddress = address;
        bluetoothStatus.Text = "For Bluetooth, pair the phone and PC in system settings first.";
        if (!Visible || loadingAddresses) return;
        addresses.Items.Add(AddressChoice.Bluetooth);
        if (addresses.SelectedIndex < 0)
        {
            addresses.Enabled = true;
            addresses.SelectedIndex = 0;
            ShowCode();
        }
    }

    public void BluetoothUnavailable(string reason) =>
        bluetoothStatus.Text = $"Bluetooth unavailable. Turn it on and restart Burble to try again.\n{reason}";

    public void BluetoothTrackpadUnavailable(string reason) =>
        bluetoothStatus.Text += $"\nBluetooth trackpad unavailable: {reason}";

    public void StartupFailed(string message)
    {
        pairing?.CancelOffer();
        pairing = null;
        identity = null;
        bluetoothStatus.Visible = false;
        addresses.Enabled = refresh.Enabled = hide.Enabled = false;
        timer.Stop();
        SetImage(null);
        SetStatus(message);
    }

    public void PairingForgotten()
    {
        timer.Stop();
        SetImage(null);
        SetStatus("Phone forgotten. Select New code to pair again.");
    }

    private async Task RefreshAddressesAsync()
    {
        if (pairing == null || loadingAddresses) return;
        loadingAddresses = true;
        timer.Stop();
        pairing.CancelOffer();
        SetImage(null);
        addresses.Enabled = refresh.Enabled = false;
        SetStatus("Checking for local network addresses…");
        try
        {
            var local = await Task.Run(LocalAddresses);
            if (IsDisposed || Disposing || !Visible || pairing == null) return;
            AddressChoice[] choices = bluetoothAddress == null ? local : [.. local, AddressChoice.Bluetooth];
            var previous = addresses.SelectedItem as AddressChoice;
            addresses.Items.Clear();
            addresses.Items.AddRange(choices);
            if (choices.Length == 0)
            {
                SetStatus("No local network address. Connect this PC to the network and select New code, or use Bluetooth if available.");
                return;
            }
            addresses.SelectedIndex = Math.Max(0, Array.IndexOf(choices, previous));
            addresses.Enabled = true;
            ShowCode();
        }
        catch (Exception error)
        {
            if (!IsDisposed && !Disposing && Visible && pairing != null)
                SetStatus($"Could not list local network addresses.\n\n{error.Message}");
        }
        finally
        {
            loadingAddresses = false;
            if (!IsDisposed && !Disposing) refresh.Enabled = pairing != null;
        }
    }

    private void ShowCode()
    {
        if (pairing == null || identity == null || addresses.SelectedItem is not AddressChoice choice) return;
        try
        {
            string uri = choice.Address is IPAddress address
                ? pairing.CreateOffer(address, port, identity)
                : pairing.CreateBluetoothOffer(bluetoothAddress!, identity);
            using QRCodeData data = QRCodeGenerator.GenerateQrCode(uri, QRCodeGenerator.ECCLevel.M);
            using var qr = new PngByteQRCode(data);
            using var stream = new MemoryStream(qr.GetGraphic(Math.Max(1, QrSize / data.ModuleMatrix.Count)));
            using var bitmap = new Bitmap(stream);
            SetImage(new Bitmap(bitmap));
            shown = Pairing.OfferStatus.Active;
            string connection = choice.Address == null ? "Listening over Bluetooth." : $"Listening on TCP port {port}.";
            SetStatus($"{connection} This code is valid for three minutes and can be used once.");
            timer.Start();
        }
        catch (Exception error)
        {
            pairing.CancelOffer();
            timer.Stop();
            SetImage(null);
            SetStatus($"Could not display a pairing code.\n\n{error.Message}");
        }
    }

    private void UpdateCodeStatus()
    {
        if (pairing == null) return;
        var current = pairing.Status;
        if (current == shown) return;
        shown = current;
        if (current == Pairing.OfferStatus.Redeemed)
        {
            SetImage(null);
            status.Text = "Phone paired. Close this window and place the cursor where you want to dictate.";
        }
        else if (current == Pairing.OfferStatus.Expired)
        {
            SetImage(null);
            status.Text = "Code expired. Select New code and scan again.";
        }
    }

    private void SetImage(Image? image)
    {
        var previous = picture.Image;
        picture.Image = image;
        previous?.Dispose();
    }

    private static AddressChoice[] LocalAddresses() =>
        (from adapter in NetworkInterface.GetAllNetworkInterfaces()
         where adapter.OperationalStatus == OperationalStatus.Up
             && adapter.NetworkInterfaceType is not (NetworkInterfaceType.Loopback or NetworkInterfaceType.Tunnel)
         let config = adapter.GetIPProperties()
         from entry in config.UnicastAddresses
         let address = entry.Address
         where address.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(address)
         orderby config.GatewayAddresses.Any(gateway => gateway.Address.AddressFamily == AddressFamily.InterNetwork) descending
         select new AddressChoice(address, adapter.Name)).ToArray();

    private sealed record AddressChoice(IPAddress? Address, string Adapter)
    {
        public static readonly AddressChoice Bluetooth = new(null, "Bluetooth");

        public override string ToString() => Address == null ? Adapter : $"{Adapter} ({Address})";
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing && !IsDisposed)
        {
            timer.Dispose();
            pairing?.CancelOffer();
            SetImage(null);
        }
        base.Dispose(disposing);
    }
}
