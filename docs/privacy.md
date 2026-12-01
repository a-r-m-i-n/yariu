# What leaves your phone

Google's speech service, the one Gboard uses, receives the audio you dictate, your dictation languages, your phone's model and Android build number. There is no Yariu server, account, analytics or tracking, and you don't need a Google account.

**Report a problem** first shows the whole report on your phone: your phone model, Android version, languages and Yariu's recent log, which holds no dictated text. App names in the log are replaced unless you keep them. The report only goes to GitHub when you tap **Open GitHub issue**, and you can still edit it there.

The microphone records only while you dictate. Yariu deletes the saved audio once it has saved the finished transcript on your phone. Unfinished audio is kept for a dictation that failed to transcribe or was cut short when Android stopped Yariu. You can retry or discard it on the home screen. Finished transcripts are stored locally in the transcript history, up to the limit set in Settings.

With **Enable Remote Input** turned on, Yariu sends the finished text directly to the paired [Windows app](../windows/README.md) over encrypted TLS, using the local network or Bluetooth. The Windows app uses the Windows clipboard temporarily to paste into the focused app and keeps no transcript history. It marks the transcript to exclude it from Windows clipboard history and cloud sync, and restores supported clipboard contents unless you copied something else in the meantime. The camera is used only to scan the pairing QR code. Yariu requests the Android nearby devices permission when you set up or select Bluetooth.
