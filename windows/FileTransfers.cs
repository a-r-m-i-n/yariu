using System.Security;
using System.Text;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Http.Features;

namespace Yariu.Windows;

internal sealed class FileTransfers : IDisposable
{
    private const long MaxFileBytes = 2L * 1024 * 1024 * 1024;
    private static readonly TimeSpan BatchIdleTimeout = TimeSpan.FromSeconds(90);
    private readonly string destinationSettingPath;
    private readonly string notificationSettingPath;
    private readonly Dictionary<(Guid Sender, Guid Id), Batch> batches = new();
    private readonly System.Threading.Timer batchCleanup;
    private string destination;
    private bool notificationsEnabled = true;

    private sealed class Batch(string folder)
    {
        public readonly string Folder = folder;
        public readonly List<string> Paths = [];
        public int Active;
        public bool Finished;
        public long IdleSince;
    }

    public FileTransfers(string settingsDirectory)
    {
        destinationSettingPath = Path.Combine(settingsDirectory, "received-files-folder.txt");
        notificationSettingPath = Path.Combine(settingsDirectory, "received-files-notifications.txt");
        destination = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Downloads", "Yariu");
        try
        {
            string saved = File.ReadAllText(destinationSettingPath);
            if (Path.IsPathFullyQualified(saved)) destination = Path.GetFullPath(saved);
        }
        catch (Exception error) when (IsFileError(error)) { }
        try
        {
            if (bool.TryParse(File.ReadAllText(notificationSettingPath), out bool enabled))
                notificationsEnabled = enabled;
        }
        catch (Exception error) when (IsFileError(error)) { }
        var cleanupInterval = TimeSpan.FromSeconds(15);
        batchCleanup = new System.Threading.Timer(_ => FlushIdleBatches(), null, cleanupInterval, cleanupInterval);
    }

    public string Destination => Volatile.Read(ref destination);
    public bool NotificationsEnabled => Volatile.Read(ref notificationsEnabled);

    public event Action<IReadOnlyList<string>>? Received;

    public void FinishBatch(Guid sender, Guid id) => UpdateBatch((sender, id), path: null, finish: true, uploadEnded: false);

    private void UpdateBatch((Guid Sender, Guid Id) key, string? path, bool finish, bool uploadEnded)
    {
        List<string>? received = null;
        lock (batches)
        {
            if (!batches.TryGetValue(key, out var batch)) return;
            if (path is not null) batch.Paths.Add(path);
            batch.Finished |= finish;
            if (uploadEnded) batch.Active--;
            if (batch.Active == 0)
            {
                batch.IdleSince = Environment.TickCount64;
                if (batch.Finished || batch.Paths.Count == 0)
                {
                    batches.Remove(key);
                    received = batch.Paths;
                }
            }
        }
        if (received is { Count: > 0 }) Received?.Invoke(received);
    }

    private void FlushIdleBatches()
    {
        List<List<string>> received = [];
        lock (batches)
        {
            long cutoff = Environment.TickCount64 - (long)BatchIdleTimeout.TotalMilliseconds;
            foreach (var (key, batch) in batches)
            {
                if (batch.Active != 0 || batch.IdleSince > cutoff) continue;
                batches.Remove(key);
                received.Add(batch.Paths);
            }
        }
        foreach (var paths in received) Received?.Invoke(paths);
    }

    public void Dispose() => batchCleanup.Dispose();

    public void SetDestination(string path)
    {
        string folder = Path.GetFullPath(path);
        Directory.CreateDirectory(folder);
        WriteSetting(destinationSettingPath, folder);
        Volatile.Write(ref destination, folder);
    }

    public void SetNotificationsEnabled(bool enabled)
    {
        WriteSetting(notificationSettingPath, enabled.ToString());
        Volatile.Write(ref notificationsEnabled, enabled);
    }

    private static void WriteSetting(string path, string value)
    {
        string temporary = path + ".tmp";
        try
        {
            File.WriteAllText(temporary, value);
            File.Move(temporary, path, overwrite: true);
        }
        finally { DeleteTemporaryFile(temporary); }
    }

    public async Task<IResult> ReceiveAsync(HttpRequest request, Pairing.Phone sender, CancellationToken stopping)
    {
        if (request.ContentLength > MaxFileBytes) return Results.StatusCode(413);
        if (request.HttpContext.Features.Get<IHttpMaxRequestBodySizeFeature>() is { IsReadOnly: false } limit)
            limit.MaxRequestBodySize = MaxFileBytes;

        string name = WindowsFileName(request.Query["name"].ToString());
        string folder = Destination;
        var batchValue = request.Query["batch"];
        var key = (sender.Id, Guid.Empty);
        bool batched = batchValue.Count != 0;
        if (batched)
        {
            if (!Guid.TryParse(batchValue.ToString(), out key.Item2)) return Results.BadRequest();
            lock (batches)
            {
                if (!batches.TryGetValue(key, out var batch)) batches[key] = batch = new Batch(folder);
                batch.Active++;
                folder = batch.Folder;
            }
        }
        bool last = batched && request.Query["last"].ToString() == "1";
        using var session = CancellationTokenSource.CreateLinkedTokenSource(
            request.HttpContext.RequestAborted, sender.Revoked, stopping);
        CancellationToken token = session.Token;
        string? temporary = null;
        string? saved = null;
        try
        {
            token.ThrowIfCancellationRequested();
            Directory.CreateDirectory(folder);
            string path = Path.Combine(folder, $".yariu-{Guid.NewGuid():N}.part");
            await using (var file = new FileStream(path, FileMode.CreateNew, FileAccess.Write, FileShare.None,
                64 * 1024, FileOptions.Asynchronous | FileOptions.SequentialScan))
            {
                temporary = path;
                await request.Body.CopyToAsync(file, token);
                await file.FlushAsync(token);
            }

            int extensionStart = ExtensionStart(name);
            for (int number = 1; ; number++)
            {
                token.ThrowIfCancellationRequested();
                string candidate = number == 1 ? name : $"{name[..extensionStart]} ({number}){name[extensionStart..]}";
                string target = Path.Combine(folder, candidate);
                try
                {
                    File.Move(path, target);
                }
                catch (IOException) when (File.Exists(target) || Directory.Exists(target)) { continue; }

                temporary = null;
                saved = target;
                return Results.NoContent();
            }
        }
        catch (BadHttpRequestException error) { return Results.StatusCode(error.StatusCode); }
        catch (OperationCanceledException) when (sender.Revoked.IsCancellationRequested) { return Results.StatusCode(403); }
        catch (OperationCanceledException) when (token.IsCancellationRequested) { return Results.StatusCode(503); }
        catch (IOException) when (request.HttpContext.RequestAborted.IsCancellationRequested) { return Results.StatusCode(400); }
        catch (Exception error) when (IsFileError(error)) { return Results.StatusCode(507); }
        finally
        {
            if (temporary is not null) DeleteTemporaryFile(temporary);
            if (batched) UpdateBatch(key, saved, finish: last && saved is not null, uploadEnded: true);
            else if (saved is not null) Received?.Invoke([saved]);
        }
    }

    private static string WindowsFileName(string supplied)
    {
        var invalid = Path.GetInvalidFileNameChars();
        var cleaned = new StringBuilder();
        foreach (Rune rune in supplied.EnumerateRunes())
            cleaned.Append(rune.IsBmp && (Rune.IsControl(rune) || invalid.Contains((char)rune.Value)) ? "_" : rune.ToString());
        string name = cleaned.ToString().Trim().TrimEnd('.', ' ');
        if (name.Length == 0) return "File";

        int extensionStart = ExtensionStart(name);
        string extension = Truncate(name[extensionStart..], 48);
        string stem = Truncate(name[..extensionStart], 180 - extension.Length).TrimEnd('.', ' ');
        if (stem.Length == 0) stem = "File";
        string device = stem.Split('.')[0].TrimEnd().ToUpperInvariant();
        if (device is "CON" or "PRN" or "AUX" or "NUL" or "CONIN$" or "CONOUT$" ||
            (device.Length == 4 && (device.StartsWith("COM") || device.StartsWith("LPT")) &&
                "0123456789¹²³".Contains(device[3])))
            stem = "_" + stem;
        return stem + extension;
    }

    private static int ExtensionStart(string name)
    {
        int dot = name.LastIndexOf('.');
        return dot > 0 ? dot : name.Length;
    }

    private static string Truncate(string value, int length) =>
        value.Length <= length ? value : value[..(char.IsHighSurrogate(value[length - 1]) ? length - 1 : length)];

    internal static bool IsFileError(Exception error) =>
        error is IOException or UnauthorizedAccessException or SecurityException or ArgumentException or NotSupportedException;

    private static void DeleteTemporaryFile(string path)
    {
        try { File.Delete(path); }
        catch (Exception error) when (IsFileError(error)) { }
    }
}
