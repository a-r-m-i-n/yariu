using System.Diagnostics;
using System.Runtime.InteropServices;

namespace Yariu.Windows;

// A gesture-only Windows Precision Touchpad, anchored at the current mouse position.
internal sealed class TouchpadGestures(nint device) : IDisposable
{
    private const uint Touchpad = 5; // PT_TOUCHPAD
    private const uint FeedbackNone = 3;
    private const uint PhysicalSize = 1, GestureOnly = 2;
    private const uint InRange = 0x0002, InContact = 0x0004, Confidence = 0x4000;
    // Leave room for a phone-sized pan in any direction from the center.
    private const int Width = 32000, Height = 32000, EdgeMargin = 200;
    private const int PanSpan = 4000, MaxPinchSpan = 9800;
    private readonly PointerTypeInfo[] contacts = new PointerTypeInfo[2];
    private readonly Stopwatch clock = new();
    private uint timestamp;
    private int span;
    private int centerX, centerY;
    private bool active;

    internal static TouchpadGestures? TryCreate()
    {
        var parameters = new DeviceParameters
        {
            PointerType = Touchpad,
            MaxCount = 2,
            FeedbackMode = FeedbackNone,
            Width = Width,
            Height = Height,
            Options = PhysicalSize | GestureOnly,
        };
        try
        {
            nint handle = CreateSyntheticPointerDevice2(in parameters);
            return handle == 0 ? null : new TouchpadGestures(handle);
        }
        catch (EntryPointNotFoundException) { return null; }
    }

    internal bool StartPinch(int separation) => Start(Math.Clamp(separation, EdgeMargin, MaxPinchSpan));

    internal bool StartPan() => Start(PanSpan);

    private bool Start(int separation)
    {
        if (active && !End()) return false;
        clock.Restart();
        timestamp = 0;
        centerX = Width / 2;
        centerY = Height / 2;
        span = separation;
        active = SendContacts();
        return active;
    }

    internal bool UpdatePinch(int separation)
    {
        if (!active) return false;
        span = Math.Clamp(separation, EdgeMargin, MaxPinchSpan);
        return SendContacts();
    }

    internal bool UpdatePan(int x, int y)
    {
        if (!active) return false;
        // Move both contacts together so Windows sees a pan with no change in span.
        centerX = Math.Clamp(centerX + x, PanSpan / 2 + EdgeMargin, Width - PanSpan / 2 - EdgeMargin);
        centerY = Math.Clamp(centerY + y, EdgeMargin, Height - EdgeMargin);
        return SendContacts();
    }

    internal bool End()
    {
        if (!active) return true;
        if (!SendFrame(Confidence)) return false;
        active = false;
        return true;
    }

    private bool SendContacts() => SendFrame(Confidence | InRange | InContact);

    private bool SendFrame(uint flags)
    {
        // Match the native touchpad sample's relative time base; timestamps must advance every frame.
        timestamp = Math.Max(timestamp + 1, (uint)clock.ElapsedMilliseconds + 1);
        int left = centerX - span / 2;
        for (uint i = 0; i < contacts.Length; i++)
        {
            contacts[i] = new PointerTypeInfo
            {
                Type = Touchpad,
                Touch = new PointerTouchInfo
                {
                    Pointer = new PointerInfo
                    {
                        Id = i,
                        Flags = flags,
                        HimetricLocation = new Point { X = i == 0 ? left : left + span, Y = centerY },
                        Time = timestamp,
                    },
                },
            };
        }
        return InjectSyntheticPointerInput(device, contacts, (uint)contacts.Length);
    }

    public void Dispose()
    {
        End();
        DestroySyntheticPointerDevice(device);
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct DeviceParameters
    {
        public uint PointerType, MaxCount, FeedbackMode;
        public nint Monitor;
        public uint Width, Height, Options;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct Point
    {
        public int X, Y;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct Rect
    {
        public int Left, Top, Right, Bottom;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct PointerInfo
    {
        public uint Type, Id, FrameId, Flags;
        public nint SourceDevice, TargetWindow;
        public Point PixelLocation, HimetricLocation, PixelLocationRaw, HimetricLocationRaw;
        public uint Time, HistoryCount;
        public int InputData;
        public uint KeyStates;
        public ulong PerformanceCount;
        public uint ButtonChangeType;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct PointerTouchInfo
    {
        public PointerInfo Pointer;
        public uint Flags, Mask;
        public Rect Contact, ContactRaw;
        public uint Orientation, Pressure;
    }

    // POINTER_TYPE_INFO's union is sized and aligned by its larger member, POINTER_TOUCH_INFO.
    [StructLayout(LayoutKind.Sequential)]
    private struct PointerTypeInfo
    {
        public uint Type;
        public PointerTouchInfo Touch;
    }

    [DllImport("user32.dll", ExactSpelling = true)]
    private static extern nint CreateSyntheticPointerDevice2(in DeviceParameters parameters);

    [DllImport("user32.dll", ExactSpelling = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool InjectSyntheticPointerInput(nint device, [In] PointerTypeInfo[] contacts, uint count);

    [DllImport("user32.dll", ExactSpelling = true)]
    private static extern void DestroySyntheticPointerDevice(nint device);
}
