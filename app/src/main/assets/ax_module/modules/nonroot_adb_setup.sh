#!/system/bin/sh
# SpotUI f0xygen Bridge v3.5.0 - Pure Non-Root (ADB Shell UID 2000 / fOxygen / Shizuku) Bootstrapper

case "$0" in
    */*) SCRIPT_DIR="${0%/*}" ;;
    *) SCRIPT_DIR="." ;;
esac
MODDIR="${MODPATH:-${SCRIPT_DIR%/modules}}"

if [ -f "$MODDIR/modules/env_detect.sh" ]; then
    . "$MODDIR/modules/env_detect.sh"
    spotui_detect_env
fi

echo "[SpotUI Non-Root Setup] Environment: manager=${SPOTUI_MANAGER:-ADB_SHELL} uid=${SPOTUI_UID:-$(id -u 2>/dev/null)} sdk=${SPOTUI_SDK:-unknown}"

# Allow shell background mic recording so real voice can mix cleanly on Android 11+ non-root devices
cmd appops set com.android.shell RECORD_AUDIO allow 2>/dev/null || true
cmd appops set com.music.spotui RECORD_AUDIO allow 2>/dev/null || true

# Stage read-only dex in /data/local/tmp for Android 14+ SELinux / writable-dex compliance
if [ -f "$MODDIR/bridge.dex" ]; then
    cp -f "$MODDIR/bridge.dex" /data/local/tmp/spotui_mic_bridge.dex 2>/dev/null || true
    chmod 0444 /data/local/tmp/spotui_mic_bridge.dex 2>/dev/null || chmod a-w /data/local/tmp/spotui_mic_bridge.dex 2>/dev/null
fi

chmod 0755 "$MODDIR"/*.sh "$MODDIR"/modules/*.sh 2>/dev/null || true
MODPATH="$MODDIR" sh "$MODDIR/service.sh"
echo "[SpotUI Non-Root Setup] Service launched cleanly under UID $(id -u 2>/dev/null). Check port 8765 (IPC) and 8766 (Translator Relay)."
