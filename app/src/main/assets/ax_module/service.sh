#!/system/bin/sh
# SpotUI x CODM AudioMicBridge v3.0.0 - Self-Healing Service + Watchdog Supervisor

case "$0" in
    */*) MODDIR="${0%/*}" ;;
    *) MODDIR="." ;;
esac
[ -n "$MODPATH" ] && [ -d "$MODPATH" ] && MODDIR="$MODPATH"
MODDIR="$(cd "$MODDIR" 2>/dev/null && pwd || echo "$MODDIR")"

export AXERON_PLUGIN="spotui_mic_bridge"

LOG_FILE="$MODDIR/bridge.log"
PID_FILE="$MODDIR/daemon.pid"
WATCHDOG_PID_FILE="$MODDIR/watchdog.pid"
STOP_FLAG="$MODDIR/stop.flag"
DEX_FILE="$MODDIR/bridge.dex"
STATE_DIR="$MODDIR/config"
STATE_FILE="$STATE_DIR/state.json"
LIVE_FILE="$STATE_DIR/live_status.json"

mkdir -p "$STATE_DIR" 2>/dev/null
chmod 0755 "$STATE_DIR" 2>/dev/null
rm -f "$STOP_FLAG" 2>/dev/null

if [ ! -f "$STATE_FILE" ]; then
    printf '{"enabled":false,"auto_on_mic":true,"target_mode":"codm","manual_override":false,"manual_target_pkg":"","manual_target_label":"","manual_target_uid":-1,"mic_release_hold_ms":2200,"preset":"codm","ipc_port":8765,"keepalive_silence":true,"preroll_ms":120,"prefer_voip_rate":true,"preferred_sample_rate":0,"force_mono_inject":true,"nonblocking_inject":false,"chunk_ms":20,"auto_recover_policy":true,"max_recover_attempts":5,"recover_backoff_ms":1200,"capture_game_audio":false,"capture_all_apps":false,"dual_render_speaker":true,"exclude_self_uid":true,"include_voice_comm_rule":true,"include_generic_mic_rule":true,"bt_sco_compat_mode":true,"input_device_policy":"auto_headset","preferred_input_device_id":-1,"mic_source_preference":"auto","gain":0.45,"mic_gain":1.30,"master_out_gain":1.0,"mute_music":false,"mute_voice":false,"mix_mic":true,"duck_on_voice":true,"duck_depth":0.38,"duck_threshold":340,"duck_attack_ms":45,"duck_release_ms":380,"mic_noise_gate_enabled":true,"mic_noise_gate_threshold":200,"music_hp_hz":75,"music_lp_hz":9000,"voice_presence_boost":0.20,"agc_voice_enabled":false,"agc_voice_target":6800,"limiter_enabled":true,"limiter_knee":28500,"fade_ramp_ms":80,"dither_enabled":true,"verbose_hal_logs":false,"monitor_sidetone_gain":0.0,"stereo_bias_mode":"mid","translator_coord_enabled":true,"updated_at":0}\n' > "$STATE_FILE"
fi
chmod 0666 "$STATE_FILE" 2>/dev/null

# Wait briefly for Android system server during boot (max 25s)
WAIT_COUNT=0
while [ "$(getprop sys.boot_completed 2>/dev/null)" != "1" ] && [ "$WAIT_COUNT" -lt 25 ]; do
    sleep 1
    WAIT_COUNT=$((WAIT_COUNT + 1))
done

rotate_log_if_needed() {
    if [ -f "$LOG_FILE" ]; then
        LOG_SIZE="$(wc -c < "$LOG_FILE" 2>/dev/null | tr -dc '0-9')"
        if [ -n "$LOG_SIZE" ] && [ "$LOG_SIZE" -gt 524288 ]; then
            tail -n 250 "$LOG_FILE" > "${LOG_FILE}.tmp" 2>/dev/null && mv "${LOG_FILE}.tmp" "$LOG_FILE" 2>/dev/null
        fi
    fi
}

kill_pid_file() {
    F="$1"
    if [ -f "$F" ]; then
        P="$(cat "$F" 2>/dev/null | tr -dc '0-9')"
        if [ -n "$P" ] && kill -0 "$P" 2>/dev/null; then
            kill -TERM "$P" 2>/dev/null
            sleep 1
            kill -KILL "$P" 2>/dev/null
        fi
        rm -f "$F" 2>/dev/null
    fi
}

# Clean up any prior watchdog + daemon instances before launching fresh
kill_pid_file "$WATCHDOG_PID_FILE"
kill_pid_file "$PID_FILE"

if command -v pkill >/dev/null 2>&1; then
    pkill -f "com\.spotui\.bridge\.MicBridgeDaemon" 2>/dev/null
fi

if [ ! -f "$DEX_FILE" ]; then
    echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)][ERR] bridge.dex missing at $DEX_FILE" >> "$LOG_FILE"
    exit 1
fi

ensure_readonly_dex() {
    chmod 0444 "$DEX_FILE" 2>/dev/null || chmod a-w "$DEX_FILE" 2>/dev/null
    if [ ! -w "$DEX_FILE" ]; then
        printf '%s' "$DEX_FILE"
        return 0
    fi
    # Fallback if overlay/storage mount keeps $MODDIR writable on Android 14+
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

launch_daemon() {
    rotate_log_if_needed
    RUN_DEX="$(ensure_readonly_dex)"
    if [ -w "$RUN_DEX" ]; then
        echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)][WARN] DEX still writable at $RUN_DEX; Android 14+ app_process may warn." >> "$LOG_FILE"
    fi
    echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)][HAL] Starting MicBridgeDaemon v3.0.0 (UID=$(id -u 2>/dev/null), DEX=$RUN_DEX, MODDIR=$MODDIR)" >> "$LOG_FILE"
    trap '' HUP
    if command -v nohup >/dev/null 2>&1; then
        CLASSPATH="$RUN_DEX" nohup app_process /system/bin com.spotui.bridge.MicBridgeDaemon "$MODDIR" </dev/null >> "$LOG_FILE" 2>&1 &
    else
        CLASSPATH="$RUN_DEX" app_process /system/bin com.spotui.bridge.MicBridgeDaemon "$MODDIR" </dev/null >> "$LOG_FILE" 2>&1 &
    fi
    D_PID=$!
    echo "$D_PID" > "$PID_FILE"
    chmod 0644 "$PID_FILE" "$LOG_FILE" 2>/dev/null
    [ -f "$LIVE_FILE" ] && chmod 0644 "$LIVE_FILE" 2>/dev/null
}

launch_daemon

# Wait briefly for configured IPC socket readiness (default 8765 / 223D)
PORT_HEX="$(get_ipc_port_hex)"
READY_WAIT=0
while [ "$READY_WAIT" -lt 12 ]; do
    if grep -qi ":${PORT_HEX} " /proc/net/tcp /proc/net/tcp6 2>/dev/null; then
        break
    fi
    sleep 0.25 2>/dev/null || sleep 1
    READY_WAIT=$((READY_WAIT + 1))
done

# Self-healing Watchdog supervisor keeps MicBridgeDaemon alive across aggressive ROM OOM/shell trims
trap '' HUP
(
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
            launch_daemon
            if [ "$RESTARTS" -ge 8 ]; then
                sleep 20
            fi
        else
            RESTARTS=0
        fi
    done
) </dev/null >/dev/null 2>&1 &
WD_PID=$!
echo "$WD_PID" > "$WATCHDOG_PID_FILE"
chmod 0644 "$WATCHDOG_PID_FILE" 2>/dev/null
