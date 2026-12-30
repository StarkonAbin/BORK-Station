#!/bin/bash
# Starts BORK's helper on the phone over adb. Only needed if BORK is not paired with Wireless debugging.
set -euo pipefail
ADB="$(command -v adb || true)"
for d in "${ANDROID_HOME:-}" "$HOME/Library/Android/sdk" /opt/homebrew/share/android-commandlinetools; do
    [ -z "$ADB" ] && [ -x "$d/platform-tools/adb" ] && ADB="$d/platform-tools/adb"
done
[ -n "$ADB" ] || { echo "adb not found" >&2; exit 1; }
APK="$("$ADB" shell pm path dev.bork.hub | head -1 | cut -d: -f2 | tr -d '\r')"
[ -n "$APK" ] || { echo "BORK is not installed on the phone" >&2; exit 1; }
"$ADB" shell "pkill -f 'dev.bork.hub.[H]elper'" || true
"$ADB" shell "CLASSPATH=$APK setsid nohup app_process / dev.bork.hub.Helper >/data/local/tmp/bork-helper.log 2>&1 </dev/null &"
sleep 2
"$ADB" shell cat /data/local/tmp/bork-helper.log
