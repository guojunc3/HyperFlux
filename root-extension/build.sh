#!/usr/bin/env bash
# Build the optional Smart NetworkBoost Root Extension Magisk/KernelSU ZIP.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
MOD="$ROOT/module"
OUT="$ROOT/smartnetworkboost-root.zip"

echo "[1/3] Checking POSIX shell syntax..."
for f in "$MOD"/customize.sh "$MOD"/post-fs-data.sh "$MOD"/service.sh \
         "$MOD"/META-INF/com/google/android/update-binary \
         "$MOD"/files/bin/*; do
    sh -n "$f" || { echo "SYNTAX FAIL: $f"; exit 1; }
done
echo "      OK"

echo "[2/3] Running local functional tests..."
python3 "$ROOT/tests/test_root_ext.py"

echo "[3/3] Packing $OUT ..."
python3 - "$MOD" "$OUT" <<'PY'
import os, sys, zipfile, stat
mod, out = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(out, 'w', compression=zipfile.ZIP_DEFLATED) as z:
    for dirpath, dirnames, filenames in os.walk(mod):
        dirnames.sort()
        for fn in sorted(filenames):
            full = os.path.join(dirpath, fn)
            rel = os.path.relpath(full, mod)
            st = os.stat(full)
            mode = 0o755 if (fn.endswith('.sh') or fn == 'update-binary' or '/bin/' in rel) else 0o644
            zi = zipfile.ZipInfo(rel)
            zi.compress_type = zipfile.ZIP_DEFLATED
            zi.external_attr = (stat.S_IFREG | mode) << 16
            zi.create_system = 3
            with open(full, 'rb') as f:
                z.writestr(zi, f.read())
print('      ZIP:', out, os.path.getsize(out), 'bytes')
PY
echo "DONE"
