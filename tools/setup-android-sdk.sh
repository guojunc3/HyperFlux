#!/usr/bin/env bash
# Minimal offline build toolchain: build-tools r36 + android-36 android.jar.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$ROOT/tools/android-sdk}}"
BT="$SDK/android-16"
JAR="$SDK/android-36/android.jar"

if [ -f "$BT/aapt2" ] && [ -f "$BT/aapt" ] && [ -f "$BT/d8" ] \
   && [ -f "$BT/zipalign" ] && [ -f "$BT/apksigner" ] && [ -f "$JAR" ]; then
  echo "Android build toolchain present: $SDK"
  exit 0
fi

echo "Downloading minimal Android build toolchain into $SDK ..."
mkdir -p "$SDK"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
curl -fsSL -o "$TMP/build-tools.zip" \
  https://dl.google.com/android/repository/build-tools_r36_linux.zip
curl -fsSL -o "$TMP/platform-36.zip" \
  https://dl.google.com/android/repository/platform-36_r01.zip
unzip -qo "$TMP/build-tools.zip" -d "$SDK"
unzip -qo "$TMP/platform-36.zip" -d "$SDK"
chmod +x "$BT"/* 2>/dev/null || true
echo "Toolchain ready: $SDK"
