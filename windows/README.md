# Burble for Windows

Burble receives finished transcripts from one paired Android phone over the local network and types them into the focused Windows app. The PC can be on Ethernet or Wi-Fi. There is no relay, account, or Bluetooth support.

## Build

Install the [.NET 10 SDK](https://dotnet.microsoft.com/download/dotnet/10.0). The SDK version is specified in [global.json](global.json). From the repository root on Windows, run:

```powershell
.\windows\build.ps1
```

Run `windows\build\publish\win-x64\Burble.exe` and keep all files in that folder together. The build targets Windows 11 x64 and includes the runtime. GitHub Actions also publishes the folder as the `Burble-Windows-x64` artifact of the **Windows** workflow.

If you build in WSL, copy the entire published folder to a local Windows drive before running `Burble.exe`. This also gives Windows Firewall a stable local executable path.

## Pair and dictate

1. Start `Burble.exe`. If Windows Firewall prompts, allow Burble on the **private** network. The receiver prefers TCP port `47371`; if unavailable, Windows assigns a free port that Burble remembers. The pairing window shows the active port.
2. Burble starts in the Windows notification area with its window hidden. To show **Pair Android phone**, launch `Burble.exe` again, double-click the Burble icon, or choose **Pair Android phone…** from its menu. If startup fails, the window opens and shows the error. If the PC lists multiple network adapters, choose the one on the same network as the phone.
3. On Android, enable **Sync transcript** below **Use Burble Bubble**, open its settings and select **Scan pairing QR code**. Scan the code shown on Windows. The code can be used once and expires after three minutes.
4. Select **Hide window** and put the cursor in the target app. Dictate and stop on the phone as usual. Burble stays running in the notification area until you select **Exit Burble**.

Burble inserts Unicode at the current focus. Notepad's editor receives the whole text, including line breaks and tabs, as one edit. Some other applications ignore simulated input, and Windows blocks input into elevated apps from a normal process. Burble never appends Enter.

Multiline transcripts in Windows Terminal replace the Windows clipboard and use its Paste action (the default Ctrl+Shift+V binding). The target application decides how to handle pasted line breaks, and Windows Terminal may ask you to confirm the paste. In other consoles, a line break sent as input may execute a command. The **Enter** button on Android sends a separate Enter key to the focused Windows app.

If the PC address or port changes, pair again to update the endpoint on the phone. Pairing another phone replaces the previous pairing. **Forget paired phone** in the Windows menu revokes the credential on the PC.

The last finished transcript remains copyable on the Android home screen, even when sync is off or delivery fails. A failed delivery shows an error on the phone; Burble doesn't retry it automatically.

## Local protocol

The `burble://pair/v1` QR code contains the PC's IPv4 address, TCP port (defaults to `47371` in older codes), display name, SHA-256 certificate fingerprint and a short-lived random code. Android pins the certificate from the code. On the pinned TLS connection, `POST /v1/pair` exchanges the code for a device credential. `POST /v1/transcript` uses that credential and sends plain UTF-8 text up to 64 KiB. `POST /v1/enter` uses the same credential with an empty body. The same applies to `/v1/enter/shift`, `/v1/enter/ctrl`, and `/v1/enter/shift-ctrl` for the modified Enter keys. Once Windows accepts the input, the receiver returns `204`. Windows retains the pairing and its TLS identity between launches, without keeping a transcript history.
