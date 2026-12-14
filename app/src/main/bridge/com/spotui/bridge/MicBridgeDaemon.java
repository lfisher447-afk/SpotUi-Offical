package com.spotui.bridge;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Privileged Android AudioPolicy loopback + microphone stream injection daemon.
 * Executed via app_process under UID 2000 (fOxygen / AxManager / ADB / Shizuku shell) or UID 0 (root):
 *   CLASSPATH="$MODDIR/bridge.dex" app_process /system/bin com.spotui.bridge.MicBridgeDaemon "$MODDIR"
 *
 * v2.0 Features:
 * - On-demand auto-activation ("auto_on_mic"): stays in zero-lock standby until an external app
 *   (e.g. Call of Duty: Mobile or VoIP apps) requests or opens the microphone, then dynamically
 *   registers AudioPolicy loopback + mic injection and releases cleanly when mic closes.
 * - CODM / Game / VoIP targeting ("any", "codm", "comms").
 * - Independent Music Gain + Voice Mic Gain + Adaptive Voice Ducking + Soft-Knee Limiter so players
 *   can talk clearly and play music simultaneously in CODM squad voice chat.
 */
public final class MicBridgeDaemon {

    private static final String TARGET_PACKAGE = "com.music.spotui";
    private static final String SHELL_PACKAGE = "com.android.shell";
    private static final int IPC_PORT = 8765;
    private static final int MAX_LOG_RING = 150;
    private static final long MIC_IDLE_RELEASE_MS = 1800L;

    // Known Call of Duty Mobile packages across regions
    private static final String[] CODM_PACKAGES = new String[]{
            "com.activision.callofduty.shooter",
            "com.activision.callofduty.warzone",
            "com.garena.game.codm",
            "com.vng.codmvn",
            "com.tencent.tmgp.kr.codm",
            "com.tencent.tmgp.cod",
            "com.activision.callofduty"
    };

    // Known competitive shooter / squad voice game prefixes
    private static final String[] GAME_VOICE_HINTS = new String[]{
            "callofduty", "codm", "com.activision.", "com.garena.",
            "com.tencent.ig", "com.tencent.tmgp", "com.pubg.", "com.krafton.",
            "com.dts.freefire", "com.mobile.legends", "com.riotgames.",
            "com.proximabeta.", "com.levelinfinite.", "com.netease.",
            "com.epicgames.", "com.roblox.", "com.supercell.", "arenabreakout", "deltaforce"
    };

    // Hidden AOSP AudioMixingRule / AudioMix / AudioAttributes constants
    private static final int RULE_MATCH_ATTRIBUTE_USAGE = 0x1;
    private static final int RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET = 0x2;
    private static final int RULE_MATCH_UID = 0x4;
    private static final int MIX_ROLE_PLAYERS = 0;
    private static final int MIX_ROLE_INJECTOR = 1;
    private static final int ROUTE_FLAG_RENDER = 0x1;
    private static final int ROUTE_FLAG_LOOP_BACK = 0x2;
    private static final int USAGE_VIRTUAL_SOURCE_VALUE = 15;

    private final File modDir;
    private final File stateFile;
    private final File liveStatusFile;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicBoolean audioStartRequested = new AtomicBoolean(false);
    private final Deque<String> logRing = new ArrayDeque<>(MAX_LOG_RING);
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private final Object micWatchLock = new Object();

    // Persisted configuration (state.json)
    private volatile boolean enabled = false;
    private volatile boolean autoOnMic = true;
    private volatile String targetMode = "any"; // "any" | "codm" | "comms"
    private volatile float gain = 0.55f;
    private volatile float micGain = 1.25f;
    private volatile boolean mixRealMic = true;
    private volatile boolean duckOnVoice = true;
    private volatile String preset = "codm";
    private volatile long lastStateModified = -1L;

    // Live runtime telemetry
    private volatile boolean policyActive = false;
    private volatile int resolvedTargetUid = -1;
    private volatile int activeSampleRate = 0;
    private volatile int activeCaptureChannels = 1;
    private volatile int activeInjectChannels = 1;
    private volatile String lastError = "";

    private volatile boolean externalMicActive = false;
    private volatile String activeMicPkg = "";
    private volatile String activeMicLabel = "";
    private volatile int activeMicUid = -1;
    private volatile String activeMicSource = "";
    private volatile int currentAudioMode = AudioManager.MODE_NORMAL;
    private volatile long lastExternalMicSeenMs = 0L;
    private volatile long lastDumpsysCheckMs = 0L;
    private volatile String cachedDumpsysPkg = "";
    private volatile int cachedDumpsysUid = -1;

    // Cached fast-path AudioPolicy config after first success on this device
    private volatile WorkingPolicyConfig lastWorkingConfig = null;

    private Context systemContext;
    private Context policyContext;
    private AudioManager audioManager;
    private Object audioRecordingCallback;

    private Object activeCapturePolicy;
    private Object activeInjectPolicy;
    private AudioRecord loopbackSink;
    private AudioTrack injectTrack;
    private AudioRecord realMicRecord;
    private Thread audioPumpThread;

    private volatile int myLoopbackSessionId = -1;
    private volatile int myRealMicSessionId = -1;

    private static final class WorkingPolicyConfig {
        final boolean directFallback;
        final boolean directInjectFirst;
        final int sampleRate;
        final int capMask;
        final int injMask;
        final boolean matchTargetUid;
        final boolean dualRender;
        final boolean excludeSelf;
        final boolean splitPolicies;

        WorkingPolicyConfig(boolean directFallback, boolean directInjectFirst, int sampleRate,
                            int capMask, int injMask, boolean matchTargetUid,
                            boolean dualRender, boolean excludeSelf, boolean splitPolicies) {
            this.directFallback = directFallback;
            this.directInjectFirst = directInjectFirst;
            this.sampleRate = sampleRate;
            this.capMask = capMask;
            this.injMask = injMask;
            this.matchTargetUid = matchTargetUid;
            this.dualRender = dualRender;
            this.excludeSelf = excludeSelf;
            this.splitPolicies = splitPolicies;
        }
    }

    private static final class MicConsumerInfo {
        boolean detected = false;
        int uid = -1;
        String pkg = "";
        String label = "";
        String sourceName = "";
        int sourceCode = -1;
        int sampleRate = 0;
        boolean matchesTarget = false;
    }

    /**
     * Wraps system/package Context with an explicit UID-matched AttributionSource & opPackageName
     * so Android 12-16 (API 31-36) AudioRecord/AudioTrack/AudioPolicy checks accept UID 2000 (com.android.shell).
     */
    private static final class ShellContextWrapper extends ContextWrapper {
        private final String effectivePkg;
        private final AttributionSource attributionSource;

        ShellContextWrapper(Context base, String effectivePkg) {
            super(base);
            this.effectivePkg = effectivePkg;
            AttributionSource src = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    src = new AttributionSource.Builder(Process.myUid())
                            .setPackageName(effectivePkg)
                            .build();
                } catch (Throwable ignored) {
                }
            }
            this.attributionSource = src;
        }

        @Override
        public String getPackageName() {
            return effectivePkg;
        }

        @Override
        public String getOpPackageName() {
            return effectivePkg;
        }

        @Override
        public String getAttributionTag() {
            return null;
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public AttributionSource getAttributionSource() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && attributionSource != null) {
                return attributionSource;
            }
            return super.getAttributionSource();
        }
    }

    private static final class ShellApplication extends Application {
        ShellApplication(Context base) {
            attachBaseContext(base);
        }

        @Override
        public Context getApplicationContext() {
            return getBaseContext();
        }
    }

    public static void main(String[] args) {
        String dirPath = (args != null && args.length > 0 && args[0] != null && !args[0].isEmpty())
                ? args[0]
                : ".";
        MicBridgeDaemon daemon = new MicBridgeDaemon(new File(dirPath));
        daemon.run();
    }

    private MicBridgeDaemon(File modDir) {
        this.modDir = modDir;
        File cfgDir = new File(modDir, "config");
        if (!cfgDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            cfgDir.mkdirs();
        }
        this.stateFile = new File(cfgDir, "state.json");
        this.liveStatusFile = new File(cfgDir, "live_status.json");
    }

    private void run() {
        log("MicBridgeDaemon v2.0 starting (PID=" + Process.myPid() + ", UID=" + Process.myUid()
                + ", SDK=" + Build.VERSION.SDK_INT + ", MODDIR=" + modDir.getAbsolutePath() + ")");

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log("Shutdown signal received; stopping audio bridge.");
            running.set(false);
            stopAudioPipeline();
        }, "MicBridgeShutdown"));

        bypassHiddenApiRestrictions();
        initContextAndAudioManager();
        loadOrCreateStateFile();
        registerAudioRecordingObserver();

        Thread ipcThread = new Thread(this::runIpcServer, "MicBridgeIPC");
        ipcThread.setDaemon(false);
        ipcThread.start();

        Thread watcherThread = new Thread(this::runStateAndMicWatcher, "MicBridgeWatcher");
        watcherThread.setDaemon(true);
        watcherThread.start();

        evaluateMicAndSyncPipeline(true);
        writeLiveStatusSnapshot();

        long lastStatusWriteMs = 0L;
        while (running.get()) {
            try {
                Thread.sleep(500L);
                long now = System.currentTimeMillis();
                if (now - lastStatusWriteMs >= 1500L) {
                    writeLiveStatusSnapshot();
                    lastStatusWriteMs = now;
                }
            } catch (InterruptedException ignored) {
                if (!running.get()) break;
            }
        }
        unregisterAudioRecordingObserver();
        stopAudioPipeline();
        writeLiveStatusSnapshot();
        log("MicBridgeDaemon exited cleanly.");
    }

    private void bypassHiddenApiRestrictions() {
        try {
            Class<?> vmRuntimeClass = Class.forName("dalvik.system.VMRuntime");
            Method getRuntime = vmRuntimeClass.getDeclaredMethod("getRuntime");
            Object runtime = getRuntime.invoke(null);
            Method setExemptions = vmRuntimeClass.getDeclaredMethod("setHiddenApiExemptions", String[].class);
            setExemptions.invoke(runtime, new Object[]{new String[]{"L"}});
            log("Hidden API exemptions applied (\"L\").");
        } catch (Throwable t) {
            lastError = "Hidden API bypass warning: " + rootCauseMessage(t);
            log(lastError);
        }
    }

    @SuppressLint("PrivateApi")
    private void initContextAndAudioManager() {
        try {
            if (Looper.getMainLooper() == null) {
                Looper.prepareMainLooper();
            }
        } catch (Throwable ignored) {
        }

        Class<?> atClass = null;
        Object at = null;
        try {
            atClass = Class.forName("android.app.ActivityThread");
            try {
                Method systemMain = atClass.getDeclaredMethod("systemMain");
                at = systemMain.invoke(null);
            } catch (Throwable ignored) {
            }
            if (at == null) {
                try {
                    Method curAt = atClass.getDeclaredMethod("currentActivityThread");
                    at = curAt.invoke(null);
                } catch (Throwable ignored) {
                }
            }
            if (at != null) {
                Method getSysCtx = atClass.getDeclaredMethod("getSystemContext");
                systemContext = (Context) getSysCtx.invoke(at);
            }
        } catch (Throwable t) {
            lastError = "ActivityThread context init error: " + rootCauseMessage(t);
            log(lastError);
        }

        if (systemContext != null) {
            policyContext = buildPrivilegedAudioContext(systemContext);
            bindShellIdentityToActivityThread(atClass, at, policyContext);
            audioManager = (AudioManager) policyContext.getSystemService(Context.AUDIO_SERVICE);
            if (audioManager == null) {
                audioManager = (AudioManager) systemContext.getSystemService(Context.AUDIO_SERVICE);
            }
            resolvedTargetUid = resolvePackageUid(TARGET_PACKAGE);
            log("Context initialized: pkg=" + policyContext.getPackageName()
                    + ", opPkg=" + policyContext.getOpPackageName()
                    + ", AudioManager=" + (audioManager != null)
                    + ", " + TARGET_PACKAGE + " UID=" + resolvedTargetUid);
        } else {
            lastError = "FATAL: Failed to acquire Android Context under UID " + Process.myUid();
            log(lastError);
        }
    }

    @SuppressLint("PrivateApi")
    private void bindShellIdentityToActivityThread(Class<?> atClass, Object at, Context shellCtx) {
        if (atClass == null || at == null || shellCtx == null || Process.myUid() == 0) return;
        try {
            Field initAppField = atClass.getDeclaredField("mInitialApplication");
            initAppField.setAccessible(true);
            if (initAppField.get(at) == null) {
                initAppField.set(at, new ShellApplication(shellCtx));
            }
        } catch (Throwable t) {
            log("ActivityThread.mInitialApplication bind warning: " + rootCauseMessage(t));
        }

        try {
            Field boundAppField = atClass.getDeclaredField("mBoundApplication");
            boundAppField.setAccessible(true);
            if (boundAppField.get(at) == null) {
                ApplicationInfo shellInfo = null;
                try {
                    shellInfo = systemContext.getPackageManager().getApplicationInfo(SHELL_PACKAGE, 0);
                } catch (Throwable ignored) {
                }
                if (shellInfo == null) {
                    shellInfo = new ApplicationInfo();
                    shellInfo.packageName = SHELL_PACKAGE;
                    shellInfo.uid = Process.myUid();
                }
                Class<?> bindDataClass = Class.forName("android.app.ActivityThread$AppBindData");
                Constructor<?> ctor = bindDataClass.getDeclaredConstructor();
                ctor.setAccessible(true);
                Object bindData = ctor.newInstance();

                Field appInfoField = bindDataClass.getDeclaredField("appInfo");
                appInfoField.setAccessible(true);
                appInfoField.set(bindData, shellInfo);

                Field procNameField = bindDataClass.getDeclaredField("processName");
                procNameField.setAccessible(true);
                procNameField.set(bindData, SHELL_PACKAGE);

                boundAppField.set(at, bindData);
            }
        } catch (Throwable t) {
            log("ActivityThread.mBoundApplication bind warning: " + rootCauseMessage(t));
        }
    }

    private Context buildPrivilegedAudioContext(Context baseSystemContext) {
        String effectivePkg = (Process.myUid() == 0) ? "android" : SHELL_PACKAGE;
        Context base = baseSystemContext;
        if (Process.myUid() != 0) {
            try {
                Context shellPkgCtx = baseSystemContext.createPackageContext(
                        SHELL_PACKAGE,
                        Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY
                );
                if (shellPkgCtx != null) {
                    base = shellPkgCtx;
                }
            } catch (Throwable t1) {
                try {
                    Context shellPkgCtx = baseSystemContext.createPackageContext(
                            SHELL_PACKAGE,
                            Context.CONTEXT_IGNORE_SECURITY
                    );
                    if (shellPkgCtx != null) {
                        base = shellPkgCtx;
                    }
                } catch (Throwable t2) {
                    log("createPackageContext(com.android.shell) fallback: " + rootCauseMessage(t2));
                }
            }
        }
        return new ShellContextWrapper(base, effectivePkg);
    }

    private void registerAudioRecordingObserver() {
        if (audioManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        try {
            AudioManager.AudioRecordingCallback cb = new AudioManager.AudioRecordingCallback() {
                @Override
                public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                    synchronized (micWatchLock) {
                        micWatchLock.notifyAll();
                    }
                }
            };
            Handler h = Looper.getMainLooper() != null ? new Handler(Looper.getMainLooper()) : null;
            audioManager.registerAudioRecordingCallback(cb, h);
            audioRecordingCallback = cb;
            log("Registered AudioRecordingCallback for zero-latency CODM/mic trigger detection.");
        } catch (Throwable t) {
            log("AudioRecordingCallback registration skipped (polling fallback active): " + rootCauseMessage(t));
        }
    }

    private void unregisterAudioRecordingObserver() {
        if (audioManager != null && audioRecordingCallback instanceof AudioManager.AudioRecordingCallback
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                audioManager.unregisterAudioRecordingCallback((AudioManager.AudioRecordingCallback) audioRecordingCallback);
            } catch (Throwable ignored) {
            }
        }
        audioRecordingCallback = null;
    }

    private int resolvePackageUid(String packageName) {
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

    private String resolveUidPackage(int uid) {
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

    private String resolveFriendlyAppLabel(String pkg) {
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

    private static String normalizeTargetMode(String raw) {
        if (raw == null) return "any";
        String m = raw.trim().toLowerCase(Locale.US);
        if ("codm".equals(m) || "comms".equals(m) || "any".equals(m)) return m;
        return "any";
    }

    private synchronized void loadOrCreateStateFile() {
        try {
            if (!stateFile.exists()) {
                saveStateFile();
                return;
            }
            byte[] data;
            try (FileInputStream fis = new FileInputStream(stateFile)) {
                data = new byte[(int) Math.min(stateFile.length(), 32768)];
                int read = fis.read(data);
                if (read <= 0) return;
                String raw = new String(data, 0, read, StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(raw);
                enabled = json.optBoolean("enabled", false);
                autoOnMic = json.optBoolean("auto_on_mic", true);
                targetMode = normalizeTargetMode(json.optString("target_mode", "any"));
                gain = (float) Math.max(0.0, Math.min(1.0, json.optDouble("gain", 0.55)));
                micGain = (float) Math.max(0.0, Math.min(2.0, json.optDouble("mic_gain", 1.25)));
                mixRealMic = json.optBoolean("mix_mic", true);
                duckOnVoice = json.optBoolean("duck_on_voice", true);
                preset = json.optString("preset", "codm");
                lastStateModified = stateFile.lastModified();
            }
        } catch (Throwable t) {
            log("State read warning: " + t.getMessage());
        }
    }

    private synchronized void saveStateFile() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("enabled", enabled);
            obj.put("auto_on_mic", autoOnMic);
            obj.put("target_mode", targetMode);
            obj.put("gain", Math.round(gain * 100.0) / 100.0);
            obj.put("mic_gain", Math.round(micGain * 100.0) / 100.0);
            obj.put("mix_mic", mixRealMic);
            obj.put("duck_on_voice", duckOnVoice);
            obj.put("preset", preset == null ? "custom" : preset);
            obj.put("updated_at", System.currentTimeMillis() / 1000L);
            try (OutputStreamWriter osw = new OutputStreamWriter(new FileOutputStream(stateFile, false), StandardCharsets.UTF_8)) {
                osw.write(obj.toString());
                osw.write('\n');
            }
            //noinspection ResultOfMethodCallIgnored
            stateFile.setReadable(true, false);
            //noinspection ResultOfMethodCallIgnored
            stateFile.setWritable(true, false);
            lastStateModified = stateFile.lastModified();
        } catch (Throwable t) {
            log("State write warning: " + t.getMessage());
        }
    }

    private synchronized void writeLiveStatusSnapshot() {
        try {
            String json = buildStatusJson().toString() + "\n";
            try (OutputStreamWriter osw = new OutputStreamWriter(new FileOutputStream(liveStatusFile, false), StandardCharsets.UTF_8)) {
                osw.write(json);
            }
            //noinspection ResultOfMethodCallIgnored
            liveStatusFile.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    private void runStateAndMicWatcher() {
        while (running.get()) {
            try {
                synchronized (micWatchLock) {
                    micWatchLock.wait(250L);
                }
                if (!running.get()) break;

                if (stateFile.exists()) {
                    long mod = stateFile.lastModified();
                    if (mod != lastStateModified) {
                        boolean prevEnabled = enabled;
                        boolean prevAuto = autoOnMic;
                        boolean prevMix = mixRealMic;
                        String prevTarget = targetMode;
                        loadOrCreateStateFile();
                        if (prevEnabled != enabled || prevAuto != autoOnMic
                                || prevMix != mixRealMic || !prevTarget.equals(targetMode)) {
                            log("Config updated via state.json: enabled=" + enabled
                                    + ", auto_on_mic=" + autoOnMic
                                    + ", target=" + targetMode
                                    + ", gain=" + gain
                                    + ", mic_gain=" + micGain);
                            evaluateMicAndSyncPipeline(true);
                            writeLiveStatusSnapshot();
                            continue;
                        }
                    }
                }

                if (enabled) {
                    evaluateMicAndSyncPipeline(false);
                } else if (policyActive || audioPumpThread != null) {
                    stopAudioPipeline();
                    externalMicActive = false;
                    activeMicPkg = "";
                    activeMicLabel = "";
                    activeMicUid = -1;
                    activeMicSource = "";
                    writeLiveStatusSnapshot();
                }
            } catch (InterruptedException ignored) {
                if (!running.get()) break;
            } catch (Throwable t) {
                log("Watcher error: " + t.getMessage());
            }
        }
    }

    private synchronized void evaluateMicAndSyncPipeline(boolean forceLogTransition) {
        if (!enabled) {
            externalMicActive = false;
            activeMicPkg = "";
            activeMicLabel = "";
            activeMicUid = -1;
            activeMicSource = "";
            if (policyActive || audioPumpThread != null) {
                stopAudioPipeline();
            }
            return;
        }

        MicConsumerInfo consumer = detectExternalMicConsumers();
        long now = System.currentTimeMillis();

        boolean previouslyDetected = externalMicActive;
        String prevPkg = activeMicPkg;

        if (consumer.detected) {
            lastExternalMicSeenMs = now;
            externalMicActive = true;
            activeMicUid = consumer.uid;
            activeMicPkg = consumer.pkg;
            activeMicLabel = consumer.label;
            activeMicSource = consumer.sourceName;

            if (!previouslyDetected || !activeMicPkg.equals(prevPkg)) {
                String who = !activeMicLabel.isEmpty() ? activeMicLabel + " (" + activeMicPkg + ")"
                        : (!activeMicPkg.isEmpty() ? activeMicPkg
                        : (activeMicUid > 0 ? "UID " + activeMicUid : "External App"));
                log("Mic request detected: " + who + " [src=" + activeMicSource + ", mode=" + audioModeLabel(currentAudioMode) + "]");
                writeLiveStatusSnapshot();
            }
        } else {
            boolean withinGrace = autoOnMic && previouslyDetected && (now - lastExternalMicSeenMs) < MIC_IDLE_RELEASE_MS;
            if (!withinGrace) {
                if (previouslyDetected) {
                    log("External app released microphone — returning bridge to standby.");
                }
                externalMicActive = false;
                activeMicPkg = "";
                activeMicLabel = "";
                activeMicUid = -1;
                activeMicSource = "";
                if (previouslyDetected) {
                    writeLiveStatusSnapshot();
                }
            }
        }

        boolean shouldRouteNow = enabled && (!autoOnMic || (externalMicActive && consumerMatchesMode()));
        if (shouldRouteNow) {
            if (!policyActive || audioPumpThread == null || !audioPumpThread.isAlive()) {
                startAudioPipeline();
                writeLiveStatusSnapshot();
            } else {
                if (mixRealMic && realMicRecord == null && activeSampleRate > 0) {
                    openRealMicIfPermitted(activeSampleRate);
                } else if (!mixRealMic && realMicRecord != null) {
                    closeRealMic();
                }
            }
        } else {
            if (policyActive || audioPumpThread != null) {
                log("Auto-On-Mic standby: AudioPolicy released cleanly until next mic request.");
                stopAudioPipeline();
                writeLiveStatusSnapshot();
            } else if (forceLogTransition && autoOnMic) {
                log("Bridge ARMED (Auto-On-Mic=" + targetMode + ") — waiting for CODM / app to turn on mic.");
            }
        }
    }

    private boolean consumerMatchesMode() {
        if ("any".equals(targetMode)) return true;
        String pkgLower = (activeMicPkg == null ? "" : activeMicPkg).toLowerCase(Locale.US);
        boolean isVoiceComm = "VOICE_COMMUNICATION".equals(activeMicSource)
                || currentAudioMode == AudioManager.MODE_IN_COMMUNICATION
                || currentAudioMode == AudioManager.MODE_IN_CALL;
        if ("comms".equals(targetMode)) {
            return isVoiceComm;
        }
        // "codm" mode: match CODM packages, shooter/squad game packages, or active in-game voice comms
        for (String codm : CODM_PACKAGES) {
            if (pkgLower.startsWith(codm)) return true;
        }
        for (String hint : GAME_VOICE_HINTS) {
            if (pkgLower.contains(hint)) return true;
        }
        if (pkgLower.isEmpty() && isVoiceComm) return true;
        return isVoiceComm;
    }

    private MicConsumerInfo detectExternalMicConsumers() {
        MicConsumerInfo info = new MicConsumerInfo();
        if (audioManager == null) return info;

        try {
            currentAudioMode = audioManager.getMode();
        } catch (Throwable ignored) {
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                List<AudioRecordingConfiguration> configs = audioManager.getActiveRecordingConfigurations();
                if (configs != null) {
                    for (AudioRecordingConfiguration cfg : configs) {
                        if (cfg == null) continue;
                        int sessionId = cfg.getClientAudioSessionId();
                        if ((myLoopbackSessionId > 0 && sessionId == myLoopbackSessionId)
                                || (myRealMicSessionId > 0 && sessionId == myRealMicSessionId)) {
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
                            // Never self-trigger on SpotUI itself
                            continue;
                        }

                        String pkg = extractConfigClientPackage(cfg);
                        if ((pkg == null || pkg.isEmpty()) && uid > 0) {
                            pkg = resolveUidPackage(uid);
                        }
                        if (SHELL_PACKAGE.equals(pkg) && uid <= 0) {
                            continue;
                        }
                        if (TARGET_PACKAGE.equals(pkg)) {
                            continue;
                        }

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
                        // Prioritize VOICE_COMMUNICATION / CODM if multiple exist
                        if (isCodmPackage(info.pkg) || src == MediaRecorder.AudioSource.VOICE_COMMUNICATION) {
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        // Communication mode fallback (e.g. CODM / Discord voice session active even before or during stream setup)
        if (!info.detected && (currentAudioMode == AudioManager.MODE_IN_COMMUNICATION
                || currentAudioMode == AudioManager.MODE_IN_CALL)) {
            info.detected = true;
            info.sourceName = currentAudioMode == AudioManager.MODE_IN_CALL ? "VOICE_CALL" : "VOICE_COMMUNICATION";
        }

        // If mic is detected but Android redacted client package/UID on this ROM, enrich cleanly via dumpsys audio (throttled)
        if (info.detected && (info.pkg.isEmpty() || info.uid <= 0)) {
            long now = System.currentTimeMillis();
            if (now - lastDumpsysCheckMs > 1800L) {
                lastDumpsysCheckMs = now;
                probeActiveMicClientViaDumpsys();
            }
            if (info.pkg.isEmpty() && cachedDumpsysPkg != null && !cachedDumpsysPkg.isEmpty()) {
                info.pkg = cachedDumpsysPkg;
            }
            if (info.uid <= 0 && cachedDumpsysUid > 0) {
                info.uid = cachedDumpsysUid;
            }
        } else if (!info.detected) {
            cachedDumpsysPkg = "";
            cachedDumpsysUid = -1;
        }

        if (info.detected && !info.pkg.isEmpty()) {
            info.label = resolveFriendlyAppLabel(info.pkg);
        }
        return info;
    }

    private static boolean isCodmPackage(String pkg) {
        if (pkg == null) return false;
        String lower = pkg.toLowerCase(Locale.US);
        for (String p : CODM_PACKAGES) {
            if (lower.startsWith(p)) return true;
        }
        return false;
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

    private void probeActiveMicClientViaDumpsys() {
        java.lang.Process proc = null;
        try {
            proc = new ProcessBuilder("dumpsys", "audio").start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                String line;
                String bestPkg = "";
                int bestUid = -1;
                boolean inRecSection = false;
                while ((line = br.readLine()) != null) {
                    if (line.contains("AudioRecordingConfiguration") || line.contains("RecordingActivityMonitor") || line.contains("rec clients")) {
                        inRecSection = true;
                        continue;
                    }
                    if (inRecSection && line.trim().isEmpty()) {
                        inRecSection = false;
                    }
                    if (inRecSection || line.contains("source:VOICE_COMMUNICATION") || line.contains("source:MIC")) {
                        if (line.contains(TARGET_PACKAGE) || line.contains(SHELL_PACKAGE)) continue;
                        int pkgIdx = line.indexOf("pkg:");
                        if (pkgIdx < 0) pkgIdx = line.indexOf("package:");
                        if (pkgIdx >= 0) {
                            String sub = line.substring(line.indexOf(':', pkgIdx) + 1).trim();
                            String candidate = sub.split("[\\s,;)]+")[0];
                            if (!candidate.isEmpty() && !TARGET_PACKAGE.equals(candidate) && !SHELL_PACKAGE.equals(candidate)) {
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
                                    if (bestPkg.isEmpty()) bestPkg = resolveUidPackage(u);
                                }
                            }
                        }
                        if (isCodmPackage(bestPkg)) break;
                    }
                }
                cachedDumpsysPkg = bestPkg;
                cachedDumpsysUid = bestUid;
            }
        } catch (Throwable ignored) {
        } finally {
            if (proc != null) proc.destroy();
        }
    }

    private static String audioSourceLabel(int src) {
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

    private static String audioModeLabel(int mode) {
        switch (mode) {
            case AudioManager.MODE_NORMAL: return "NORMAL";
            case AudioManager.MODE_RINGTONE: return "RINGTONE";
            case AudioManager.MODE_IN_CALL: return "IN_CALL";
            case AudioManager.MODE_IN_COMMUNICATION: return "IN_COMMUNICATION";
            case 4: return "CALL_SCREENING";
            default: return "MODE_" + mode;
        }
    }

    private static final class PipelineDiag {
        String captureOutcome = "";
        String injectOutcome = "";
        String summary = "No AudioPolicy attempt completed";
    }

    private synchronized void startAudioPipeline() {
        stopAudioPipeline();
        if (policyContext == null || audioManager == null) {
            lastError = "AudioManager unavailable in daemon context";
            log("ERROR: " + lastError);
            return;
        }
        if (resolvedTargetUid <= 0) {
            resolvedTargetUid = resolvePackageUid(TARGET_PACKAGE);
        }

        final PipelineDiag diag = new PipelineDiag();
        boolean registered = false;

        // 0) Fast path: try the exact config that succeeded previously on this Galaxy S24 / device!
        WorkingPolicyConfig cached = lastWorkingConfig;
        if (cached != null) {
            if (!cached.directFallback) {
                if (tryRegisterPipeline(cached.sampleRate, cached.capMask, cached.injMask,
                        cached.matchTargetUid, cached.dualRender, cached.excludeSelf, cached.splitPolicies, diag)) {
                    activeSampleRate = cached.sampleRate;
                    registered = true;
                }
            } else {
                if (tryDirectSubmixFallback(cached.sampleRate, cached.directInjectFirst, diag)) {
                    activeSampleRate = cached.sampleRate;
                    registered = true;
                }
            }
        }

        // Mask matrix: {captureOutMask, injectMask}
        final int[][] maskPairs = new int[][]{
                {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_IN_STEREO},
                {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_OUT_MONO},
                {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_IN_MONO},
                {AudioFormat.CHANNEL_OUT_MONO, AudioFormat.CHANNEL_OUT_MONO},
                {AudioFormat.CHANNEL_OUT_MONO, AudioFormat.CHANNEL_IN_MONO},
        };
        final int[] sampleRates = new int[]{48000, 44100, 16000};

        if (!registered) {
            outer:
            for (int rate : sampleRates) {
                boolean[][] opts = new boolean[][]{
                        {true, true, true, false},    // matchUid, dualRender, excludeSelf, combined
                        {false, true, true, false},   // all USAGE_MEDIA, dualRender, excludeSelf, combined
                        {false, true, false, true},   // split capture & inject AudioPolicies (dualRender)
                        {false, false, false, true},  // split capture & inject AudioPolicies (loopback only)
                };
                for (int[] masks : maskPairs) {
                    int capMask = masks[0];
                    int injMask = masks[1];
                    for (boolean[] opt : opts) {
                        if (opt[0] && resolvedTargetUid <= 0) continue;
                        if (tryRegisterPipeline(rate, capMask, injMask, opt[0], opt[1], opt[2], opt[3], diag)) {
                            activeSampleRate = rate;
                            lastWorkingConfig = new WorkingPolicyConfig(false, false, rate, capMask, injMask, opt[0], opt[1], opt[2], opt[3]);
                            registered = true;
                            break outer;
                        }
                    }
                }
                if (tryDirectSubmixFallback(rate, true, diag)) {
                    activeSampleRate = rate;
                    lastWorkingConfig = new WorkingPolicyConfig(true, true, rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_OUT_MONO, false, true, false, true);
                    registered = true;
                    break;
                }
                if (tryDirectSubmixFallback(rate, false, diag)) {
                    activeSampleRate = rate;
                    lastWorkingConfig = new WorkingPolicyConfig(true, false, rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_OUT_MONO, false, true, false, true);
                    registered = true;
                    break;
                }
            }
        }

        if (!registered) {
            lastError = "AudioPolicy failed under UID=" + Process.myUid()
                    + " (" + policyContext.getOpPackageName() + "): "
                    + (diag.injectOutcome.isEmpty() ? diag.summary : diag.injectOutcome);
            if (!diag.captureOutcome.isEmpty()) {
                lastError += " | capture: " + diag.captureOutcome;
            }
            log("ERROR: " + lastError);
            policyActive = false;
            return;
        }

        lastError = "";
        policyActive = true;
        audioStartRequested.set(true);

        if (mixRealMic) {
            openRealMicIfPermitted(activeSampleRate);
        }

        final int pumpRate = activeSampleRate;
        final int capCh = activeCaptureChannels;
        final int injCh = activeInjectChannels;
        audioPumpThread = new Thread(() -> runPcmPumpLoop(pumpRate, capCh, injCh), "MicBridgeAudioPump");
        audioPumpThread.setPriority(Thread.MAX_PRIORITY);
        audioPumpThread.start();
        String targetDesc = !activeMicPkg.isEmpty() ? " -> " + activeMicPkg : "";
        log("Audio bridge ACTIVE at " + activeSampleRate + " Hz (" + capCh + "ch->" + injCh + "ch"
                + ", spotuiUid=" + resolvedTargetUid + ", mix_mic=" + mixRealMic
                + ", gain=" + gain + ", mic_gain=" + micGain + targetDesc + ")");
    }

    private boolean tryRegisterPipeline(
            int sampleRate,
            int captureOutMask,
            int injectMask,
            boolean matchTargetUid,
            boolean dualRenderSpeaker,
            boolean excludeSelfUid,
            boolean splitPolicies,
            PipelineDiag diag
    ) {
        Object capPolicy = null;
        Object injPolicy = null;
        AudioRecord candidateSink = null;
        AudioTrack candidateInject = null;
        String stage = "init";
        try {
            Class<?> mixingRuleClass = Class.forName("android.media.audiopolicy.AudioMixingRule");
            Class<?> mixingRuleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder");
            Class<?> audioMixClass = Class.forName("android.media.audiopolicy.AudioMix");
            Class<?> audioMixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix$Builder");
            Class<?> audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy");
            Class<?> audioPolicyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy$Builder");

            stage = "buildCaptureMix";
            Object captureMix = buildCaptureMix(
                    mixingRuleClass, mixingRuleBuilderClass, audioMixBuilderClass,
                    sampleRate, captureOutMask, matchTargetUid, dualRenderSpeaker
            );

            stage = "buildInjectMix";
            Object injectMix = buildInjectMix(
                    mixingRuleClass, mixingRuleBuilderClass, audioMixBuilderClass,
                    sampleRate, injectMask, true, true, excludeSelfUid
            );

            Constructor<?> policyCtor = audioPolicyBuilderClass.getDeclaredConstructor(Context.class);
            Method addMix = audioPolicyBuilderClass.getDeclaredMethod("addMix", audioMixClass);
            Method buildPolicy = audioPolicyBuilderClass.getDeclaredMethod("build");
            Method regMethod = AudioManager.class.getDeclaredMethod("registerAudioPolicy", audioPolicyClass);

            if (!splitPolicies) {
                stage = "registerCombinedPolicy";
                Object policyBuilder = policyCtor.newInstance(policyContext);
                invokeIfPresent(audioPolicyBuilderClass, policyBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
                addMix.invoke(policyBuilder, captureMix);
                addMix.invoke(policyBuilder, injectMix);
                capPolicy = buildPolicy.invoke(policyBuilder);

                int res = (Integer) regMethod.invoke(audioManager, capPolicy);
                if (res != 0) {
                    diag.summary = stage + " returned " + res;
                    logAttempt(sampleRate, captureOutMask, injectMask, matchTargetUid, dualRenderSpeaker, false, diag.summary);
                    return false;
                }
                injPolicy = null;

                stage = "obtainSink";
                candidateSink = obtainSink(audioPolicyClass, capPolicy, captureMix, audioMixClass, sampleRate, captureOutMask, diag);
                if (candidateSink == null) {
                    cleanupPolicies(capPolicy, null, null, null);
                    return false;
                }

                stage = "obtainInjectTrack";
                candidateInject = obtainInjectSource(audioPolicyClass, capPolicy, injectMix, audioMixClass, sampleRate, injectMask, diag);
                if (candidateInject == null) {
                    cleanupPolicies(capPolicy, null, candidateSink, null);
                    return false;
                }
            } else {
                stage = "registerCapturePolicy";
                Object capBuilder = policyCtor.newInstance(policyContext);
                invokeIfPresent(audioPolicyBuilderClass, capBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
                addMix.invoke(capBuilder, captureMix);
                capPolicy = buildPolicy.invoke(capBuilder);
                int res1 = (Integer) regMethod.invoke(audioManager, capPolicy);
                if (res1 != 0) {
                    diag.captureOutcome = stage + " returned " + res1;
                    diag.summary = diag.captureOutcome;
                    return false;
                }

                stage = "obtainSink(split)";
                candidateSink = obtainSink(audioPolicyClass, capPolicy, captureMix, audioMixClass, sampleRate, captureOutMask, diag);
                if (candidateSink == null) {
                    cleanupPolicies(capPolicy, null, null, null);
                    return false;
                }

                stage = "registerInjectPolicy";
                Object injBuilder = policyCtor.newInstance(policyContext);
                invokeIfPresent(audioPolicyBuilderClass, injBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
                addMix.invoke(injBuilder, injectMix);
                injPolicy = buildPolicy.invoke(injBuilder);
                int res2 = (Integer) regMethod.invoke(audioManager, injPolicy);
                if (res2 != 0) {
                    diag.injectOutcome = stage + " returned " + res2;
                    diag.summary = diag.injectOutcome;
                    cleanupPolicies(capPolicy, injPolicy, candidateSink, null);
                    return false;
                }

                stage = "obtainInjectTrack(split)";
                candidateInject = obtainInjectSource(audioPolicyClass, injPolicy, injectMix, audioMixClass, sampleRate, injectMask, diag);
                if (candidateInject == null) {
                    cleanupPolicies(capPolicy, injPolicy, candidateSink, null);
                    return false;
                }
            }

            stage = "startStreams";
            candidateSink.startRecording();
            candidateInject.play();

            this.activeCapturePolicy = capPolicy;
            this.activeInjectPolicy = injPolicy;
            this.loopbackSink = candidateSink;
            this.myLoopbackSessionId = candidateSink.getAudioSessionId();
            this.injectTrack = candidateInject;
            this.activeCaptureChannels = channelCountFromMask(captureOutMask);
            this.activeInjectChannels = channelCountFromMask(injectMask);
            log("Registered AudioPolicy (" + (splitPolicies ? "split" : "combined")
                    + ", rate=" + sampleRate
                    + ", capCh=" + activeCaptureChannels
                    + ", injCh=" + activeInjectChannels
                    + ", uidMatch=" + matchTargetUid
                    + ", exclSelf=" + excludeSelfUid
                    + ", dualSpeaker=" + dualRenderSpeaker + ")");
            return true;
        } catch (Throwable t) {
            String detail = "[" + stage + "] " + rootCauseMessage(t);
            diag.summary = detail;
            logAttempt(sampleRate, captureOutMask, injectMask, matchTargetUid, dualRenderSpeaker, splitPolicies, detail);
            cleanupPolicies(capPolicy, injPolicy, candidateSink, candidateInject);
            return false;
        }
    }

    private Object buildCaptureMix(
            Class<?> mixingRuleClass,
            Class<?> mixingRuleBuilderClass,
            Class<?> audioMixBuilderClass,
            int sampleRate,
            int captureOutMask,
            boolean matchTargetUid,
            boolean dualRenderSpeaker
    ) throws Exception {
        Object captureRuleBuilder = mixingRuleBuilderClass.getDeclaredConstructor().newInstance();
        invokeIfPresent(mixingRuleBuilderClass, captureRuleBuilder, "setTargetMixRole", new Class[]{int.class}, MIX_ROLE_PLAYERS);

        AudioAttributes mediaAttr = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .build();
        invokeAddMixRule(mixingRuleBuilderClass, captureRuleBuilder, RULE_MATCH_ATTRIBUTE_USAGE, mediaAttr);

        if (matchTargetUid && resolvedTargetUid > 0) {
            invokeAddMixRule(mixingRuleBuilderClass, captureRuleBuilder, RULE_MATCH_UID, resolvedTargetUid);
        }
        Object captureRule = mixingRuleBuilderClass.getDeclaredMethod("build").invoke(captureRuleBuilder);

        AudioFormat captureFormat = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(captureOutMask)
                .build();

        int captureFlags = dualRenderSpeaker ? (ROUTE_FLAG_LOOP_BACK | ROUTE_FLAG_RENDER) : ROUTE_FLAG_LOOP_BACK;
        Object captureMixBuilder = audioMixBuilderClass.getDeclaredConstructor(mixingRuleClass).newInstance(captureRule);
        audioMixBuilderClass.getDeclaredMethod("setFormat", AudioFormat.class).invoke(captureMixBuilder, captureFormat);
        audioMixBuilderClass.getDeclaredMethod("setRouteFlags", int.class).invoke(captureMixBuilder, captureFlags);
        return audioMixBuilderClass.getDeclaredMethod("build").invoke(captureMixBuilder);
    }

    private Object buildInjectMix(
            Class<?> mixingRuleClass,
            Class<?> mixingRuleBuilderClass,
            Class<?> audioMixBuilderClass,
            int sampleRate,
            int injectMask,
            boolean includeMic,
            boolean includeVoiceComm,
            boolean excludeSelfUid
    ) throws Exception {
        Object injectRuleBuilder = mixingRuleBuilderClass.getDeclaredConstructor().newInstance();
        invokeIfPresent(mixingRuleBuilderClass, injectRuleBuilder, "setTargetMixRole", new Class[]{int.class}, MIX_ROLE_INJECTOR);

        if (includeMic) {
            int[] micSources = new int[]{
                    MediaRecorder.AudioSource.DEFAULT,
                    MediaRecorder.AudioSource.MIC,
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    MediaRecorder.AudioSource.CAMCORDER,
                    MediaRecorder.AudioSource.UNPROCESSED,
                    10 // MediaRecorder.AudioSource.VOICE_PERFORMANCE (API 29+)
            };
            for (int src : micSources) {
                AudioAttributes attr = buildCaptureAttr(src);
                if (attr != null) {
                    try {
                        invokeAddMixRule(mixingRuleBuilderClass, injectRuleBuilder, RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET, attr);
                    } catch (Throwable ignored) {}
                }
            }
        }
        if (includeVoiceComm) {
            AudioAttributes vcAttr = buildCaptureAttr(MediaRecorder.AudioSource.VOICE_COMMUNICATION);
            if (vcAttr != null) {
                try {
                    invokeAddMixRule(mixingRuleBuilderClass, injectRuleBuilder, RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET, vcAttr);
                } catch (Throwable ignored) {}
            }
        }
        if (excludeSelfUid) {
            invokeIfPresent(mixingRuleBuilderClass, injectRuleBuilder, "excludeMixRule",
                    new Class[]{int.class, Object.class}, RULE_MATCH_UID, Process.myUid());
        }

        Object injectRule = mixingRuleBuilderClass.getDeclaredMethod("build").invoke(injectRuleBuilder);

        AudioFormat injectFormat = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(injectMask)
                .build();

        Object injectMixBuilder = audioMixBuilderClass.getDeclaredConstructor(mixingRuleClass).newInstance(injectRule);
        audioMixBuilderClass.getDeclaredMethod("setFormat", AudioFormat.class).invoke(injectMixBuilder, injectFormat);
        audioMixBuilderClass.getDeclaredMethod("setRouteFlags", int.class).invoke(injectMixBuilder, ROUTE_FLAG_LOOP_BACK);
        return audioMixBuilderClass.getDeclaredMethod("build").invoke(injectMixBuilder);
    }

    @SuppressLint("MissingPermission")
    private AudioRecord obtainSink(
            Class<?> audioPolicyClass,
            Object policy,
            Object captureMix,
            Class<?> audioMixClass,
            int sampleRate,
            int captureOutMask,
            PipelineDiag diag
    ) {
        String helperErr = "";
        try {
            Method createSink = audioPolicyClass.getDeclaredMethod("createAudioRecordSink", audioMixClass);
            AudioRecord rec = (AudioRecord) createSink.invoke(policy, captureMix);
            if (rec != null && rec.getState() == AudioRecord.STATE_INITIALIZED) {
                diag.captureOutcome = "OK(createAudioRecordSink)";
                return rec;
            }
            helperErr = "createAudioRecordSink uninitialized";
            if (rec != null) {
                try { rec.release(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            helperErr = rootCauseMessage(t);
        }

        String reg = getMixRegistration(captureMix);
        int inMask = (captureOutMask == AudioFormat.CHANNEL_OUT_STEREO)
                ? AudioFormat.CHANNEL_IN_STEREO
                : AudioFormat.CHANNEL_IN_MONO;
        String manualErr = "";
        for (boolean withAddr : new boolean[]{true, false}) {
            if (withAddr && (reg == null || reg.isEmpty())) continue;
            try {
                AudioRecord rec = buildManualSubmixAudioRecord(sampleRate, inMask, withAddr ? reg : null);
                if (rec != null && rec.getState() == AudioRecord.STATE_INITIALIZED) {
                    diag.captureOutcome = "OK(manualRecord, addr=" + (withAddr ? reg : "none") + ")";
                    return rec;
                }
                if (rec != null) rec.release();
            } catch (Throwable t) {
                manualErr = rootCauseMessage(t);
            }
        }

        diag.captureOutcome = helperErr + (manualErr.isEmpty() ? "" : "; manual: " + manualErr);
        return null;
    }

    private AudioTrack obtainInjectSource(
            Class<?> audioPolicyClass,
            Object policy,
            Object injectMix,
            Class<?> audioMixClass,
            int sampleRate,
            int injectMask,
            PipelineDiag diag
    ) {
        String helperErr = "";
        try {
            Method createSource = audioPolicyClass.getDeclaredMethod("createAudioTrackSource", audioMixClass);
            AudioTrack trk = (AudioTrack) createSource.invoke(policy, injectMix);
            if (trk != null && trk.getState() == AudioTrack.STATE_INITIALIZED) {
                diag.injectOutcome = "OK(createAudioTrackSource)";
                return trk;
            }
            helperErr = "createAudioTrackSource uninitialized";
            if (trk != null) {
                try { trk.release(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            helperErr = rootCauseMessage(t);
        }

        String reg = getMixRegistration(injectMix);
        int outMask = toOutChannelMask(injectMask);
        String manualErr = "";
        for (boolean useSystemUsage : new boolean[]{true, false}) {
            for (boolean withAddr : new boolean[]{true, false}) {
                if (withAddr && (reg == null || reg.isEmpty())) continue;
                try {
                    AudioTrack trk = buildManualVirtualAudioTrack(sampleRate, outMask, withAddr ? reg : null, useSystemUsage);
                    if (trk != null && trk.getState() == AudioTrack.STATE_INITIALIZED) {
                        diag.injectOutcome = "OK(manualTrack, sysUsage=" + useSystemUsage + ", addr=" + (withAddr ? reg : "none") + ")";
                        return trk;
                    }
                    if (trk != null) trk.release();
                } catch (Throwable t) {
                    manualErr = rootCauseMessage(t);
                }
            }
        }

        diag.injectOutcome = helperErr + (manualErr.isEmpty() ? "" : "; manualTrack: " + manualErr);
        return null;
    }

    @SuppressLint("MissingPermission")
    private AudioRecord buildManualSubmixAudioRecord(int sampleRate, int channelInMask, String mixReg) throws Exception {
        int minBuf = AudioRecord.getMinBufferSize(sampleRate, channelInMask, AudioFormat.ENCODING_PCM_16BIT);
        int channels = channelCountFromMask(channelInMask);
        if (minBuf <= 0) minBuf = Math.max(4096, (sampleRate / 10) * 2 * channels);

        AudioRecord.Builder recBuilder = new AudioRecord.Builder()
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelInMask)
                        .build())
                .setBufferSizeInBytes(Math.max(minBuf * 2, 8192));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && policyContext != null) {
            recBuilder.setContext(policyContext);
        }

        AudioAttributes.Builder ab = new AudioAttributes.Builder();
        boolean presetSet = false;
        try {
            Method m = AudioAttributes.Builder.class.getDeclaredMethod("setInternalCapturePreset", int.class);
            m.invoke(ab, MediaRecorder.AudioSource.REMOTE_SUBMIX);
            presetSet = true;
        } catch (Throwable ignored) {
            try {
                Method m = AudioAttributes.Builder.class.getDeclaredMethod("setCapturePreset", int.class);
                m.invoke(ab, MediaRecorder.AudioSource.REMOTE_SUBMIX);
                presetSet = true;
            } catch (Throwable ignored2) {
            }
        }
        if (mixReg != null && !mixReg.isEmpty()) {
            invokeIfPresent(AudioAttributes.Builder.class, ab, "addTag",
                    new Class[]{String.class}, "addr=" + mixReg);
        }
        if (presetSet) {
            try {
                Method setAttrMethod = AudioRecord.Builder.class.getDeclaredMethod("setAudioAttributes", AudioAttributes.class);
                setAttrMethod.invoke(recBuilder, ab.build());
            } catch (Throwable ignored) {
                recBuilder.setAudioSource(MediaRecorder.AudioSource.REMOTE_SUBMIX);
            }
        } else {
            recBuilder.setAudioSource(MediaRecorder.AudioSource.REMOTE_SUBMIX);
        }
        return recBuilder.build();
    }

    private AudioTrack buildManualVirtualAudioTrack(int sampleRate, int outChannelMask, String mixReg, boolean useSystemUsage) throws Exception {
        int minBuf = AudioTrack.getMinBufferSize(sampleRate, outChannelMask, AudioFormat.ENCODING_PCM_16BIT);
        int channels = channelCountFromMask(outChannelMask);
        if (minBuf <= 0) minBuf = Math.max(4096, (sampleRate / 10) * 2 * channels);

        int virtualUsage = USAGE_VIRTUAL_SOURCE_VALUE;
        try {
            Field f = AudioAttributes.class.getDeclaredField("USAGE_VIRTUAL_SOURCE");
            virtualUsage = f.getInt(null);
        } catch (Throwable ignored) {
        }

        AudioAttributes.Builder ab = new AudioAttributes.Builder();
        if (useSystemUsage) {
            try {
                Method setSysUsage = AudioAttributes.Builder.class.getDeclaredMethod("setSystemUsage", int.class);
                setSysUsage.invoke(ab, virtualUsage);
            } catch (Throwable t) {
                ab.setUsage(virtualUsage);
            }
        } else {
            ab.setUsage(virtualUsage);
        }
        if (mixReg != null && !mixReg.isEmpty()) {
            invokeIfPresent(AudioAttributes.Builder.class, ab, "addTag",
                    new Class[]{String.class}, "addr=" + mixReg);
        }

        AudioTrack.Builder tb = new AudioTrack.Builder()
                .setAudioAttributes(ab.build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(outChannelMask)
                        .build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(Math.max(minBuf * 2, 8192));

        invokeIfPresent(AudioTrack.Builder.class, tb, "setContext", new Class[]{Context.class}, policyContext);
        return tb.build();
    }

    private String getMixRegistration(Object audioMix) {
        if (audioMix == null) return null;
        try {
            Method m = audioMix.getClass().getDeclaredMethod("getRegistration");
            Object v = m.invoke(audioMix);
            return v != null ? v.toString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int toOutChannelMask(int mask) {
        if (mask == AudioFormat.CHANNEL_IN_STEREO || mask == AudioFormat.CHANNEL_OUT_STEREO) {
            return AudioFormat.CHANNEL_OUT_STEREO;
        }
        return AudioFormat.CHANNEL_OUT_MONO;
    }

    private static int channelCountFromMask(int mask) {
        return (mask == AudioFormat.CHANNEL_OUT_STEREO || mask == AudioFormat.CHANNEL_IN_STEREO) ? 2 : 1;
    }

    @SuppressLint("MissingPermission")
    private boolean tryDirectSubmixFallback(int sampleRate, boolean registerInjectFirst, PipelineDiag diag) {
        Object capPolicy = null;
        Object injPolicy = null;
        AudioRecord submixSink = null;
        AudioTrack candidateInject = null;
        String stage = "directSubmixInit";
        try {
            Class<?> mixingRuleClass = Class.forName("android.media.audiopolicy.AudioMixingRule");
            Class<?> mixingRuleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder");
            Class<?> audioMixClass = Class.forName("android.media.audiopolicy.AudioMix");
            Class<?> audioMixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix$Builder");
            Class<?> audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy");
            Class<?> audioPolicyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy$Builder");

            Constructor<?> policyCtor = audioPolicyBuilderClass.getDeclaredConstructor(Context.class);
            Method addMix = audioPolicyBuilderClass.getDeclaredMethod("addMix", audioMixClass);
            Method buildPolicy = audioPolicyBuilderClass.getDeclaredMethod("build");
            Method regMethod = AudioManager.class.getDeclaredMethod("registerAudioPolicy", audioPolicyClass);

            final int[] injectMaskCandidates = new int[]{
                    AudioFormat.CHANNEL_IN_STEREO,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.CHANNEL_IN_MONO,
            };

            if (registerInjectFirst) {
                for (int injMask : injectMaskCandidates) {
                    Object injectMix = buildInjectMix(
                            mixingRuleClass, mixingRuleBuilderClass, audioMixBuilderClass,
                            sampleRate, injMask, true, true, true
                    );
                    stage = "submixInjectFirst";
                    Object injBuilder = policyCtor.newInstance(policyContext);
                    invokeIfPresent(audioPolicyBuilderClass, injBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
                    addMix.invoke(injBuilder, injectMix);
                    injPolicy = buildPolicy.invoke(injBuilder);
                    int resInj = (Integer) regMethod.invoke(audioManager, injPolicy);
                    if (resInj != 0) {
                        diag.injectOutcome = stage + " returned " + resInj;
                        injPolicy = null;
                        continue;
                    }
                    candidateInject = obtainInjectSource(audioPolicyClass, injPolicy, injectMix, audioMixClass, sampleRate, injMask, diag);
                    if (candidateInject != null) {
                        this.activeInjectChannels = channelCountFromMask(injMask);
                        break;
                    }
                    cleanupPolicies(null, injPolicy, null, null);
                    injPolicy = null;
                }
                if (candidateInject == null) {
                    return false;
                }

                stage = "submixCaptureSecond";
                Object captureMix = buildCaptureMix(
                        mixingRuleClass, mixingRuleBuilderClass, audioMixBuilderClass,
                        sampleRate, AudioFormat.CHANNEL_OUT_STEREO, false, true
                );
                Object capBuilder = policyCtor.newInstance(policyContext);
                invokeIfPresent(audioPolicyBuilderClass, capBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
                addMix.invoke(capBuilder, captureMix);
                capPolicy = buildPolicy.invoke(capBuilder);
                int resCap = (Integer) regMethod.invoke(audioManager, capPolicy);
                if (resCap != 0) {
                    diag.captureOutcome = stage + " returned " + resCap;
                    cleanupPolicies(capPolicy, injPolicy, null, candidateInject);
                    return false;
                }
                submixSink = obtainSink(audioPolicyClass, capPolicy, captureMix, audioMixClass, sampleRate, AudioFormat.CHANNEL_OUT_STEREO, diag);
                if (submixSink == null) {
                    cleanupPolicies(capPolicy, injPolicy, null, candidateInject);
                    return false;
                }
            } else {
                stage = "submixCaptureFirst";
                Object captureMix = buildCaptureMix(
                        mixingRuleClass, mixingRuleBuilderClass, audioMixBuilderClass,
                        sampleRate, AudioFormat.CHANNEL_OUT_STEREO, false, true
                );
                Object capBuilder = policyCtor.newInstance(policyContext);
                invokeIfPresent(audioPolicyBuilderClass, capBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
                addMix.invoke(capBuilder, captureMix);
                capPolicy = buildPolicy.invoke(capBuilder);
                int resCap = (Integer) regMethod.invoke(audioManager, capPolicy);
                if (resCap != 0) {
                    diag.captureOutcome = stage + " returned " + resCap;
                    return false;
                }
                submixSink = obtainSink(audioPolicyClass, capPolicy, captureMix, audioMixClass, sampleRate, AudioFormat.CHANNEL_OUT_STEREO, diag);
                if (submixSink == null) {
                    cleanupPolicies(capPolicy, null, null, null);
                    return false;
                }

                for (int injMask : injectMaskCandidates) {
                    stage = "submixInjectSecond";
                    Object injectMix = buildInjectMix(
                            mixingRuleClass, mixingRuleBuilderClass, audioMixBuilderClass,
                            sampleRate, injMask, true, true, true
                    );
                    Object injBuilder = policyCtor.newInstance(policyContext);
                    invokeIfPresent(audioPolicyBuilderClass, injBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
                    addMix.invoke(injBuilder, injectMix);
                    injPolicy = buildPolicy.invoke(injBuilder);
                    int resInj = (Integer) regMethod.invoke(audioManager, injPolicy);
                    if (resInj != 0) {
                        diag.injectOutcome = stage + " returned " + resInj;
                        injPolicy = null;
                        continue;
                    }
                    candidateInject = obtainInjectSource(audioPolicyClass, injPolicy, injectMix, audioMixClass, sampleRate, injMask, diag);
                    if (candidateInject != null) {
                        this.activeInjectChannels = channelCountFromMask(injMask);
                        break;
                    }
                    cleanupPolicies(null, injPolicy, null, null);
                    injPolicy = null;
                }
                if (candidateInject == null) {
                    cleanupPolicies(capPolicy, null, submixSink, null);
                    return false;
                }
            }

            stage = "startDirectFallbackStreams";
            submixSink.startRecording();
            candidateInject.play();

            this.activeCapturePolicy = capPolicy;
            this.activeInjectPolicy = injPolicy;
            this.loopbackSink = submixSink;
            this.myLoopbackSessionId = submixSink.getAudioSessionId();
            this.injectTrack = candidateInject;
            this.activeCaptureChannels = 2;
            log("Registered direct submix pipeline (injectFirst=" + registerInjectFirst
                    + ", rate=" + sampleRate + " Hz, injCh=" + this.activeInjectChannels + ")");
            return true;
        } catch (Throwable t) {
            String detail = "[" + stage + "] " + rootCauseMessage(t);
            diag.summary = detail;
            log("Fallback directSubmix (" + sampleRate + "Hz, injectFirst=" + registerInjectFirst + ") failed: " + detail);
            cleanupPolicies(capPolicy, injPolicy, submixSink, candidateInject);
            return false;
        }
    }

    private void logAttempt(
            int rate,
            int capMask,
            int injMask,
            boolean uid,
            boolean dual,
            boolean split,
            String detail
    ) {
        String capLabel = (capMask == AudioFormat.CHANNEL_OUT_STEREO) ? "OUT_STEREO" : "OUT_MONO";
        String injLabel = (injMask == AudioFormat.CHANNEL_IN_STEREO)
                ? "STEREO"
                : (injMask == AudioFormat.CHANNEL_OUT_MONO ? "OUT_MONO" : "IN_MONO");
        log("AudioPolicy attempt failed (rate=" + rate
                + ", cap=" + capLabel
                + ", inj=" + injLabel
                + ", uid=" + uid
                + ", dual=" + dual
                + ", split=" + split + "): " + detail);
    }

    private static String rootCauseMessage(Throwable t) {
        Throwable cur = t;
        int depth = 0;
        while (cur instanceof InvocationTargetException && cur.getCause() != null && depth < 6) {
            cur = cur.getCause();
            depth++;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(cur.getClass().getSimpleName()).append(": ").append(cur.getMessage());
        Throwable cause = cur.getCause();
        if (cause != null && cause != cur) {
            sb.append(" (caused by ").append(cause.getClass().getSimpleName())
                    .append(": ").append(cause.getMessage()).append(")");
        }
        return sb.toString();
    }

    private AudioAttributes buildCaptureAttr(int audioSource) {
        try {
            AudioAttributes.Builder b = new AudioAttributes.Builder();
            Method setPreset = AudioAttributes.Builder.class.getDeclaredMethod("setCapturePreset", int.class);
            setPreset.invoke(b, audioSource);
            return b.build();
        } catch (Throwable t) {
            try {
                AudioAttributes.Builder b = new AudioAttributes.Builder();
                Method setIntPreset = AudioAttributes.Builder.class.getDeclaredMethod("setInternalCapturePreset", int.class);
                setIntPreset.invoke(b, audioSource);
                return b.build();
            } catch (Throwable t2) {
                log("setCapturePreset(" + audioSource + ") reflection error: " + rootCauseMessage(t));
                return null;
            }
        }
    }

    private void invokeAddMixRule(Class<?> builderClass, Object builder, int rule, Object arg) throws Exception {
        try {
            Method m = builderClass.getDeclaredMethod("addMixRule", int.class, Object.class);
            m.invoke(builder, rule, arg);
            return;
        } catch (NoSuchMethodException ignored) {
        }
        if (arg instanceof AudioAttributes) {
            Method m = builderClass.getDeclaredMethod("addRule", AudioAttributes.class, int.class);
            m.invoke(builder, arg, rule);
        } else if (arg instanceof Integer) {
            Method m = builderClass.getDeclaredMethod("addRuleFromParcel", android.os.Parcel.class);
            throw new IllegalStateException("addMixRule unavailable on this OS build; fallback unsupported for " + m);
        }
    }

    private void invokeIfPresent(Class<?> cls, Object target, String method, Class<?>[] paramTypes, Object... args) {
        try {
            Method m = cls.getDeclaredMethod(method, paramTypes);
            m.invoke(target, args);
        } catch (Throwable ignored) {
        }
    }

    private void cleanupPolicies(Object capPolicy, Object injPolicy, AudioRecord sink, AudioTrack src) {
        if (sink != null) {
            try { sink.stop(); } catch (Throwable ignored) {}
            try { sink.release(); } catch (Throwable ignored) {}
        }
        if (src != null) {
            try { src.stop(); } catch (Throwable ignored) {}
            try { src.release(); } catch (Throwable ignored) {}
        }
        unregisterSinglePolicy(capPolicy);
        if (injPolicy != null && injPolicy != capPolicy) {
            unregisterSinglePolicy(injPolicy);
        }
    }

    private void unregisterSinglePolicy(Object policy) {
        if (policy == null || audioManager == null) return;
        try {
            Class<?> audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy");
            Method unreg = AudioManager.class.getDeclaredMethod("unregisterAudioPolicyAsync", audioPolicyClass);
            unreg.invoke(audioManager, policy);
        } catch (Throwable ignored) {
            try {
                Class<?> audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy");
                Method unreg = AudioManager.class.getDeclaredMethod("unregisterAudioPolicy", audioPolicyClass);
                unreg.invoke(audioManager, policy);
            } catch (Throwable ignored2) {
            }
        }
    }

    private AudioDeviceInfo findPhysicalInputDevice() {
        if (audioManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null;
        try {
            AudioDeviceInfo[] inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS);
            AudioDeviceInfo builtIn = null;
            AudioDeviceInfo headset = null;
            for (AudioDeviceInfo dev : inputs) {
                int type = dev.getType();
                if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || type == AudioDeviceInfo.TYPE_USB_HEADSET
                        || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                    if (headset == null) headset = dev;
                } else if (type == AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                    if (builtIn == null) builtIn = dev;
                }
            }
            return headset != null ? headset : builtIn;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressLint("MissingPermission")
    private void openRealMicIfPermitted(int sampleRate) {
        closeRealMic();
        AudioDeviceInfo preferredMic = findPhysicalInputDevice();
        int[] sources = new int[]{
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.CAMCORDER,
                MediaRecorder.AudioSource.UNPROCESSED
        };
        for (int src : sources) {
            try {
                int minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (minBuf <= 0) minBuf = sampleRate / 10 * 2;
                AudioRecord.Builder recBuilder = new AudioRecord.Builder()
                        .setAudioSource(src)
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                .build())
                        .setBufferSizeInBytes(Math.max(minBuf * 2, 4096));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && policyContext != null) {
                    recBuilder.setContext(policyContext);
                }
                AudioRecord rec = recBuilder.build();
                if (rec.getState() == AudioRecord.STATE_INITIALIZED) {
                    if (preferredMic != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        rec.setPreferredDevice(preferredMic);
                    }
                    rec.startRecording();
                    realMicRecord = rec;
                    myRealMicSessionId = rec.getAudioSessionId();
                    String devDesc = preferredMic != null ? " (device=" + preferredMic.getProductName() + ")" : "";
                    log("Opened hardware voice mic source=" + audioSourceLabel(src) + " at " + sampleRate + " Hz" + devDesc);
                    return;
                } else {
                    rec.release();
                }
            } catch (Throwable t) {
                log("Real mic source=" + src + " unavailable: " + rootCauseMessage(t));
            }
        }
    }

    private void closeRealMic() {
        AudioRecord rec = realMicRecord;
        realMicRecord = null;
        myRealMicSessionId = -1;
        if (rec != null) {
            try { rec.stop(); } catch (Throwable ignored) {}
            try { rec.release(); } catch (Throwable ignored) {}
        }
    }

    private void runPcmPumpLoop(int sampleRate, int captureChannels, int injectChannels) {
        final int framesPerChunk = Math.max(256, sampleRate / 50); // ~20 ms chunks
        final short[] musicBuf = new short[framesPerChunk * captureChannels];
        final short[] micBuf = new short[framesPerChunk]; // real mic is always mono
        final short[] outBuf = new short[framesPerChunk * injectChannels];
        boolean loggedFirstFrame = false;
        float voiceDuckEnv = 1.0f;

        while (running.get() && audioStartRequested.get() && enabled) {
            AudioRecord sink = loopbackSink;
            AudioTrack inject = injectTrack;
            if (sink == null || inject == null) break;

            int readMusicShorts = sink.read(musicBuf, 0, musicBuf.length, AudioRecord.READ_NON_BLOCKING);
            if (readMusicShorts < 0) {
                lastError = "Loopback AudioRecord read error: " + readMusicShorts;
                log("WARN: " + lastError);
                break;
            }

            float vGain = mixRealMic ? micGain : 0f;
            int framesToWrite;
            if (readMusicShorts > 0) {
                framesToWrite = readMusicShorts / captureChannels;
                if (framesToWrite <= 0) continue;
                if (!loggedFirstFrame) {
                    loggedFirstFrame = true;
                    log("PCM pump streaming (" + captureChannels + "ch -> " + injectChannels + "ch, " + framesToWrite + " frames)");
                }
            } else {
                Arrays.fill(musicBuf, (short) 0);
                AudioRecord mic = mixRealMic ? realMicRecord : null;
                int readMic = 0;
                if (mic != null) {
                    try {
                        readMic = mic.read(micBuf, 0, framesPerChunk, AudioRecord.READ_NON_BLOCKING);
                    } catch (Throwable ignored) {
                        readMic = 0;
                    }
                }
                if (readMic > 0) {
                    for (int i = 0; i < readMic; i++) {
                        short m = softLimitPcm16(micBuf[i] * vGain);
                        if (injectChannels == 2) {
                            outBuf[2 * i] = m;
                            outBuf[2 * i + 1] = m;
                        } else {
                            outBuf[i] = m;
                        }
                    }
                    int written = inject.write(outBuf, 0, readMic * injectChannels);
                    if (written < 0) {
                        lastError = "Injector AudioTrack write error: " + written;
                        log("WARN: " + lastError);
                        break;
                    }
                } else {
                    try {
                        Thread.sleep(10L);
                    } catch (InterruptedException ignored) {
                        if (!running.get()) break;
                    }
                }
                continue;
            }

            AudioRecord mic = mixRealMic ? realMicRecord : null;
            int readMic = 0;
            if (mic != null) {
                try {
                    readMic = mic.read(micBuf, 0, framesToWrite, AudioRecord.READ_NON_BLOCKING);
                } catch (Throwable ignored) {
                    readMic = 0;
                }
            }

            // Adaptive Voice Ducking: smoothly attenuate music while player talks
            if (duckOnVoice && readMic > 0 && vGain > 0.05f) {
                long sumSq = 0L;
                for (int i = 0; i < readMic; i++) {
                    long s = micBuf[i];
                    sumSq += s * s;
                }
                double rms = Math.sqrt((double) sumSq / readMic);
                float targetDuck = (rms > 380.0) ? 0.42f : 1.0f;
                float alpha = (targetDuck < voiceDuckEnv) ? 0.35f : 0.05f;
                voiceDuckEnv += (targetDuck - voiceDuckEnv) * alpha;
            } else {
                voiceDuckEnv = 1.0f;
            }

            float g = gain * voiceDuckEnv;

            if (captureChannels == 2 && injectChannels == 1) {
                for (int i = 0; i < framesToWrite; i++) {
                    float monoMusic = ((musicBuf[2 * i] + musicBuf[2 * i + 1]) * 0.5f) * g;
                    float voice = (i < readMic) ? micBuf[i] * vGain : 0f;
                    outBuf[i] = softLimitPcm16(monoMusic + voice);
                }
            } else if (captureChannels == 2 && injectChannels == 2) {
                for (int i = 0; i < framesToWrite; i++) {
                    float voice = (i < readMic) ? micBuf[i] * vGain : 0f;
                    outBuf[2 * i] = softLimitPcm16(musicBuf[2 * i] * g + voice);
                    outBuf[2 * i + 1] = softLimitPcm16(musicBuf[2 * i + 1] * g + voice);
                }
            } else if (captureChannels == 1 && injectChannels == 2) {
                for (int i = 0; i < framesToWrite; i++) {
                    float voice = (i < readMic) ? micBuf[i] * vGain : 0f;
                    short s = softLimitPcm16(musicBuf[i] * g + voice);
                    outBuf[2 * i] = s;
                    outBuf[2 * i + 1] = s;
                }
            } else {
                for (int i = 0; i < framesToWrite; i++) {
                    float voice = (i < readMic) ? micBuf[i] * vGain : 0f;
                    outBuf[i] = softLimitPcm16(musicBuf[i] * g + voice);
                }
            }

            int written = inject.write(outBuf, 0, framesToWrite * injectChannels);
            if (written < 0) {
                lastError = "Injector AudioTrack write error: " + written;
                log("WARN: " + lastError);
                break;
            }
        }
    }

    /**
     * Soft-knee limiter above 29000 PCM16 amplitude prevents harsh digital clipping
     * when heavy music bass and voice are summed for CODM teammates.
     */
    private static short softLimitPcm16(float sample) {
        final float knee = 29000f;
        final float maxOut = 32760f;
        float abs = Math.abs(sample);
        if (abs <= knee) {
            return (short) sample;
        }
        float over = (abs - knee) / (maxOut - knee + 1e-3f);
        float limited = knee + (maxOut - knee) * (over / (1f + over));
        float signed = sample >= 0f ? limited : -limited;
        if (signed > 32767f) return 32767;
        if (signed < -32768f) return -32768;
        return (short) signed;
    }

    private synchronized void stopAudioPipeline() {
        audioStartRequested.set(false);
        policyActive = false;
        Thread pump = audioPumpThread;
        audioPumpThread = null;
        if (pump != null && pump != Thread.currentThread()) {
            pump.interrupt();
            try { pump.join(400L); } catch (InterruptedException ignored) {}
        }
        closeRealMic();
        cleanupPolicies(activeCapturePolicy, activeInjectPolicy, loopbackSink, injectTrack);
        activeCapturePolicy = null;
        activeInjectPolicy = null;
        loopbackSink = null;
        injectTrack = null;
        myLoopbackSessionId = -1;
        activeSampleRate = 0;
        activeCaptureChannels = 1;
        activeInjectChannels = 1;
    }

    private void runIpcServer() {
        try (ServerSocket server = new ServerSocket()) {
            server.setReuseAddress(true);
            server.bind(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), IPC_PORT));
            log("IPC Server listening on 127.0.0.1:" + IPC_PORT);
            while (running.get()) {
                try {
                    Socket client = server.accept();
                    client.setSoTimeout(3000);
                    handleIpcClient(client);
                } catch (Throwable t) {
                    if (running.get()) {
                        log("IPC accept warning: " + t.getMessage());
                    }
                }
            }
        } catch (Throwable t) {
            lastError = "IPC Server failed on port " + IPC_PORT + ": " + t.getMessage();
            log("ERROR: " + lastError);
        }
    }

    private void handleIpcClient(Socket client) {
        try (Socket s = client;
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true)) {

            String line = in.readLine();
            if (line == null) return;
            String trimmed = line.trim();

            if ("PING".equalsIgnoreCase(trimmed)) {
                out.println("PONG");
            } else if ("STATUS".equalsIgnoreCase(trimmed)) {
                out.println(buildStatusJson().toString());
            } else if (trimmed.toUpperCase(Locale.US).startsWith("SET ")) {
                String payload = trimmed.substring(4).trim();
                JSONObject req = new JSONObject(payload);
                if (req.has("enabled")) enabled = req.getBoolean("enabled");
                if (req.has("auto_on_mic")) autoOnMic = req.getBoolean("auto_on_mic");
                if (req.has("target_mode")) targetMode = normalizeTargetMode(req.optString("target_mode", "any"));
                if (req.has("gain")) gain = (float) Math.max(0.0, Math.min(1.0, req.getDouble("gain")));
                if (req.has("mic_gain")) micGain = (float) Math.max(0.0, Math.min(2.0, req.getDouble("mic_gain")));
                if (req.has("mix_mic")) mixRealMic = req.getBoolean("mix_mic");
                if (req.has("duck_on_voice")) duckOnVoice = req.getBoolean("duck_on_voice");
                if (req.has("preset")) preset = req.optString("preset", "custom");
                saveStateFile();
                evaluateMicAndSyncPipeline(true);
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if (trimmed.toUpperCase(Locale.US).startsWith("ENABLE ")) {
                String v = trimmed.substring(7).trim();
                enabled = "1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v);
                saveStateFile();
                evaluateMicAndSyncPipeline(true);
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if (trimmed.toUpperCase(Locale.US).startsWith("GAIN ")) {
                gain = Math.max(0f, Math.min(1f, Float.parseFloat(trimmed.substring(5).trim())));
                saveStateFile();
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if (trimmed.toUpperCase(Locale.US).startsWith("MIX_MIC ")) {
                String v = trimmed.substring(8).trim();
                mixRealMic = "1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v);
                saveStateFile();
                evaluateMicAndSyncPipeline(true);
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if ("RESTART_AUDIO".equalsIgnoreCase(trimmed)) {
                lastWorkingConfig = null;
                if (enabled) evaluateMicAndSyncPipeline(true);
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if ("LOGS".equalsIgnoreCase(trimmed)) {
                out.println(getLogsJson().toString());
            } else if ("STOP".equalsIgnoreCase(trimmed)) {
                enabled = false;
                saveStateFile();
                running.set(false);
                synchronized (micWatchLock) {
                    micWatchLock.notifyAll();
                }
                out.println("{\"ok\":true,\"stopping\":true}");
            } else {
                out.println("{\"ok\":false,\"error\":\"unknown_command\"}");
            }
        } catch (Throwable t) {
            log("IPC client error: " + t.getMessage());
        }
    }

    private String computeBridgePhase() {
        if (!enabled) return "DISABLED";
        if (lastError != null && !lastError.isEmpty() && !policyActive) return "ERROR";
        if (policyActive) return "ROUTING";
        if (autoOnMic) return "WAITING_FOR_MIC";
        return "ERROR";
    }

    private JSONObject buildStatusJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("ok", true);
            obj.put("version", "2.0.0");
            obj.put("running", running.get());
            obj.put("enabled", enabled);
            obj.put("auto_on_mic", autoOnMic);
            obj.put("target_mode", targetMode);
            obj.put("gain", Math.round(gain * 100.0) / 100.0);
            obj.put("mic_gain", Math.round(micGain * 100.0) / 100.0);
            obj.put("mix_mic", mixRealMic);
            obj.put("duck_on_voice", duckOnVoice);
            obj.put("preset", preset == null ? "custom" : preset);
            obj.put("policy_active", policyActive);
            obj.put("bridge_phase", computeBridgePhase());
            obj.put("mic_in_use", externalMicActive);
            obj.put("active_mic_pkg", activeMicPkg == null ? "" : activeMicPkg);
            obj.put("active_mic_label", activeMicLabel == null ? "" : activeMicLabel);
            obj.put("active_mic_uid", activeMicUid);
            obj.put("active_mic_source", activeMicSource == null ? "" : activeMicSource);
            obj.put("audio_mode", currentAudioMode);
            obj.put("spotui_uid", resolvedTargetUid);
            obj.put("sample_rate", activeSampleRate);
            obj.put("capture_channels", activeCaptureChannels);
            obj.put("inject_channels", activeInjectChannels);
            obj.put("last_error", lastError == null ? "" : lastError);
            obj.put("pid", Process.myPid());
            obj.put("uid", Process.myUid());
        } catch (Throwable ignored) {
        }
        return obj;
    }

    private JSONObject getLogsJson() {
        JSONObject obj = new JSONObject();
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            synchronized (logRing) {
                for (String line : logRing) {
                    arr.put(line);
                }
            }
            obj.put("ok", true);
            obj.put("logs", arr);
        } catch (Throwable ignored) {
        }
        return obj;
    }

    private void log(String message) {
        String entry = "[" + timeFmt.format(new Date()) + "] " + message;
        synchronized (logRing) {
            if (logRing.size() >= MAX_LOG_RING) {
                logRing.removeFirst();
            }
            logRing.addLast(entry);
        }
        System.out.println(entry);
    }
}
