#!/usr/bin/env bash
# Create the UltraBar_CoreBAR AVD on your build host. Needs the Android cmdline-tools.
# The first run downloads the emulator and an Android 10 system image (about 1.2 GB) from Google:
# only run it when that is wanted.
#   usage: avd/create-avd.sh            (then: avd/run-emulator.sh)
set -euo pipefail
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
IMG="system-images;android-29;default;x86_64"
NAME=UltraBar_CoreBAR
HERE=$(cd "$(dirname "$0")" && pwd)
SDKM=$(ls "$SDK"/cmdline-tools/*/bin/sdkmanager 2>/dev/null | head -1 || true)
AVDM=$(ls "$SDK"/cmdline-tools/*/bin/avdmanager 2>/dev/null | head -1 || true)
if [ -z "$SDKM" ] || [ -z "$AVDM" ]; then
  echo "cmdline-tools missing under $SDK/cmdline-tools (get commandlinetools-linux from developer.android.com/studio#command-tools)" >&2
  exit 1
fi
yes | "$SDKM" --sdk_root="$SDK" "emulator" "platform-tools" "$IMG" >/dev/null
echo no | "$AVDM" create avd -f -n "$NAME" -k "$IMG"
CFG="$HOME/.android/avd/$NAME.avd/config.ini"
# Merge our keys over the generated ones.
grep -v '^#' "$HERE/config.ini" | grep '=' | while IFS='=' read -r k v; do
  if grep -q "^$k=" "$CFG"; then sed -i "s|^$k=.*|$k=$v|" "$CFG"; else echo "$k=$v" >> "$CFG"; fi
done
echo "AVD $NAME ready: $CFG"
