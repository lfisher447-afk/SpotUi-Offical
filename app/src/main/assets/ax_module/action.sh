#!/system/bin/sh
# SpotUI x CODM AudioMicBridge v2.0.0 - Quick Action Toggle (preserves full CODM settings)

if [ -n "$MODPATH" ] && [ -d "$MODPATH" ]; then
    MODDIR="$MODPATH"
else
    case "$0" in
        */*) MODDIR="${0%/*}" ;;
        *) MODDIR="." ;;
    esac
fi

STATE_DIR="$MODDIR/config"
STATE_FILE="$STATE_DIR/state.json"
PID_FILE="$MODDIR/daemon.pid"
LOG_FILE="$MODDIR/bridge.log"

mkdir -p "$STATE_DIR" 2>/dev/null
if [ ! -f "$STATE_FILE" ]; then
    printf '{"enabled":false,"auto_on_mic":true,"target_mode":"codm","gain":0.45,"mic_gain":1.30,"mix_mic":true,"duck_on_voice":true,"preset":"codm","updated_at":0}\n' > "$STATE_FILE"
fi

CURRENT_CONTENT="$(cat "$STATE_FILE" 2>/dev/null)"
if echo "$CURRENT_CONTENT" | grep -q '"enabled":true'; then
    NEW_ENABLED="false"
    NEXT_LABEL="STANDBY (OFF)"
else
    NEW_ENABLED="true"
    NEXT_LABEL="ARMED (AUTO-ON-MIC)"
fi

AUTO_VAL="true"; echo "$CURRENT_CONTENT" | grep -q '"auto_on_mic":false' && AUTO_VAL="false"
MIX_VAL="true"; echo "$CURRENT_CONTENT" | grep -q '"mix_mic":false' && MIX_VAL="false"
DUCK_VAL="true"; echo "$CURRENT_CONTENT" | grep -q '"duck_on_voice":false' && DUCK_VAL="false"

GAIN_VAL="$(echo "$CURRENT_CONTENT" | sed -n 's/.*"gain":\([0-9.]*\).*/\1/p')"
[ -z "$GAIN_VAL" ] && GAIN_VAL="0.45"

MIC_GAIN_VAL="$(echo "$CURRENT_CONTENT" | sed -n 's/.*"mic_gain":\([0-9.]*\).*/\1/p')"
[ -z "$MIC_GAIN_VAL" ] && MIC_GAIN_VAL="1.30"

TARGET_VAL="$(echo "$CURRENT_CONTENT" | sed -n 's/.*"target_mode":"\([^"]*\)".*/\1/p')"
[ -z "$TARGET_VAL" ] && TARGET_VAL="codm"

PRESET_VAL="$(echo "$CURRENT_CONTENT" | sed -n 's/.*"preset":"\([^"]*\)".*/\1/p')"
[ -z "$PRESET_VAL" ] && PRESET_VAL="codm"

if [ "$NEW_ENABLED" = "true" ] && [ "$AUTO_VAL" = "false" ]; then
    NEXT_LABEL="ALWAYS-ON (DIRECT)"
fi

NOW_TS="$(date +%s 2>/dev/null || echo 0)"
printf '{"enabled":%s,"auto_on_mic":%s,"target_mode":"%s","gain":%s,"mic_gain":%s,"mix_mic":%s,"duck_on_voice":%s,"preset":"%s","updated_at":%s}\n' \
    "$NEW_ENABLED" "$AUTO_VAL" "$TARGET_VAL" "$GAIN_VAL" "$MIC_GAIN_VAL" "$MIX_VAL" "$DUCK_VAL" "$PRESET_VAL" "$NOW_TS" > "$STATE_FILE"
chmod 0666 "$STATE_FILE" 2>/dev/null

# Ensure daemon is running (check IPC TCP port 8765 / hex 223D or PID)
NEED_START=0
IS_LISTENING=0
if grep -qi ':223D ' /proc/net/tcp /proc/net/tcp6 2>/dev/null; then
    IS_LISTENING=1
fi

if [ "$IS_LISTENING" -eq 0 ]; then
    if [ ! -f "$PID_FILE" ]; then
        NEED_START=1
    else
        D_PID="$(cat "$PID_FILE" 2>/dev/null | tr -dc '0-9')"
        if [ -z "$D_PID" ] || ! kill -0 "$D_PID" 2>/dev/null; then
            NEED_START=1
        fi
    fi
fi

if [ "$NEED_START" -eq 1 ] && [ -f "$MODDIR/service.sh" ]; then
    MODPATH="$MODDIR" sh "$MODDIR/service.sh"
fi

echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)] action.sh toggled routing -> $NEXT_LABEL (target=$TARGET_VAL)" >> "$LOG_FILE"
echo "SpotUI Music-to-Mic Bridge: $NEXT_LABEL (target=$TARGET_VAL)"
