using System.Runtime.InteropServices;
using System.Text;

namespace Yariu.Windows;

// All clipboard operations run on the receiver's STA UI thread.
internal sealed class TranscriptClipboard : NativeWindow, IDisposable
{
    private const uint UnicodeText = 13; // CF_UNICODETEXT
    private const uint MovableMemory = 0x0002; // GMEM_MOVEABLE
    private const int PasteWindowMs = 1000;
    private const int RestoreRetryMs = 100;
    private const uint NullMessage = 0x0000; // WM_NULL tests whether the owner responds.
    private const uint ClipboardOwnerProbeMs = 100;
    private const uint AbortIfHung = 0x0002;
    private const uint ErrorOnExit = 0x0020;
    private readonly System.Windows.Forms.Timer restoreTimer = new();
    private readonly uint history = RegisterClipboardFormat("CanIncludeInClipboardHistory");
    private readonly uint cloud = RegisterClipboardFormat("CanUploadToCloudClipboard");
    private readonly uint exclude = RegisterClipboardFormat("ExcludeClipboardContentFromMonitorProcessing");
    private readonly uint[] supportedFormats;
    private Dictionary<uint, nint>? saved;

    public TranscriptClipboard()
    {
        Application.OleRequired();
        supportedFormats =
        [
            history, cloud, exclude, UnicodeText, 1, 7, 16, // CF_TEXT, CF_OEMTEXT, CF_LOCALE
            8, 17, // CF_DIB, CF_DIBV5 (Windows can synthesize these from a bitmap)
            RegisterClipboardFormat("HTML Format"), RegisterClipboardFormat("PNG"),
        ];
        CreateHandle(new CreateParams { Parent = new nint(-3) }); // HWND_MESSAGE
        restoreTimer.Tick += (_, _) => Restore();
    }

    public bool OwnsClipboard => GetClipboardOwner() == Handle;

    public bool TrySetTranscript(string text)
    {
        // Do not replace a transcript that its target may still be reading.
        if (saved is not null)
        {
            if (OwnsClipboard) return false;
            ReleaseSnapshot();
        }
        if (history == 0 || cloud == 0 || exclude == 0 || !OpenClipboard(Handle)) return false;

        var snapshot = new Dictionary<uint, nint>();
        try
        {
            // GetClipboardData can synchronously ask the owner to render its data.
            // Leave the clipboard untouched if that window is already unresponsive.
            nint owner = GetClipboardOwner();
            if (owner != 0 && owner != Handle &&
                SendMessageTimeout(owner, NullMessage, 0, 0, AbortIfHung | ErrorOnExit, ClipboardOwnerProbeMs, out _) == 0)
                return false;

            foreach (uint format in supportedFormats)
            {
                if (format == 0 || !IsClipboardFormatAvailable(format)) continue;
                nint original = GetClipboardData(format);
                nint copy = original == 0 ? 0 : OleDuplicateData(original, (ushort)format, MovableMemory);
                if (copy == 0) return false;
                snapshot.Add(format, copy);
            }

            // Write privacy flags before exposing the transcript to clipboard listeners.
            byte[] disabled = new byte[sizeof(uint)];
            byte[] unicode = Encoding.Unicode.GetBytes(text + '\0');
            if (!EmptyClipboard()) return false;
            if (!SetBytes(history, disabled) || !SetBytes(cloud, disabled) || !SetBytes(exclude, disabled)
                || !SetBytes(UnicodeText, unicode))
            {
                PutBack(snapshot);
                return false;
            }

            saved = snapshot;
            return true;
        }
        finally
        {
            CloseClipboard();
            if (saved != snapshot) Free(snapshot);
            else
            {
                restoreTimer.Interval = PasteWindowMs;
                restoreTimer.Start();
            }
        }
    }

    public void Restore()
    {
        if (saved is null) return;
        if (!OpenClipboard(Handle))
        {
            restoreTimer.Interval = RestoreRetryMs;
            return;
        }
        try
        {
            // Check under the clipboard lock so we cannot overwrite a newer copy.
            if (OwnsClipboard && !PutBack(saved))
            {
                restoreTimer.Interval = RestoreRetryMs;
                return;
            }
            ReleaseSnapshot();
        }
        finally { CloseClipboard(); }
    }

    private static bool PutBack(Dictionary<uint, nint> snapshot)
    {
        if (!EmptyClipboard()) return false;
        foreach ((uint format, nint memory) in snapshot)
        {
            // The snapshot owns each allocation until SetClipboardData succeeds.
            if (SetClipboardData(format, memory) == 0) GlobalFree(memory);
        }
        snapshot.Clear();
        return true;
    }

    private static bool SetBytes(uint format, byte[] bytes)
    {
        nint memory = GlobalAlloc(MovableMemory, (nuint)bytes.Length);
        if (memory == 0) return false;
        nint pointer = GlobalLock(memory);
        if (pointer != 0)
        {
            Marshal.Copy(bytes, 0, pointer, bytes.Length);
            GlobalUnlock(memory);
            if (SetClipboardData(format, memory) != 0) return true;
        }
        GlobalFree(memory);
        return false;
    }

    private static void Free(Dictionary<uint, nint> snapshot)
    {
        foreach (nint memory in snapshot.Values) GlobalFree(memory);
    }

    private void ReleaseSnapshot()
    {
        restoreTimer.Stop();
        if (saved is not null) Free(saved);
        saved = null;
    }

    public void Dispose()
    {
        Restore();
        ReleaseSnapshot();
        restoreTimer.Dispose();
        DestroyHandle();
    }

    [DllImport("user32.dll")]
    private static extern bool OpenClipboard(nint owner);

    [DllImport("user32.dll")]
    private static extern bool CloseClipboard();

    [DllImport("user32.dll")]
    private static extern bool EmptyClipboard();

    [DllImport("user32.dll")]
    private static extern nint GetClipboardOwner();

    [DllImport("user32.dll", EntryPoint = "SendMessageTimeoutW")]
    private static extern nint SendMessageTimeout(nint window, uint message, nuint wParam, nint lParam,
        uint flags, uint timeout, out nuint result);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern uint RegisterClipboardFormat(string name);

    [DllImport("user32.dll")]
    private static extern bool IsClipboardFormatAvailable(uint format);

    [DllImport("user32.dll")]
    private static extern nint GetClipboardData(uint format);

    [DllImport("user32.dll")]
    private static extern nint SetClipboardData(uint format, nint memory);

    [DllImport("ole32.dll")]
    private static extern nint OleDuplicateData(nint source, ushort format, uint flags);

    [DllImport("kernel32.dll")]
    private static extern nint GlobalAlloc(uint flags, nuint size);

    [DllImport("kernel32.dll")]
    private static extern nint GlobalLock(nint memory);

    [DllImport("kernel32.dll")]
    private static extern bool GlobalUnlock(nint memory);

    [DllImport("kernel32.dll")]
    private static extern nint GlobalFree(nint memory);
}
