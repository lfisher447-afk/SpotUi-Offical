#!/system/bin/sh
# SpotUI x CODM AudioMicBridge v2.0.0 - Daemon Service Launcher

case "$0" in
    */*) MODDIR="${0%/*}" ;;
    *) MODDIR="." ;;
esac
[ -n "$MODPATH" ] && [ -d "$MODPATH" ] && MODDIR="$MODPATH"
MODDIR="$(cd "$MODDIR" 2>/dev/null && pwd || echo "$MODDIR")"

export AXERON_PLUGIN="spotui_mic_bridge"

LOG_FILE="$MODDIR/bridge.log"
PID_FILE="$MODDIR/daemon.pid"
DEX_FILE="$MODDIR/bridge.dex"
STATE_DIR="$MODDIR/config"
STATE_FILE="$STATE_DIR/state.json"
LIVE_FILE="$STATE_DIR/live_status.json"

mkdir -p "$STATE_DIR" 2>/dev/null
chmod 0755 "$STATE_DIR" 2>/dev/null

if [ ! -f "$STATE_FILE" ]; then
    printf '{"enabled":false,"auto_on_mic":true,"target_mode":"codm","gain":0.45,"mic_gain":1.30,"mix_mic":true,"duck_on_voice":true,"preset":"codm","updated_at":0}\n' > "$STATE_FILE"
fi
chmod 0666 "$STATE_FILE" 2>/dev/null

# Wait briefly for Android system server during boot (max 20s)
WAIT_COUNT=0
while [ "$(getprop sys.boot_completed 2>/dev/null)" != "1" ] && [ "$WAIT_COUNT" -lt 20 ]; do
    sleep 1
    WAIT_COUNT=$((WAIT_COUNT + 1))
done

# Terminate any stale daemon instance via PID file or process match
if [ -f "$PID_FILE" ]; then
    OLD_PID="$(cat "$PID_FILE" 2>/dev/null | tr -dc '0-9')"
    if [ -n "$OLD_PID" ] && kill -0 "$OLD_PID" 2>/dev/null; then
        kill -TERM "$OLD_PID" 2>/dev/null
        sleep 1
        kill -KILL "$OLD_PID" 2>/dev/null
    fi
    rm -f "$PID_FILE"
fi

if command -v pkill >/dev/null 2>&1; then
    pkill -f "com\.spotui\.bridge\.MicBridgeDaemon" 2>/dev/null
fi

if [ ! -f "$DEX_FILE" ]; then
    echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)] ERROR: bridge.dex missing at $DEX_FILE" >> "$LOG_FILE"
    exit 1
fi

# Rotate oversized log (>512 KB)
if [ -f "$LOG_FILE" ]; then
    LOG_SIZE="$(wc -c < "$LOG_FILE" 2>/dev/null | tr -dc '0-9')"
    if [ -n "$LOG_SIZE" ] && [ "$LOG_SIZE" -gt 524288 ]; then
        tail -n 200 "$LOG_FILE" > "${LOG_FILE}.tmp" 2>/dev/null && mv "${LOG_FILE}.tmp" "$LOG_FILE" 2>/dev/null
    fi
fi

echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)] Starting MicBridgeDaemon v2.0 (UID=$(id -u 2>/dev/null), MODDIR=$MODDIR)" >> "$LOG_FILE"

trap '' HUP
if command -v nohup >/dev/null 2>&1; then
    CLASSPATH="$DEX_FILE" nohup app_process /system/bin com.spotui.bridge.MicBridgeDaemon "$MODDIR" </dev/null >> "$LOG_FILE" 2>&1 &
else
    CLASSPATH="$DEX_FILE" app_process /system/bin com.spotui.bridge.MicBridgeDaemon "$MODDIR" </dev/null >> "$LOG_FILE" 2>&1 &
fi
DAEMON_PID=$!

echo "$DAEMON_PID" > "$PID_FILE"
chmod 0644 "$PID_FILE" 2>/dev/null
chmod 0644 "$LOG_FILE" 2>/dev/null
[ -f "$LIVE_FILE" ] && chmod 0644 "$LIVE_FILE" 2>/dev/null

# Confirm IPC socket (8765 / hex 223D) startup cleanly for WebUI & SpotUI
READY_WAIT=0
while [ "$READY_WAIT" -lt 8 ]; do
    if grep -qi ":223D " /proc/net/tcp /proc/net/tcp6 2>/dev/null; then
        break
    fi
    sleep 0.25 2>/dev/null || sleep 1
    READY_WAIT=$((READY_WAIT + 1))
done
