using System.Globalization;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Automation;
using System.Windows.Automation.Text;

namespace Yariu.Windows;

internal static class TranscriptSpacing
{
    private static int readingCaret;

    internal static string Apply(string text, uint processId)
    {
        // Providers may be slow or unresponsive. Keep at most one read outstanding and
        // fall back to the original paste if the provider does not respond promptly.
        if (Interlocked.CompareExchange(ref readingCaret, 1, 0) != 0) return text;
        var read = Task.Run(() =>
        {
            try { return ReadCaret(processId); }
            catch (Exception error) when (error is COMException or ElementNotAvailableException
                or InvalidOperationException or UnauthorizedAccessException or TimeoutException)
            {
                return null;
            }
            finally { Volatile.Write(ref readingCaret, 0); }
        });
        if (!read.Wait(200) || read.Result is not { } context) return text;

        var (before, after) = context;
        string prefix = before.Length > 0 && Rune.TryGetRuneAt(before, LastRuneIndex(before), out Rune previous) &&
            NeedsSpace(previous, Rune.GetRuneAt(text, 0)) ? " " : "";
        string suffix = after.Length > 0 && Rune.TryGetRuneAt(after, 0, out Rune next) &&
            NeedsSpace(Rune.GetRuneAt(text, LastRuneIndex(text)), next) ? " " : "";
        return prefix + text + suffix;
    }

    private static (string Before, string After)? ReadCaret(uint processId)
    {
        var field = AutomationElement.FocusedElement;
        if (field is null || field.Current.ProcessId != processId || field.Current.IsPassword ||
            (field.Current.ControlType != ControlType.Edit && field.Current.ControlType != ControlType.Document) ||
            !field.TryGetCurrentPattern(TextPattern.Pattern, out object pattern))
            return null;

        var selections = ((TextPattern)pattern).GetSelection();
        if (selections is not [var caret] ||
            caret.CompareEndpoints(TextPatternRangeEndpoint.Start, caret, TextPatternRangeEndpoint.End) != 0)
            return null;

        string? before = ReadNeighbor(caret, TextPatternRangeEndpoint.Start, -1);
        string? after = ReadNeighbor(caret, TextPatternRangeEndpoint.End, 1);
        if (before is null || after is null || field != AutomationElement.FocusedElement) return null;
        return (before, after);
    }

    private static string? ReadNeighbor(TextPatternRange caret, TextPatternRangeEndpoint endpoint, int direction)
    {
        var neighbor = caret.Clone();
        if (neighbor.MoveEndpointByUnit(endpoint, TextUnit.Character, direction) == 0) return "";
        const int maxLength = 32;
        string text = neighbor.GetText(maxLength);
        // Reject ranges from providers that substitute a larger unit for Character.
        return text.Length is > 0 and < maxLength && StringInfo.GetNextTextElementLength(text) == text.Length
            ? text : null;
    }

    private static int LastRuneIndex(string text) =>
        text.Length - (text.Length > 1 && char.IsSurrogatePair(text, text.Length - 2) ? 2 : 1);

    private static bool NeedsSpace(Rune left, Rune right) =>
        !Rune.IsWhiteSpace(left) && !Rune.IsWhiteSpace(right) &&
        !UsesUnspacedScript(left) && !UsesUnspacedScript(right) &&
        Rune.GetUnicodeCategory(left) is not (UnicodeCategory.OpenPunctuation or UnicodeCategory.InitialQuotePunctuation
            or UnicodeCategory.Control or UnicodeCategory.Format) &&
        Rune.GetUnicodeCategory(right) is not (UnicodeCategory.ClosePunctuation or UnicodeCategory.FinalQuotePunctuation
            or UnicodeCategory.Control or UnicodeCategory.Format) &&
        right.Value is not ('.' or ',' or '!' or '?' or ':' or ';' or '%' or '\'' or '…');

    private static bool UsesUnspacedScript(Rune rune) => rune.Value is
        (>= 0x3000 and <= 0x30FF) or // CJK punctuation, hiragana and katakana
        (>= 0x31F0 and <= 0x31FF) or // Katakana phonetic extensions
        (>= 0x3400 and <= 0x4DBF) or (>= 0x4E00 and <= 0x9FFF) or // Han
        (>= 0xF900 and <= 0xFAFF) or (>= 0x20000 and <= 0x323AF) or // Han extensions and compatibility forms
        (>= 0xFF01 and <= 0xFF60) or (>= 0xFF61 and <= 0xFF9F); // Full-width forms and half-width kana
}
