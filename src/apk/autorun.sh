#!/bin/sh
# autorun.sh — Safe persistent RAM-only HDMI face-smoothing fix loader
# Target: Sony ILCE-5100 (a5100) v3.10 (kernel 3.0.27_nl-rt106)
export PATH=/sbin:/bin:/usr/sbin:/usr/bin

case "$0" in
    */*) MODS_DIR="$(cd "${0%/*}" && pwd)" ;;
    *)   MODS_DIR="$(pwd)" ;;
esac

FLASH_DIR="/android/data/local/mods"
KO_NAME="a5100_nofacesmooth"
KO_FILE="${MODS_DIR}/${KO_NAME}.ko"
LOG_FILE="${MODS_DIR}/boot.log"
PENDING_FLAG="${FLASH_DIR}/.a5100_hdmi_pending"
DISABLED_APP="${MODS_DIR}/disabled"
DISABLED_FLASH="${FLASH_DIR}/a5100_hdmi_disabled"
LOCK_DIR="/android/tmp/.a5100_hdmi.lock"
EXPECTED_UNAME="3.0.27_nl-rt106"

ACTION="$1"
[ -z "$ACTION" ] && ACTION="boot"

log() {
    echo "$1" >> "$LOG_FILE"
    chmod 644 "$LOG_FILE" 2>/dev/null
}

mkdir -p "$FLASH_DIR" /android/tmp 2>/dev/null
chmod 755 "$FLASH_DIR" 2>/dev/null

cleanup_lock() {
    rmdir "$LOCK_DIR" 2>/dev/null
}

# Acquire volatile tmpfs lock (up to 10s)
_lk=0
while ! mkdir "$LOCK_DIR" 2>/dev/null; do
    _lk=$((_lk + 1))
    if [ "$_lk" -ge 10 ]; then
        exit 0
    fi
    sleep 1
done

if [ "$ACTION" = "disable" ]; then
    echo "1" > "$DISABLED_FLASH" 2>/dev/null
    chmod 644 "$DISABLED_FLASH" 2>/dev/null
    sync
    cleanup_lock
    exit 0
fi

if [ "$ACTION" = "enable" ]; then
    rm -f "$DISABLED_FLASH" "$DISABLED_APP" 2>/dev/null
    sync
    cleanup_lock
    exit 0
fi

if [ "$ACTION" = "unload" ]; then
    echo "=== A5100 HDMI Fix: Disable (Stock) ===" > "$LOG_FILE"
    chmod 644 "$LOG_FILE" 2>/dev/null
    rm -f "$PENDING_FLAG" 2>/dev/null
    if lsmod 2>/dev/null | grep -q "^${KO_NAME} "; then
        if rmmod "$KO_NAME" >> "$LOG_FILE" 2>&1; then
            log "OK: unloaded ${KO_NAME} (100% stock RAM restored)."
        else
            log "FAIL: rmmod ${KO_NAME} failed."
        fi
    else
        log "OK: already unloaded."
    fi
    cleanup_lock
    sync
    exit 0
fi

echo "=== A5100 HDMI Fix ($ACTION) ===" > "$LOG_FILE"
chmod 644 "$LOG_FILE" 2>/dev/null

KREL="$(uname -r)"
log "Kernel: $KREL"
if [ "$KREL" != "$EXPECTED_UNAME" ]; then
    log "ABORT: expected kernel $EXPECTED_UNAME"
    cleanup_lock
    exit 1
fi

if [ "$ACTION" = "boot" ]; then
    if [ -e "$DISABLED_APP" ] || [ -e "$DISABLED_FLASH" ]; then
        log "SKIP: AutoStart disabled by user."
        cleanup_lock
        exit 0
    fi
    if [ -e "$PENDING_FLAG" ]; then
        log "ABORT: Boot-loop guard tripped (.a5100_hdmi_pending still set)."
        log "Open A5100 HDMI Fix app -> Apply Fix to clear and retry."
        cleanup_lock
        exit 0
    fi
fi

if [ ! -f "$KO_FILE" ]; then
    log "ABORT: missing $KO_FILE"
    cleanup_lock
    exit 1
fi

if lsmod 2>/dev/null | grep -q "^${KO_NAME} "; then
    rm -f "$PENDING_FLAG" 2>/dev/null
    log "OK: ${KO_NAME} already loaded (no-op)."
    cleanup_lock
    exit 0
fi

# Arm real-NAND boot-loop dead-man switch BEFORE insmod
touch "$PENDING_FLAG" 2>/dev/null
chmod 644 "$PENDING_FLAG" 2>/dev/null
sync

log "Loading ${KO_NAME}.ko..."
if insmod "$KO_FILE" >> "$LOG_FILE" 2>&1; then
    log "OK: patched MARBLE:MOV (face skin smoothing disabled)."
else
    log "FAIL: insmod failed (check dmesg)."
    rm -f "$PENDING_FLAG" 2>/dev/null
    sync
    cleanup_lock
    exit 1
fi

cleanup_lock
sync

# Clear boot-loop dead-man switch after 3 seconds of stable runtime
(
    sleep 3
    rm -f "$PENDING_FLAG" 2>/dev/null
    sync
) </dev/null >/dev/null 2>&1 &

exit 0
