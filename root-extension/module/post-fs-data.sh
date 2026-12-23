#!/system/bin/sh
# Runs early in boot. Optional extension: no daemon, no routing changes.
# If a previous `apply` left a journal, restore exact original settings on boot
# so no whitelist change persists implicitly across reboots.
SELF_DIR=${0%/*}
SNB_ROOT=${SNB_ROOT_OVERRIDE:-/data/adb/smartnetworkboost}
SNB_BIN="$SELF_DIR/files/bin/snb-root"

mkdir -p "$SNB_ROOT/backup" 2>/dev/null
chmod 0700 "$SNB_ROOT" 2>/dev/null
chmod 0755 "$SELF_DIR/files/bin/"* 2>/dev/null

if [ -f "$SNB_ROOT/journal.txt" ] && [ -f "$SNB_BIN" ]; then
    sh "$SNB_BIN" restore >/dev/null 2>&1
fi
exit 0
