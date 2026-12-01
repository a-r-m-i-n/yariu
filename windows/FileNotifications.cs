using System.ComponentModel;
using System.Diagnostics;
using System.Drawing.Imaging;
using System.Security.Cryptography;
using System.Text;
using Microsoft.Toolkit.Uwp.Notifications;
using Windows.Storage;
using Windows.Storage.FileProperties;

namespace Yariu.Windows;

internal sealed class FileNotifications : IDisposable
{
    private const string FileArgument = "receivedFile";
    private const string FolderArgument = "receivedFolder";
    private const int MaxCollageFiles = 9;
    private static readonly TimeSpan PreviewLifetime = TimeSpan.FromDays(7);
    private readonly Control owner;
    private readonly FileTransfers files;
    private readonly string previewFolder;

    public FileNotifications(Control owner, FileTransfers files, string appData)
    {
        this.owner = owner;
        this.files = files;
        previewFolder = Path.Combine(appData, "notification-previews");
        ToastNotificationManagerCompat.OnActivated += OpenFromNotification;
        files.Received += FileReceived;
    }

    private void FileReceived(IReadOnlyList<string> paths)
    {
        if (!files.NotificationsEnabled) return;
        _ = Task.Run(async () =>
        {
            Uri? preview = await TryCreatePreviewAsync(paths);
            Post(() =>
            {
                if (files.NotificationsEnabled) ShowNotification(paths, preview);
            });
        });
    }

    private static void ShowNotification(IReadOnlyList<string> paths, Uri? preview)
    {
        try
        {
            bool single = paths.Count == 1;
            string target = single ? paths[0] : Path.GetDirectoryName(paths[0])!;
            byte[] launchData = ProtectedData.Protect(Encoding.UTF8.GetBytes(target), null, DataProtectionScope.CurrentUser);
            var notification = new ToastContentBuilder()
                .AddArgument(single ? FileArgument : FolderArgument, Convert.ToBase64String(launchData))
                .AddText(single ? "File received" : $"{paths.Count} files received")
                .AddText(single ? Path.GetFileName(target) : "Click to open the destination folder.");
            if (preview is not null) notification.AddInlineImage(preview, alternateText: "Image preview");
            notification.Show();
        }
        catch (Exception error)
        {
            // Windows notification failures must not affect a completed transfer.
            Debug.WriteLine($"Could not show file notification: {error.GetType().Name}");
        }
    }

    private async Task<Uri?> TryCreatePreviewAsync(IReadOnlyList<string> paths)
    {
        if (paths.Count > MaxCollageFiles) return null;
        var images = (await Task.WhenAll(paths.Select(LoadThumbnailAsync))).OfType<Bitmap>().ToArray();
        if (images.Length == 0) return null;

        string? previewPath = null;
        try
        {
            Directory.CreateDirectory(previewFolder);
            previewPath = Path.Combine(previewFolder, Guid.NewGuid().ToString("N") + ".png");
            if (images.Length == 1)
            {
                images[0].Save(previewPath, ImageFormat.Png);
            }
            else
            {
                using var collage = CreateCollage(images);
                collage.Save(previewPath, ImageFormat.Png);
            }
            // Notification Center reads previews independently of the original files.
            RemoveExpiredPreviews();
            return new Uri(previewPath);
        }
        catch (Exception error)
        {
            if (previewPath is not null) DeletePreview(previewPath);
            Debug.WriteLine($"Could not create file preview: {error.GetType().Name}");
            return null;
        }
        finally
        {
            foreach (var image in images) image.Dispose();
        }
    }

    private static async Task<Bitmap?> LoadThumbnailAsync(string path)
    {
        try
        {
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(3));
            var file = await StorageFile.GetFileFromPathAsync(path).AsTask(timeout.Token);
            if (!file.ContentType.StartsWith("image/", StringComparison.OrdinalIgnoreCase)) return null;

            using var thumbnail = await file.GetThumbnailAsync(ThumbnailMode.SingleItem, 480).AsTask(timeout.Token);
            if (thumbnail is not { Type: ThumbnailType.Image, Size: > 0 and <= 8 * 1024 * 1024 }) return null;

            using var input = thumbnail.GetInputStreamAt(0).AsStreamForRead();
            using var image = Image.FromStream(input);
            return new Bitmap(image);
        }
        catch (Exception error)
        {
            Debug.WriteLine($"Could not load a thumbnail: {error.GetType().Name}");
            return null;
        }
    }

    private static Bitmap CreateCollage(Bitmap[] images)
    {
        const int tileSize = 120;
        const int gutter = 4;
        int columns = Math.Min(3, images.Length);
        int rows = (images.Length + columns - 1) / columns;
        var collage = new Bitmap(columns * tileSize, rows * tileSize);
        try
        {
            using var graphics = Graphics.FromImage(collage);
            graphics.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.HighQualityBicubic;
            for (int i = 0; i < images.Length; i++)
            {
                var image = images[i];
                float scale = (tileSize - gutter) / (float)Math.Max(image.Width, image.Height);
                float width = image.Width * scale;
                float height = image.Height * scale;
                float x = i % columns * tileSize + (tileSize - width) / 2;
                float y = i / columns * tileSize + (tileSize - height) / 2;
                graphics.DrawImage(image, x, y, width, height);
            }
            return collage;
        }
        catch
        {
            collage.Dispose();
            throw;
        }
    }

    private void RemoveExpiredPreviews()
    {
        try
        {
            var expiredBefore = DateTime.UtcNow - PreviewLifetime;
            foreach (string path in Directory.EnumerateFiles(previewFolder))
                if (File.GetLastWriteTimeUtc(path) < expiredBefore) DeletePreview(path);
        }
        catch (Exception error) when (FileTransfers.IsFileError(error)) { }
    }

    private static void DeletePreview(string path)
    {
        try { File.Delete(path); }
        catch (Exception error) when (FileTransfers.IsFileError(error)) { }
    }

    private void OpenFromNotification(ToastNotificationActivatedEventArgsCompat activation)
    {
        string path;
        bool folder;
        try
        {
            var arguments = ToastArguments.Parse(activation.Argument);
            folder = arguments.TryGetValue(FolderArgument, out string encoded);
            if (!folder && !arguments.TryGetValue(FileArgument, out encoded)) return;
            byte[] launchData = ProtectedData.Unprotect(Convert.FromBase64String(encoded), null, DataProtectionScope.CurrentUser);
            path = Encoding.UTF8.GetString(launchData);
            if (!Path.IsPathFullyQualified(path)) return;
        }
        catch (Exception error) when (error is CryptographicException or FormatException or ArgumentException)
        {
            return;
        }

        Post(() =>
        {
            try
            {
                if (folder ? !Directory.Exists(path) : !File.Exists(path))
                    throw new FileNotFoundException(folder ? "The destination folder no longer exists." : "The file is no longer at its saved location.");
                using var process = Process.Start(new ProcessStartInfo { FileName = path, UseShellExecute = true });
            }
            catch (Exception error) when (FileTransfers.IsFileError(error) || error is Win32Exception or InvalidOperationException)
            {
                MessageBox.Show($"Could not open {Path.GetFileName(path)}.\n\n{error.Message}",
                    "Yariu", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
        });
    }

    private void Post(Action action)
    {
        try { owner.BeginInvoke(action); }
        catch (InvalidOperationException) { /* Yariu has already closed. */ }
    }

    public void Dispose()
    {
        files.Received -= FileReceived;
        ToastNotificationManagerCompat.OnActivated -= OpenFromNotification;
    }
}
