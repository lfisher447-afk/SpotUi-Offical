#!/system/bin/sh
# SpotUI x CODM AudioMicBridge v2.0.0 - fOxygen / AxManager / KernelSU / Magisk Installer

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

log_msg "================================================"
log_msg "  SpotUI x CODM Music-to-Mic Bridge v2.0.0      "
log_msg "================================================"

if [ -n "$AXERON" ] || [ -n "$AXERONDIR" ]; then
    log_msg "- Manager: fOxygen / AxManager (AXERON=${AXERON:-true}, UID=$(id -u 2>/dev/null || echo unknown))"
elif [ -n "$KSU" ]; then
    log_msg "- Manager: KernelSU (UID=$(id -u 2>/dev/null || echo unknown))"
else
    log_msg "- Manager: Standard Module Shell (UID=$(id -u 2>/dev/null || echo unknown))"
fi

UID_NUM="$(id -u 2>/dev/null || echo 2000)"
if [ "$UID_NUM" != "0" ] && [ "$UID_NUM" != "2000" ]; then
    log_msg "! Warning: UID is $UID_NUM. AudioPolicy injection requires Shell (UID 2000) or Root (UID 0)."
fi

log_msg "- Setting executable & asset permissions..."
chmod 0755 "$MODPATH/service.sh" "$MODPATH/action.sh" "$MODPATH/uninstall.sh" 2>/dev/null
if [ -f "$MODPATH/bridge.dex" ]; then
    chmod 0644 "$MODPATH/bridge.dex" 2>/dev/null
    log_msg "- Verified bridge.dex ($(wc -c < "$MODPATH/bridge.dex" 2>/dev/null | tr -dc '0-9') bytes)"
else
    log_msg "! Error: bridge.dex missing from archive!"
fi

if [ -d "$MODPATH/webroot" ]; then
    chmod 0755 "$MODPATH/webroot" 2>/dev/null
    chmod 0644 "$MODPATH/webroot/index.html" 2>/dev/null
fi

mkdir -p "$MODPATH/config" 2>/dev/null
chmod 0755 "$MODPATH/config" 2>/dev/null

STATE_FILE="$MODPATH/config/state.json"
DEFAULT_JSON='{"enabled":false,"auto_on_mic":true,"target_mode":"codm","gain":0.45,"mic_gain":1.30,"mix_mic":true,"duck_on_voice":true,"preset":"codm","updated_at":0}'

if [ ! -f "$STATE_FILE" ]; then
    printf '%s\n' "$DEFAULT_JSON" > "$STATE_FILE"
    log_msg "- Created CODM Auto-Mic config/state.json"
else
    # Upgrade v1.x state.json cleanly while preserving existing enabled/gain/mix_mic
    CUR="$(cat "$STATE_FILE" 2>/dev/null)"
    if ! echo "$CUR" | grep -q '"auto_on_mic"'; then
        E_VAL="false"; echo "$CUR" | grep -q '"enabled":true' && E_VAL="true"
        M_VAL="true"; echo "$CUR" | grep -q '"mix_mic":false' && M_VAL="false"
        G_VAL="$(echo "$CUR" | sed -n 's/.*"gain":\([0-9.]*\).*/\1/p')"; [ -z "$G_VAL" ] && G_VAL="0.45"
        printf '{"enabled":%s,"auto_on_mic":true,"target_mode":"codm","gain":%s,"mic_gain":1.30,"mix_mic":%s,"duck_on_voice":true,"preset":"codm","updated_at":0}\n' \
            "$E_VAL" "$G_VAL" "$M_VAL" > "$STATE_FILE"
        log_msg "- Upgraded config/state.json to v2.0 schema"
    else
        log_msg "- Preserved existing config/state.json"
    fi
fi
chmod 0666 "$STATE_FILE" 2>/dev/null

log_msg "- Ready! Arm 'Auto-Activate on Mic' inside SpotUI or WebUI,"
log_msg "  then open CODM voice chat to inject music + voice live."
