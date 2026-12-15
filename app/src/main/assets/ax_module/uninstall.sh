#!/system/bin/sh
# SpotUI x CODM AudioMicBridge v3.0.0 - Clean uninstall & watchdog/daemon teardown

case "$0" in
    */*) MODDIR="${0%/*}" ;;
    *) MODDIR="." ;;
esac

PID_FILE="$MODDIR/daemon.pid"
WATCHDOG_PID_FILE="$MODDIR/watchdog.pid"
STOP_FLAG="$MODDIR/stop.flag"

# Signal watchdog supervisor to exit immediately before terminating processes
touch "$STOP_FLAG" 2>/dev/null

kill_by_pid_file() {
    F="$1"
    if [ -f "$F" ]; then
        P="$(cat "$F" 2>/dev/null | tr -dc '0-9')"
        if [ -n "$P" ] && kill -0 "$P" 2>/dev/null; then
            kill -TERM "$P" 2>/dev/null
            sleep 1
            if kill -0 "$P" 2>/dev/null; then
                kill -KILL "$P" 2>/dev/null
            fi
        fi
    fi
}

kill_by_pid_file "$WATCHDOG_PID_FILE"
kill_by_pid_file "$PID_FILE"

if command -v pkill >/dev/null 2>&1; then
    pkill -f "com\.spotui\.bridge\.MicBridgeDaemon" 2>/dev/null
fi

rm -f "$PID_FILE" "$WATCHDOG_PID_FILE" "$STOP_FLAG" "$MODDIR/bridge.log" "$MODDIR/bridge.log.tmp" "/data/local/tmp/spotui_mic_bridge.dex"
rm -rf "$MODDIR/config"
