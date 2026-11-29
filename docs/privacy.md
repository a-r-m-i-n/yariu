# What leaves your phone

Google's speech service, the one Gboard uses, receives the audio you dictate, your dictation languages, your phone's model and Android build number, and, when dictating into another Android app, its package name. There is no Burble server, account, analytics or tracking, and you don't need a Google account.

**Report a problem** first shows the whole report on your phone: your phone model, Android version, languages and Burble's recent log, which holds no dictated text. App names in the log are replaced unless you keep them. The report only goes to GitHub when you tap **Open GitHub issue**, and you can still edit it there.

The microphone records only while you dictate. Burble deletes the saved audio once it has delivered the text on Android or saved the finished transcript for Windows sync. Unfinished audio is kept for a dictation that failed to transcribe or was cut short when Android stopped Burble. You drop it by dragging the bubble to ✕. The last finished transcript is kept on the phone until another replaces it.

With **Sync transcript** enabled, Burble sends the finished text directly to the paired [Windows app](../windows/README.md) over encrypted TLS on the local network. The Windows app inserts the text into the focused app and keeps no transcript history. When the focused app is Windows Terminal and the text contains line breaks, the transcript replaces the current Windows clipboard contents so Windows Terminal can paste it. The camera is used only to scan the pairing QR code on the phone.

The accessibility service shows the bubble, hides the keyboard while you dictate, and types your words, as a keyboard does, into the last field you tapped while dictating, else the one you started in. To do that it follows which field has focus, which window is in front, whether the keyboard shows, when a finger touches the screen and when a page scrolls (not where or what), and it reads a field's text only to check that your words landed, or to insert them into a field it can't type into. Switched off, it follows nothing. It keeps nothing it reads.
