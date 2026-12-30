#!/bin/bash
# Builds BORK.apk with only the Android SDK and a JDK (17 or newer). Nothing is downloaded.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-}"
for d in "$HOME/Library/Android/sdk" /opt/homebrew/share/android-commandlinetools; do
    [ -z "$SDK" ] && [ -d "$d/platforms" ] && SDK="$d"
done
[ -n "$SDK" ] || { echo "Android SDK not found. Set ANDROID_HOME." >&2; exit 1; }
if [ -z "${JAVA_HOME:-}" ] && [ -d /opt/homebrew/opt/openjdk@17 ]; then
    export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
fi
[ -n "${JAVA_HOME:-}" ] && export PATH="$JAVA_HOME/bin:$PATH"

TOOLS="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
LIB="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
SRC=app/src/main
OUT=build
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/test"

PURE="$SRC/java/dev/bork/hub"
javac -d "$OUT/test" "$PURE"/{ModePicker,Spake2,AdbKey,AdbPairing,AdbShell,FrameTimes,VsyncClock}.java test/*.java
java -cp "$OUT/test" dev.bork.hub.ModePickerTest
java -cp "$OUT/test" dev.bork.hub.PairingTest "$OUT/test"
java -cp "$OUT/test" dev.bork.hub.FrameTimesTest
java -cp "$OUT/test" dev.bork.hub.VsyncClockTest

"$TOOLS/aapt2" compile --dir "$SRC/res" -o "$OUT/res.zip"
"$TOOLS/aapt2" link -I "$LIB" --manifest "$SRC/AndroidManifest.xml" --java "$OUT/gen" \
    -o "$OUT/base.apk" "$OUT/res.zip"
find "$SRC/java" "$OUT/gen" -name '*.java' -print0 | xargs -0 \
    javac -Xlint:-options -source 17 -target 17 -classpath "$LIB" -d "$OUT/classes"
API="$(dirname "$LIB")/data/api-versions.xml"
if [ -f "$API" ] && command -v python3 >/dev/null; then
    find "$OUT/classes" -name '*.class' -print0 | xargs -0 javap -c -p > "$OUT/calls.txt"
    python3 test/api_check.py "$API" 31 < "$OUT/calls.txt"
fi
find "$OUT/classes" -name '*.class' -print0 | xargs -0 \
    "$TOOLS/d8" --release --min-api 31 --lib "$LIB" --output "$OUT/dex"
(cd "$OUT/dex" && zip -q ../base.apk classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/base.apk" "$OUT/aligned.apk"

KEY="$HOME/.android/debug.keystore"
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
"$TOOLS/apksigner" sign --ks "$KEY" --ks-pass pass:android --out BORK.apk "$OUT/aligned.apk"
rm -f BORK.apk.idsig
echo "Built $(pwd)/BORK.apk"
