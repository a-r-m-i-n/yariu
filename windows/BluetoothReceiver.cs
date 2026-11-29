using System.Net;
using System.Net.Sockets;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Rfcomm;
using Windows.Networking.Sockets;

namespace Burble.Windows;

/// <summary>Forwards TLS bytes from RFCOMM to Burble's existing HTTPS receiver.</summary>
internal sealed class BluetoothReceiver(int port, CancellationToken stopping, bool trackpad = false) : IDisposable
{
    private static readonly Guid InputServiceId = new("206c91a8-c662-4c06-a616-3bee99679d2f");
    private static readonly Guid TrackpadServiceId = new("d17f3cd8-31b6-4b2f-9796-aa7a167af95c");
    private static readonly TimeSpan IdleTimeout = TimeSpan.FromSeconds(25);
    private readonly StreamSocketListener listener = new();
    private RfcommServiceProvider? provider;
    private int activeConnections;

    public async Task<string> StartAsync()
    {
        var adapter = await BluetoothAdapter.GetDefaultAsync().AsTask(stopping);
        if (adapter is not { IsClassicSupported: true, BluetoothAddress: not 0 })
            throw new InvalidOperationException("No Bluetooth Classic adapter is available.");

        var service = RfcommServiceId.FromUuid(trackpad ? TrackpadServiceId : InputServiceId);
        var advertisement = await RfcommServiceProvider.CreateAsync(service).AsTask(stopping);
        listener.ConnectionReceived += Receive;
        await listener.BindServiceNameAsync(service.AsString(),
            SocketProtectionLevel.BluetoothEncryptionAllowNullAuthentication).AsTask(stopping);
        advertisement.StartAdvertising(listener, radioDiscoverable: false);
        provider = advertisement;
        return string.Join(":", adapter.BluetoothAddress.ToString("X12").Chunk(2).Select(pair => new string(pair)));
    }

    private async void Receive(StreamSocketListener sender, StreamSocketListenerConnectionReceivedEventArgs args)
    {
        int connections = Interlocked.Increment(ref activeConnections);
        try
        {
            using var radio = args.Socket;
            if (connections > 8 || stopping.IsCancellationRequested) return;

            using var local = new TcpClient(AddressFamily.InterNetwork) { NoDelay = true };
            using var session = CancellationTokenSource.CreateLinkedTokenSource(stopping);
            // A stalled handshake or peer must not hold an RFCOMM slot indefinitely.
            session.CancelAfter(IdleTimeout);
            await local.ConnectAsync(IPAddress.Loopback, port, session.Token);
            using var network = local.GetStream();
            using var fromRadio = radio.InputStream.AsStreamForRead(bufferSize: 0);
            using var toRadio = radio.OutputStream.AsStreamForWrite(bufferSize: 0);
            var upload = trackpad ? ForwardWithIdleTimeoutAsync(fromRadio, network, session)
                : fromRadio.CopyToAsync(network, session.Token);
            var download = trackpad ? ForwardWithIdleTimeoutAsync(network, toRadio, session)
                : network.CopyToAsync(toRadio, session.Token);
            await Task.WhenAny(upload, download);
            session.Cancel();
            await Task.WhenAll(upload, download);
        }
        catch (Exception)
        {
            // A disconnected or timed-out peer is isolated from the tray and other sessions.
        }
        finally { Interlocked.Decrement(ref activeConnections); }
    }

    private static async Task ForwardWithIdleTimeoutAsync(Stream source, Stream destination, CancellationTokenSource session)
    {
        var buffer = new byte[8192];
        while (true)
        {
            int read = await source.ReadAsync(buffer.AsMemory(), session.Token);
            if (read == 0) return;
            await destination.WriteAsync(buffer.AsMemory(0, read), session.Token);
            // WebSocket traffic and heartbeats keep an active trackpad session open.
            session.CancelAfter(IdleTimeout);
        }
    }

    public void Dispose()
    {
        listener.ConnectionReceived -= Receive;
        try { provider?.StopAdvertising(); }
        finally { listener.Dispose(); }
    }
}
