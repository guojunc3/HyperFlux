#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$ROOT/dist"
bash "$ROOT/tools/setup-android-sdk.sh"
echo "== Building main APK =="
(cd "$ROOT/app" && bash build.sh && python3 tests/test_apk.py)
cp "$ROOT/app/SmartNetworkBoost.apk" "$ROOT/dist/SmartNetworkBoost.apk"
echo "== Building optional Root extension =="
(cd "$ROOT/root-extension" && bash build.sh)
cp "$ROOT/root-extension/smartnetworkboost-root.zip" "$ROOT/dist/smartnetworkboost-root.zip"
echo "== ALL BUILT AND VERIFIED =="
ls -lh "$ROOT/dist"
