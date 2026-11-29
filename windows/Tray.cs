using System.Security.Cryptography.X509Certificates;

namespace Burble.Windows;

internal sealed class Tray : ApplicationContext
{
    private readonly PairingDialog window;
    private readonly NotifyIcon icon;
    private readonly ContextMenuStrip menu;
    private Pairing? pairing;
    private bool exiting;

    public Tray(PairingDialog window)
    {
        this.window = window;
        // Application.Run would show the window automatically if it were the MainForm.
        window.FormClosed += (_, _) => ExitThread();
        window.FormClosing += (_, args) =>
        {
            if (exiting || pairing == null || args.CloseReason != CloseReason.UserClosing) return;
            args.Cancel = true;
            window.Hide();
        };
        window.ExitRequested += (_, _) => ExitBurble();

        menu = new ContextMenuStrip();
        var status = new ToolStripMenuItem { Enabled = false };
        var forget = new ToolStripMenuItem("Forget paired phone", null, (_, _) => ForgetPhone());
        menu.Items.Add(status);
        menu.Items.Add("Pair Android phone…", null, (_, _) => ShowPairing());
        menu.Items.Add(forget);
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Exit Burble", null, (_, _) => ExitBurble());
        menu.Opening += (_, _) =>
        {
            forget.Enabled = pairing?.HasPhone == true;
            status.Text = pairing == null ? "Receiver unavailable"
                : forget.Enabled ? "Paired · listening on local network" : "No phone paired";
        };
        icon = new NotifyIcon
        {
            Icon = SystemIcons.Application,
            ContextMenuStrip = menu,
            Text = "Burble",
        };
        icon.DoubleClick += (_, _) => ShowPairing();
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
        ShowPairing();
    }

    public void ShowPairing()
    {
        if (!window.Visible) window.Show();
        if (window.WindowState == FormWindowState.Minimized) window.WindowState = FormWindowState.Normal;
        window.Activate();
    }

    private void ExitBurble()
    {
        exiting = true;
        window.Close();
    }

    private void ForgetPhone()
    {
        if (pairing == null || MessageBox.Show("Stop accepting transcripts from the paired phone?", "Burble",
                MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return;
        try
        {
            pairing.ForgetPhone();
            window.PairingForgotten();
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException)
        {
            MessageBox.Show($"Could not remove the pairing.\n\n{error.Message}", "Burble",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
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
