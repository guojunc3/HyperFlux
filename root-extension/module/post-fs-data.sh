#!/system/bin/sh
# Runs early in boot. Optional extension: no daemon, no routing changes.
# If a previous `apply` left a journal, restore exact original settings on boot
# so no whitelist change persists implicitly across reboots.
SELF_DIR=${0%/*}
HF_ROOT=${HF_ROOT_OVERRIDE:-/data/adb/hyperflux}
HF_BIN="$SELF_DIR/files/bin/hf-root"

mkdir -p "$HF_ROOT/backup" 2>/dev/null
chmod 0700 "$HF_ROOT" 2>/dev/null
chmod 0755 "$SELF_DIR/files/bin/"* 2>/dev/null

if [ -f "$HF_ROOT/journal.txt" ] && [ -f "$HF_BIN" ]; then
    sh "$HF_BIN" restore >/dev/null 2>&1
fi
exit 0
