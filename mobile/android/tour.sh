#!/usr/bin/env bash
# Installs the app and its tour (TourTest) on the running device, and brings back the pictures.
cd "$(dirname "$0")" || exit 1
app=com.wfsproject.wetubemusic
mkdir -p tour
adb install -r -g test/app.apk && adb install -r -g test/test.apk || exit 1
adb logcat -c
adb shell am instrument -w "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee tour/result.txt
adb logcat -d > tour/logcat.txt
adb pull "/sdcard/Android/data/$app/files/shots" tour/ || true
cat tour/shots/report.txt || true
grep -q '^OK (' tour/result.txt
