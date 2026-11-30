# Yariu for Windows

Yariu receives transcripts, keyboard input and trackpad gestures from paired Android phones over the local network or Bluetooth. There is no relay or account. Pair your phone with Yariu to start; it stores its pairings in `%LOCALAPPDATA%\Yariu`.

## Build

Install the [.NET 10 SDK](https://dotnet.microsoft.com/download/dotnet/10.0). The SDK version is specified in [global.json](global.json). From the repository root on Windows, run:

```powershell
.\windows\build.ps1
```

Run `windows\build\publish\yariu-win-x64\Yariu.exe` and keep all files in that folder together. The build targets Windows 11 x64 and includes the runtime. GitHub Actions also publishes the folder as the `Yariu-Windows-x64` artifact of the **Windows** workflow. Published ZIPs will be available from [Yariu Releases](https://github.com/a-r-m-i-n/yariu/releases).

If you build in WSL, copy the entire published folder to a local Windows drive before running `Yariu.exe`. This also gives Windows Firewall a stable local executable path.

## Pair and dictate over the local network

1. Start `Yariu.exe`. If Windows Firewall prompts, allow Yariu on the **private** network. The receiver prefers TCP port `47371`; if unavailable, Windows assigns a free port that Yariu remembers. The pairing window shows the active port.
2. Yariu starts in the Windows notification area with its window hidden. Double-click the Yariu icon to see **Allowed phones**, then select **Pair Android phone…** to open the separate pairing window. You can also open pairing directly from the tray menu. If the PC lists multiple network adapters, choose the one on the same network as the phone.
3. On Android, enable **Sync transcript** below **Use Yariu Bubble**, open its settings and select **Scan pairing QR code**. Scan the code shown on Windows. The code can be used once and expires after three minutes.
4. Close the pairing window and put the cursor in the target app. Dictate and stop on the phone as usual. Yariu stays running in the notification area until you select **Exit Yariu**.

## Pair and dictate over Bluetooth

1. Turn on Bluetooth on both devices and pair the phone and PC in their system Bluetooth settings. Start Yariu on Windows with Bluetooth enabled.
2. Open **Pair Android phone…** in Windows Yariu and choose **Bluetooth** in the connection list. In Android Yariu, open **Sync transcript**, select **Scan pairing QR code**, and scan the code. Allow the nearby devices permission when prompted.
3. Hide the Yariu window and put the cursor in the Windows app. In **Sync transcript**, choose the active PC and its connection. Transcripts, keyboard input, and the trackpad all use that PC. If you've scanned codes for both connection types from the same PC, you can switch between them.

Bluetooth does not require a shared network. The phone still needs internet access for Google's speech recognition.

## Input and pairing behavior

Yariu pastes the whole transcript as Unicode text, including line breaks and tabs, with Ctrl+V. Windows Terminal uses its default Ctrl+Shift+V binding instead and may ask you to confirm a multiline paste. The receiving editor decides how to handle pasted text. Windows blocks input into elevated apps from a normal process. Pasting does not press Enter; the **Enter** button on Android sends a separate key.

The transcript is temporarily on the Windows clipboard and is excluded from clipboard history and cloud sync. After about a second, Yariu restores supported contents (text, HTML, and common bitmap formats) unless another app has copied something since. Other formats, such as copied files or PDFs, are not restored. While a paste is pending, a second transcript may receive a clipboard-busy response so it cannot overwrite the first.

Where offered, **Undo** sends the editor's Ctrl+Z command. Confirm only if the transcript landed and is still the most recent edit in the same field.

If the PC's network address, port, or Bluetooth adapter changes, scan a fresh code for the affected connection. **Allowed phones** shows which connections were paired for each phone. Older pairings may show **Not recorded** until you scan a fresh QR code for each connection you use. Each paired phone can send transcripts, keyboard input, and mouse input. Windows accepts one trackpad connection at a time. Under **Allowed phones**, choose a phone and select **Remove access…** to revoke its access over both connections and end its trackpad session. The other phones remain paired.

The last finished transcript remains copyable on the Android home screen, even when sync is off or delivery fails. A failed delivery shows an error on the phone; Yariu doesn't retry it automatically.

## Local protocol

The `yariu://pair/v1` QR code contains the PC's network endpoint (IPv4 address and TCP port, defaulting to `47371` in older codes) or Bluetooth address (`bt`), plus the display name, SHA-256 certificate fingerprint and a short-lived random code. Over Bluetooth, an RFCOMM stream carries the same TLS connection to the Windows HTTPS receiver. Android pins the certificate from the code on either transport. On the pinned TLS connection, `POST /v1/pair` exchanges the code for a device credential. `POST /v1/transcript` uses that credential and sends plain UTF-8 text up to 64 KiB. `POST /v1/enter` uses the same credential with an empty body. The same applies to `/v1/enter/shift`, `/v1/enter/ctrl`, and `/v1/enter/shift-ctrl` for the modified Enter keys. Once Windows accepts the input, the receiver returns `204`. Windows retains the pairing and its TLS identity between launches, without keeping a transcript history.
