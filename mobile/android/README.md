# WeTube Music for Android

By WFS Project. For phones and tablets with Android 8.0 or later. Written in Kotlin with Jetpack Compose and Media3.

## What it does

- **Browse:** your YouTube Music home with its mood filters, new releases, charts by country, moods and genres, artist, album, playlist and podcast pages. Works signed in or not.
- **Search:** suggestions, voice, filters, and any YouTube or YouTube Music link pasted or shared to the app.
- **Play:** background playback, notification and lock screen controls, headset buttons, Bluetooth, Android Auto and a home screen widget. Queue you can reorder, shuffle, repeat, radio when the queue ends, and the queue is still there after a restart.
- **Sound:** volume normalization, equalizer with presets, bass boost, loudness, vocal reduction, speed, pitch, crossfade, skip silence, A-B repeat and a sleep timer.
- **Video:** switch between the song and its video, full screen, and picture in picture.
- **Lyrics:** word by word where they exist, translation, timing, text size, and your own LRC or TTML files.
- **Downloads:** tagged `.m4a` files with cover and lyrics in `Music/WeTube Music`, whole albums and playlists, on Wi-Fi only if you like. Music already on the device plays too.
- **Listen together:** rooms shared with the desktop app.
- **Identify a song** with the microphone.
- **Library:** favorites, playlists and history on the device without an account, or your YouTube Music library when signed in. Stats, and backup to a file.
- **Scrobbling** to ListenBrainz, and to Last.fm in builds with an API key.
- **Looks:** dark, light, pure black and high contrast, eight accents, colors from the cover, reduced motion, and phone or tablet layout by choice.

## What only the desktop app has

AI vocal removal, AirPlay and Chromecast, Spotify transfer, community themes, uploads, YouTube Premium's 256 kbps audio, and switching channels.

## Building

With JDK 17 and the Android SDK (platform 36):

```sh
./gradlew assembleRelease
```

Set `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` to sign with your own key; without them the build uses the debug key, and Android won't install an update signed with another one. `YTM_LASTFM_API_KEY` and `YTM_LASTFM_API_SECRET` turn on Last.fm, as for the desktop app.

`./gradlew testDebugUnitTest` runs the tests for the parsers and formats. `tour.sh` runs the app on a connected device or emulator and photographs every screen; CI does so on a phone and a tablet.
