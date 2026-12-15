#!/system/bin/sh
# SpotUI f0xygen Bridge v3.5.0 - Self-Healing Watchdog Supervisor (Android 14+ non-root safe)

MODDIR="${MODPATH:-.}"
LOG_FILE="$MODDIR/bridge.log"
PID_FILE="$MODDIR/daemon.pid"
WATCHDOG_PID_FILE="$MODDIR/watchdog.pid"
STOP_FLAG="$MODDIR/stop.flag"
DEX_FILE="$MODDIR/bridge.dex"
STATE_DIR="$MODDIR/config"
STATE_FILE="$STATE_DIR/state.json"
LIVE_FILE="$STATE_DIR/live_status.json"

if [ -f "$MODDIR/modules/env_detect.sh" ]; then
    . "$MODDIR/modules/env_detect.sh"
    spotui_detect_env
fi

rotate_log_if_needed() {
    if [ -f "$LOG_FILE" ]; then
        LOG_SIZE="$(wc -c < "$LOG_FILE" 2>/dev/null | tr -dc '0-9')"
        if [ -n "$LOG_SIZE" ] && [ "$LOG_SIZE" -gt 524288 ]; then
            tail -n 260 "$LOG_FILE" > "${LOG_FILE}.tmp" 2>/dev/null && mv "${LOG_FILE}.tmp" "$LOG_FILE" 2>/dev/null
        fi
    fi
}

ensure_readonly_dex() {
    chmod 0444 "$DEX_FILE" 2>/dev/null || chmod a-w "$DEX_FILE" 2>/dev/null
    if [ ! -w "$DEX_FILE" ]; then
        printf '%s' "$DEX_FILE"
        return 0
    fi
    RO_DIR="/data/local/tmp"
    RO_DEX="$RO_DIR/spotui_mic_bridge.dex"
    if cp -f "$DEX_FILE" "$RO_DEX" 2>/dev/null; then
        chmod 0444 "$RO_DEX" 2>/dev/null || chmod a-w "$RO_DEX" 2>/dev/null
        if [ ! -w "$RO_DEX" ]; then
            printf '%s' "$RO_DEX"
            return 0
        fi
    fi
    printf '%s' "$DEX_FILE"
}

get_ipc_port_hex() {
    P_DEC="$(sed -n 's/.*"ipc_port":\([0-9]*\).*/\1/p' "$STATE_FILE" 2>/dev/null | head -n 1)"
    case "$P_DEC" in
        ''|*[!0-9]*) P_DEC=8765 ;;
    esac
    printf '%04X' "$P_DEC" 2>/dev/null || echo "223D"
}

launch_bridge_daemon() {
    rotate_log_if_needed
    RUN_DEX="$(ensure_readonly_dex)"
    if [ -w "$RUN_DEX" ]; then
        echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)][WARN] DEX still writable at $RUN_DEX; Android 14+ app_process may reject writable dex." >> "$LOG_FILE"
    fi
    echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)][HAL] Starting MicBridgeDaemon v3.5.0 (${SPOTUI_MANAGER:-Shell} ${SPOTUI_PRIV:-UID} DEX=$RUN_DEX)" >> "$LOG_FILE"
    trap '' HUP
    if command -v nohup >/dev/null 2>&1; then
        CLASSPATH="$RUN_DEX" nohup "${SPOTUI_APP_PROCESS:-/system/bin/app_process}" /system/bin com.spotui.bridge.MicBridgeDaemon "$MODDIR" </dev/null >> "$LOG_FILE" 2>&1 &
    else
        CLASSPATH="$RUN_DEX" "${SPOTUI_APP_PROCESS:-/system/bin/app_process}" /system/bin com.spotui.bridge.MicBridgeDaemon "$MODDIR" </dev/null >> "$LOG_FILE" 2>&1 &
    fi
    D_PID=$!
    echo "$D_PID" > "$PID_FILE"
    chmod 0644 "$PID_FILE" "$LOG_FILE" 2>/dev/null
    [ -f "$LIVE_FILE" ] && chmod 0644 "$LIVE_FILE" 2>/dev/null
}

case "${1:-}" in
    --loop)
        RESTARTS=0
        while [ ! -f "$STOP_FLAG" ]; do
            sleep 12
            [ -f "$STOP_FLAG" ] && break
            PORT_HEX="$(get_ipc_port_hex)"
            D_PID="$(cat "$PID_FILE" 2>/dev/null | tr -dc '0-9')"
            NEED_RECOVER=0
            if [ -z "$D_PID" ] || ! kill -0 "$D_PID" 2>/dev/null; then
                if ! grep -qi ":${PORT_HEX} " /proc/net/tcp /proc/net/tcp6 2>/dev/null; then
                    NEED_RECOVER=1
                fi
            fi
            if [ "$NEED_RECOVER" -eq 1 ]; then
                RESTARTS=$((RESTARTS + 1))
                echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)][WATCHER] Watchdog detected daemon offline (restart #$RESTARTS) - recovering..." >> "$LOG_FILE"
                launch_bridge_daemon
                [ "$RESTARTS" -ge 8 ] && sleep 20
            else
                RESTARTS=0
            fi
        done
        ;;
esac
