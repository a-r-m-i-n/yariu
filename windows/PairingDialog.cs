using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography.X509Certificates;
using QRCoder;

namespace Yariu.Windows;

internal sealed class PairingDialog : Form
{
    private const int QrSize = 336;
    private readonly PictureBox picture = new() { Width = QrSize, Height = QrSize, SizeMode = PictureBoxSizeMode.CenterImage };
    private readonly ComboBox addresses = new() { Width = 340, DropDownStyle = ComboBoxStyle.DropDownList, Enabled = false };
    private readonly Label status = new() { AutoSize = true, MaximumSize = new Size(340, 0) };
    private readonly Label bluetoothStatus = new() { AutoSize = true, MaximumSize = new Size(340, 0) };
    private readonly Button refresh = new() { AutoSize = true, Text = "New code", Enabled = false };
    private readonly System.Windows.Forms.Timer timer = new() { Interval = 500 };
    private readonly Pairing pairing;
    private readonly X509Certificate2 identity;
    private readonly int port;
    private QRCode? code;
    private int moduleCount;
    private string? bluetoothAddress;
    private bool loadingAddresses;
    private Pairing.OfferStatus shown;

    public PairingDialog(Pairing pairing, X509Certificate2 identity, int port, string? bluetoothAddress, string bluetoothStatus)
    {
        SuspendLayout();
        this.pairing = pairing;
        this.identity = identity;
        this.port = port;
        this.bluetoothAddress = bluetoothAddress;
        this.bluetoothStatus.Text = bluetoothStatus;
        Text = "Pair Device";
        StartPosition = FormStartPosition.CenterParent;
        AutoScaleDimensions = new SizeF(96, 96);
        AutoScaleMode = AutoScaleMode.Dpi;
        AutoSize = true;
        AutoSizeMode = AutoSizeMode.GrowAndShrink;
        AutoScroll = true;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        MinimizeBox = false;
        ShowInTaskbar = false;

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
            Text = "Choose a connection. On your smartphone, open Remote Input Settings and scan the QR code.",
        };
        var close = new Button { AutoSize = true, Text = "Close" };
        close.Click += (_, _) => Close();
        var buttons = new FlowLayoutPanel { AutoSize = true, WrapContents = false };
        buttons.Controls.AddRange([refresh, close]);
        content.Controls.AddRange([instructions, addresses, this.bluetoothStatus, picture, status, buttons]);
        Controls.Add(content);
        CancelButton = close;

        picture.SizeChanged += (_, _) => RenderCode();
        addresses.SelectionChangeCommitted += (_, _) => ShowCode();
        refresh.Click += (_, _) => _ = RefreshAddressesAsync();
        timer.Tick += (_, _) => UpdateCodeStatus();
        Shown += (_, _) => _ = RefreshAddressesAsync();
        ResumeLayout(false);
    }

    public override Size GetPreferredSize(Size proposedSize)
    {
        Size preferred = base.GetPreferredSize(proposedSize);
        if (!IsHandleCreated) return preferred;

        Size available = Screen.FromControl(this).WorkingArea.Size;
        return new Size(Math.Min(preferred.Width, available.Width), Math.Min(preferred.Height, available.Height));
    }

    protected override void OnLoad(EventArgs e)
    {
        PerformLayout();
        CenterToParent();
        base.OnLoad(e);
    }

    protected override void OnLayout(LayoutEventArgs e)
    {
        Size oldSize = Size;
        base.OnLayout(e);
        if (!Visible || Size == oldSize) return;

        Rectangle workArea = Screen.FromControl(this).WorkingArea;
        Location = new Point(Math.Clamp(Left, workArea.Left, Math.Max(workArea.Left, workArea.Right - Width)),
            Math.Clamp(Top, workArea.Top, Math.Max(workArea.Top, workArea.Bottom - Height)));
    }

    public void UpdateBluetooth(string? address, string message)
    {
        bool becameAvailable = bluetoothAddress == null && address != null;
        bluetoothAddress = address;
        bluetoothStatus.Text = message;
        if (!becameAvailable || !Visible || loadingAddresses) return;
        addresses.Items.Add(AddressChoice.Bluetooth);
        if (addresses.SelectedIndex < 0)
        {
            addresses.Enabled = true;
            addresses.SelectedIndex = 0;
            ShowCode();
        }
    }

    private async Task RefreshAddressesAsync()
    {
        if (loadingAddresses) return;
        if (pairing.CancelOffer())
        {
            Close();
            return;
        }

        loadingAddresses = true;
        timer.Stop();
        SetCode(null);
        addresses.Enabled = refresh.Enabled = false;
        status.Text = "Checking for local network addresses…";
        try
        {
            var local = await Task.Run(LocalAddresses);
            if (IsDisposed || Disposing || !Visible) return;
            AddressChoice[] choices = bluetoothAddress == null ? local : [.. local, AddressChoice.Bluetooth];
            var previous = addresses.SelectedItem as AddressChoice;
            addresses.Items.Clear();
            addresses.Items.AddRange(choices);
            if (choices.Length == 0)
            {
                status.Text = "No local network address. Connect this PC to the network and select New code, or use Bluetooth if available.";
                return;
            }
            addresses.SelectedIndex = Math.Max(0, Array.IndexOf(choices, previous));
            addresses.Enabled = true;
            ShowCode();
        }
        catch (Exception error)
        {
            if (!IsDisposed && !Disposing && Visible)
                status.Text = $"Could not list local network addresses.\n\n{error.Message}";
        }
        finally
        {
            loadingAddresses = false;
            if (!IsDisposed && !Disposing) refresh.Enabled = true;
        }
    }

    private void ShowCode()
    {
        if (addresses.SelectedItem is not AddressChoice choice) return;
        try
        {
            string? uri = choice.Address is IPAddress address
                ? pairing.CreateOffer(address, port, identity)
                : pairing.CreateBluetoothOffer(bluetoothAddress!, identity);
            if (uri == null)
            {
                Close();
                return;
            }
            SetCode(QRCodeGenerator.GenerateQrCode(uri, QRCodeGenerator.ECCLevel.M));
            shown = Pairing.OfferStatus.Active;
            string connection = choice.Address == null ? "Listening over Bluetooth." : $"Listening on TCP port {port}.";
            status.Text = $"{connection} This code is valid for three minutes and can be used once.";
            timer.Start();
        }
        catch (Exception error)
        {
            if (pairing.CancelOffer())
            {
                Close();
                return;
            }
            timer.Stop();
            SetCode(null);
            status.Text = $"Could not display a pairing code.\n\n{error.Message}";
        }
    }

    private void UpdateCodeStatus()
    {
        var current = pairing.Status;
        if (current == shown) return;
        shown = current;
        if (current == Pairing.OfferStatus.Redeemed)
        {
            Close();
        }
        else if (current == Pairing.OfferStatus.Expired)
        {
            timer.Stop();
            SetCode(null);
            status.Text = "Code expired. Select New code and scan again.";
        }
    }

    private void SetCode(QRCodeData? data)
    {
        code?.Dispose();
        code = data == null ? null : new QRCode(data);
        moduleCount = data?.ModuleMatrix.Count ?? 0;
        RenderCode();
    }

    private void RenderCode()
    {
        Bitmap? image = null;
        if (code != null)
        {
            // Render at whole pixels per module so the code stays sharp at fractional scaling.
            int pixelsPerModule = Math.Min(picture.ClientSize.Width, picture.ClientSize.Height) / moduleCount;
            if (pixelsPerModule > 0) image = code.GetGraphic(pixelsPerModule);
        }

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

    protected override void OnFormClosed(FormClosedEventArgs e)
    {
        timer.Stop();
        pairing.CancelOffer();
        base.OnFormClosed(e);
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing && !IsDisposed)
        {
            timer.Dispose();
            SetCode(null);
        }
        base.Dispose(disposing);
    }
}
