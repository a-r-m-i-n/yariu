using System.Globalization;
using System.Net;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Server.Kestrel.Core;
using Microsoft.AspNetCore.Server.Kestrel.Https;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace Yariu.Windows;

internal enum InputMode { Transcript, Undo, Enter, ShiftEnter, CtrlEnter, ShiftCtrlEnter, Shortcut }

internal record UndoOffer(Guid Id, Guid Sender, int Seconds);

internal static class Receiver
{
    public const int DefaultPort = 47371;
    private const int MaxTranscriptBytes = 64 * 1024;
    private const int DefaultUndoSeconds = 8;
    private const int MaxUndoSeconds = 30;
    private static readonly UTF8Encoding Utf8 = new(false, true);

    public static WebApplication Create(Pairing pairing, X509Certificate2 identity, int port, FileTransfers files,
        Func<InputMode, string, bool, UndoOffer?, Pairing.Phone, CancellationToken, Task<(int Status, int? UndoCount)>> insert)
    {
        // Use only the explicit local endpoint, without web-host defaults such as
        // appsettings watchers or discovery of certificates in the Windows store.
        var builder = WebApplication.CreateEmptyBuilder(new WebApplicationOptions
        {
            Args = [],
            ContentRootPath = AppContext.BaseDirectory,
            EnvironmentName = Environments.Production,
        });
        // No request or transcript logging. The user sees errors on the phone.
        builder.Logging.ClearProviders();
        builder.Services.AddRoutingCore();
        builder.WebHost.UseKestrelCore().ConfigureKestrel(server =>
        {
            server.AddServerHeader = false;
            server.Limits.MaxRequestBodySize = MaxTranscriptBytes;
            server.Limits.MaxConcurrentConnections = 32;
            server.Limits.RequestHeadersTimeout = TimeSpan.FromSeconds(5);
            server.Listen(IPAddress.Any, port, listener =>
            {
                listener.Protocols = HttpProtocols.Http1;
                listener.UseHttps(new HttpsConnectionAdapterOptions { ServerCertificate = identity });
            });
        });

        var app = builder.Build();
        app.UseWebSockets();
        var trackpad = new TrackpadReceiver();
        app.Map("/v1/trackpad", async (HttpContext context) =>
        {
            var sender = pairing.Authorize(Bearer(context.Request));
            if (sender is null) { context.Response.StatusCode = 403; return; }
            await trackpad.Receive(context, sender.Revoked, app.Lifetime.ApplicationStopping);
        });
        app.MapPost("/v1/pair", (HttpRequest request) =>
        {
            if (request.ContentLength != 0) return Results.BadRequest();
            string? key = pairing.RedeemOffer(Bearer(request), request.Headers["Yariu-Existing-Key"].ToString(),
                request.Headers["Yariu-Sender-Name"].ToString());
            request.HttpContext.Response.Headers.CacheControl = "no-store";
            return key is null ? Results.StatusCode(403) : Results.Text(key, "text/plain", Utf8);
        });
        app.MapPost("/v1/transcript", ReceiveTranscript);
        app.MapPost("/v1/clipboard-paste", ReceiveTranscript);
        app.MapPost("/v1/files", (HttpRequest request) =>
        {
            var sender = pairing.Authorize(Bearer(request));
            return sender is null ? Task.FromResult(Results.StatusCode(403))
                : files.ReceiveAsync(request, sender, app.Lifetime.ApplicationStopping);
        });
        app.MapPost("/v1/files/batch/{id:guid}/finish", (HttpRequest request, Guid id) =>
        {
            var sender = pairing.Authorize(Bearer(request));
            if (sender is null) return Results.StatusCode(403);
            if (request.ContentLength != 0) return Results.BadRequest();
            files.FinishBatch(sender.Id, id);
            return Results.NoContent();
        });
        // Accept an explicit retry from a phone running the previous version.
        app.MapPost("/v1/terminal-paste", ReceiveTranscript);
        app.MapPost("/v1/undo/{id:guid}", async (HttpRequest request, Guid id, CancellationToken canceled) =>
        {
            var sender = pairing.Authorize(Bearer(request));
            if (sender is null) return Results.StatusCode(403);
            if (request.ContentLength != 0) return Results.BadRequest();
            var result = await insert(InputMode.Undo, id.ToString(), false, null, sender, canceled);
            return Results.StatusCode(result.Status);
        });
        app.MapPost("/v1/enter/{combination?}", async (HttpRequest request, string? combination, CancellationToken canceled) =>
        {
            var sender = pairing.Authorize(Bearer(request));
            if (sender is null) return Results.StatusCode(403);
            if (request.ContentLength != 0) return Results.BadRequest();
            InputMode? mode = combination switch
            {
                null => InputMode.Enter,
                "shift" => InputMode.ShiftEnter,
                "ctrl" => InputMode.CtrlEnter,
                "shift-ctrl" => InputMode.ShiftCtrlEnter,
                _ => null,
            };
            if (mode is null) return Results.NotFound();
            var result = await insert(mode.Value, "", false, null, sender, canceled);
            return Results.StatusCode(result.Status);
        });
        app.MapPost("/v1/keys/{shortcut}", async (HttpRequest request, string shortcut, CancellationToken canceled) =>
        {
            var sender = pairing.Authorize(Bearer(request));
            if (sender is null) return Results.StatusCode(403);
            if (request.ContentLength != 0) return Results.BadRequest();
            var result = await insert(InputMode.Shortcut, shortcut, false, null, sender, canceled);
            return Results.StatusCode(result.Status);
        });
        return app;

        async Task<IResult> ReceiveTranscript(HttpRequest request, CancellationToken canceled)
        {
            var sender = pairing.Authorize(Bearer(request));
            if (sender is null) return Results.StatusCode(403);
            if (request.ContentLength is > MaxTranscriptBytes) return Results.StatusCode(413);
            if (request.ContentLength is not > 0) return Results.BadRequest();

            using var reader = new StreamReader(request.Body, Utf8, detectEncodingFromByteOrderMarks: false);
            string text;
            try { text = await reader.ReadToEndAsync(canceled); }
            catch (DecoderFallbackException) { return Results.BadRequest(); }
            bool clipboard = request.Path == "/v1/clipboard-paste";
            if (clipboard ? text.Length == 0 : string.IsNullOrWhiteSpace(text)) return Results.BadRequest();

            UndoOffer? undo = null;
            if (Guid.TryParse(request.Query["undo"].ToString(), out Guid id))
            {
                int seconds = int.TryParse(request.Query["undoSeconds"].ToString(), NumberStyles.None,
                    CultureInfo.InvariantCulture, out int requested) ? Math.Clamp(requested, 1, MaxUndoSeconds) : DefaultUndoSeconds;
                undo = new UndoOffer(id, sender.Id, seconds);
            }

            // Recheck authorization on the UI thread, immediately before typing.
            bool autoSpacing = !clipboard && request.Query["autoSpacing"].ToString() == "1";
            var result = await insert(InputMode.Transcript, text, autoSpacing, undo, sender, canceled);
            if (result.UndoCount is int count && undo is not null)
            {
                request.HttpContext.Response.Headers["Yariu-Undo-Count"] = count.ToString(CultureInfo.InvariantCulture);
                request.HttpContext.Response.Headers["Yariu-Undo-Seconds"] = undo.Seconds.ToString(CultureInfo.InvariantCulture);
            }
            return Results.StatusCode(result.Status);
        }
    }

    private static string Bearer(HttpRequest request)
    {
        string auth = request.Headers.Authorization.ToString();
        return auth.StartsWith("Bearer ", StringComparison.Ordinal) ? auth[7..] : "";
    }
}
