# Yariu for Windows

Yariu receives transcripts, keyboard input and trackpad gestures from paired devices over the local network or Bluetooth. There is no relay or account. Pair your device with Yariu to start; it stores its pairings in `%LOCALAPPDATA%\Yariu`.

## Build

Install the [.NET 10 SDK](https://dotnet.microsoft.com/download/dotnet/10.0). The SDK version is specified in [global.json](global.json). From the repository root on Windows, run:

```powershell
.\windows\build.ps1
```

From WSL, with the .NET SDK on your Linux `PATH`, run `bash windows/build.sh` from the repository root.

Both local build commands copy the complete app to `%USERPROFILE%\Yariu` and create or update the **Yariu** shortcut on your Windows desktop. If that copy is running, exit Yariu from its tray menu before updating it. The stable Windows path is also used by Windows Firewall.

The self-contained Windows 11 x64 output remains in `windows/build/publish/yariu-win-x64/`. To publish without updating your local copy on Windows, run `.\windows\build.ps1 -PublishOnly`. GitHub Actions publishes the folder as the `Yariu-Windows-x64` artifact of the **Windows release** workflow. Published ZIPs will be available from [Yariu Releases](https://github.com/a-r-m-i-n/yariu/releases).

To start Yariu automatically for your Windows account, open **Settings…** in **Allowed devices** and enable **Start Yariu when I sign in to Windows**. The option is off by default.

## Pair and dictate over the local network

1. Start `Yariu.exe` and approve the Windows administrator prompt for firewall setup. Yariu allows inbound TCP only for its executable, the active receiver port, and devices on the local subnet of a **private** network. It does not open UDP ports. The receiver prefers TCP port `47371`; if unavailable, Windows assigns a free port that Yariu remembers. The pairing window shows the active port. If you skip approval, select **Configure Windows Firewall…** in **Settings…** to try again, or pair over Bluetooth.
2. If no device is paired, Yariu opens **Allowed devices** at startup. Otherwise, it starts in the Windows notification area; double-click the tray icon to open the window. Select **Pair Device…** in the window or tray menu. If the PC lists multiple network adapters, choose the one on the same network as your device.
3. On your smartphone, open **Remote Input Settings** and select **Scan pairing QR code**. Scan the code shown on Windows. The code can be used once and expires after three minutes.
4. Once pairing succeeds, the Windows pairing window closes and Yariu returns to the home screen on your smartphone. Turn on **Enable Remote Input** if needed, put the cursor in the target Windows app, and dictate as usual. Yariu stays running in the notification area until you select **Exit Yariu**.

## Pair and dictate over Bluetooth

1. Turn on Bluetooth on both devices and pair them in their system Bluetooth settings. Start Yariu on Windows with Bluetooth enabled.
2. Open **Pair Device…** in Windows Yariu and choose **Bluetooth** in the connection list. On your smartphone, open **Remote Input Settings**, select **Scan pairing QR code**, and scan the code. Allow the nearby devices permission when prompted.
3. To add another connection, open **Pair Device…** again. In **Remote Input Settings**, you can choose the active PC and switch between its paired connections. Transcripts, keyboard input, and the trackpad all use the active PC.

Bluetooth does not require a shared network. The device running speech recognition still needs internet access to reach Google's service.

## Input and pairing behavior

Yariu pastes the whole transcript as Unicode text, including line breaks and tabs, with Ctrl+V. Windows Terminal uses its default Ctrl+Shift+V binding instead and may ask you to confirm a multiline paste. The receiving editor decides how to handle pasted text. Windows blocks input into elevated apps from a normal process. Pasting does not press Enter; the **Enter** button on Android sends a separate key.

**Automatic spacing** is on by default and can be turned off in the Android app under **Settings → Remote Input**. In readable fields, Yariu adds spaces where needed between the dictation and existing text on either side. At the end of the field, Yariu removes trailing spaces from the dictation rather than adding one. If text is selected or the field does not expose the context, Yariu pastes the original transcript.

The transcript is temporarily on the Windows clipboard and is excluded from clipboard history and cloud sync. After about a second, Yariu restores supported contents (text, HTML, and common bitmap formats) unless another app has copied something since. Other formats, such as copied files or PDFs, are not restored. While a paste is pending, a second transcript may receive a clipboard-busy response so it cannot overwrite the first.

Where offered, **Undo** sends the editor's Ctrl+Z command. Confirm only if the transcript landed and is still the most recent edit in the same field.

If the PC's network address, port, or Bluetooth adapter changes, scan a fresh code for the affected connection. **Allowed devices** shows which connections were paired for each device. Older pairings may show **Not recorded** until you scan a fresh QR code for each connection you use. Each paired device can send transcripts, keyboard input, and mouse input. Windows accepts one trackpad connection at a time. Under **Allowed devices**, choose a device and select **Remove access…** to revoke its access over both connections and end its trackpad session. The other devices remain paired.

The last finished transcript remains copyable on the Yariu home screen, even when sync is off or delivery fails. A failed delivery shows an error on the sending device; Yariu doesn't retry it automatically.

## Local protocol

The `yariu://pair/v1` QR code contains the PC's network endpoint (IPv4 address and TCP port, defaulting to `47371` in older codes) or Bluetooth address (`bt`), plus the display name, SHA-256 certificate fingerprint and a short-lived random code. Over Bluetooth, an RFCOMM stream carries the same TLS connection to the Windows HTTPS receiver. Android pins the certificate from the code on either transport. On the pinned TLS connection, `POST /v1/pair` exchanges the code for a device credential. `POST /v1/transcript` uses that credential and sends plain UTF-8 text up to 64 KiB. `POST /v1/enter` uses the same credential with an empty body. The same applies to `/v1/enter/shift`, `/v1/enter/ctrl`, and `/v1/enter/shift-ctrl` for the modified Enter keys. Once Windows accepts the input, the receiver returns `204`. Windows retains the pairing and its TLS identity between launches, without keeping a transcript history.
