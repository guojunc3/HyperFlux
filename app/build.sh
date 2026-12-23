#!/usr/bin/env bash
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$ROOT/tools/android-sdk}}"
BT="$SDK/android-16"
JAR="$SDK/android-36/android.jar"
OUT="$HERE/build"
FINAL="$HERE/SmartNetworkBoost.apk"

AAPT2="$BT/aapt2"
D8="$BT/d8"
ZIPALIGN="$BT/zipalign"
APKSIGNER="$BT/apksigner"

for tool in "$AAPT2" "$D8" "$ZIPALIGN" "$APKSIGNER" "$JAR"; do
  if [ ! -f "$tool" ]; then
    echo "Missing Android build tool: $tool" >&2
    echo "Run: bash tools/setup-android-sdk.sh (or set ANDROID_SDK_ROOT)" >&2
    exit 1
  fi
done

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "[1/6] compile resources"
"$AAPT2" compile --dir "$HERE/res" -o "$OUT/res.flata"

echo "[2/6] link resources + manifest"
"$AAPT2" link \
  -o "$OUT/base.apk" \
  -I "$JAR" \
  --manifest "$HERE/AndroidManifest.xml" \
  -R "$OUT/res.flata" \
  --auto-add-overlay \
  --java "$OUT/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 36

echo "[3/6] javac"
find "$HERE/src" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac --release 8 -encoding UTF-8 -cp "$JAR" -d "$OUT/classes" @"$OUT/sources.txt"

echo "[4/6] d8"
# Exclude compile-only Xposed API stubs: the real classes are provided by LSPosed at runtime.
find "$OUT/classes" -name '*.class' ! -path '*/de/robv/*' > "$OUT/classes.txt"
"$D8" --min-api 26 --lib "$JAR" --output "$OUT/dex" @"$OUT/classes.txt"

echo "[5/6] package dex + xposed_init"
python3 - "$OUT/base.apk" "$OUT/dex/classes.dex" "$HERE/assets/xposed_init" "$OUT/packed.apk" <<'PY'
import sys, zipfile, shutil
base, dex, init, out = sys.argv[1:5]
shutil.copyfile(base, out)
with zipfile.ZipFile(out, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(dex, 'classes.dex')
    z.write(init, 'assets/xposed_init')
PY

"$ZIPALIGN" -f -p 4 "$OUT/packed.apk" "$OUT/aligned.apk"

echo "[6/6] sign (debug keystore for local installation)"
KS="$OUT/snb-debug.jks"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -v -keystore "$KS" -alias snb \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android \
    -dname "CN=SmartNetworkBoost, OU=Local, O=Local, L=Local, ST=Local, C=CN" >/dev/null 2>&1
fi
cp "$OUT/aligned.apk" "$FINAL"
"$APKSIGNER" sign --ks "$KS" --ks-key-alias snb \
  --ks-pass pass:android --key-pass pass:android "$FINAL"
"$APKSIGNER" verify --verbose --print-certs "$FINAL" | head -20
echo "BUILT: $FINAL ($(stat -c%s "$FINAL") bytes)"
