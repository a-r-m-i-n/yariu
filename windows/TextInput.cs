using System.Runtime.InteropServices;
using System.Text;

namespace Burble.Windows;

internal static class TextInput
{
    private const uint Keyboard = 1;
    private const uint ExtendedKey = 0x0001;
    private const uint KeyUp = 0x0002;
    private const ushort BackspaceKey = 0x08;
    private const ushort ReturnKey = 0x0D;
    private const ushort ControlKey = 0x11;
    private const ushort ShiftKey = 0x10;
    private const ushort AltKey = 0x12;
    private const ushort WindowsKey = 0x5B;
    private const ushort TabKey = 0x09;
    private const ushort LeftKey = 0x25;
    private const ushort UpKey = 0x26;
    private const ushort RightKey = 0x27;
    private const ushort DownKey = 0x28;
    private const ushort PasteKey = 0x56; // V
    private const ushort UndoKey = 0x5A; // Z
    private const uint MenuOrMoveLoop = 0x001E;
    private static readonly int[] Modifiers = [0x10, 0x11, 0x12, 0x5B, 0x5C]; // Shift, Ctrl, Alt, Win
    private sealed record PendingUndo(UndoOffer Offer, nint Foreground, nint Focus, long ExpiresAt);
    private static PendingUndo? pendingUndo;

    private static readonly Dictionary<string, (ushort Key, ushort[] Modifiers)> Shortcuts = new(StringComparer.Ordinal)
    {
        ["tab"] = (TabKey, []),
        ["space"] = (0x20, []),
        ["backspace"] = (BackspaceKey, []),
        ["escape"] = (0x1B, []),
        ["windows"] = (WindowsKey, []),
        ["left"] = (LeftKey, []),
        ["up"] = (UpKey, []),
        ["down"] = (DownKey, []),
        ["right"] = (RightKey, []),
        ["shift-tab"] = (TabKey, [ShiftKey]),
        ["ctrl-tab"] = (TabKey, [ControlKey]),
        ["win-tab"] = (TabKey, [WindowsKey]),
        ["alt-tab"] = (TabKey, [AltKey]),
        ["alt-shift-tab"] = (TabKey, [AltKey, ShiftKey]),
        ["win-d"] = (0x44, [WindowsKey]),
    };

    internal enum MouseAction : uint
    {
        Move = 0x0001, LeftDown = 0x0002, LeftUp = 0x0004,
        RightDown = 0x0008, RightUp = 0x0010, Wheel = 0x0800,
    }

    internal static bool SendMouse(MouseAction action, int x = 0, int y = 0, int wheel = 0) =>
        SendInput(1, [MouseEvent(action, x, y, wheel)], Marshal.SizeOf<Input>()) == 1;

    internal static bool SendZoom(int wheel)
    {
        if ((GetAsyncKeyState(ControlKey) & 0x8000) != 0) return SendMouse(MouseAction.Wheel, wheel: wheel);

        Input release = VirtualKey(ControlKey, KeyUp);
        int size = Marshal.SizeOf<Input>();
        uint sent = SendInput(3, [VirtualKey(ControlKey), MouseEvent(MouseAction.Wheel, 0, 0, wheel), release], size);
        if (sent is 1 or 2) SendInput(1, [release], size);
        return sent == 3;
    }

    private static Input MouseEvent(MouseAction action, int x, int y, int wheel) =>
        new()
        {
            Data = new InputData
            {
                Mouse = new MouseInput { X = x, Y = y, Data = unchecked((uint)wheel), Flags = (uint)action },
            },
        };

    public static int Insert(InputMode mode, string value, UndoOffer? undo = null, TranscriptClipboard? clipboard = null,
        Guid sender = default)
    {
        if (mode == InputMode.Undo) return Undo(Guid.Parse(value), sender);
        Interlocked.Exchange(ref pendingUndo, null);

        // Explicit key presses also target the desktop, task switcher, and menus.
        if (mode != InputMode.Transcript)
        {
            (ushort Key, ushort[] Modifiers)? shortcut = mode switch
            {
                InputMode.Enter => (ReturnKey, []),
                InputMode.ShiftEnter => (ReturnKey, [ShiftKey]),
                InputMode.CtrlEnter => (ReturnKey, [ControlKey]),
                InputMode.ShiftCtrlEnter => (ReturnKey, [ControlKey, ShiftKey]),
                InputMode.Shortcut when Shortcuts.TryGetValue(value, out var mapped) => mapped,
                _ => null,
            };
            return shortcut is { } keys ? SendShortcut(keys.Key, keys.Modifiers) : 404;
        }

        nint foreground = GetForegroundWindow();
        nint focus = FocusedWindow();
        if (foreground == 0 || focus == 0 || foreground == GetShellWindow()) return 409;
        if (GetWindowThreadProcessId(foreground, out uint processId) == 0 || processId == Environment.ProcessId)
            return 409;
        var className = new StringBuilder(128);
        GetClassName(foreground, className, className.Capacity);
        string windowClass = className.ToString();
        if (windowClass is "Shell_TrayWnd" or "Shell_SecondaryTrayWnd" or "Progman" or "WorkerW") return 409;
        // CF_UNICODETEXT uses CRLF. Tabs are part of the paste, never navigation keys.
        string text = value.ReplaceLineEndings("\r\n");
        if (text.Any(c => char.IsControl(c) && c is not ('\r' or '\n' or '\t'))) return 422;
        if (!CanInput(foreground, focus)) return 409;
        if (clipboard is null || !clipboard.TrySetTranscript(text)) return 503;

        if (!CanInput(foreground, focus))
        {
            clipboard.Restore();
            return 409;
        }
        if (!clipboard.OwnsClipboard)
        {
            clipboard.Restore();
            return 503;
        }

        bool terminal = windowClass == "CASCADIA_HOSTING_WINDOW_CLASS";
        int status = terminal ? SendShortcut(PasteKey, ControlKey, ShiftKey) : SendShortcut(PasteKey, ControlKey);
        if (status != 204) clipboard.Restore();
        if (status == 204 && !terminal && undo is not null)
        {
            long expiresAt = Environment.TickCount64 + undo.Seconds * 1000L;
            Interlocked.Exchange(ref pendingUndo, new PendingUndo(undo, foreground, focus, expiresAt));
        }
        return status;
    }

    internal static bool OffersUndo(Guid id, Guid sender) =>
        Volatile.Read(ref pendingUndo)?.Offer is { } offer && offer.Id == id && offer.Sender == sender;

    private static int Undo(Guid id, Guid sender)
    {
        PendingUndo? pending = Volatile.Read(ref pendingUndo);
        if (pending is null || pending.Offer.Id != id || pending.Offer.Sender != sender ||
            !ReferenceEquals(Interlocked.CompareExchange(ref pendingUndo, null, pending), pending))
            return 410;

        if (Environment.TickCount64 >= pending.ExpiresAt || !CanInput(pending.Foreground, pending.Focus))
            return 410;
        return SendShortcut(UndoKey, ControlKey);
    }

    private static int SendShortcut(ushort key, params ushort[] modifiers)
    {
        int modifierCount = modifiers.Length;
        var inputs = new Input[2 * (modifierCount + 1)];
        for (int i = 0; i < modifierCount; i++)
        {
            inputs[i] = VirtualKey(modifiers[i]);
            inputs[inputs.Length - 1 - i] = VirtualKey(modifiers[i], KeyUp);
        }
        inputs[modifierCount] = VirtualKey(key);
        inputs[modifierCount + 1] = VirtualKey(key, KeyUp);
        return Send(inputs, modifierCount);
    }

    private static int Send(Input[] inputs, int modifierCount = 0)
    {
        int inputSize = Marshal.SizeOf<Input>();
        int sent = (int)SendInput((uint)inputs.Length, inputs, inputSize);
        if (sent == inputs.Length) return 204;
        var releases = new List<Input>();
        if (sent > modifierCount && (inputs[sent - 1].Data.Keyboard.Flags & KeyUp) == 0)
        {
            Input released = inputs[sent - 1];
            released.Data.Keyboard.Flags |= KeyUp;
            releases.Add(released);
        }
        // The outermost modifiers are still held if their down event was sent but their up event was not.
        int heldModifiers = Math.Min(modifierCount, Math.Min(sent, inputs.Length - sent));
        for (int i = heldModifiers - 1; i >= 0; i--)
            releases.Add(inputs[inputs.Length - 1 - i]);
        if (releases.Count > 0) SendInput((uint)releases.Count, releases.ToArray(), inputSize);
        return 423;
    }

    private static bool CanInput(nint foreground, nint focus) =>
        GetForegroundWindow() == foreground && FocusedWindow() == focus
        && !Modifiers.Any(key => (GetAsyncKeyState(key) & 0x8000) != 0);

    private static nint FocusedWindow()
    {
        var info = new GuiThreadInfo { Size = Marshal.SizeOf<GuiThreadInfo>() };
        return GetGUIThreadInfo(0, ref info) && (info.Flags & MenuOrMoveLoop) == 0 ? info.Focus : 0;
    }

    private static Input VirtualKey(ushort key, uint flags = 0)
    {
        if (key is LeftKey or UpKey or RightKey or DownKey or WindowsKey) flags |= ExtendedKey;
        return new Input
        {
            Type = Keyboard,
            Data = new InputData { Keyboard = new KeyboardInput { VirtualKey = key, Flags = flags } },
        };
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct Input
    {
        public uint Type;
        public InputData Data;
    }

    [StructLayout(LayoutKind.Explicit)]
    private struct InputData
    {
        [FieldOffset(0)] public MouseInput Mouse;
        [FieldOffset(0)] public KeyboardInput Keyboard;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct MouseInput
    {
        public int X, Y;
        public uint Data, Flags, Time;
        public nuint ExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct KeyboardInput
    {
        public ushort VirtualKey, ScanCode;
        public uint Flags, Time;
        public nuint ExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct GuiThreadInfo
    {
        public int Size;
        public uint Flags;
        public nint Active, Focus, Capture, MenuOwner, MoveSize, Caret;
        public int CaretLeft, CaretTop, CaretRight, CaretBottom;
    }

    [DllImport("user32.dll")]
    private static extern nint GetForegroundWindow();

    [DllImport("user32.dll")]
    private static extern nint GetShellWindow();

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(nint window, out uint processId);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern int GetClassName(nint window, StringBuilder name, int maxCount);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetGUIThreadInfo(uint threadId, ref GuiThreadInfo info);

    [DllImport("user32.dll")]
    private static extern short GetAsyncKeyState(int key);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern uint SendInput(uint count, Input[] inputs, int size);
}
