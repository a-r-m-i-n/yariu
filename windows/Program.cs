using System.Net.Sockets;
using System.Security.Cryptography.X509Certificates;
using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Connections;
using Microsoft.Extensions.Hosting;

namespace Yariu.Windows;

internal static class Program
{
    private const string OpenPairingEvent = @"Local\Yariu.OpenPairing";

    [STAThread]
    private static void Main()
    {
        ApplicationConfiguration.Initialize();
        Application.SetColorMode(SystemColorMode.System);
        using var instance = new Mutex(false, @"Local\Yariu.TranscriptReceiver", out bool firstInstance);
        if (!firstInstance)
        {
            if (EventWaitHandle.TryOpenExisting(OpenPairingEvent, out var openPairing))
            {
                using (openPairing) openPairing.Set();
            }
            else
            {
                MessageBox.Show(
                    "Yariu is already running, but its window couldn't be opened. If you just updated Yariu, "
                    + "end the older Yariu.exe in Task Manager and start the new version again.",
                    "Yariu");
            }
            return;
        }

        try
        {
            using var openPairing = new EventWaitHandle(false, EventResetMode.AutoReset, OpenPairingEvent);
            using var stopping = new CancellationTokenSource();
            using var startup = CancellationTokenSource.CreateLinkedTokenSource(stopping.Token);
            using var startupDeadline = new System.Windows.Forms.Timer { Interval = 15_000 };
            using var iconStream = typeof(Program).Assembly.GetManifestResourceStream("Yariu.ico")!;
            using var appIcon = new Icon(iconStream);
            string directory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Yariu");
            Directory.CreateDirectory(directory);
            using var files = new FileTransfers(directory);
            using var window = new DevicesWindow(stopping.Token, files) { Icon = appIcon };
            using var tray = new Tray(window);
            using var clipboard = new TranscriptClipboard();
            _ = window.Handle;
            using var fileNotifications = new FileNotifications(window, files, directory);
            startupDeadline.Tick += (_, _) =>
            {
                startupDeadline.Stop();
                string lastStep = window.StartupStatus;
                startup.Cancel();
                tray.StartupFailed($"Yariu timed out during startup.\n\nLast step: {lastStep}\n\n"
                    + "Check for a Windows Firewall prompt, then exit Yariu and try again.");
            };
            var activation = ThreadPool.RegisterWaitForSingleObject(openPairing, (_, _) =>
            {
                try { window.BeginInvoke(tray.ShowDevices); }
                catch (InvalidOperationException) { /* The UI has already shut down. */ }
            }, null, Timeout.Infinite, executeOnlyOnce: false);
            Task receiver = Task.CompletedTask;
            try
            {
                tray.ShowIcon();
                startupDeadline.Start();
                receiver = Task.Run(() => RunReceiverAsync(tray, window, clipboard, files, directory,
                    startupDeadline, startup.Token, stopping.Token));
                Application.Run(tray);
            }
            finally
            {
                activation.Unregister(null);
                stopping.Cancel();
                receiver.Wait(TimeSpan.FromSeconds(3));
            }
        }
        catch (Exception error)
        {
            MessageBox.Show(
                $"Yariu could not open its Windows application.\n\n{error.Message}",
                "Yariu", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }

    private static async Task RunReceiverAsync(Tray tray, DevicesWindow window, TranscriptClipboard clipboard,
        FileTransfers files, string directory, System.Windows.Forms.Timer startupDeadline,
        CancellationToken startup, CancellationToken stopping)
    {
        string stage = "load the saved pairing and TLS certificate";
        try
        {
            await window.InvokeAsync(() => window.SetStatus("Loading the saved pairing and TLS certificate…"), startup);
            var pairing = new Pairing(directory);
            using X509Certificate2 identity = Pairing.LoadIdentity(directory);

            stage = "start the local HTTPS receiver";
            string portFile = Path.Combine(directory, "receiver-port.txt");
            int preferredPort = File.Exists(portFile) && int.TryParse(File.ReadAllText(portFile), out int saved)
                && saved is > 0 and <= 65535 ? saved : Receiver.DefaultPort;
            await using var server = await StartReceiverAsync(preferredPort);
            Task bluetooth = Task.CompletedTask;

            try
            {
                int port = new Uri(server.Urls.Single()).Port;
                if (port != preferredPort) File.WriteAllText(portFile, port.ToString(System.Globalization.CultureInfo.InvariantCulture));
                stage = "show the device controls";
                await window.InvokeAsync(async _ =>
                {
                    startup.ThrowIfCancellationRequested();
                    startupDeadline.Stop();
                    tray.ReceiverReady(pairing, identity, port);
                    bluetooth = Task.Run(() => RunBluetoothAsync(window, port, stopping));
                    await tray.ConfigureFirewallOnStartupAsync();
                }, stopping);
                await Task.Delay(Timeout.Infinite, stopping);
            }
            finally
            {
                await bluetooth;
                await server.StopAsync(TimeSpan.FromSeconds(2));
            }

            async Task<WebApplication> StartReceiverAsync(int port)
            {
                string status = port == 0 ? "Asking Windows for a free TCP port…" : $"Opening TCP port {port}…";
                await window.InvokeAsync(() => window.SetStatus(status), startup);
                var candidate = Receiver.Create(pairing, identity, port, files, (mode, text, autoSpacing, undo, sender, canceled) =>
                    window.InvokeAsync<(int Status, int? UndoCount)>(async token =>
                    {
                        token.ThrowIfCancellationRequested();
                        if (sender.Revoked.IsCancellationRequested) return (403, null);
                        int status = mode == InputMode.Transcript
                            ? await TextInput.InsertTranscriptAsync(text, autoSpacing, undo, clipboard, sender.Revoked, token)
                            : TextInput.Insert(mode, text, sender.Id);
                        return (status, undo is not null && status == 204 ? TextInput.UndoCount(undo.Id, sender.Id) : null);
                    }, canceled));
                try
                {
                    await candidate.StartAsync(startup);
                    return candidate;
                }
                catch (IOException error) when (port != 0 &&
                    (error.InnerException is AddressInUseException || error.GetBaseException() is SocketException
                        { SocketErrorCode: SocketError.AddressAlreadyInUse or SocketError.AccessDenied }))
                {
                    await candidate.DisposeAsync();
                    return await StartReceiverAsync(0);
                }
                catch
                {
                    await candidate.DisposeAsync();
                    throw;
                }
            }
        }
        catch (OperationCanceledException) when (stopping.IsCancellationRequested) { }
        catch (Exception error)
        {
            ReportStartupFailure(error);
        }

        void ReportStartupFailure(Exception error)
        {
            if (startup.IsCancellationRequested) return;
            string message = $"Yariu couldn't {stage}.\n\n{error.GetBaseException().Message}";
            try
            {
                window.BeginInvoke(() =>
                {
                    if (startup.IsCancellationRequested) return;
                    startupDeadline.Stop();
                    tray.StartupFailed(message);
                });
            }
            catch (InvalidOperationException) { /* The window was closed before the error could be shown. */ }
        }
    }

    private static async Task RunBluetoothAsync(DevicesWindow window, int port, CancellationToken stopping)
    {
        try
        {
            using var receiver = new BluetoothReceiver(port, stopping);
            string address = await receiver.StartAsync();
            await window.InvokeAsync(() => window.BluetoothReady(address), stopping);

            // RFCOMM uses a separate channel so an open trackpad does not occupy the input channel.
            try
            {
                using var trackpad = new BluetoothReceiver(port, stopping, trackpad: true);
                await trackpad.StartAsync();
                await Task.Delay(Timeout.Infinite, stopping);
            }
            catch (Exception error) when (!stopping.IsCancellationRequested)
            {
                string reason = error.GetBaseException().Message;
                await window.InvokeAsync(() => window.BluetoothTrackpadUnavailable(reason), stopping);
                await Task.Delay(Timeout.Infinite, stopping);
            }
        }
        catch (Exception) when (stopping.IsCancellationRequested) { }
        catch (Exception error)
        {
            try
            {
                string reason = error.GetBaseException().Message;
                await window.InvokeAsync(() => window.BluetoothUnavailable(reason), stopping);
            }
            catch (OperationCanceledException) when (stopping.IsCancellationRequested) { }
            catch (InvalidOperationException) { /* The window was closed before the error could be shown. */ }
        }
    }
}
