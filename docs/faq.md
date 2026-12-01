# FAQ

### What does Yariu send, and why to Google?

Yariu has no speech model of its own. Google's speech server, the one Gboard's Rambler uses, turns your audio into text. There is no Yariu server. [What leaves your phone](privacy.md) lists everything Yariu sends and keeps.

### How does Yariu get in without an account? Does it pretend to be Google's app?

Yes. Google's speech server answers only requests that name a Google app, so Yariu sends the same three identifiers Gboard sends: the Google app's package name, the hash of its signing certificate, and the API key that ships inside it. They name an app, not a person, and no account or sign-in is involved. This is why Google can block Yariu at any time, and why using it may breach Google's terms.

### How do I use my transcript in another Android app?

Tap **Copy** next to the transcript in Yariu, then paste it in the other app.

### Can Google ban my account or block Yariu?

Yariu never signs in to Google, so it uses no account of yours. Google can block Yariu at any time, and dictation in Yariu then stops working. Nothing else on your phone changes.

### Does it work on Samsung and other non-Pixel phones?

Yariu needs Android 13 or later and uses no Pixel-only part, so the phone's brand shouldn't matter. If it fails on yours, tap **Report a problem** in Yariu. It follows your keyboard's languages, or you pick from 34 common ones in **Languages**, and Google's server decides how well each works.

### Why did a sentence go missing?

Rambler sometimes drops a sentence that sounds like an instruction, such as "keep it minimal", because Google's server takes it as an edit to your text rather than words to write. It does this in Gboard too, and Yariu sends Rambler's text as it comes. In 15 of the author's own dictations, 5 lost a phrase this way.

### Play Protect asks to scan Yariu. What do I do?

If Play Protect recommends a scan, **Scan app** checks Yariu, then lets you install it. [Install](install.md) says how to skip the scan and how to check the certificate.

### Is Yariu registered with Google's developer verification?

No. Yariu is not registered with Google's developer verification. In Brazil, Indonesia, Singapore and Thailand, where the checks started on 30 September 2026, installing it needs `adb install` or Android's one-time "install apps from unverified developers" setting, which takes a day to turn on. Elsewhere it installs normally until Google extends the checks to all countries, planned for 2027.

### Is this the official app?

Check [Yariu Releases](https://github.com/a-r-m-i-n/yariu/releases) for published builds. The Android APK is distributed directly, and its signing certificate is listed in [Install](install.md).

### How is it different from PixelBoard?

[PixelBoard](https://github.com/Akshayykadam/PixelBoard) gives you Rambler inside a full Gboard keyboard, and it showed first that Rambler works on any phone. Yariu puts dictation, transcript history and Windows remote input in a standalone app.
