#!/system/bin/sh
# SpotUI f0xygen Bridge - Modular IPC Controller (STATUS, DETECT_AUDIO, MANUAL_CONNECT, RESTART_AUDIO, TRANSLATOR_RELAY, STOP)

case "$0" in
    */*) SCRIPT_DIR="${0%/*}" ;;
    *) SCRIPT_DIR="." ;;
esac
MODDIR="${MODPATH:-${SCRIPT_DIR%/modules}}"
STATE_FILE="$MODDIR/config/state.json"

CMD="${1:-STATUS}"
ARG="${2:-}"

PORT_DEC="$(sed -n 's/.*"ipc_port":\([0-9]*\).*/\1/p' "$STATE_FILE" 2>/dev/null | head -n 1)"
case "$PORT_DEC" in
    ''|*[!0-9]*) PORT_DEC=8765 ;;
esac

if [ -n "$ARG" ]; then
    LINE="$CMD $ARG"
else
    LINE="$CMD"
fi

if command -v nc >/dev/null 2>&1; then
    printf '%s\n' "$LINE" | nc -w 2 127.0.0.1 "$PORT_DEC" 2>/dev/null
elif command -v toybox >/dev/null 2>&1; then
    printf '%s\n' "$LINE" | toybox nc -w 2 127.0.0.1 "$PORT_DEC" 2>/dev/null
elif command -v busybox >/dev/null 2>&1; then
    printf '%s\n' "$LINE" | busybox nc -w 2 127.0.0.1 "$PORT_DEC" 2>/dev/null
else
    echo '{"ok":false,"error":"nc_binary_missing"}'
    exit 1
fi
