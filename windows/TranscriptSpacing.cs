using System.Globalization;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Automation;
using System.Windows.Automation.Text;

namespace Yariu.Windows;

internal static class TranscriptSpacing
{
    private static int readingCaret;

    internal static async Task<string> ApplyAsync(string text, uint processId, CancellationToken canceled)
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
        (Rune? Before, Rune? After, bool AtEnd)? context;
        try { context = await read.WaitAsync(TimeSpan.FromMilliseconds(200), canceled).ConfigureAwait(false); }
        catch (TimeoutException) { return text; }
        if (context is not { } caret) return text;

        if (caret.AtEnd) text = text.TrimEnd(' ');
        bool prefix = caret.Before is Rune previous && NeedsSpace(previous, Rune.GetRuneAt(text, 0));
        bool suffix = caret.After is Rune next && NeedsSpace(Rune.GetRuneAt(text, LastRuneIndex(text)), next);
        return (prefix ? " " : "") + text + (suffix ? " " : "");
    }

    private static (Rune? Before, Rune? After, bool AtEnd)? ReadCaret(uint processId)
    {
        var field = AutomationElement.FocusedElement;
        if (field is null || field.Current.ProcessId != processId || field.Current.IsPassword)
            return null;

        var controlType = field.Current.ControlType;
        if (controlType != ControlType.Edit && controlType != ControlType.Document) return null;

        // An empty editable value takes precedence over the range, which can include
        // provider-generated text that is not actually part of the input.
        if (controlType == ControlType.Edit && field.TryGetCurrentPattern(ValuePattern.Pattern, out object value) &&
            ((ValuePattern)value).Current.Value is "")
            return field == AutomationElement.FocusedElement ? (null, null, true) : null;

        if (!field.TryGetCurrentPattern(TextPattern.Pattern, out object pattern)) return null;
        var fieldText = (TextPattern)pattern;
        var selections = fieldText.GetSelection();
        if (selections is not [var caret] ||
            caret.CompareEndpoints(TextPatternRangeEndpoint.Start, caret, TextPatternRangeEndpoint.End) != 0)
            return null;

        Rune? before = ReadNeighbor(caret, before: true);
        bool atEnd = caret.CompareEndpoints(TextPatternRangeEndpoint.End, fieldText.DocumentRange,
            TextPatternRangeEndpoint.End) >= 0;
        Rune? after = atEnd ? null : ReadNeighbor(caret, before: false);
        return field == AutomationElement.FocusedElement ? (before, after, atEnd) : null;
    }

    private static Rune? ReadNeighbor(TextPatternRange caret, bool before)
    {
        var neighbor = caret.Clone();
        var endpoint = before ? TextPatternRangeEndpoint.Start : TextPatternRangeEndpoint.End;
        if (neighbor.MoveEndpointByUnit(endpoint, TextUnit.Character, before ? -1 : 1) == 0) return null;
        const int maxLength = 32;
        string text = neighbor.GetText(maxLength);
        // Reject ranges from providers that substitute a larger unit for Character.
        if (text.Length is 0 or >= maxLength || StringInfo.GetNextTextElementLength(text) != text.Length) return null;
        return Rune.TryGetRuneAt(text, before ? LastRuneIndex(text) : 0, out Rune rune) && rune.Value != 0xFFFC
            ? rune : null; // UI Automation can return a placeholder for an embedded object.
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
