#!/system/bin/sh
# SpotUI f0xygen Bridge - Non-Root Live Audio Route, Mic Holder & Output Probe

echo "=== SPOTUI AUDIO PROBE (UID=$(id -u 2>/dev/null), SDK=$(getprop ro.build.version.sdk 2>/dev/null)) ==="

echo "--- [1] Communication Mode & Route History ---"
dumpsys audio 2>/dev/null | grep -E "mAudioModeOwner|setMode\(MODE_|Active communication device|Preferred communication device|Bluetooth SCO on|mScoAudioState" | tail -n 18

echo "--- [2] Active Recording Clients (Who holds Microphone) ---"
dumpsys audio 2>/dev/null | awk '/AudioRecordingConfiguration|RecordingActivityMonitor|rec clients/{flag=1} flag{print; if(++n>30) exit}'

echo "--- [3] Active Playback Streams (Actual Audio Outputting) ---"
dumpsys audio 2>/dev/null | awk '/AudioPlaybackConfiguration|PlaybackActivityMonitor|players:/{flag=1} flag{print; if(++n>30) exit}'

echo "--- [4] Shell RECORD_AUDIO & MODIFY_AUDIO_ROUTING AppOps ---"
cmd appops get com.android.shell RECORD_AUDIO 2>/dev/null || echo "RECORD_AUDIO appop unavailable"
cmd appops get com.music.spotui RECORD_AUDIO 2>/dev/null || true

echo "--- [5] Local Loopback Sockets (:8765 IPC / :8766 Translator Relay) ---"
grep -iE ":(223D|223E) " /proc/net/tcp /proc/net/tcp6 2>/dev/null || echo "No bridge sockets listening yet"
