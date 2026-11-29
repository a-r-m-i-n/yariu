using System.Diagnostics;
using System.Runtime.InteropServices;

namespace Burble.Windows;

// A gesture-only Windows Precision Touchpad, anchored at the current mouse position.
internal sealed class TouchpadPinch(nint device) : IDisposable
{
    private const uint Touchpad = 5; // PT_TOUCHPAD
    private const uint FeedbackNone = 3;
    private const uint PhysicalSize = 1, GestureOnly = 2;
    private const uint InRange = 0x0002, InContact = 0x0004, Confidence = 0x4000;
    private const int Width = 10000, Height = 6000;
    private readonly PointerTypeInfo[] contacts = new PointerTypeInfo[2];
    private readonly Stopwatch clock = new();
    private uint timestamp;
    private int span;
    private bool active;

    internal static TouchpadPinch? TryCreate()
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
            return handle == 0 ? null : new TouchpadPinch(handle);
        }
        catch (EntryPointNotFoundException) { return null; }
    }

    internal bool Start(int separation)
    {
        if (active && !End()) return false;
        clock.Restart();
        timestamp = 0;
        active = SendContacts(separation);
        return active;
    }

    internal bool Update(int separation) => active && SendContacts(separation);

    internal bool End()
    {
        if (!active) return true;
        if (!SendFrame(Confidence)) return false;
        active = false;
        return true;
    }

    private bool SendContacts(int separation)
    {
        span = Math.Clamp(separation, 200, Width - 200);
        return SendFrame(Confidence | InRange | InContact);
    }

    private bool SendFrame(uint flags)
    {
        // Match the native touchpad sample's relative time base; timestamps must advance every frame.
        timestamp = Math.Max(timestamp + 1, (uint)clock.ElapsedMilliseconds + 1);
        int left = (Width - span) / 2;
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
                        HimetricLocation = new Point { X = i == 0 ? left : left + span, Y = Height / 2 },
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
