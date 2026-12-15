#!/system/bin/sh
# SpotUI f0xygen Bridge - Sanitized Diagnostic Bundle Exporter

case "$0" in
    */*) SCRIPT_DIR="${0%/*}" ;;
    *) SCRIPT_DIR="." ;;
esac
MODDIR="${MODPATH:-${SCRIPT_DIR%/modules}}"
OUT_FILE="$MODDIR/config/last_report.txt"

mkdir -p "$MODDIR/config" 2>/dev/null
{
    echo "=== SPOTUI f0xygen BRIDGE REPORT v3.5.0 ==="
    echo "Date: $(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)"
    echo "MODDIR: $MODDIR"
    if [ -f "$MODDIR/modules/env_detect.sh" ]; then
        sh "$MODDIR/modules/env_detect.sh"
    fi
    echo "--- live_status.json ---"
    cat "$MODDIR/config/live_status.json" 2>/dev/null || echo "{}"
    echo "--- state.json ---"
    cat "$MODDIR/config/state.json" 2>/dev/null || echo "{}"
    echo "--- probe_audio.sh ---"
    if [ -f "$MODDIR/modules/probe_audio.sh" ]; then
        sh "$MODDIR/modules/probe_audio.sh"
    fi
    echo "--- bridge.log (last 120 lines) ---"
    tail -n 120 "$MODDIR/bridge.log" 2>/dev/null || echo "(empty)"
} > "$OUT_FILE"

chmod 0644 "$OUT_FILE" 2>/dev/null
echo "$OUT_FILE"
