#!/system/bin/sh
# SpotUI x CODM AudioMicBridge v3.5.0 - Quick Action Toggle (preserves all v3.5 DSP & Relay fields)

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
    printf '{"enabled":false,"auto_on_mic":true,"target_mode":"codm","manual_override":false,"manual_target_pkg":"","manual_target_label":"","manual_target_uid":-1,"mic_release_hold_ms":2200,"preset":"codm","ipc_port":8765,"keepalive_silence":true,"preroll_ms":120,"prefer_voip_rate":true,"preferred_sample_rate":0,"force_mono_inject":true,"nonblocking_inject":false,"chunk_ms":20,"auto_recover_policy":true,"max_recover_attempts":5,"recover_backoff_ms":1200,"capture_game_audio":false,"capture_all_apps":false,"dual_render_speaker":true,"exclude_self_uid":true,"include_voice_comm_rule":true,"include_generic_mic_rule":true,"bt_sco_compat_mode":true,"input_device_policy":"auto_headset","preferred_input_device_id":-1,"mic_source_preference":"auto","gain":0.45,"mic_gain":1.30,"master_out_gain":1.0,"mute_music":false,"mute_voice":false,"mix_mic":true,"duck_on_voice":true,"duck_depth":0.38,"duck_threshold":340,"duck_attack_ms":45,"duck_release_ms":380,"mic_noise_gate_enabled":true,"mic_noise_gate_threshold":200,"music_hp_hz":75,"music_lp_hz":9000,"voice_presence_boost":0.20,"agc_voice_enabled":false,"agc_voice_target":6800,"limiter_enabled":true,"limiter_knee":28500,"fade_ramp_ms":80,"dither_enabled":true,"verbose_hal_logs":false,"monitor_sidetone_gain":0.0,"stereo_bias_mode":"mid","translator_coord_enabled":true,"translator_relay_enabled":true,"translator_relay_port":8766,"capture_teammate_audio":true,"updated_at":0}\n' > "$STATE_FILE"
fi

CURRENT_CONTENT="$(cat "$STATE_FILE" 2>/dev/null)"
if echo "$CURRENT_CONTENT" | grep -q '"enabled":true'; then
    NEW_ENABLED="false"
    NEXT_LABEL="STANDBY (OFF)"
else
    NEW_ENABLED="true"
    if echo "$CURRENT_CONTENT" | grep -q '"auto_on_mic":false'; then
        NEXT_LABEL="ALWAYS-ON (DIRECT)"
    else
        NEXT_LABEL="ARMED (AUTO-ON-MIC)"
    fi
fi

TARGET_VAL="$(echo "$CURRENT_CONTENT" | sed -n 's/.*"target_mode":"\([^"]*\)".*/\1/p')"
[ -z "$TARGET_VAL" ] && TARGET_VAL="codm"
NOW_TS="$(date +%s 2>/dev/null || echo 0)"

if echo "$CURRENT_CONTENT" | grep -q '"enabled":'; then
    UPDATED="$(printf '%s' "$CURRENT_CONTENT" | sed -e "s/\"enabled\":true/\"enabled\":${NEW_ENABLED}/g" -e "s/\"enabled\":false/\"enabled\":${NEW_ENABLED}/g" -e "s/\"updated_at\":[0-9]*/\"updated_at\":${NOW_TS}/g")"
    printf '%s\n' "$UPDATED" > "${STATE_FILE}.tmp" && mv "${STATE_FILE}.tmp" "$STATE_FILE"
else
    printf '{"enabled":%s,"auto_on_mic":true,"target_mode":"%s","keepalive_silence":true,"translator_relay_enabled":true,"translator_relay_port":8766,"updated_at":%s}\n' "$NEW_ENABLED" "$TARGET_VAL" "$NOW_TS" > "$STATE_FILE"
fi
chmod 0666 "$STATE_FILE" 2>/dev/null

PORT_DEC="$(sed -n 's/.*"ipc_port":\([0-9]*\).*/\1/p' "$STATE_FILE" 2>/dev/null | head -n 1)"
case "$PORT_DEC" in
    ''|*[!0-9]*) PORT_DEC=8765 ;;
esac
PORT_HEX="$(printf '%04X' "$PORT_DEC" 2>/dev/null || echo "223D")"
NEED_START=0
if ! grep -qi ":${PORT_HEX} " /proc/net/tcp /proc/net/tcp6 2>/dev/null; then
    D_PID="$(cat "$PID_FILE" 2>/dev/null | tr -dc '0-9')"
    if [ -z "$D_PID" ] || ! kill -0 "$D_PID" 2>/dev/null; then
        NEED_START=1
    fi
fi

if [ "$NEED_START" -eq 1 ] && [ -f "$MODDIR/service.sh" ]; then
    MODPATH="$MODDIR" sh "$MODDIR/service.sh"
fi

if [ -f "$MODDIR/modules/ipc_ctl.sh" ]; then
    MODPATH="$MODDIR" sh "$MODDIR/modules/ipc_ctl.sh" DETECT_AUDIO >/dev/null 2>&1 || true
fi

echo "[$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)][IPC] action.sh toggled routing -> $NEXT_LABEL (target=$TARGET_VAL)" >> "$LOG_FILE"
echo "SpotUI CODM Bridge v3.5: $NEXT_LABEL (target=$TARGET_VAL)"
