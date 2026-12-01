<p align="center"><img src="docs/icon.png" width="128" alt="Yariu icon, a wave inside a cookie shape"></p>

# Yariu

**Yet Another Remote Input Utility.** Dictate from a floating bubble on Android, or use your phone as a keyboard and trackpad for Windows. Free and open source.

<!-- Demo video or GIF: dictating to a coding agent in a chat, keyboard hidden while scrolling its plan, then a tap and the clean reply lands in the field. -->

> [!IMPORTANT]
> Yariu is based on [Burble](https://github.com/T0mSIlver/burble) by Tom Vaucourt. Burble's work on Google's Rambler speech service started from [PixelBoard](https://github.com/Akshayykadam/PixelBoard) by Akshay Kadam, which showed that Rambler works on any Android phone. PixelBoard builds on [JasonWu's original Gboard patch project](https://github.com/jasonwu1994/Gboard-patches). If you want Rambler inside a full Gboard keyboard, use PixelBoard.

The bubble's behaviour takes ideas from Wispr Flow's Android app.

## How it works

1. Tap the bubble and talk. The keyboard hides, and scrolling or rotating the phone doesn't stop you.
2. Tap again. Your words land in the last field you tapped while talking, else the one you started in; otherwise they go to the clipboard.

To dictate into a PC instead, pair the [Windows companion app](windows/README.md) over your local network or Bluetooth and turn on **Enable Remote Input**.

<!-- Screenshots: the bubble listening over an agent's answer; the light settling as the words land. -->

## Install

Yariu is a separate app with its own settings and pairing. It requires Android 13 or later; the companion app requires Windows 11 x64. Published builds will be available from [Yariu Releases](https://github.com/a-r-m-i-n/yariu/releases). See [Android installation and signature verification](docs/install.md) or [Windows setup](windows/README.md).

## What leaves your phone

Your dictated audio goes to Google's speech server, the one Gboard uses. There is no Yariu server, account or tracking. [Everything Yariu sends and keeps](docs/privacy.md).

Questions: [FAQ](docs/faq.md).

## Disclaimer

Yariu is not affiliated with Google and contains no Google code. It uses a Google speech service that isn't open to third-party apps, so it may stop working at any time, and using it may breach that service's terms. Google, Gboard, Gemini and Android are trademarks of Google LLC. No warranty.

## Licence

Copyright 2026 Tom Vaucourt. [GPL-3.0](LICENSE). Bundled font and libraries: [licenses/](licenses/). [Building](docs/building.md).
