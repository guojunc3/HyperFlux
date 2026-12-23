#!/system/bin/sh
# Late_start service: NO always-on daemon, NO sleep loop, NO global routing.
# One-shot apply ONLY when BOTH [global] enabled=1 AND boot_apply=1.
SELF_DIR=${0%/*}
SNB_ROOT=${SNB_ROOT_OVERRIDE:-/data/adb/smartnetworkboost}
SNB_CONF="$SNB_ROOT/config.ini"
SNB_BIN="$SELF_DIR/files/bin/snb-root"

[ -f "$SNB_CONF" ] || exit 0
[ -f "$SNB_BIN" ] || exit 0

cfg_get() {
    awk -F= -v sec="$1" -v key="$2" -v def="$3" '
        /^[[:space:]]*#/ || /^[[:space:]]*$/ { next }
        /^[[:space:]]*\[/ {
            gsub(/^[[:space:]]*\[|\][[:space:]]*$/, "", $1)
            cur=$1; next
        }
        cur==sec {
            k=$1; gsub(/^[[:space:]]+|[[:space:]]+$/, "", k)
            v=substr($0, index($0, "=")+1)
            gsub(/^[[:space:]]+|[[:space:]]+$/, "", v)
            if (k==key) { print v; found=1; exit }
        }
        END { if (!found && def != "") print def }
    ' "$SNB_CONF"
}

if [ "$(cfg_get global enabled 0)" = "1" ] && [ "$(cfg_get global boot_apply 0)" = "1" ]; then
    sh "$SNB_BIN" apply >/dev/null 2>&1
fi
exit 0
