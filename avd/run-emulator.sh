#!/usr/bin/env bash
# Start the CoreBar AVD headless locally, install the debug APK and grab a screenshot of each
# page by pressing DotKey 1 (keyboard "1") through them. The app starts in its offline demo house
# (debug default), so nothing real moves. Never give the emulator a real HA token.
#   usage: avd/run-emulator.sh [path/to/UltraBar-debug.apk]
set -euo pipefail
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
APK=${1:-build/outputs/apk/debug/UltraBar-debug.apk}
OUT=screenshots/emulator
ADB="$SDK/platform-tools/adb"
mkdir -p "$OUT"
"$SDK/emulator/emulator" -avd UltraBar_CoreBAR -no-window -no-audio -no-snapshot -gpu swiftshader_indirect >/tmp/ultrabar-emu.log 2>&1 &
"$ADB" wait-for-device
until [ "$("$ADB" shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
"$ADB" install -r "$APK"
"$ADB" shell am start -n cloud.baes.ultrabar/.MainActivity
sleep 4
for page in media climate blinds lights tv; do
  "$ADB" exec-out screencap -p > "$OUT/$page.png"
  "$ADB" shell input keyevent KEYCODE_1   # DotKey 1: next page
  sleep 1
done
"$ADB" emu kill
echo "screenshots in $OUT"
