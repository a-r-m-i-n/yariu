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
    private readonly Button refresh = new() { AutoSize = true, Text = "New code", Enabled = false };
    private readonly Button hide = new() { AutoSize = true, Text = "Hide window", Enabled = false };
    private readonly System.Windows.Forms.Timer timer = new() { Interval = 500 };
    private Pairing? pairing;
    private X509Certificate2? identity;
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
            Text = "Connect both devices to the same network. In Burble on Android, open Sync transcript and scan this code.",
        };
        var exit = new Button { AutoSize = true, Text = "Exit Burble" };
        exit.Click += (_, _) => ExitRequested?.Invoke(this, EventArgs.Empty);
        hide.Click += (_, _) => Hide();
        var buttons = new FlowLayoutPanel { AutoSize = true, WrapContents = false };
        buttons.Controls.AddRange([refresh, hide, exit]);
        content.Controls.AddRange([instructions, addresses, picture, status, buttons]);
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
        if (Visible) _ = RefreshAddressesAsync();
    }

    public void StartupFailed(string message)
    {
        pairing?.CancelOffer();
        pairing = null;
        identity = null;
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
            var choices = await Task.Run(LocalAddresses);
            if (IsDisposed || Disposing || !Visible || pairing == null) return;
            var previous = addresses.SelectedItem as AddressChoice;
            addresses.Items.Clear();
            addresses.Items.AddRange(choices);
            if (choices.Length == 0)
            {
                SetStatus("No local IPv4 address. Connect this PC to the network and select New code.");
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
            string uri = pairing.CreateOffer(choice.Address, port, identity);
            using QRCodeData data = QRCodeGenerator.GenerateQrCode(uri, QRCodeGenerator.ECCLevel.M);
            using var qr = new PngByteQRCode(data);
            using var stream = new MemoryStream(qr.GetGraphic(Math.Max(1, QrSize / data.ModuleMatrix.Count)));
            using var bitmap = new Bitmap(stream);
            SetImage(new Bitmap(bitmap));
            shown = Pairing.OfferStatus.Active;
            SetStatus($"Listening on TCP port {port}. This code is valid for three minutes and can be used once.");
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

    private sealed record AddressChoice(IPAddress Address, string Adapter)
    {
        public override string ToString() => $"{Adapter} ({Address})";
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
