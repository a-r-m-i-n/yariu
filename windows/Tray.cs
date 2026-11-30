using System.Security.Cryptography.X509Certificates;

namespace Burble.Windows;

internal sealed class Tray : ApplicationContext
{
    private readonly DevicesWindow window;
    private readonly NotifyIcon icon;
    private readonly ContextMenuStrip menu;
    private Pairing? pairing;
    private bool exiting;

    public Tray(DevicesWindow window)
    {
        this.window = window;
        // Application.Run would show the window automatically if it were the MainForm.
        window.FormClosed += (_, _) => ExitThread();
        window.FormClosing += (_, args) =>
        {
            if (exiting || pairing == null || args.CloseReason != CloseReason.UserClosing) return;
            args.Cancel = true;
            window.ClosePairing();
            window.Hide();
        };

        menu = new ContextMenuStrip();
        var status = new ToolStripMenuItem { Enabled = false };
        menu.Items.Add(status);
        var pair = new ToolStripMenuItem("Pair Android phone…", null, (_, _) =>
        {
            ShowDevices();
            window.ShowPairing();
        });
        menu.Items.Add("Allowed phones…", null, (_, _) => ShowDevices());
        menu.Items.Add(pair);
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Exit Burble", null, (_, _) => ExitBurble());
        menu.Opening += (_, _) =>
        {
            pair.Enabled = pairing != null;
            status.Text = pairing?.Phones.Length switch
            {
                null => "Receiver unavailable",
                0 => "No phone paired",
                1 => "1 phone paired",
                int count => $"{count} phones paired",
            };
        };
        icon = new NotifyIcon
        {
            Icon = SystemIcons.Application,
            ContextMenuStrip = menu,
            Text = "Burble",
        };
        icon.DoubleClick += (_, _) => ShowDevices();
    }

    public void ShowIcon() => icon.Visible = true;

    public void ReceiverReady(Pairing activePairing, X509Certificate2 identity, int port)
    {
        pairing = activePairing;
        window.ReceiverReady(activePairing, identity, port);
    }

    public void StartupFailed(string message)
    {
        pairing = null;
        window.StartupFailed(message);
        ShowDevices();
    }

    public void ShowDevices()
    {
        if (!window.Visible) window.Show();
        if (window.WindowState == FormWindowState.Minimized) window.WindowState = FormWindowState.Normal;
        window.Activate();
    }

    private void ExitBurble()
    {
        exiting = true;
        window.ClosePairing();
        window.Close();
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing)
        {
            icon.Visible = false;
            icon.Dispose();
            menu.Dispose();
        }
        base.Dispose(disposing);
    }
}
