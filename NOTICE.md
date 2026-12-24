# Notice

WeTube Music
Copyright (C) 2026 WFS Project (changes made for WeTube Music)

WeTube Music is a modified version of **Aeri** (formerly ytm-rs), version 0.5.0, by grapedjuice and its contributors:
<https://github.com/grapedjuice/ytm-rs>
Copyright (C) grapedjuice and the Aeri contributors.

Modified by WFS Project from 24 December 2026: name, icon, identifiers, download file names, update source, credits and documentation.

This program is free software under the GNU General Public License, version 3 ([LICENSE](LICENSE)). It comes with no warranty. Third-party notices for fonts, icons, OpenSSL and the crates in `vendor/` stay in their own files.

## The Android app

The app in `mobile/android/` was written by WFS Project for WeTube Music. It follows the desktop app's own code for talking to YouTube Music, for lyrics and for Listen together, and also uses:

- **SongRec** by marin-m and its contributors, <https://github.com/marin-m/SongRec>, under the GNU GPL v3: the audio fingerprint in `core/Recognizer.kt`, ported from the desktop app's port of it.
- **WeTube Stream**, <https://github.com/wawan-wfs/WeTube-Stream>: `player/KaraokeAudioProcessor.kt` and the design of the navigation bar, under this license:

```
MIT License

Copyright (c) 2026 Avaneesh Inamdar
Copyright (c) 2026 WFS Project

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

- AndroidX, Jetpack Compose, Media3, Kotlin, OkHttp, Coil and Material Symbols, under the Apache License 2.0.
