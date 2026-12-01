<p align="center"><img src="app/src/main/res/drawable-xxxhdpi/ic_launcher_foreground.png" width="160" alt="Yariu icon: a white audio waveform and text cursor on a red circle"></p>

# Yariu

**Yet Another Remote Input Utility.** Dictate on Android with online or on-device speech recognition. Pair a Windows PC to dictate into the focused app, use your phone as a keyboard and trackpad, paste clipboard text, or send files. Free and open source.

## Install

Download published builds from [Yariu Releases](https://github.com/a-r-m-i-n/yariu/releases).

- **Android 13 or later:** [Install the APK, set up Obtainium updates, or verify the signature](docs/install.md).
- **Windows 11 x64:** The optional companion app runs in the notification area. See [Windows setup and pairing](windows/README.md).

## Dictation on Android

Tap **Push To Talk** to start and **Stop** to finish, or hold the button and release it when you're done. While holding, slide to **Cancel** to discard the recording. The finished transcript appears on the home screen.

- **Speech recognition:** **Automatic** uses Google's Rambler service when Android has internet access at the start of dictation and selects on-device recognition otherwise. You can also choose **Rambler** or **Offline** explicitly. Offline recognition requires Android's on-device speech service and a model for your primary dictation language. Check installed models and request downloads under **Settings → Speech Recognition**.
- **Languages:** Follow your keyboard's languages or choose your own and set a primary language.
- **Transcripts and recovery:** Edit and copy transcripts, reopen earlier entries from the local history, and set how many entries Yariu keeps. If transcription fails or Android interrupts a recording, you can retry the saved audio or discard it.
- **Display:** Follow the system theme or choose light or dark mode, and optionally keep the screen on while Yariu is open.

## Remote input on Windows

Open **Pair Device…** on Windows and scan the one-time QR code from **Remote Input Settings** on Android. Pair over the local network or Bluetooth; Bluetooth works without a shared network. You can pair multiple PCs and choose the active one. If both connections are paired for a PC, **Auto** prefers the local network on Wi-Fi and Bluetooth otherwise. Windows lets you review paired devices and revoke access.

Turn on **Enable Remote Input** to use these controls:

- **Dictation and editing:** Finished dictation is pasted into the focused Windows app, including line breaks and tabs. Optional automatic spacing adjusts the edges of the transcript in supported fields. Use **Enter** or a modified Enter shortcut separately, or stop dictation and send Enter after the transcript. Yariu can also offer a time-limited **Undo** for a recent paste. The transcript stays on Android, where you can edit it and send it again.
- **Keyboard:** Send letters, numbers, symbols, navigation and function keys, plus shortcuts with Ctrl, Alt, Shift and the Windows key. Save frequently used keys and shortcuts to a customizable favorites bar above **Push To Talk**.
- **Trackpad:** Move the pointer, left- or right-click, drag, scroll with two fingers, and pinch to zoom where Windows supports it. Three-finger swipes switch apps, open Task View, or show the desktop.
- **Clipboard:** In the **Clipboard** tab, preview text copied on Android and choose **Paste on Windows** to paste it into the focused app.

The Windows app can optionally start at sign-in. See the [companion app guide](windows/README.md) for pairing, firewall setup and how pasting works.

## Send files to Windows

Choose **Yariu** in Android's share sheet, or open the file picker in Yariu. Select a paired PC and send one or more files, up to 2 GiB per file, over the local network or Bluetooth. Windows saves them to `%USERPROFILE%\Downloads\Yariu` by default; you can change the destination in the companion app's settings. Optional Windows notifications can show image previews and open the received file or its folder.

## Privacy

Yariu has no server, accounts, analytics or tracking. **Rambler** sends dictation audio, language settings and device information to Google's speech service; **Offline** processes speech on the phone. Remote input and file transfers go directly to the paired PC over an encrypted connection. Windows keeps no transcript history and excludes Yariu's temporary paste contents from clipboard history and cloud sync.

See [what Yariu sends and keeps](docs/privacy.md) and the [FAQ](docs/faq.md). **Report a problem** in the Android app lets you review and copy a diagnostic report or open a GitHub issue.

## Disclaimer

Yariu is not affiliated with Google and contains no Google code. Rambler uses a Google speech service that isn't open to third-party apps. Rambler access may stop working at any time, and using it may breach that service's terms. Google, Gboard, Gemini and Android are trademarks of Google LLC. No warranty.

## Credits and licence

Copyright © 2026 Armin Vieweg (Yariu). Copyright © 2026 Tom Vaucourt (Burble).

Yariu is based on [Burble](https://github.com/T0mSIlver/burble) by Tom Vaucourt. Burble's Rambler integration started from [PixelBoard](https://github.com/Akshayykadam/PixelBoard) by Akshay Kadam, which builds on [JasonWu's original Gboard patch project](https://github.com/jasonwu1994/Gboard-patches). PixelBoard provides Rambler inside the full Gboard keyboard.

[GPL-3.0](LICENSE) · [Bundled font and library licences](licenses/) · [Build from source](docs/building.md)
