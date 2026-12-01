using System.Buffers.Binary;
using System.Net.WebSockets;
using Microsoft.AspNetCore.Http;
using static Yariu.Windows.TextInput.MouseAction;

namespace Yariu.Windows;

internal sealed class TrackpadReceiver
{
    private enum Event : byte
    {
        Heartbeat, Move, Wheel, LeftDown, LeftUp, RightDown, RightUp,
        LeftClick, RightClick, SwipeUp, SwipeDown, SwipeLeft, SwipeRight, LegacyZoom,
        PinchStart, PinchUpdate, PinchEnd, PanStart, PanUpdate, PanEnd,
    }

    private const int MessageSize = 5;
    private readonly SemaphoreSlim connection = new(1, 1);

    public async Task Receive(HttpContext context, CancellationToken revoked, CancellationToken stopping)
    {
        if (revoked.IsCancellationRequested) { context.Response.StatusCode = 403; return; }
        if (!context.WebSockets.IsWebSocketRequest) { context.Response.StatusCode = 400; return; }
        if (!connection.Wait(0)) { context.Response.StatusCode = 409; return; }

        try
        {
            using var lifetime = CancellationTokenSource.CreateLinkedTokenSource(context.RequestAborted, stopping, revoked);
            using var touchpad = TouchpadGestures.TryCreate();
            var support = touchpad is null ? "unavailable" : "supported";
            context.Response.Headers["Yariu-Native-Pinch"] = support;
            context.Response.Headers["Yariu-Native-Pan"] = support;
            using var socket = await context.WebSockets.AcceptWebSocketAsync();
            await Run(socket, revoked, touchpad, lifetime.Token);
        }
        finally { connection.Release(); }
    }

    private static async Task Run(WebSocket socket, CancellationToken revoked, TouchpadGestures? touchpad, CancellationToken lifetime)
    {
        bool leftHeld = false, rightHeld = false;
        var message = new byte[MessageSize + 1];
        var close = WebSocketCloseStatus.NormalClosure;
        try
        {
            while (true)
            {
                using var timeout = CancellationTokenSource.CreateLinkedTokenSource(lifetime);
                timeout.CancelAfter(TimeSpan.FromSeconds(6));
                int size = 0;
                ValueWebSocketReceiveResult frame;
                do
                {
                    frame = await socket.ReceiveAsync(message.AsMemory(size), timeout.Token);
                    size += frame.Count;
                } while (frame.MessageType == WebSocketMessageType.Binary && size <= MessageSize && !frame.EndOfMessage);

                if (frame.MessageType == WebSocketMessageType.Close) break;
                if (revoked.IsCancellationRequested)
                {
                    close = WebSocketCloseStatus.PolicyViolation;
                    break;
                }
                if (frame.MessageType != WebSocketMessageType.Binary || size != MessageSize ||
                    message[0] > (byte)Event.PanEnd)
                {
                    close = WebSocketCloseStatus.InvalidPayloadData;
                    break;
                }

                int x = BinaryPrimitives.ReadInt16BigEndian(message.AsSpan(1));
                int y = BinaryPrimitives.ReadInt16BigEndian(message.AsSpan(3));
                bool sent = (Event)message[0] switch
                {
                    Event.Heartbeat => true,
                    Event.Move => TextInput.SendMouse(Move, x, y),
                    Event.Wheel => TextInput.SendMouse(Wheel, wheel: y),
                    Event.LegacyZoom => TextInput.SendZoom(y), // Compatibility with phones that send wheel steps.
                    Event.PinchStart => touchpad?.StartPinch(x) == true,
                    Event.PinchUpdate => touchpad?.UpdatePinch(x) == true,
                    Event.PanStart => touchpad?.StartPan() == true,
                    Event.PanUpdate => touchpad?.UpdatePan(x, y) == true,
                    Event.PinchEnd or Event.PanEnd => touchpad?.End() == true,
                    Event.LeftDown => SetButton(ref leftHeld, true, LeftDown, LeftUp),
                    Event.LeftUp => SetButton(ref leftHeld, false, LeftDown, LeftUp),
                    Event.RightDown => SetButton(ref rightHeld, true, RightDown, RightUp),
                    Event.RightUp => SetButton(ref rightHeld, false, RightDown, RightUp),
                    Event.LeftClick => leftHeld || SetButton(ref leftHeld, true, LeftDown, LeftUp)
                        && SetButton(ref leftHeld, false, LeftDown, LeftUp),
                    Event.RightClick => rightHeld || SetButton(ref rightHeld, true, RightDown, RightUp)
                        && SetButton(ref rightHeld, false, RightDown, RightUp),
                    Event.SwipeUp => TextInput.Insert(InputMode.Shortcut, "win-tab") == 204,
                    Event.SwipeDown => TextInput.Insert(InputMode.Shortcut, "win-d") == 204,
                    Event.SwipeLeft => TextInput.Insert(InputMode.Shortcut, "alt-shift-tab") == 204,
                    Event.SwipeRight => TextInput.Insert(InputMode.Shortcut, "alt-tab") == 204,
                    _ => false,
                };
                if (!sent)
                {
                    close = WebSocketCloseStatus.InternalServerError;
                    break;
                }
            }
        }
        catch (OperationCanceledException) { return; }
        catch (WebSocketException) { return; }
        finally
        {
            if (leftHeld) TextInput.SendMouse(LeftUp);
            if (rightHeld) TextInput.SendMouse(RightUp);
            touchpad?.End();
        }

        using var closeTimeout = CancellationTokenSource.CreateLinkedTokenSource(lifetime);
        closeTimeout.CancelAfter(TimeSpan.FromSeconds(1));
        try { await socket.CloseOutputAsync(close, null, closeTimeout.Token); }
        catch (OperationCanceledException) { }
        catch (WebSocketException) { }
    }

    private static bool SetButton(ref bool held, bool press, TextInput.MouseAction down, TextInput.MouseAction up)
    {
        if (held == press) return true;
        if (!TextInput.SendMouse(press ? down : up)) return false;
        held = press;
        return true;
    }
}
