package com.spotui.bridge;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Process;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Dedicated Android HAL, Mic Consumer & Playback Output Probe (UID 2000 non-root + UID 0 root compatible).
 * Detects both:
 *  1) Which external app holds the microphone (CODM, PUBG, Discord, etc.)
 *  2) Whether audio is genuinely outputting (media/game playback + live RMS) vs paused/keep-alive silence.
 */
final class BridgeAudioProbe {

    static final String[] CODM_PACKAGES = new String[]{
            "com.activision.callofduty.shooter",
            "com.activision.callofduty.warzone",
            "com.garena.game.codm",
            "com.vng.codmvn",
            "com.tencent.tmgp.kr.codm",
            "com.tencent.tmgp.cod",
            "com.activision.callofduty"
    };

    static final String[] GAME_VOICE_HINTS = new String[]{
            "callofduty", "codm", "com.activision.", "com.garena.",
            "com.tencent.ig", "com.tencent.tmgp", "com.pubg.", "com.krafton.",
            "com.dts.freefire", "com.mobile.legends", "com.riotgames.",
            "com.proximabeta.", "com.levelinfinite.", "com.netease.",
            "com.epicgames.", "com.roblox.", "com.supercell.", "arenabreakout", "deltaforce"
    };

    static final String[] COMMS_PACKAGES = new String[]{
            "com.discord", "com.whatsapp", "org.telegram.", "us.zoom.",
            "com.google.android.apps.tachyon", "com.skype.", "com.facebook.orca",
            "com.Slack", "com.tencent.mm", "jp.naver.line.android"
    };

    static final class MicConsumerInfo {
        boolean detected = false;
        int uid = -1;
        String pkg = "";
        String label = "";
        String sourceName = "";
        int sourceCode = -1;
        int sampleRate = 0;
        boolean silencedBySystem = false;
    }

    static final class PlaybackProbeResult {
        int activeCount = 0;
        boolean musicStreamActive = false;
        boolean gameOrVoiceOutputActive = false;
        String summary = "IDLE";
    }

    private long lastDumpsysCheckMs = 0L;
    private String cachedDumpsysPkg = "";
    private int cachedDumpsysUid = -1;
    private String cachedDumpsysCommPkg = "";

    String getExecutionPrivilegeLabel() {
        int uid = Process.myUid();
        if (uid == 0) return "ROOT_UID_0";
        if (uid == 2000) return "SHELL_UID_2000_NON_ROOT";
        return "UID_" + uid;
    }

    MicConsumerInfo detectExternalMicConsumers(
            Context systemContext,
            AudioManager audioManager,
            String targetPackage,
            String shellPackage,
            int resolvedTargetUid,
            int myRealMicSessionId,
            int myLoopbackSessionId,
            boolean manualOverride,
            String manualTargetPkg,
            String manualTargetLabel,
            int manualTargetUid,
            boolean forceRefreshDumpsys
    ) {
        MicConsumerInfo info = new MicConsumerInfo();
        if (audioManager == null) return info;

        int currentMode = AudioManager.MODE_NORMAL;
        try {
            currentMode = audioManager.getMode();
        } catch (Throwable ignored) {
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                List<AudioRecordingConfiguration> configs = audioManager.getActiveRecordingConfigurations();
                if (configs != null) {
                    for (AudioRecordingConfiguration cfg : configs) {
                        if (cfg == null) continue;
                        int sessionId = cfg.getClientAudioSessionId();
                        if (myRealMicSessionId > 0 && sessionId == myRealMicSessionId) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                try {
                                    info.silencedBySystem = cfg.isClientSilenced();
                                } catch (Throwable ignored) {
                                }
                            }
                            continue;
                        }
                        if (myLoopbackSessionId > 0 && sessionId == myLoopbackSessionId) {
                            continue;
                        }

                        int src = cfg.getClientAudioSource();
                        if (src == MediaRecorder.AudioSource.REMOTE_SUBMIX) {
                            continue;
                        }

                        int uid = extractConfigClientUid(cfg);
                        if (uid == Process.myUid() || uid == 1041) {
                            continue;
                        }
                        if (resolvedTargetUid > 0 && uid == resolvedTargetUid) {
                            continue;
                        }

                        String pkg = extractConfigClientPackage(cfg);
                        if ((pkg == null || pkg.isEmpty()) && uid > 0) {
                            pkg = resolveUidPackage(systemContext, uid);
                        }
                        if (shellPackage.equals(pkg) && uid <= 0) continue;
                        if (targetPackage.equals(pkg)) continue;

                        int sr = 0;
                        try {
                            if (cfg.getFormat() != null) sr = cfg.getFormat().getSampleRate();
                        } catch (Throwable ignored) {
                        }

                        info.detected = true;
                        info.uid = uid;
                        info.pkg = pkg != null ? pkg : "";
                        info.sourceCode = src;
                        info.sourceName = audioSourceLabel(src);
                        info.sampleRate = sr;

                        boolean matchesManual = manualTargetPkg != null && !manualTargetPkg.isEmpty()
                                && (info.pkg.equalsIgnoreCase(manualTargetPkg) || (manualTargetUid > 0 && uid == manualTargetUid));
                        if (matchesManual || isCodmPackage(info.pkg) || src == MediaRecorder.AudioSource.VOICE_COMMUNICATION) {
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        if (!info.detected && (currentMode == AudioManager.MODE_IN_COMMUNICATION
                || currentMode == AudioManager.MODE_IN_CALL)) {
            info.detected = true;
            info.sourceName = currentMode == AudioManager.MODE_IN_CALL ? "VOICE_CALL" : "VOICE_COMMUNICATION";
        }

        if (info.detected && (info.pkg.isEmpty() || info.uid <= 0)) {
            long now = System.currentTimeMillis();
            if (forceRefreshDumpsys || now - lastDumpsysCheckMs > 1600L) {
                lastDumpsysCheckMs = now;
                probeActiveMicClientViaDumpsys(systemContext, targetPackage, shellPackage, resolvedTargetUid);
            }
            if (info.pkg.isEmpty() && cachedDumpsysPkg != null && !cachedDumpsysPkg.isEmpty()) {
                info.pkg = cachedDumpsysPkg;
            } else if (info.pkg.isEmpty() && cachedDumpsysCommPkg != null && !cachedDumpsysCommPkg.isEmpty()) {
                info.pkg = cachedDumpsysCommPkg;
            }
            if (info.uid <= 0 && cachedDumpsysUid > 0) {
                info.uid = cachedDumpsysUid;
            }
        } else if (!info.detected) {
            cachedDumpsysPkg = "";
            cachedDumpsysUid = -1;
            cachedDumpsysCommPkg = "";
        }

        if (info.detected && !info.pkg.isEmpty()) {
            info.label = resolveFriendlyAppLabel(systemContext, info.pkg);
        } else if (manualOverride && manualTargetPkg != null && !manualTargetPkg.isEmpty()) {
            info.pkg = manualTargetPkg;
            info.label = (manualTargetLabel != null && !manualTargetLabel.isEmpty())
                    ? manualTargetLabel
                    : resolveFriendlyAppLabel(systemContext, manualTargetPkg);
            info.uid = manualTargetUid;
            if (info.sourceName.isEmpty()) info.sourceName = "MANUAL_LOCK";
        }
        return info;
    }

    PlaybackProbeResult probePlaybackOutputs(AudioManager audioManager) {
        PlaybackProbeResult res = new PlaybackProbeResult();
        if (audioManager == null) return res;
        try {
            res.musicStreamActive = audioManager.isMusicActive();
        } catch (Throwable ignored) {
        }
        int mediaPlayers = 0;
        int gamePlayers = 0;
        int voicePlayers = 0;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                List<AudioPlaybackConfiguration> list = audioManager.getActivePlaybackConfigurations();
                if (list != null) {
                    res.activeCount = list.size();
                    for (AudioPlaybackConfiguration cfg : list) {
                        if (cfg == null) continue;
                        AudioAttributes attr = cfg.getAudioAttributes();
                        if (attr == null) continue;
                        int usage = attr.getUsage();
                        if (usage == AudioAttributes.USAGE_MEDIA) {
                            mediaPlayers++;
                        } else if (usage == AudioAttributes.USAGE_GAME) {
                            gamePlayers++;
                            res.gameOrVoiceOutputActive = true;
                        } else if (usage == AudioAttributes.USAGE_VOICE_COMMUNICATION
                                || usage == AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING) {
                            voicePlayers++;
                            res.gameOrVoiceOutputActive = true;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        res.summary = String.format(Locale.US, "players=%d(media=%d,game=%d,voip=%d)%s",
                res.activeCount, mediaPlayers, gamePlayers, voicePlayers,
                res.musicStreamActive ? ", musicActive=true" : "");
        return res;
    }

    String buildOutputHealthLabel(
            boolean enabled,
            boolean policyActive,
            boolean keepaliveSilence,
            float liveMusicRms,
            float liveMicRms,
            float liveOutPeak,
            PlaybackProbeResult playback,
            int sampleRateHz
    ) {
        boolean signalPresent = liveMusicRms > 0.002f || liveMicRms > 0.002f || liveOutPeak > 0.006f;
        String srTag = sampleRateHz > 0 ? (" · " + (sampleRateHz / 1000) + " kHz") : "";
        if (policyActive) {
            if (signalPresent) {
                return "LIVE OUTPUT ACTIVE" + srTag;
            }
            if (keepaliveSilence) {
                return "KEEPALIVE SILENCE (PAUSED)" + srTag;
            }
            return "NO SIGNAL (IDLE)" + srTag;
        }
        if (playback != null && (playback.musicStreamActive || playback.activeCount > 0)) {
            return enabled ? "STANDBY (LOCAL AUDIO ACTIVE)" : "LOCAL PLAYBACK ONLY";
        }
        return enabled ? "ARMED · IDLE" : "IDLE / NO OUTPUT";
    }

    int resolvePackageUid(Context systemContext, String packageName) {
        if (packageName == null || packageName.isEmpty()) return -1;
        if (systemContext != null) {
            try {
                PackageManager pm = systemContext.getPackageManager();
                if (pm != null) {
                    return pm.getPackageUid(packageName, 0);
                }
            } catch (Throwable ignored) {
            }
        }
        java.lang.Process proc = null;
        try {
            proc = new ProcessBuilder("cmd", "package", "list", "packages", "-U", packageName).start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.contains("package:" + packageName) && line.contains("uid:")) {
                        int idx = line.indexOf("uid:");
                        String tail = line.substring(idx + 4).trim().split("\\s+")[0];
                        return Integer.parseInt(tail);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (proc != null) proc.destroy();
        }
        return -1;
    }

    String resolveUidPackage(Context systemContext, int uid) {
        if (uid <= 0 || systemContext == null) return "";
        try {
            PackageManager pm = systemContext.getPackageManager();
            if (pm != null) {
                String[] pkgs = pm.getPackagesForUid(uid);
                if (pkgs != null && pkgs.length > 0 && pkgs[0] != null) {
                    return pkgs[0];
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    String resolveFriendlyAppLabel(Context systemContext, String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        String lower = pkg.toLowerCase(Locale.US);
        for (String codm : CODM_PACKAGES) {
            if (lower.startsWith(codm)) return "Call of Duty: Mobile";
        }
        if (systemContext != null) {
            try {
                PackageManager pm = systemContext.getPackageManager();
                ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                CharSequence cs = pm.getApplicationLabel(info);
                if (cs != null && cs.length() > 0) return cs.toString();
            } catch (Throwable ignored) {
            }
        }
        return pkg;
    }

    String probeCommunicationDeviceDesc(AudioManager audioManager) {
        try {
            if (audioManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                AudioDeviceInfo comm = audioManager.getCommunicationDevice();
                if (comm != null) {
                    int[] rates = comm.getSampleRates();
                    return (comm.getProductName() != null ? comm.getProductName().toString() : "CommDev")
                            + "(type=" + comm.getType()
                            + (rates != null && rates.length > 0 ? ", rates=" + Arrays.toString(rates) : "")
                            + ")";
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    String probeShellRecordAudioAppOp(String shellPackage) {
        java.lang.Process p = null;
        try {
            p = new ProcessBuilder("cmd", "appops", "get", shellPackage, "RECORD_AUDIO").start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = br.readLine();
                if (line != null) return line.trim();
            }
        } catch (Throwable ignored) {
        } finally {
            if (p != null) p.destroy();
        }
        return "";
    }

    JSONObject getAudioDevicesJson(AudioManager audioManager) {
        JSONObject obj = new JSONObject();
        try {
            JSONArray arr = new JSONArray();
            if (audioManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                for (AudioDeviceInfo dev : audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                    JSONObject d = new JSONObject();
                    d.put("id", dev.getId());
                    d.put("name", dev.getProductName() != null ? dev.getProductName().toString() : "AudioInput");
                    d.put("type", dev.getType());
                    arr.put(d);
                }
            }
            obj.put("ok", true);
            obj.put("devices", arr);
        } catch (Throwable ignored) {
        }
        return obj;
    }

    JSONObject getInstalledTargetPackagesJson(Context systemContext, String targetPackage) {
        JSONObject obj = new JSONObject();
        try {
            JSONArray arr = new JSONArray();
            if (systemContext != null) {
                PackageManager pm = systemContext.getPackageManager();
                List<ApplicationInfo> apps = pm.getInstalledApplications(0);
                Collections.sort(apps, (a, b) -> {
                    String la = String.valueOf(pm.getApplicationLabel(a));
                    String lb = String.valueOf(pm.getApplicationLabel(b));
                    return la.compareToIgnoreCase(lb);
                });
                for (ApplicationInfo app : apps) {
                    if ((app.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && (app.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) {
                        if (!isCodmPackage(app.packageName)) continue;
                    }
                    if (targetPackage.equals(app.packageName)) continue;
                    JSONObject item = new JSONObject();
                    item.put("pkg", app.packageName);
                    item.put("label", String.valueOf(pm.getApplicationLabel(app)));
                    item.put("uid", app.uid);
                    item.put("is_game", Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && app.category == ApplicationInfo.CATEGORY_GAME);
                    arr.put(item);
                    if (arr.length() >= 180) break;
                }
            }
            obj.put("ok", true);
            obj.put("packages", arr);
        } catch (Throwable ignored) {
        }
        return obj;
    }

    private void probeActiveMicClientViaDumpsys(Context systemContext, String targetPackage, String shellPackage, int resolvedTargetUid) {
        java.lang.Process proc = null;
        try {
            proc = new ProcessBuilder("dumpsys", "audio").start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                String line;
                String bestPkg = "";
                int bestUid = -1;
                String commPkg = "";
                boolean inRecSection = false;
                while ((line = br.readLine()) != null) {
                    if (line.contains("setMode(MODE_IN_COMMUNICATION)") && line.contains("package=")) {
                        int pIdx = line.indexOf("package=");
                        String sub = line.substring(pIdx + 8).trim();
                        String cand = sub.split("[\\s,;)]+")[0];
                        if (!cand.isEmpty() && !targetPackage.equals(cand) && !shellPackage.equals(cand)) {
                            commPkg = cand;
                        }
                    }
                    if (line.contains("AudioRecordingConfiguration") || line.contains("RecordingActivityMonitor") || line.contains("rec clients")) {
                        inRecSection = true;
                        continue;
                    }
                    if (inRecSection && line.trim().isEmpty()) {
                        inRecSection = false;
                    }
                    if (inRecSection || line.contains("source:VOICE_COMMUNICATION") || line.contains("source:MIC")) {
                        if (line.contains(targetPackage) || line.contains(shellPackage)) continue;
                        int pkgIdx = line.indexOf("pkg:");
                        if (pkgIdx < 0) pkgIdx = line.indexOf("package:");
                        if (pkgIdx >= 0) {
                            String sub = line.substring(line.indexOf(':', pkgIdx) + 1).trim();
                            String candidate = sub.split("[\\s,;)]+")[0];
                            if (!candidate.isEmpty() && !targetPackage.equals(candidate) && !shellPackage.equals(candidate)) {
                                bestPkg = candidate;
                            }
                        }
                        int uidIdx = line.indexOf("uid:");
                        if (uidIdx >= 0) {
                            String sub = line.substring(uidIdx + 4).trim();
                            String uidStr = sub.split("[^0-9]+")[0];
                            if (!uidStr.isEmpty()) {
                                int u = Integer.parseInt(uidStr);
                                if (u != Process.myUid() && u != resolvedTargetUid && u != 1041) {
                                    bestUid = u;
                                    if (bestPkg.isEmpty()) bestPkg = resolveUidPackage(systemContext, u);
                                }
                            }
                        }
                        if (isCodmPackage(bestPkg)) break;
                    }
                }
                cachedDumpsysPkg = bestPkg;
                cachedDumpsysUid = bestUid;
                cachedDumpsysCommPkg = commPkg;
            }
        } catch (Throwable ignored) {
        } finally {
            if (proc != null) proc.destroy();
        }
    }

    private int extractConfigClientUid(AudioRecordingConfiguration cfg) {
        try {
            Method m = AudioRecordingConfiguration.class.getDeclaredMethod("getClientUid");
            Object val = m.invoke(cfg);
            if (val instanceof Integer) return (Integer) val;
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private String extractConfigClientPackage(AudioRecordingConfiguration cfg) {
        try {
            Method m = AudioRecordingConfiguration.class.getDeclaredMethod("getClientPackageName");
            Object val = m.invoke(cfg);
            if (val != null) return val.toString();
        } catch (Throwable ignored) {
        }
        return "";
    }

    static boolean isCodmPackage(String pkg) {
        if (pkg == null) return false;
        String lower = pkg.toLowerCase(Locale.US);
        for (String p : CODM_PACKAGES) {
            if (lower.startsWith(p)) return true;
        }
        return false;
    }

    static String audioSourceLabel(int src) {
        switch (src) {
            case MediaRecorder.AudioSource.DEFAULT: return "DEFAULT";
            case MediaRecorder.AudioSource.MIC: return "MIC";
            case MediaRecorder.AudioSource.VOICE_UPLINK: return "VOICE_UPLINK";
            case MediaRecorder.AudioSource.VOICE_DOWNLINK: return "VOICE_DOWNLINK";
            case MediaRecorder.AudioSource.VOICE_CALL: return "VOICE_CALL";
            case MediaRecorder.AudioSource.CAMCORDER: return "CAMCORDER";
            case MediaRecorder.AudioSource.VOICE_RECOGNITION: return "VOICE_RECOGNITION";
            case MediaRecorder.AudioSource.VOICE_COMMUNICATION: return "VOICE_COMMUNICATION";
            case MediaRecorder.AudioSource.REMOTE_SUBMIX: return "REMOTE_SUBMIX";
            case 9: return "UNPROCESSED";
            case 10: return "VOICE_PERFORMANCE";
            default: return "SRC_" + src;
        }
    }

    static String audioModeLabel(int mode) {
        switch (mode) {
            case AudioManager.MODE_NORMAL: return "NORMAL";
            case AudioManager.MODE_RINGTONE: return "RINGTONE";
            case AudioManager.MODE_IN_CALL: return "IN_CALL";
            case AudioManager.MODE_IN_COMMUNICATION: return "IN_COMMUNICATION";
            case 4: return "CALL_SCREENING";
            default: return "MODE_" + mode;
        }
    }
}
