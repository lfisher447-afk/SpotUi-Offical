#!/system/bin/sh
# SpotUI AudioMicBridge - Clean uninstall & daemon teardown

case "$0" in
    */*) MODDIR="${0%/*}" ;;
    *) MODDIR="." ;;
esac

PID_FILE="$MODDIR/daemon.pid"

if [ -f "$PID_FILE" ]; then
    D_PID="$(cat "$PID_FILE" 2>/dev/null | tr -dc '0-9')"
    if [ -n "$D_PID" ] && kill -0 "$D_PID" 2>/dev/null; then
        kill -TERM "$D_PID" 2>/dev/null
        sleep 1
        if kill -0 "$D_PID" 2>/dev/null; then
            kill -KILL "$D_PID" 2>/dev/null
        fi
    fi
fi

rm -f "$PID_FILE" "$MODDIR/bridge.log" "$MODDIR/bridge.log.tmp"
rm -rf "$MODDIR/config"
