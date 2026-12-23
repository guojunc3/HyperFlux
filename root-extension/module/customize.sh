#!/system/bin/sh
# Magisk / KernelSU installation script.
# Safe: never overwrites existing config or backups; no daemon is started.
SELF_DIR=${0%/*}
HF_ROOT=${HF_ROOT_OVERRIDE:-/data/adb/hyperflux}

command -v ui_print >/dev/null 2>&1 || ui_print() { echo "$1"; }

mkdir -p "$HF_ROOT/backup" 2>/dev/null
chmod 0700 "$HF_ROOT" 2>/dev/null
chmod 0755 "$SELF_DIR/files/bin/"* 2>/dev/null

if [ ! -f "$HF_ROOT/config.ini" ]; then
    cp "$SELF_DIR/files/config/config.ini" "$HF_ROOT/config.ini" 2>/dev/null
    chmod 0644 "$HF_ROOT/config.ini" 2>/dev/null
    ui_print "- Created default config (disabled): $HF_ROOT/config.ini"
else
    ui_print "- Kept existing shared config: $HF_ROOT/config.ini"
fi

ui_print "- Optional Root extension: no global routing changes, no daemon."
ui_print "- Configure $HF_ROOT/config.ini, then run:"
ui_print "    $SELF_DIR/files/bin/hf-root apply"
ui_print "- Before removing the module, run: hf-root uninstall"
