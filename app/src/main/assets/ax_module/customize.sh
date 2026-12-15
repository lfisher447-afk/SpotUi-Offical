#!/system/bin/sh
# SpotUI x CODM AudioMicBridge v3.5.0 - Non-Root & Root Module Installer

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

log_msg "===================================================="
log_msg "   SpotUI x CODM Music-to-Mic Bridge v3.5.0         "
log_msg "   57-Feature Pro DSP · Teammate Relay · Non-Root   "
log_msg "===================================================="

if [ -f "$MODPATH/modules/env_detect.sh" ]; then
    chmod 0755 "$MODPATH/modules"/*.sh 2>/dev/null
    . "$MODPATH/modules/env_detect.sh"
    spotui_detect_env
    log_msg "- Environment: ${SPOTUI_MANAGER} (${SPOTUI_PRIV}, SDK=${SPOTUI_SDK})"
else
    UID_NUM="$(id -u 2>/dev/null || echo 2000)"
    log_msg "- Manager: Module Shell (UID=$UID_NUM)"
fi

UID_NUM="$(id -u 2>/dev/null || echo 2000)"
if [ "$UID_NUM" != "0" ] && [ "$UID_NUM" != "2000" ]; then
    log_msg "! Warning: UID is $UID_NUM. AudioPolicy injection requires Shell (UID 2000) or Root (UID 0)."
fi

log_msg "- Setting executable & read-only asset permissions..."
chmod 0755 "$MODPATH/service.sh" "$MODPATH/action.sh" "$MODPATH/uninstall.sh" 2>/dev/null
if [ -d "$MODPATH/modules" ]; then
    chmod 0755 "$MODPATH/modules" 2>/dev/null
    chmod 0755 "$MODPATH/modules"/*.sh 2>/dev/null
    log_msg "- Installed modular shell toolkit (modules/*.sh)"
fi

if [ -f "$MODPATH/bridge.dex" ]; then
    chmod 0444 "$MODPATH/bridge.dex" 2>/dev/null || chmod a-w "$MODPATH/bridge.dex" 2>/dev/null
    log_msg "- Verified read-only bridge.dex ($(wc -c < "$MODPATH/bridge.dex" 2>/dev/null | tr -dc '0-9') bytes)"
else
    log_msg "! Error: bridge.dex missing from archive!"
fi

# Non-root convenience: allow com.android.shell RECORD_AUDIO when permitted under UID 2000/0
cmd appops set com.android.shell RECORD_AUDIO allow 2>/dev/null || true

if [ -d "$MODPATH/webroot" ]; then
    chmod 0755 "$MODPATH/webroot" 2>/dev/null
    chmod 0644 "$MODPATH/webroot/index.html" 2>/dev/null
    log_msg "- Installed WebUI Telemetry Dashboard (webroot/index.html)"
fi

mkdir -p "$MODPATH/config" 2>/dev/null
chmod 0755 "$MODPATH/config" 2>/dev/null
rm -f "$MODPATH/stop.flag" 2>/dev/null

STATE_FILE="$MODPATH/config/state.json"
DEFAULT_JSON='{"enabled":false,"auto_on_mic":true,"target_mode":"codm","manual_override":false,"manual_target_pkg":"","manual_target_label":"","manual_target_uid":-1,"mic_release_hold_ms":2200,"preset":"codm","ipc_port":8765,"keepalive_silence":true,"preroll_ms":120,"prefer_voip_rate":true,"preferred_sample_rate":0,"force_mono_inject":true,"nonblocking_inject":false,"chunk_ms":20,"auto_recover_policy":true,"max_recover_attempts":5,"recover_backoff_ms":1200,"capture_game_audio":false,"capture_all_apps":false,"dual_render_speaker":true,"exclude_self_uid":true,"include_voice_comm_rule":true,"include_generic_mic_rule":true,"bt_sco_compat_mode":true,"input_device_policy":"auto_headset","preferred_input_device_id":-1,"mic_source_preference":"auto","gain":0.45,"mic_gain":1.30,"master_out_gain":1.0,"mute_music":false,"mute_voice":false,"mix_mic":true,"duck_on_voice":true,"duck_depth":0.38,"duck_threshold":340,"duck_attack_ms":45,"duck_release_ms":380,"mic_noise_gate_enabled":true,"mic_noise_gate_threshold":200,"music_hp_hz":75,"music_lp_hz":9000,"voice_presence_boost":0.20,"agc_voice_enabled":false,"agc_voice_target":6800,"limiter_enabled":true,"limiter_knee":28500,"fade_ramp_ms":80,"dither_enabled":true,"verbose_hal_logs":false,"monitor_sidetone_gain":0.0,"stereo_bias_mode":"mid","translator_coord_enabled":true,"translator_relay_enabled":true,"translator_relay_port":8766,"capture_teammate_audio":true,"updated_at":0}'

if [ ! -f "$STATE_FILE" ]; then
    printf '%s\n' "$DEFAULT_JSON" > "$STATE_FILE"
    log_msg "- Created v3.5 CODM Auto-Mic config/state.json"
else
    CUR="$(cat "$STATE_FILE" 2>/dev/null)"
    if ! echo "$CUR" | grep -q '"translator_relay_enabled"'; then
        E_VAL="false"; echo "$CUR" | grep -q '"enabled":true' && E_VAL="true"
        M_VAL="true"; echo "$CUR" | grep -q '"mix_mic":false' && M_VAL="false"
        A_VAL="true"; echo "$CUR" | grep -q '"auto_on_mic":false' && A_VAL="false"
        D_VAL="true"; echo "$CUR" | grep -q '"duck_on_voice":false' && D_VAL="false"
        G_VAL="$(echo "$CUR" | sed -n 's/.*"gain":\([0-9.]*\).*/\1/p')"; [ -z "$G_VAL" ] && G_VAL="0.45"
        MG_VAL="$(echo "$CUR" | sed -n 's/.*"mic_gain":\([0-9.]*\).*/\1/p')"; [ -z "$MG_VAL" ] && MG_VAL="1.30"
        TM_VAL="$(echo "$CUR" | sed -n 's/.*"target_mode":"\([^"]*\)".*/\1/p')"; [ -z "$TM_VAL" ] && TM_VAL="codm"
        printf '{"enabled":%s,"auto_on_mic":%s,"target_mode":"%s","manual_override":false,"manual_target_pkg":"","manual_target_label":"","manual_target_uid":-1,"mic_release_hold_ms":2200,"preset":"codm","ipc_port":8765,"keepalive_silence":true,"preroll_ms":120,"prefer_voip_rate":true,"preferred_sample_rate":0,"force_mono_inject":true,"nonblocking_inject":false,"chunk_ms":20,"auto_recover_policy":true,"max_recover_attempts":5,"recover_backoff_ms":1200,"capture_game_audio":false,"capture_all_apps":false,"dual_render_speaker":true,"exclude_self_uid":true,"include_voice_comm_rule":true,"include_generic_mic_rule":true,"bt_sco_compat_mode":true,"input_device_policy":"auto_headset","preferred_input_device_id":-1,"mic_source_preference":"auto","gain":%s,"mic_gain":%s,"master_out_gain":1.0,"mute_music":false,"mute_voice":false,"mix_mic":%s,"duck_on_voice":%s,"duck_depth":0.38,"duck_threshold":340,"duck_attack_ms":45,"duck_release_ms":380,"mic_noise_gate_enabled":true,"mic_noise_gate_threshold":200,"music_hp_hz":75,"music_lp_hz":9000,"voice_presence_boost":0.20,"agc_voice_enabled":false,"agc_voice_target":6800,"limiter_enabled":true,"limiter_knee":28500,"fade_ramp_ms":80,"dither_enabled":true,"verbose_hal_logs":false,"monitor_sidetone_gain":0.0,"stereo_bias_mode":"mid","translator_coord_enabled":true,"translator_relay_enabled":true,"translator_relay_port":8766,"capture_teammate_audio":true,"updated_at":0}\n' \
            "$E_VAL" "$A_VAL" "$TM_VAL" "$G_VAL" "$MG_VAL" "$M_VAL" "$D_VAL" > "$STATE_FILE"
        log_msg "- Upgraded config/state.json cleanly to v3.5.0 schema"
    else
        log_msg "- Preserved existing v3.5 config/state.json"
    fi
fi
chmod 0666 "$STATE_FILE" 2>/dev/null

log_msg "- Ready! Keep-Alive Silence prevents pause mic drops & Relay :8766 feeds Translator."
log_msg "- Open WebUI or SpotUI Settings -> Bridge to arm & tune DSP."
