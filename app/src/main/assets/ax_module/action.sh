#!/system/bin/sh
# SpotUI AudioMicBridge - Quick action toggle (enables/disables Music-to-Mic routing)

case "$0" in
    */*) MODDIR="${0%/*}" ;;
    *) MODDIR="." ;;
esac

STATE_DIR="$MODDIR/config"
STATE_FILE="$STATE_DIR/state.json"
PID_FILE="$MODDIR/daemon.pid"
LOG_FILE="$MODDIR/bridge.log"

mkdir -p "$STATE_DIR" 2>/dev/null
if [ ! -f "$STATE_FILE" ]; then
    printf '{"enabled":false,"gain":0.85,"mix_mic":true,"updated_at":0}\n' > "$STATE_FILE"
fi

CURRENT_CONTENT="$(cat "$STATE_FILE" 2>/dev/null)"
if echo "$CURRENT_CONTENT" | grep -q '"enabled":true'; then
    NEW_ENABLED="false"
    NEXT_LABEL="STANDBY (OFF)"
else
    NEW_ENABLED="true"
    NEXT_LABEL="ACTIVE (ON)"
fi

GAIN_VAL="$(echo "$CURRENT_CONTENT" | sed -n 's/.*"gain":\([0-9.]*\).*/\1/p')"
[ -z "$GAIN_VAL" ] && GAIN_VAL="0.85"

if echo "$CURRENT_CONTENT" | grep -q '"mix_mic":false'; then
    MIX_VAL="false"
else
    MIX_VAL="true"
fi

NOW_TS="$(date +%s 2>/dev/null || echo 0)"
printf '{"enabled":%s,"gain":%s,"mix_mic":%s,"updated_at":%s}\n' \
    "$NEW_ENABLED" "$GAIN_VAL" "$MIX_VAL" "$NOW_TS" > "$STATE_FILE"
chmod 0666 "$STATE_FILE" 2>/dev/null

# Ensure daemon is running if enabled
NEED_START=0
if [ ! -f "$PID_FILE" ]; then
    NEED_START=1
else
    D_PID="$(cat "$PID_FILE" 2>/dev/null | tr -dc '0-9')"
    if [ -z "$D_PID" ] || ! kill -0 "$D_PID" 2>/dev/null; then
        NEED_START=1
    fi
fi

if [ "$NEED_START" -eq 1 ] && [ -x "$MODDIR/service.sh" ]; then
    sh "$MODDIR/service.sh"
fi

echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)] action.sh toggled routing -> $NEXT_LABEL" >> "$LOG_FILE"
echo "SpotUI Music-to-Mic Routing: $NEXT_LABEL"
