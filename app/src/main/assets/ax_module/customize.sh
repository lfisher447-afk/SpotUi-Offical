#!/system/bin/sh
# SpotUI AudioMicBridge - AxManager / Magisk / KernelSU installer script

log_msg() {
    if command -v ui_print >/dev/null 2>&1; then
        ui_print "$1"
    else
        echo "$1"
    fi
}

if [ -z "$MODPATH" ]; then
    case "$0" in
        */*) MODPATH="${0%/*}" ;;
        *) MODPATH="." ;;
    esac
fi

log_msg "=========================================="
log_msg " SpotUI Music-to-Mic Audio Bridge v1.0.0  "
log_msg "=========================================="

if [ -n "$AXERON" ] || [ -n "$AXERONDIR" ]; then
    log_msg "- Environment: fOxygen / AxManager (AXERON=${AXERON:-true}, UID=$(id -u 2>/dev/null || echo unknown))"
elif [ -n "$KSU" ]; then
    log_msg "- Environment: KernelSU (UID=$(id -u 2>/dev/null || echo unknown))"
else
    log_msg "- Environment: Standard module shell (UID=$(id -u 2>/dev/null || echo unknown))"
fi

UID_NUM="$(id -u 2>/dev/null || echo 2000)"
if [ "$UID_NUM" != "0" ] && [ "$UID_NUM" != "2000" ]; then
    log_msg "! Warning: Running under UID $UID_NUM. AudioPolicy injection requires Shell (UID 2000) or Root (UID 0)."
fi

log_msg "- Setting script & asset permissions..."
chmod 0755 "$MODPATH/service.sh" "$MODPATH/action.sh" "$MODPATH/uninstall.sh" 2>/dev/null
if [ -f "$MODPATH/bridge.dex" ]; then
    chmod 0644 "$MODPATH/bridge.dex" 2>/dev/null
else
    log_msg "! Warning: bridge.dex not found in package; daemon will not start until built."
fi

if [ -d "$MODPATH/webroot" ]; then
    chmod 0755 "$MODPATH/webroot" 2>/dev/null
    chmod 0644 "$MODPATH/webroot/index.html" 2>/dev/null
fi

mkdir -p "$MODPATH/config" 2>/dev/null
chmod 0755 "$MODPATH/config" 2>/dev/null

STATE_FILE="$MODPATH/config/state.json"
if [ ! -f "$STATE_FILE" ]; then
    printf '{"enabled":false,"gain":0.85,"mix_mic":true,"updated_at":0}\n' > "$STATE_FILE"
fi
chmod 0666 "$STATE_FILE" 2>/dev/null

log_msg "- Initialized config/state.json"
log_msg "- WebUI & local IPC (127.0.0.1:8765) ready."
log_msg "- Enable module or tap Action to launch MicBridgeDaemon."
