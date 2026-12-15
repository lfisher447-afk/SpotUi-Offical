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

import org.json.JSONArray;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Privileged Android AudioPolicy loopback + microphone stream injection daemon (v3.5.0).
 * Executed via app_process under UID 2000 (fOxygen / AxManager / ADB / Shizuku shell) or UID 0 (root):
 *   CLASSPATH="$MODDIR/bridge.dex" app_process /system/bin com.spotui.bridge.MicBridgeDaemon "$MODDIR"
 *
 * v3.5.0 Modular Architecture:
 * - BridgeAudioProbe: Non-root dumpsys/AudioPolicy probe detecting BOTH mic consumer AND actual output signal.
 * - BridgeDspRack: Keep-alive silence clock + HPF/LPF, noise gate, AGC, ducking, limiter, TPDF dither.
 * - BridgeTranslatorRelay: Dedicated 127.0.0.1:8766 16 kHz mono PCM relay streaming external teammate voice
 *   to SpotUI Game Translator.
 */
public final class MicBridgeDaemon {

    private static final String DAEMON_VERSION = "3.5.0";
    private static final int FEATURE_COUNT = 57;
    private static final String TARGET_PACKAGE = "com.music.spotui";
    private static final String SHELL_PACKAGE = "com.android.shell";
    private static final int DEFAULT_IPC_PORT = 8765;
    private static final int DEFAULT_TRANSLATOR_PORT = 8766;
    private static final int MAX_LOG_RING = 320;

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
    private final long startedAtMs = System.currentTimeMillis();

    private final BridgeAudioProbe audioProbe = new BridgeAudioProbe();
    private final BridgeDspRack dspRack = new BridgeDspRack();
    private final BridgeTranslatorRelay translatorRelay = new BridgeTranslatorRelay(this::logCat);

    // =========================================================================
    // 53 Configurable Engine Features & Variables (persisted in state.json)
    // =========================================================================
    // [1-10] Routing, Trigger & Target Selection
    private volatile boolean enabled = false;                    // 1
    private volatile boolean autoOnMic = true;                   // 2
    private volatile String targetMode = "codm";                 // 3 ("codm"|"comms"|"any"|"manual"|"hybrid")
    private volatile boolean manualOverride = false;             // 4
    private volatile String manualTargetPkg = "";                // 5
    private volatile String manualTargetLabel = "";              // 6
    private volatile int manualTargetUid = -1;                   // 7
    private volatile int micReleaseHoldMs = 2200;                // 8
    private volatile String preset = "codm";                     // 9
    private volatile int ipcPort = DEFAULT_IPC_PORT;             // 10

    // [11-22] AudioPolicy & HAL Pipeline Controls
    private volatile boolean keepaliveSilence = true;            // 11 (Fixes r_submix starvation when music paused!)
    private volatile int prerollMs = 120;                        // 12
    private volatile boolean preferVoipRate = true;              // 13 (16 kHz / 48 kHz VoIP-first for CODM)
    private volatile int preferredSampleRate = 0;                // 14 (0=auto, 16000, 44100, 48000)
    private volatile boolean forceMonoInject = true;             // 15
    private volatile boolean nonblockingInject = false;          // 16
    private volatile int chunkMs = 20;                           // 17 (10, 20, 40)
    private volatile boolean autoRecoverPolicy = true;           // 18
    private volatile int maxRecoverAttempts = 5;                 // 19
    private volatile int recoverBackoffMs = 1200;                // 20
    private volatile boolean captureGameAudio = false;           // 21
    private volatile boolean captureAllApps = false;             // 22

    // [23-29] Capture & Mix Rule Customization
    private volatile boolean dualRenderSpeaker = true;           // 23
    private volatile boolean excludeSelfUid = true;              // 24
    private volatile boolean includeVoiceCommRule = true;        // 25
    private volatile boolean includeGenericMicRule = true;       // 26
    private volatile boolean btScoCompatMode = true;             // 27
    private volatile String inputDevicePolicy = "auto_headset";  // 28 ("auto_headset"|"builtin"|"bt_sco"|"usb"|"specific_id")
    private volatile int preferredInputDeviceId = -1;            // 29

    // [30-50] Pro DSP & Mixer Chain
    private volatile String micSourcePreference = "auto";        // 30 ("auto"|"voice_recognition"|"camcorder"|"unprocessed"|"mic"|"voice_communication")
    private volatile float gain = 0.45f;                         // 31
    private volatile float micGain = 1.30f;                      // 32
    private volatile float masterOutGain = 1.0f;                 // 33
    private volatile boolean muteMusic = false;                  // 34
    private volatile boolean muteVoice = false;                  // 35
    private volatile boolean mixRealMic = true;                  // 36
    private volatile boolean duckOnVoice = true;                 // 37
    private volatile float duckDepth = 0.38f;                    // 38 (music multiplier when speaking: 0.10..0.90)
    private volatile float duckThreshold = 340f;                 // 39 (RMS trigger)
    private volatile int duckAttackMs = 45;                      // 40
    private volatile int duckReleaseMs = 380;                    // 41
    private volatile boolean micNoiseGateEnabled = true;         // 42
    private volatile float micNoiseGateThreshold = 200f;         // 43
    private volatile int musicHpHz = 75;                         // 44 (0, 60, 75, 90, 120)
    private volatile int musicLpHz = 9000;                       // 45 (0, 6000, 8000, 9000, 12000)
    private volatile float voicePresenceBoost = 0.20f;           // 46 (0.0..0.8)
    private volatile boolean agcVoiceEnabled = false;            // 47
    private volatile float agcVoiceTarget = 6800f;               // 48
    private volatile boolean limiterEnabled = true;              // 49
    private volatile float limiterKnee = 28500f;                 // 50

    // [51-57] Finishing, Coordination, Teammate Translator Relay & Telemetry Controls
    private volatile int fadeRampMs = 80;                        // 51
    private volatile boolean ditherEnabled = true;               // 52
    private volatile boolean verboseHalLogs = false;             // 53
    private volatile float monitorSidetoneGain = 0.0f;           // 54
    private volatile String stereoBiasMode = "mid";              // 55 ("mid"|"left"|"right")
    private volatile boolean translatorCoordEnabled = true;      // 56
    private volatile boolean translatorRelayEnabled = true;      // 57
    private volatile int translatorRelayPort = DEFAULT_TRANSLATOR_PORT;
    private volatile boolean captureTeammateAudio = true;

    private volatile long lastStateModified = -1L;

    // Live runtime telemetry
    private volatile boolean policyActive = false;
    private volatile int resolvedTargetUid = -1;
    private volatile int activeSampleRate = 0;
    private volatile int activeConsumerSampleRate = 0;
    private volatile int activeCaptureChannels = 1;
    private volatile int activeInjectChannels = 1;
    private volatile String activeInputDeviceName = "";
    private volatile boolean realMicSilenced = false;
    private volatile boolean silencedWarnLogged = false;
    private volatile String shellRecordAudioOp = "";
    private volatile String commDeviceDesc = "";
    private volatile String lastError = "";

    private volatile boolean externalMicActive = false;
    private volatile String activeMicPkg = "";
    private volatile String activeMicLabel = "";
    private volatile int activeMicUid = -1;
    private volatile String activeMicSource = "";
    private volatile int currentAudioMode = AudioManager.MODE_NORMAL;
    private volatile long lastExternalMicSeenMs = 0L;
    private volatile int playbackActiveCount = 0;
    private volatile boolean musicStreamActive = false;
    private volatile String lastOutputHealthLabel = "IDLE / NO OUTPUT";

    // Real-time DSP Telemetry Counters
    private volatile float liveMusicRms = 0f;
    private volatile float liveMicRms = 0f;
    private volatile float liveOutPeak = 0f;
    private volatile int liveDuckPct = 0;
    private volatile long framesPumped = 0L;
    private volatile long silenceFramesPumped = 0L;
    private volatile long underrunCount = 0L;
    private volatile long clipCount = 0L;
    private volatile long policyRebuilds = 0L;
    private volatile int consecutiveRecoverFailures = 0;
    private volatile long lastRecoverAttemptMs = 0L;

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

    // Optional teammate audio capture loopback for Translator Relay (non-root UID 2000 compatible)
    private volatile boolean teammateCaptureActive = false;
    private volatile int teammateCaptureSessionId = -1;
    private Object teammateCapturePolicy;
    private AudioRecord teammateCaptureRecord;
    private Thread teammateCaptureThread;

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

    // WorkingPolicyConfig remains here; MicConsumerInfo moved to BridgeAudioProbe.java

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
        logCat("INFO", "MicBridgeDaemon v" + DAEMON_VERSION + " (" + FEATURE_COUNT + " engine features) starting (PID="
                + Process.myPid() + ", UID=" + Process.myUid() + ", SDK=" + Build.VERSION.SDK_INT
                + ", MODDIR=" + modDir.getAbsolutePath() + ")");

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            logCat("INFO", "Shutdown signal received; releasing AudioPolicy cleanly.");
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

        if (translatorRelayEnabled) {
            translatorRelay.start(translatorRelayPort);
        }

        Thread watcherThread = new Thread(this::runStateAndMicWatcher, "MicBridgeWatcher");
        watcherThread.setDaemon(true);
        watcherThread.start();

        evaluateMicAndSyncPipeline(true);
        syncTeammateTranslatorCapture();
        writeLiveStatusSnapshot();

        long lastStatusWriteMs = 0L;
        long lastHeartbeatMs = 0L;
        while (running.get()) {
            try {
                Thread.sleep(450L);
                long now = System.currentTimeMillis();
                syncTeammateTranslatorCapture();
                if (now - lastStatusWriteMs >= 1000L) {
                    writeLiveStatusSnapshot();
                    lastStatusWriteMs = now;
                }
                if (now - lastHeartbeatMs >= 60_000L) {
                    lastHeartbeatMs = now;
                    if (verboseHalLogs) {
                        logCat("WATCHER", "Heartbeat: uptime=" + ((now - startedAtMs) / 1000L) + "s, phase="
                                + computeBridgePhase() + ", pumped=" + framesPumped + ", silence=" + silenceFramesPumped
                                + ", output=" + lastOutputHealthLabel + ", relayClients=" + translatorRelay.getClientCount());
                    }
                }
            } catch (InterruptedException ignored) {
                if (!running.get()) break;
            }
        }
        unregisterAudioRecordingObserver();
        stopTeammateCapture();
        translatorRelay.stop();
        stopAudioPipeline();
        writeLiveStatusSnapshot();
        logCat("INFO", "MicBridgeDaemon exited cleanly.");
    }

    private void bypassHiddenApiRestrictions() {
        try {
            Class<?> vmRuntimeClass = Class.forName("dalvik.system.VMRuntime");
            Method getRuntime = vmRuntimeClass.getDeclaredMethod("getRuntime");
            Object runtime = getRuntime.invoke(null);
            Method setExemptions = vmRuntimeClass.getDeclaredMethod("setHiddenApiExemptions", String[].class);
            setExemptions.invoke(runtime, new Object[]{new String[]{"L"}});
            logCat("HAL", "Hidden API exemptions applied (\"L\").");
        } catch (Throwable t) {
            lastError = "Hidden API bypass warning: " + rootCauseMessage(t);
            logCat("WARN", lastError);
        }
    }

    @SuppressLint("PrivateApi")
    @SuppressWarnings("deprecation")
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
            logCat("ERR", lastError);
        }

        if (systemContext != null) {
            policyContext = buildPrivilegedAudioContext(systemContext);
            bindShellIdentityToActivityThread(atClass, at, policyContext);
            audioManager = (AudioManager) policyContext.getSystemService(Context.AUDIO_SERVICE);
            if (audioManager == null) {
                audioManager = (AudioManager) systemContext.getSystemService(Context.AUDIO_SERVICE);
            }
            resolvedTargetUid = resolvePackageUid(TARGET_PACKAGE);
            logCat("HAL", "Context ready: pkg=" + policyContext.getPackageName()
                    + ", opPkg=" + policyContext.getOpPackageName()
                    + ", SpotUI UID=" + resolvedTargetUid);
        } else {
            lastError = "FATAL: Failed to acquire Android Context under UID " + Process.myUid();
            logCat("ERR", lastError);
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
            logCat("WARN", "mInitialApplication bind warning: " + rootCauseMessage(t));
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
            logCat("WARN", "mBoundApplication bind warning: " + rootCauseMessage(t));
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
                if (shellPkgCtx != null) base = shellPkgCtx;
            } catch (Throwable t1) {
                try {
                    Context shellPkgCtx = baseSystemContext.createPackageContext(
                            SHELL_PACKAGE,
                            Context.CONTEXT_IGNORE_SECURITY
                    );
                    if (shellPkgCtx != null) base = shellPkgCtx;
                } catch (Throwable t2) {
                    logCat("WARN", "createPackageContext(com.android.shell) fallback: " + rootCauseMessage(t2));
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
                    if (configs != null && myRealMicSessionId > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        for (AudioRecordingConfiguration cfg : configs) {
                            if (cfg != null && cfg.getClientAudioSessionId() == myRealMicSessionId) {
                                boolean silenced = false;
                                try {
                                    silenced = cfg.isClientSilenced();
                                } catch (Throwable ignored) {
                                }
                                realMicSilenced = silenced;
                                if (silenced && !silencedWarnLogged) {
                                    silencedWarnLogged = true;
                                    logCat("WARN", "Android silenced shell hardware mic (RECORD_AUDIO AppOp="
                                            + (shellRecordAudioOp.isEmpty() ? "foreground?" : shellRecordAudioOp)
                                            + "). Run 'cmd appops set com.android.shell RECORD_AUDIO allow' if teammates cannot hear voice.");
                                } else if (!silenced) {
                                    silencedWarnLogged = false;
                                }
                                break;
                            }
                        }
                    }
                    synchronized (micWatchLock) {
                        micWatchLock.notifyAll();
                    }
                }
            };
            Handler h = Looper.getMainLooper() != null ? new Handler(Looper.getMainLooper()) : null;
            audioManager.registerAudioRecordingCallback(cb, h);
            audioRecordingCallback = cb;
            logCat("WATCHER", "Registered AudioRecordingCallback for instant game/VoIP mic activation.");
        } catch (Throwable t) {
            logCat("WARN", "AudioRecordingCallback fallback to polling: " + rootCauseMessage(t));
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
        return audioProbe.resolvePackageUid(systemContext, packageName);
    }

    private String resolveUidPackage(int uid) {
        return audioProbe.resolveUidPackage(systemContext, uid);
    }

    private String resolveFriendlyAppLabel(String pkg) {
        return audioProbe.resolveFriendlyAppLabel(systemContext, pkg);
    }

    private static String normalizeTargetMode(String raw) {
        if (raw == null) return "codm";
        String m = raw.trim().toLowerCase(Locale.US);
        if ("codm".equals(m) || "comms".equals(m) || "any".equals(m) || "manual".equals(m) || "hybrid".equals(m)) {
            return m;
        }
        return "codm";
    }

    private static float clampFloat(double val, float min, float max) {
        return (float) Math.max(min, Math.min(max, val));
    }

    private static int clampInt(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }

    private void applyJsonConfigFields(JSONObject json) {
        if (json.has("enabled")) enabled = json.optBoolean("enabled", enabled);
        if (json.has("auto_on_mic")) autoOnMic = json.optBoolean("auto_on_mic", autoOnMic);
        if (json.has("target_mode")) targetMode = normalizeTargetMode(json.optString("target_mode", targetMode));
        if (json.has("manual_override")) manualOverride = json.optBoolean("manual_override", manualOverride);
        if (json.has("manual_target_pkg")) {
            manualTargetPkg = json.optString("manual_target_pkg", "").trim();
            manualTargetUid = !manualTargetPkg.isEmpty() ? resolvePackageUid(manualTargetPkg) : -1;
            manualTargetLabel = !manualTargetPkg.isEmpty() ? resolveFriendlyAppLabel(manualTargetPkg) : "";
        }
        if (json.has("manual_target_label")) {
            String lbl = json.optString("manual_target_label", "").trim();
            if (!lbl.isEmpty()) manualTargetLabel = lbl;
        }
        if (json.has("mic_release_hold_ms")) micReleaseHoldMs = clampInt(json.optInt("mic_release_hold_ms", micReleaseHoldMs), 500, 8000);
        if (json.has("preset")) preset = json.optString("preset", preset);
        if (json.has("ipc_port")) ipcPort = clampInt(json.optInt("ipc_port", ipcPort), 1024, 65535);

        if (json.has("keepalive_silence")) keepaliveSilence = json.optBoolean("keepalive_silence", keepaliveSilence);
        if (json.has("preroll_ms")) prerollMs = clampInt(json.optInt("preroll_ms", prerollMs), 0, 400);
        if (json.has("prefer_voip_rate")) preferVoipRate = json.optBoolean("prefer_voip_rate", preferVoipRate);
        if (json.has("preferred_sample_rate")) {
            int sr = json.optInt("preferred_sample_rate", preferredSampleRate);
            if (sr == 0 || sr == 16000 || sr == 44100 || sr == 48000) preferredSampleRate = sr;
        }
        if (json.has("force_mono_inject")) forceMonoInject = json.optBoolean("force_mono_inject", forceMonoInject);
        if (json.has("nonblocking_inject")) nonblockingInject = json.optBoolean("nonblocking_inject", nonblockingInject);
        if (json.has("chunk_ms")) chunkMs = clampInt(json.optInt("chunk_ms", chunkMs), 10, 40);
        if (json.has("auto_recover_policy")) autoRecoverPolicy = json.optBoolean("auto_recover_policy", autoRecoverPolicy);
        if (json.has("max_recover_attempts")) maxRecoverAttempts = clampInt(json.optInt("max_recover_attempts", maxRecoverAttempts), 1, 20);
        if (json.has("recover_backoff_ms")) recoverBackoffMs = clampInt(json.optInt("recover_backoff_ms", recoverBackoffMs), 300, 10000);
        if (json.has("capture_game_audio")) captureGameAudio = json.optBoolean("capture_game_audio", captureGameAudio);
        if (json.has("capture_all_apps")) captureAllApps = json.optBoolean("capture_all_apps", captureAllApps);

        if (json.has("dual_render_speaker")) dualRenderSpeaker = json.optBoolean("dual_render_speaker", dualRenderSpeaker);
        if (json.has("exclude_self_uid")) excludeSelfUid = json.optBoolean("exclude_self_uid", excludeSelfUid);
        if (json.has("include_voice_comm_rule")) includeVoiceCommRule = json.optBoolean("include_voice_comm_rule", includeVoiceCommRule);
        if (json.has("include_generic_mic_rule")) includeGenericMicRule = json.optBoolean("include_generic_mic_rule", includeGenericMicRule);
        if (json.has("bt_sco_compat_mode")) btScoCompatMode = json.optBoolean("bt_sco_compat_mode", btScoCompatMode);
        if (json.has("input_device_policy")) inputDevicePolicy = json.optString("input_device_policy", inputDevicePolicy);
        if (json.has("preferred_input_device_id")) preferredInputDeviceId = json.optInt("preferred_input_device_id", preferredInputDeviceId);
        if (json.has("mic_source_preference")) micSourcePreference = json.optString("mic_source_preference", micSourcePreference);

        if (json.has("gain")) gain = clampFloat(json.optDouble("gain", gain), 0f, 1f);
        if (json.has("mic_gain")) micGain = clampFloat(json.optDouble("mic_gain", micGain), 0f, 2.5f);
        if (json.has("master_out_gain")) masterOutGain = clampFloat(json.optDouble("master_out_gain", masterOutGain), 0.1f, 1.5f);
        if (json.has("mute_music")) muteMusic = json.optBoolean("mute_music", muteMusic);
        if (json.has("mute_voice")) muteVoice = json.optBoolean("mute_voice", muteVoice);
        if (json.has("mix_mic")) mixRealMic = json.optBoolean("mix_mic", mixRealMic);
        if (json.has("duck_on_voice")) duckOnVoice = json.optBoolean("duck_on_voice", duckOnVoice);
        if (json.has("duck_depth")) duckDepth = clampFloat(json.optDouble("duck_depth", duckDepth), 0.10f, 0.90f);
        if (json.has("duck_threshold")) duckThreshold = clampFloat(json.optDouble("duck_threshold", duckThreshold), 80f, 3000f);
        if (json.has("duck_attack_ms")) duckAttackMs = clampInt(json.optInt("duck_attack_ms", duckAttackMs), 10, 400);
        if (json.has("duck_release_ms")) duckReleaseMs = clampInt(json.optInt("duck_release_ms", duckReleaseMs), 80, 2000);

        if (json.has("mic_noise_gate_enabled")) micNoiseGateEnabled = json.optBoolean("mic_noise_gate_enabled", micNoiseGateEnabled);
        if (json.has("mic_noise_gate_threshold")) micNoiseGateThreshold = clampFloat(json.optDouble("mic_noise_gate_threshold", micNoiseGateThreshold), 50f, 2000f);
        if (json.has("music_hp_hz")) musicHpHz = clampInt(json.optInt("music_hp_hz", musicHpHz), 0, 250);
        if (json.has("music_lp_hz")) musicLpHz = clampInt(json.optInt("music_lp_hz", musicLpHz), 0, 16000);
        if (json.has("voice_presence_boost")) voicePresenceBoost = clampFloat(json.optDouble("voice_presence_boost", voicePresenceBoost), 0f, 0.8f);
        if (json.has("agc_voice_enabled")) agcVoiceEnabled = json.optBoolean("agc_voice_enabled", agcVoiceEnabled);
        if (json.has("agc_voice_target")) agcVoiceTarget = clampFloat(json.optDouble("agc_voice_target", agcVoiceTarget), 2000f, 16000f);
        if (json.has("limiter_enabled")) limiterEnabled = json.optBoolean("limiter_enabled", limiterEnabled);
        if (json.has("limiter_knee")) limiterKnee = clampFloat(json.optDouble("limiter_knee", limiterKnee), 18000f, 31500f);
        if (json.has("fade_ramp_ms")) fadeRampMs = clampInt(json.optInt("fade_ramp_ms", fadeRampMs), 0, 500);
        if (json.has("dither_enabled")) ditherEnabled = json.optBoolean("dither_enabled", ditherEnabled);
        if (json.has("verbose_hal_logs")) verboseHalLogs = json.optBoolean("verbose_hal_logs", verboseHalLogs);
        if (json.has("monitor_sidetone_gain")) monitorSidetoneGain = clampFloat(json.optDouble("monitor_sidetone_gain", monitorSidetoneGain), 0f, 0.5f);
        if (json.has("stereo_bias_mode")) stereoBiasMode = json.optString("stereo_bias_mode", stereoBiasMode);
        if (json.has("translator_coord_enabled")) translatorCoordEnabled = json.optBoolean("translator_coord_enabled", translatorCoordEnabled);
        if (json.has("translator_relay_enabled")) {
            translatorRelayEnabled = json.optBoolean("translator_relay_enabled", translatorRelayEnabled);
            if (translatorRelayEnabled) translatorRelay.start(translatorRelayPort);
            else {
                stopTeammateCapture();
                translatorRelay.stop();
            }
        }
        if (json.has("translator_relay_port")) {
            int p = clampInt(json.optInt("translator_relay_port", translatorRelayPort), 1024, 65535);
            if (p != translatorRelayPort) {
                translatorRelayPort = p;
                if (translatorRelayEnabled) translatorRelay.start(translatorRelayPort);
            }
        }
        if (json.has("capture_teammate_audio")) captureTeammateAudio = json.optBoolean("capture_teammate_audio", captureTeammateAudio);
    }

    private void applyNamedPreset(String presetName) {
        String p = presetName == null ? "codm" : presetName.trim().toLowerCase(Locale.US);
        preset = p;
        switch (p) {
            case "codm":
                enabled = true;
                autoOnMic = true;
                targetMode = "codm";
                manualOverride = false;
                gain = 0.45f;
                micGain = 1.30f;
                masterOutGain = 1.0f;
                mixRealMic = true;
                duckOnVoice = true;
                duckDepth = 0.38f;
                keepaliveSilence = true;
                preferVoipRate = true;
                forceMonoInject = true;
                musicHpHz = 75;
                musicLpHz = 9000;
                micNoiseGateEnabled = true;
                micNoiseGateThreshold = 200f;
                voicePresenceBoost = 0.22f;
                limiterEnabled = true;
                break;
            case "codm_loud":
                enabled = true;
                autoOnMic = true;
                targetMode = "codm";
                gain = 0.72f;
                micGain = 1.45f;
                masterOutGain = 1.05f;
                mixRealMic = true;
                duckOnVoice = true;
                duckDepth = 0.30f;
                keepaliveSilence = true;
                preferVoipRate = true;
                forceMonoInject = true;
                musicHpHz = 90;
                musicLpHz = 10000;
                micNoiseGateEnabled = true;
                agcVoiceEnabled = true;
                voicePresenceBoost = 0.30f;
                break;
            case "voice_priority":
                enabled = true;
                autoOnMic = true;
                gain = 0.28f;
                micGain = 1.55f;
                mixRealMic = true;
                duckOnVoice = true;
                duckDepth = 0.22f;
                musicHpHz = 110;
                musicLpHz = 7500;
                micNoiseGateEnabled = true;
                agcVoiceEnabled = true;
                voicePresenceBoost = 0.35f;
                break;
            case "music_blast":
                enabled = true;
                gain = 0.90f;
                micGain = 1.15f;
                mixRealMic = true;
                duckOnVoice = false;
                musicHpHz = 0;
                musicLpHz = 12000;
                limiterEnabled = true;
                break;
            case "comms":
                enabled = true;
                autoOnMic = true;
                targetMode = "comms";
                gain = 0.36f;
                micGain = 1.35f;
                mixRealMic = true;
                duckOnVoice = true;
                duckDepth = 0.32f;
                preferVoipRate = true;
                musicHpHz = 85;
                micNoiseGateEnabled = true;
                break;
            default:
                preset = "custom";
                break;
        }
        logCat("DSP", "Applied bridge preset: " + preset);
    }

    private synchronized void loadOrCreateStateFile() {
        try {
            if (!stateFile.exists()) {
                saveStateFile();
                return;
            }
            byte[] data;
            try (FileInputStream fis = new FileInputStream(stateFile)) {
                data = new byte[(int) Math.min(stateFile.length(), 65536)];
                int read = fis.read(data);
                if (read <= 0) return;
                String raw = new String(data, 0, read, StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(raw);
                applyJsonConfigFields(json);
                lastStateModified = stateFile.lastModified();
            }
        } catch (Throwable t) {
            logCat("WARN", "State read warning: " + t.getMessage());
        }
    }

    private synchronized void saveStateFile() {
        try {
            JSONObject obj = buildConfigJson();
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
            logCat("WARN", "State write warning: " + t.getMessage());
        }
    }

    private JSONObject buildConfigJson() throws Exception {
        JSONObject obj = new JSONObject();
        obj.put("enabled", enabled);
        obj.put("auto_on_mic", autoOnMic);
        obj.put("target_mode", targetMode);
        obj.put("manual_override", manualOverride);
        obj.put("manual_target_pkg", manualTargetPkg == null ? "" : manualTargetPkg);
        obj.put("manual_target_label", manualTargetLabel == null ? "" : manualTargetLabel);
        obj.put("manual_target_uid", manualTargetUid);
        obj.put("mic_release_hold_ms", micReleaseHoldMs);
        obj.put("preset", preset == null ? "custom" : preset);
        obj.put("ipc_port", ipcPort);
        obj.put("keepalive_silence", keepaliveSilence);
        obj.put("preroll_ms", prerollMs);
        obj.put("prefer_voip_rate", preferVoipRate);
        obj.put("preferred_sample_rate", preferredSampleRate);
        obj.put("force_mono_inject", forceMonoInject);
        obj.put("nonblocking_inject", nonblockingInject);
        obj.put("chunk_ms", chunkMs);
        obj.put("auto_recover_policy", autoRecoverPolicy);
        obj.put("max_recover_attempts", maxRecoverAttempts);
        obj.put("recover_backoff_ms", recoverBackoffMs);
        obj.put("capture_game_audio", captureGameAudio);
        obj.put("capture_all_apps", captureAllApps);
        obj.put("dual_render_speaker", dualRenderSpeaker);
        obj.put("exclude_self_uid", excludeSelfUid);
        obj.put("include_voice_comm_rule", includeVoiceCommRule);
        obj.put("include_generic_mic_rule", includeGenericMicRule);
        obj.put("bt_sco_compat_mode", btScoCompatMode);
        obj.put("input_device_policy", inputDevicePolicy);
        obj.put("preferred_input_device_id", preferredInputDeviceId);
        obj.put("mic_source_preference", micSourcePreference);
        obj.put("gain", Math.round(gain * 100.0) / 100.0);
        obj.put("mic_gain", Math.round(micGain * 100.0) / 100.0);
        obj.put("master_out_gain", Math.round(masterOutGain * 100.0) / 100.0);
        obj.put("mute_music", muteMusic);
        obj.put("mute_voice", muteVoice);
        obj.put("mix_mic", mixRealMic);
        obj.put("duck_on_voice", duckOnVoice);
        obj.put("duck_depth", Math.round(duckDepth * 100.0) / 100.0);
        obj.put("duck_threshold", Math.round(duckThreshold));
        obj.put("duck_attack_ms", duckAttackMs);
        obj.put("duck_release_ms", duckReleaseMs);
        obj.put("mic_noise_gate_enabled", micNoiseGateEnabled);
        obj.put("mic_noise_gate_threshold", Math.round(micNoiseGateThreshold));
        obj.put("music_hp_hz", musicHpHz);
        obj.put("music_lp_hz", musicLpHz);
        obj.put("voice_presence_boost", Math.round(voicePresenceBoost * 100.0) / 100.0);
        obj.put("agc_voice_enabled", agcVoiceEnabled);
        obj.put("agc_voice_target", Math.round(agcVoiceTarget));
        obj.put("limiter_enabled", limiterEnabled);
        obj.put("limiter_knee", Math.round(limiterKnee));
        obj.put("fade_ramp_ms", fadeRampMs);
        obj.put("dither_enabled", ditherEnabled);
        obj.put("verbose_hal_logs", verboseHalLogs);
        obj.put("monitor_sidetone_gain", Math.round(monitorSidetoneGain * 100.0) / 100.0);
        obj.put("stereo_bias_mode", stereoBiasMode);
        obj.put("translator_coord_enabled", translatorCoordEnabled);
        obj.put("translator_relay_enabled", translatorRelayEnabled);
        obj.put("translator_relay_port", translatorRelayPort);
        obj.put("capture_teammate_audio", captureTeammateAudio);
        return obj;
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
                        boolean prevManualOverride = manualOverride;
                        boolean prevDual = dualRenderSpeaker;
                        boolean prevGameCap = captureGameAudio;
                        boolean prevAllApps = captureAllApps;
                        boolean prevMono = forceMonoInject;
                        int prevPrefRate = preferredSampleRate;
                        String prevTarget = targetMode;
                        String prevManualPkg = manualTargetPkg;

                        loadOrCreateStateFile();
                        boolean structuralChange = prevEnabled != enabled
                                || prevAuto != autoOnMic
                                || prevMix != mixRealMic
                                || prevManualOverride != manualOverride
                                || prevDual != dualRenderSpeaker
                                || prevGameCap != captureGameAudio
                                || prevAllApps != captureAllApps
                                || prevMono != forceMonoInject
                                || prevPrefRate != preferredSampleRate
                                || !prevTarget.equals(targetMode)
                                || !safeEq(prevManualPkg, manualTargetPkg);

                        if (structuralChange) {
                            logCat("WATCHER", "Config updated via state.json: enabled=" + enabled
                                    + ", auto=" + autoOnMic + ", target=" + targetMode
                                    + (manualOverride ? ", manualOverride=" + manualTargetPkg : ""));
                            boolean rebuildNeeded = policyActive && (prevDual != dualRenderSpeaker
                                    || prevGameCap != captureGameAudio
                                    || prevAllApps != captureAllApps
                                    || prevMono != forceMonoInject
                                    || prevPrefRate != preferredSampleRate);
                            if (rebuildNeeded) {
                                lastWorkingConfig = null;
                                stopAudioPipeline();
                            }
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
                    clearActiveMicState();
                    writeLiveStatusSnapshot();
                }
            } catch (InterruptedException ignored) {
                if (!running.get()) break;
            } catch (Throwable t) {
                logCat("WARN", "Watcher error: " + t.getMessage());
            }
        }
    }

    private void clearActiveMicState() {
        externalMicActive = false;
        activeMicPkg = "";
        activeMicLabel = "";
        activeMicUid = -1;
        activeMicSource = "";
    }

    private synchronized void evaluateMicAndSyncPipeline(boolean forceLogTransition) {
        if (!enabled) {
            clearActiveMicState();
            if (policyActive || audioPumpThread != null) {
                stopAudioPipeline();
            }
            return;
        }

        BridgeAudioProbe.MicConsumerInfo consumer = detectExternalMicConsumers();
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
            if (consumer.sampleRate == 16000 || consumer.sampleRate == 44100 || consumer.sampleRate == 48000) {
                activeConsumerSampleRate = consumer.sampleRate;
            }

            if (!previouslyDetected || !safeEq(activeMicPkg, prevPkg)) {
                String who = !activeMicLabel.isEmpty() ? activeMicLabel + " (" + activeMicPkg + ")"
                        : (!activeMicPkg.isEmpty() ? activeMicPkg
                        : (activeMicUid > 0 ? "UID " + activeMicUid : "External App"));
                logCat("WATCHER", "Mic consumer detected: " + who
                        + " [src=" + activeMicSource
                        + (consumer.sampleRate > 0 ? ", sr=" + consumer.sampleRate + "Hz" : "")
                        + ", mode=" + audioModeLabel(currentAudioMode) + "]");
                writeLiveStatusSnapshot();
            }
        } else {
            boolean withinGrace = autoOnMic && previouslyDetected && (now - lastExternalMicSeenMs) < micReleaseHoldMs;
            if (!withinGrace) {
                if (previouslyDetected) {
                    logCat("WATCHER", "External app released microphone — returning bridge to standby.");
                }
                clearActiveMicState();
                activeConsumerSampleRate = 0;
                if (previouslyDetected) {
                    writeLiveStatusSnapshot();
                }
            }
        }

        boolean shouldRouteNow = enabled && (manualOverride || !autoOnMic || (externalMicActive && consumerMatchesMode()));

        if (shouldRouteNow) {
            boolean pumpDead = !policyActive || audioPumpThread == null || !audioPumpThread.isAlive();
            if (!pumpDead && preferredSampleRate == 0 && activeConsumerSampleRate > 0
                    && activeSampleRate > 0 && activeConsumerSampleRate != activeSampleRate) {
                logCat("HAL", "Consumer capture stream is " + activeConsumerSampleRate
                        + " Hz (bridge was " + activeSampleRate + " Hz) — rebuilding AudioPolicy to match HAL 1:1.");
                lastWorkingConfig = null;
                stopAudioPipeline();
                pumpDead = true;
            }
            if (pumpDead) {
                if (consecutiveRecoverFailures > 0 && (!autoRecoverPolicy || consecutiveRecoverFailures >= maxRecoverAttempts)) {
                    return;
                }
                if (now - lastRecoverAttemptMs < (consecutiveRecoverFailures > 0 ? recoverBackoffMs : 0L)) {
                    return;
                }
                lastRecoverAttemptMs = now;
                startAudioPipeline();
                if (policyActive) {
                    consecutiveRecoverFailures = 0;
                    policyRebuilds++;
                } else {
                    consecutiveRecoverFailures++;
                    if (verboseHalLogs) {
                        logCat("HAL", "Recovery attempt " + consecutiveRecoverFailures + "/" + maxRecoverAttempts + " failed.");
                    }
                }
                writeLiveStatusSnapshot();
            } else {
                if (mixRealMic && realMicRecord == null && activeSampleRate > 0) {
                    openRealMicIfPermitted(activeSampleRate);
                } else if (!mixRealMic && realMicRecord != null) {
                    closeRealMic();
                }
            }
        } else {
            consecutiveRecoverFailures = 0;
            if (policyActive || audioPumpThread != null) {
                logCat("WATCHER", "Auto-On-Mic standby: AudioPolicy released cleanly until next mic request.");
                stopAudioPipeline();
                writeLiveStatusSnapshot();
            } else if (forceLogTransition && autoOnMic) {
                String targetDesc = !manualTargetPkg.isEmpty() ? targetMode + ":" + manualTargetPkg : targetMode;
                logCat("WATCHER", "Bridge ARMED (target=" + targetDesc + ") — waiting for app to request microphone.");
            }
        }
    }

    private boolean consumerMatchesMode() {
        if ("any".equals(targetMode) || "hybrid".equals(targetMode)) return true;

        String pkgLower = (activeMicPkg == null ? "" : activeMicPkg).toLowerCase(Locale.US);
        String manualLower = (manualTargetPkg == null ? "" : manualTargetPkg).toLowerCase(Locale.US);

        if (!manualLower.isEmpty() && (pkgLower.equals(manualLower) || pkgLower.startsWith(manualLower)
                || (manualTargetUid > 0 && activeMicUid == manualTargetUid))) {
            return true;
        }

        if ("manual".equals(targetMode)) {
            if (!manualLower.isEmpty()) {
                return pkgLower.contains(manualLower) || (manualTargetUid > 0 && activeMicUid == manualTargetUid);
            }
            return manualOverride;
        }

        boolean isVoiceComm = "VOICE_COMMUNICATION".equals(activeMicSource)
                || currentAudioMode == AudioManager.MODE_IN_COMMUNICATION
                || currentAudioMode == AudioManager.MODE_IN_CALL;

        if ("comms".equals(targetMode)) {
            for (String comm : BridgeAudioProbe.COMMS_PACKAGES) {
                if (pkgLower.startsWith(comm.toLowerCase(Locale.US))) return true;
            }
            return isVoiceComm;
        }

        // "codm" mode
        for (String codm : BridgeAudioProbe.CODM_PACKAGES) {
            if (pkgLower.startsWith(codm)) return true;
        }
        for (String hint : BridgeAudioProbe.GAME_VOICE_HINTS) {
            if (pkgLower.contains(hint)) return true;
        }
        if (pkgLower.isEmpty() && isVoiceComm) return true;
        return isVoiceComm;
    }

    private BridgeAudioProbe.MicConsumerInfo detectExternalMicConsumers() {
        return detectExternalMicConsumers(false);
    }

    private BridgeAudioProbe.MicConsumerInfo detectExternalMicConsumers(boolean forceDumpsys) {
        if (audioManager != null) {
            try {
                currentAudioMode = audioManager.getMode();
            } catch (Throwable ignored) {
            }
        }
        BridgeAudioProbe.MicConsumerInfo info = audioProbe.detectExternalMicConsumers(
                systemContext,
                audioManager,
                TARGET_PACKAGE,
                SHELL_PACKAGE,
                resolvedTargetUid,
                myRealMicSessionId,
                myLoopbackSessionId,
                manualOverride,
                manualTargetPkg,
                manualTargetLabel,
                manualTargetUid,
                forceDumpsys
        );
        if (info.silencedBySystem) {
            realMicSilenced = true;
        }

        BridgeAudioProbe.PlaybackProbeResult playback = audioProbe.probePlaybackOutputs(audioManager);
        playbackActiveCount = playback.activeCount;
        musicStreamActive = playback.musicStreamActive;
        lastOutputHealthLabel = audioProbe.buildOutputHealthLabel(
                enabled,
                policyActive,
                keepaliveSilence,
                liveMusicRms,
                liveMicRms,
                liveOutPeak,
                playback,
                activeSampleRate
        );
        return info;
    }

    private static boolean isCodmPackage(String pkg) {
        return BridgeAudioProbe.isCodmPackage(pkg);
    }

    private static String audioSourceLabel(int src) {
        return BridgeAudioProbe.audioSourceLabel(src);
    }

    private static String audioModeLabel(int mode) {
        return BridgeAudioProbe.audioModeLabel(mode);
    }

    private static final class PipelineDiag {
        String captureOutcome = "";
        String injectOutcome = "";
        String summary = "No AudioPolicy attempt completed";
    }

    private int[] resolveCandidateSampleRates() {
        if (preferredSampleRate == 16000) return new int[]{16000, 48000, 44100};
        if (preferredSampleRate == 44100) return new int[]{44100, 48000, 16000};
        if (preferredSampleRate == 48000) return new int[]{48000, 16000, 44100};

        if (activeConsumerSampleRate == 48000) return new int[]{48000, 16000, 44100};
        if (activeConsumerSampleRate == 16000) return new int[]{16000, 48000, 44100};
        if (activeConsumerSampleRate == 44100) return new int[]{44100, 48000, 16000};

        boolean voipPriority = preferVoipRate
                && ("codm".equals(targetMode) || "comms".equals(targetMode) || "manual".equals(targetMode)
                || currentAudioMode == AudioManager.MODE_IN_COMMUNICATION);
        if (voipPriority) {
            // Android 14+ (especially Samsung / Snapdragon VoIP HALs with 48 kHz communication profiles)
            // cleanly binds 48000 Hz first when live consumer rate isn't reported yet.
            return Build.VERSION.SDK_INT >= 34
                    ? new int[]{48000, 16000, 44100}
                    : new int[]{16000, 48000, 44100};
        }
        return new int[]{48000, 44100, 16000};
    }

    private int[][] resolveMaskPairs() {
        if (forceMonoInject) {
            return new int[][]{
                    {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_OUT_MONO},
                    {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_IN_MONO},
                    {AudioFormat.CHANNEL_OUT_MONO, AudioFormat.CHANNEL_OUT_MONO},
                    {AudioFormat.CHANNEL_OUT_MONO, AudioFormat.CHANNEL_IN_MONO},
                    {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_IN_STEREO},
            };
        }
        return new int[][]{
                {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_IN_STEREO},
                {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_OUT_MONO},
                {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_IN_MONO},
                {AudioFormat.CHANNEL_OUT_MONO, AudioFormat.CHANNEL_OUT_MONO},
                {AudioFormat.CHANNEL_OUT_MONO, AudioFormat.CHANNEL_IN_MONO},
        };
    }

    private synchronized void startAudioPipeline() {
        stopAudioPipeline();
        if (policyContext == null || audioManager == null) {
            lastError = "AudioManager unavailable in daemon context";
            logCat("ERR", lastError);
            return;
        }
        if (resolvedTargetUid <= 0) {
            resolvedTargetUid = resolvePackageUid(TARGET_PACKAGE);
        }

        final PipelineDiag diag = new PipelineDiag();
        boolean registered = false;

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

        final int[][] maskPairs = resolveMaskPairs();
        final int[] sampleRates = resolveCandidateSampleRates();
        final boolean matchTargetDefault = !captureAllApps && resolvedTargetUid > 0;

        if (!registered) {
            outer:
            for (int rate : sampleRates) {
                boolean[][] opts = new boolean[][]{
                        {matchTargetDefault, dualRenderSpeaker, excludeSelfUid, false},
                        {false, dualRenderSpeaker, excludeSelfUid, false},
                        {false, dualRenderSpeaker, false, true},
                        {false, false, false, true},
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
                    lastWorkingConfig = new WorkingPolicyConfig(true, true, rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_OUT_MONO, false, dualRenderSpeaker, excludeSelfUid, true);
                    registered = true;
                    break;
                }
                if (tryDirectSubmixFallback(rate, false, diag)) {
                    activeSampleRate = rate;
                    lastWorkingConfig = new WorkingPolicyConfig(true, false, rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_OUT_MONO, false, dualRenderSpeaker, excludeSelfUid, true);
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
            logCat("ERR", lastError);
            policyActive = false;
            return;
        }

        lastError = "";
        policyActive = true;
        audioStartRequested.set(true);
        probeHalEnvironmentSummary();

        final int pumpRate = activeSampleRate;
        final int capCh = activeCaptureChannels;
        final int injCh = activeInjectChannels;
        audioPumpThread = new Thread(() -> runPcmPumpLoop(pumpRate, capCh, injCh), "MicBridgeAudioPump");
        audioPumpThread.setPriority(Thread.MAX_PRIORITY);
        audioPumpThread.start();

        if (mixRealMic) {
            // Brief settle pause so target app's own VOICE_COMMUNICATION stream initializes cleanly first
            try {
                Thread.sleep(35L);
            } catch (InterruptedException ignored) {
            }
            openRealMicIfPermitted(activeSampleRate);
        }

        String targetDesc = !activeMicPkg.isEmpty() ? " -> " + activeMicPkg
                : (!manualTargetPkg.isEmpty() ? " -> " + manualTargetPkg + " (manual)" : "");
        logCat("HAL", "Audio bridge ACTIVE at " + activeSampleRate + " Hz (" + capCh + "ch->" + injCh + "ch"
                + ", spotuiUid=" + resolvedTargetUid + ", keepalive=" + keepaliveSilence
                + ", preroll=" + prerollMs + "ms, hp=" + musicHpHz + "Hz, gate=" + micNoiseGateEnabled
                + (!commDeviceDesc.isEmpty() ? ", comm=" + commDeviceDesc : "")
                + targetDesc + ")");
    }

    private void primeInjectTrackSilence(AudioTrack track, int sampleRate, int injectChannels) {
        if (track == null || prerollMs <= 0) return;
        try {
            int prerollFrames = Math.max(128, (sampleRate * prerollMs) / 1000);
            short[] silence = new short[prerollFrames * injectChannels];
            if (ditherEnabled) {
                for (int i = 0; i < silence.length; i++) {
                    silence[i] = (i & 1) == 0 ? (short) 1 : (short) -1;
                }
            }
            track.write(silence, 0, silence.length);
            if (verboseHalLogs) {
                logCat("HAL", "Primed injectTrack with " + prerollMs + "ms silence (" + silence.length + " samples)");
            }
        } catch (Throwable t) {
            if (verboseHalLogs) logCat("WARN", "Pre-roll write skipped: " + rootCauseMessage(t));
        }
    }

    private boolean tryRegisterPipeline(
            int sampleRate,
            int captureOutMask,
            int injectMask,
            boolean matchTargetUid,
            boolean dualRenderSpeakerFlag,
            boolean excludeSelfUidFlag,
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
                    sampleRate, captureOutMask, matchTargetUid, dualRenderSpeakerFlag
            );

            stage = "buildInjectMix";
            Object injectMix = buildInjectMix(
                    mixingRuleClass, mixingRuleBuilderClass, audioMixBuilderClass,
                    sampleRate, injectMask, includeGenericMicRule, includeVoiceCommRule, excludeSelfUidFlag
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
                    logAttempt(sampleRate, captureOutMask, injectMask, matchTargetUid, dualRenderSpeakerFlag, false, diag.summary);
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
            int injCh = channelCountFromMask(injectMask);
            primeInjectTrackSilence(candidateInject, sampleRate, injCh);
            candidateSink.startRecording();
            candidateInject.play();

            this.activeCapturePolicy = capPolicy;
            this.activeInjectPolicy = injPolicy;
            this.loopbackSink = candidateSink;
            this.myLoopbackSessionId = candidateSink.getAudioSessionId();
            this.injectTrack = candidateInject;
            this.activeCaptureChannels = channelCountFromMask(captureOutMask);
            this.activeInjectChannels = injCh;
            logCat("HAL", "Registered AudioPolicy (" + (splitPolicies ? "split" : "combined")
                    + ", rate=" + sampleRate
                    + ", capCh=" + activeCaptureChannels
                    + ", injCh=" + activeInjectChannels
                    + ", uidMatch=" + matchTargetUid
                    + ", exclSelf=" + excludeSelfUidFlag
                    + ", dualSpeaker=" + dualRenderSpeakerFlag + ")");
            return true;
        } catch (Throwable t) {
            String detail = "[" + stage + "] " + rootCauseMessage(t);
            diag.summary = detail;
            logAttempt(sampleRate, captureOutMask, injectMask, matchTargetUid, dualRenderSpeakerFlag, splitPolicies, detail);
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
            boolean dualRenderSpeakerFlag
    ) throws Exception {
        Object captureRuleBuilder = mixingRuleBuilderClass.getDeclaredConstructor().newInstance();
        invokeIfPresent(mixingRuleBuilderClass, captureRuleBuilder, "setTargetMixRole", new Class[]{int.class}, MIX_ROLE_PLAYERS);
        invokeIfPresentBool(mixingRuleBuilderClass, captureRuleBuilder, "allowPrivilegedMediaPlaybackCapture", new Class[]{boolean.class}, true);

        AudioAttributes mediaAttr = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .build();
        invokeAddMixRule(mixingRuleBuilderClass, captureRuleBuilder, RULE_MATCH_ATTRIBUTE_USAGE, mediaAttr);

        if (captureGameAudio) {
            AudioAttributes gameAttr = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .build();
            try {
                invokeAddMixRule(mixingRuleBuilderClass, captureRuleBuilder, RULE_MATCH_ATTRIBUTE_USAGE, gameAttr);
            } catch (Throwable ignored) {}
        }

        if (matchTargetUid && resolvedTargetUid > 0) {
            invokeAddMixRule(mixingRuleBuilderClass, captureRuleBuilder, RULE_MATCH_UID, resolvedTargetUid);
        }
        Object captureRule = mixingRuleBuilderClass.getDeclaredMethod("build").invoke(captureRuleBuilder);

        AudioFormat captureFormat = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(captureOutMask)
                .build();

        int captureFlags = dualRenderSpeakerFlag ? (ROUTE_FLAG_LOOP_BACK | ROUTE_FLAG_RENDER) : ROUTE_FLAG_LOOP_BACK;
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
            boolean excludeSelfUidFlag
    ) throws Exception {
        Object injectRuleBuilder = mixingRuleBuilderClass.getDeclaredConstructor().newInstance();
        invokeIfPresent(mixingRuleBuilderClass, injectRuleBuilder, "setTargetMixRole", new Class[]{int.class}, MIX_ROLE_INJECTOR);

        if (!includeMic && !includeVoiceComm) {
            includeVoiceComm = true;
        }
        final boolean reserveVoiceRecognitionForMic = excludeSelfUidFlag && "voice_recognition".equals(micSourcePreference);
        if (includeMic) {
            int[] micSources = new int[]{
                    MediaRecorder.AudioSource.DEFAULT,
                    MediaRecorder.AudioSource.MIC,
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    MediaRecorder.AudioSource.CAMCORDER,
                    MediaRecorder.AudioSource.UNPROCESSED,
                    10 // VOICE_PERFORMANCE
            };
            for (int src : micSources) {
                if (reserveVoiceRecognitionForMic && src == MediaRecorder.AudioSource.VOICE_RECOGNITION) {
                    continue;
                }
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
        if (excludeSelfUidFlag) {
            boolean excluded = invokeIfPresentBool(mixingRuleBuilderClass, injectRuleBuilder, "excludeMixRule",
                    new Class[]{int.class, Object.class}, RULE_MATCH_UID, Process.myUid());
            if (!excluded) {
                excluded = invokeIfPresentBool(mixingRuleBuilderClass, injectRuleBuilder, "excludeMixRule",
                        new Class[]{int.class, Object.class}, RULE_MATCH_UID, Integer.valueOf(Process.myUid()));
            }
            if (!excluded) {
                try {
                    // RULE_EXCLUSION_MASK = 0x8000 in AOSP AudioMixingRule
                    invokeAddMixRule(mixingRuleBuilderClass, injectRuleBuilder, RULE_MATCH_UID | 0x8000, Process.myUid());
                } catch (Throwable ignored) {}
            }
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
            if (rec != null) try { rec.release(); } catch (Throwable ignored) {}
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
            if (trk != null) try { trk.release(); } catch (Throwable ignored) {}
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
            invokeIfPresent(AudioAttributes.Builder.class, ab, "addTag", new Class[]{String.class}, "addr=" + mixReg);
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
            invokeIfPresent(AudioAttributes.Builder.class, ab, "addTag", new Class[]{String.class}, "addr=" + mixReg);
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

            final int[] injectMaskCandidates = forceMonoInject
                    ? new int[]{AudioFormat.CHANNEL_OUT_MONO, AudioFormat.CHANNEL_IN_MONO, AudioFormat.CHANNEL_IN_STEREO}
                    : new int[]{AudioFormat.CHANNEL_IN_STEREO, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.CHANNEL_IN_MONO};

            if (registerInjectFirst) {
                for (int injMask : injectMaskCandidates) {
                    Object injectMix = buildInjectMix(
                            mixingRuleClass, mixingRuleBuilderClass, audioMixBuilderClass,
                            sampleRate, injMask, includeGenericMicRule, includeVoiceCommRule, excludeSelfUid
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
                if (candidateInject == null) return false;

                stage = "submixCaptureSecond";
                Object captureMix = buildCaptureMix(
                        mixingRuleClass, mixingRuleBuilderClass, audioMixBuilderClass,
                        sampleRate, AudioFormat.CHANNEL_OUT_STEREO, false, dualRenderSpeaker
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
                        sampleRate, AudioFormat.CHANNEL_OUT_STEREO, false, dualRenderSpeaker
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
                            sampleRate, injMask, includeGenericMicRule, includeVoiceCommRule, excludeSelfUid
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
            primeInjectTrackSilence(candidateInject, sampleRate, this.activeInjectChannels);
            submixSink.startRecording();
            candidateInject.play();

            this.activeCapturePolicy = capPolicy;
            this.activeInjectPolicy = injPolicy;
            this.loopbackSink = submixSink;
            this.myLoopbackSessionId = submixSink.getAudioSessionId();
            this.injectTrack = candidateInject;
            this.activeCaptureChannels = 2;
            logCat("HAL", "Registered direct submix pipeline (injectFirst=" + registerInjectFirst
                    + ", rate=" + sampleRate + " Hz, injCh=" + this.activeInjectChannels + ")");
            return true;
        } catch (Throwable t) {
            String detail = "[" + stage + "] " + rootCauseMessage(t);
            diag.summary = detail;
            if (verboseHalLogs) {
                logCat("HAL", "Fallback directSubmix (" + sampleRate + "Hz, injectFirst=" + registerInjectFirst + ") failed: " + detail);
            }
            cleanupPolicies(capPolicy, injPolicy, submixSink, candidateInject);
            return false;
        }
    }

    private void logAttempt(int rate, int capMask, int injMask, boolean uid, boolean dual, boolean split, String detail) {
        if (!verboseHalLogs) return;
        String capLabel = (capMask == AudioFormat.CHANNEL_OUT_STEREO) ? "OUT_STEREO" : "OUT_MONO";
        String injLabel = (injMask == AudioFormat.CHANNEL_IN_STEREO)
                ? "STEREO"
                : (injMask == AudioFormat.CHANNEL_OUT_MONO ? "OUT_MONO" : "IN_MONO");
        logCat("HAL", "Attempt failed (rate=" + rate + ", cap=" + capLabel + ", inj=" + injLabel
                + ", uid=" + uid + ", dual=" + dual + ", split=" + split + "): " + detail);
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
            throw new IllegalStateException("addMixRule unavailable on this OS build");
        }
    }

    private void invokeIfPresent(Class<?> cls, Object target, String method, Class<?>[] paramTypes, Object... args) {
        invokeIfPresentBool(cls, target, method, paramTypes, args);
    }

    private boolean invokeIfPresentBool(Class<?> cls, Object target, String method, Class<?>[] paramTypes, Object... args) {
        try {
            Method m = cls.getDeclaredMethod(method, paramTypes);
            m.invoke(target, args);
            return true;
        } catch (Throwable ignored) {
            return false;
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
            if ("specific_id".equals(inputDevicePolicy) && preferredInputDeviceId > 0) {
                for (AudioDeviceInfo dev : inputs) {
                    if (dev.getId() == preferredInputDeviceId) return dev;
                }
            }
            AudioDeviceInfo builtIn = null;
            AudioDeviceInfo headset = null;
            AudioDeviceInfo usb = null;
            AudioDeviceInfo bt = null;
            for (AudioDeviceInfo dev : inputs) {
                int type = dev.getType();
                if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET && headset == null) headset = dev;
                else if (type == AudioDeviceInfo.TYPE_USB_HEADSET && usb == null) usb = dev;
                else if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && bt == null) bt = dev;
                else if (type == AudioDeviceInfo.TYPE_BUILTIN_MIC && builtIn == null) builtIn = dev;
            }
            if ("builtin".equals(inputDevicePolicy) && builtIn != null) return builtIn;
            if ("bt_sco".equals(inputDevicePolicy) && bt != null) return bt;
            if ("usb".equals(inputDevicePolicy) && usb != null) return usb;
            if (headset != null) return headset;
            if (usb != null) return usb;
            if (btScoCompatMode && bt != null) return bt;
            return builtIn;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int[] resolveRealMicSources() {
        if ("voice_communication".equals(micSourcePreference)) {
            return new int[]{MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.CAMCORDER};
        } else if ("camcorder".equals(micSourcePreference)) {
            return new int[]{MediaRecorder.AudioSource.CAMCORDER, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC};
        } else if ("unprocessed".equals(micSourcePreference)) {
            return new int[]{MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC};
        } else if ("mic".equals(micSourcePreference)) {
            return new int[]{MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.DEFAULT};
        }
        return new int[]{
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.CAMCORDER,
                MediaRecorder.AudioSource.UNPROCESSED,
                MediaRecorder.AudioSource.MIC
        };
    }

    private void probeHalEnvironmentSummary() {
        String comm = audioProbe.probeCommunicationDeviceDesc(audioManager);
        if (!comm.isEmpty()) commDeviceDesc = comm;
        String op = audioProbe.probeShellRecordAudioAppOp(SHELL_PACKAGE);
        if (!op.isEmpty()) shellRecordAudioOp = op;
    }

    @SuppressLint("MissingPermission")
    private void openRealMicIfPermitted(int sampleRate) {
        closeRealMic();
        realMicSilenced = false;
        silencedWarnLogged = false;
        AudioDeviceInfo preferredMic = findPhysicalInputDevice();
        int[] sources = resolveRealMicSources();
        for (int src : sources) {
            try {
                int minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (minBuf <= 0) minBuf = (sampleRate / 10) * 2;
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
                    activeInputDeviceName = preferredMic != null && preferredMic.getProductName() != null
                            ? preferredMic.getProductName().toString()
                            : "Default Mic";
                    logCat("DSP", "Hardware voice mic opened (" + audioSourceLabel(src) + ", " + sampleRate + " Hz, "
                            + activeInputDeviceName
                            + (!shellRecordAudioOp.isEmpty() ? ", appop=" + shellRecordAudioOp : "") + ")");
                    return;
                } else {
                    rec.release();
                }
            } catch (Throwable t) {
                if (verboseHalLogs) {
                    logCat("WARN", "Real mic src=" + src + " unavailable: " + rootCauseMessage(t));
                }
            }
        }
    }

    private void closeRealMic() {
        AudioRecord rec = realMicRecord;
        realMicRecord = null;
        myRealMicSessionId = -1;
        realMicSilenced = false;
        silencedWarnLogged = false;
        activeInputDeviceName = "";
        if (rec != null) {
            try { rec.stop(); } catch (Throwable ignored) {}
            try { rec.release(); } catch (Throwable ignored) {}
        }
    }

    private void runPcmPumpLoop(int sampleRate, int captureChannels, int injectChannels) {
        final int stepMs = clampInt(chunkMs, 10, 40);
        final int framesPerChunk = Math.max(160, (sampleRate * stepMs) / 1000);
        final short[] musicBuf = new short[framesPerChunk * captureChannels];
        final short[] micScratch = new short[framesPerChunk * 2];
        final short[] micRing = new short[Math.max(4096, framesPerChunk * 8)];
        int micRingHead = 0;
        int micRingTail = 0;
        int micRingCount = 0;
        final short[] micBuf = new short[framesPerChunk * 2];
        final short[] outBuf = new short[framesPerChunk * injectChannels * 2];

        boolean loggedFirstFrame = false;
        dspRack.reset();

        final long chunkDurationNs = (framesPerChunk * 1_000_000_000L) / Math.max(8000, sampleRate);
        long nextClockNs = System.nanoTime();

        while (running.get() && audioStartRequested.get() && enabled) {
            AudioRecord sink = loopbackSink;
            AudioTrack inject = injectTrack;
            if (sink == null || inject == null) break;

            int readMusicShorts = sink.read(musicBuf, 0, musicBuf.length, AudioRecord.READ_NON_BLOCKING);
            if (readMusicShorts < 0) {
                underrunCount++;
                lastError = "Loopback AudioRecord read error: " + readMusicShorts;
                logCat("WARN", lastError);
                break;
            }

            if (translatorRelayEnabled && !teammateCaptureActive && captureGameAudio && readMusicShorts > 0) {
                translatorRelay.publishAudioFrame(musicBuf, readMusicShorts, sampleRate, captureChannels);
            }

            AudioRecord mic = (mixRealMic && !muteVoice) ? realMicRecord : null;
            if (mic != null) {
                try {
                    int nMic = mic.read(micScratch, 0, micScratch.length, AudioRecord.READ_NON_BLOCKING);
                    for (int k = 0; k < nMic; k++) {
                        if (micRingCount == micRing.length) {
                            micRingHead = (micRingHead + 1) % micRing.length;
                            micRingCount--;
                        }
                        micRing[micRingTail] = micScratch[k];
                        micRingTail = (micRingTail + 1) % micRing.length;
                        micRingCount++;
                    }
                } catch (Throwable ignored) {
                }
            } else {
                micRingHead = 0;
                micRingTail = 0;
                micRingCount = 0;
            }

            float vGain = (mixRealMic && !muteVoice) ? micGain : 0f;
            boolean hasMusic = readMusicShorts > 0;
            int framesToWrite;
            if (hasMusic) {
                framesToWrite = Math.max(1, readMusicShorts / captureChannels);
            } else if (micRingCount > 0) {
                framesToWrite = Math.min(framesPerChunk, micRingCount);
            } else {
                framesToWrite = 0;
            }

            if (hasMusic && !loggedFirstFrame) {
                loggedFirstFrame = true;
                logCat("DSP", "PCM pump active (" + captureChannels + "ch -> " + injectChannels + "ch, "
                        + framesToWrite + " frames/" + stepMs + "ms, keepalive=" + keepaliveSilence + ")");
            }

            int readMic = Math.min(framesToWrite, micRingCount);
            for (int k = 0; k < readMic; k++) {
                micBuf[k] = micRing[micRingHead];
                micRingHead = (micRingHead + 1) % micRing.length;
                micRingCount--;
            }

            if (!hasMusic && readMic <= 0) {
                liveMusicRms = 0f;
                liveMicRms = 0f;
                liveOutPeak = 0f;
                liveDuckPct = 0;

                if (keepaliveSilence) {
                    dspRack.fillKeepAliveSilence(outBuf, framesPerChunk * injectChannels, ditherEnabled);
                    int written = writeInjectFrames(inject, outBuf, framesPerChunk * injectChannels);
                    if (written < 0) {
                        underrunCount++;
                        lastError = "Injector keepalive write error: " + written;
                        logCat("WARN", lastError);
                        break;
                    }
                    silenceFramesPumped += framesPerChunk;
                    framesPumped += framesPerChunk;
                    nextClockNs += chunkDurationNs;
                    long sleepNs = nextClockNs - System.nanoTime();
                    if (sleepNs > 500_000L && sleepNs < 80_000_000L) {
                        try {
                            Thread.sleep(sleepNs / 1_000_000L, (int) (sleepNs % 1_000_000L));
                        } catch (InterruptedException ignored) {
                            if (!running.get()) break;
                        }
                    } else if (sleepNs < -chunkDurationNs * 2L) {
                        nextClockNs = System.nanoTime();
                    }
                } else {
                    try {
                        Thread.sleep(10L);
                    } catch (InterruptedException ignored) {
                        if (!running.get()) break;
                    }
                    nextClockNs = System.nanoTime();
                }
                continue;
            } else {
                nextClockNs = System.nanoTime();
            }

            BridgeDspRack.ProcessResult res = dspRack.processBlock(
                    musicBuf, captureChannels, hasMusic,
                    micBuf, readMic, outBuf, framesToWrite, injectChannels,
                    sampleRate, stepMs, fadeRampMs, gain, vGain, masterOutGain,
                    muteMusic, duckOnVoice, duckDepth, duckThreshold, duckAttackMs, duckReleaseMs,
                    micNoiseGateEnabled, micNoiseGateThreshold, agcVoiceEnabled, agcVoiceTarget,
                    voicePresenceBoost, musicHpHz, musicLpHz, limiterEnabled, limiterKnee,
                    ditherEnabled, stereoBiasMode
            );
            liveMusicRms = res.musicRms;
            liveMicRms = res.micRms;
            liveOutPeak = res.outPeak;
            liveDuckPct = res.duckPct;
            clipCount += res.clips;

            int written = writeInjectFrames(inject, outBuf, framesToWrite * injectChannels);
            if (written < 0) {
                underrunCount++;
                lastError = "Injector AudioTrack write error: " + written;
                logCat("WARN", lastError);
                break;
            }
            framesPumped += framesToWrite;
        }
    }

    private int writeInjectFrames(AudioTrack inject, short[] buf, int samples) {
        if (!nonblockingInject) {
            return inject.write(buf, 0, samples);
        }
        int offset = 0;
        int retries = 0;
        while (offset < samples && running.get() && audioStartRequested.get()) {
            int n = inject.write(buf, offset, samples - offset, AudioTrack.WRITE_NON_BLOCKING);
            if (n < 0) return n;
            if (n == 0) {
                retries++;
                if (retries > 8) return offset;
                try {
                    Thread.sleep(2L);
                } catch (InterruptedException e) {
                    return offset;
                }
            } else {
                offset += n;
            }
        }
        return offset;
    }

    // -------------------------------------------------------------------------
    // Teammate Voice AudioPolicy Capture -> BridgeTranslatorRelay (:8766)
    // Captures USAGE_VOICE_COMMUNICATION + USAGE_GAME excluding SpotUI's own UID
    // while keeping ROUTE_FLAG_RENDER enabled so the player still hears teammates.
    // -------------------------------------------------------------------------
    private synchronized void syncTeammateTranslatorCapture() {
        boolean wantCapture = running.get()
                && translatorRelayEnabled
                && captureTeammateAudio
                && translatorRelay.isServerActive()
                && translatorRelay.hasClients();

        if (!wantCapture) {
            if (teammateCaptureActive || teammateCaptureThread != null) {
                stopTeammateCapture();
            }
            return;
        }

        if (teammateCaptureActive && teammateCaptureThread != null && teammateCaptureThread.isAlive()) {
            return;
        }
        startTeammateCapture();
    }

    @SuppressLint("MissingPermission")
    private synchronized void startTeammateCapture() {
        stopTeammateCapture();
        if (policyContext == null || audioManager == null) return;
        try {
            Class<?> mixingRuleClass = Class.forName("android.media.audiopolicy.AudioMixingRule");
            Class<?> mixingRuleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder");
            Class<?> audioMixClass = Class.forName("android.media.audiopolicy.AudioMix");
            Class<?> audioMixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix$Builder");
            Class<?> audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy");
            Class<?> audioPolicyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy$Builder");

            Object ruleBuilder = mixingRuleBuilderClass.getDeclaredConstructor().newInstance();
            invokeIfPresent(mixingRuleBuilderClass, ruleBuilder, "setTargetMixRole", new Class[]{int.class}, MIX_ROLE_PLAYERS);
            invokeIfPresentBool(mixingRuleBuilderClass, ruleBuilder, "allowPrivilegedMediaPlaybackCapture", new Class[]{boolean.class}, true);

            AudioAttributes vcAttr = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build();
            invokeAddMixRule(mixingRuleBuilderClass, ruleBuilder, RULE_MATCH_ATTRIBUTE_USAGE, vcAttr);
            AudioAttributes gameAttr = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build();
            try { invokeAddMixRule(mixingRuleBuilderClass, ruleBuilder, RULE_MATCH_ATTRIBUTE_USAGE, gameAttr); } catch (Throwable ignored) {}

            if (resolvedTargetUid > 0) {
                try {
                    invokeAddMixRule(mixingRuleBuilderClass, ruleBuilder, RULE_MATCH_UID | 0x8000, resolvedTargetUid);
                } catch (Throwable ignored) {
                }
            }
            Object rule = mixingRuleBuilderClass.getDeclaredMethod("build").invoke(ruleBuilder);

            final int sampleRate = 16000;
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
            Object mixBuilder = audioMixBuilderClass.getDeclaredConstructor(mixingRuleClass).newInstance(rule);
            audioMixBuilderClass.getDeclaredMethod("setFormat", AudioFormat.class).invoke(mixBuilder, fmt);
            audioMixBuilderClass.getDeclaredMethod("setRouteFlags", int.class).invoke(mixBuilder, ROUTE_FLAG_LOOP_BACK | ROUTE_FLAG_RENDER);
            Object mix = audioMixBuilderClass.getDeclaredMethod("build").invoke(mixBuilder);

            Object polBuilder = audioPolicyBuilderClass.getDeclaredConstructor(Context.class).newInstance(policyContext);
            invokeIfPresent(audioPolicyBuilderClass, polBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
            audioPolicyBuilderClass.getDeclaredMethod("addMix", audioMixClass).invoke(polBuilder, mix);
            Object policy = audioPolicyBuilderClass.getDeclaredMethod("build").invoke(polBuilder);

            int reg = (Integer) AudioManager.class.getDeclaredMethod("registerAudioPolicy", audioPolicyClass).invoke(audioManager, policy);
            if (reg != 0) {
                logCat("WARN", "Teammate translator capture AudioPolicy rejected (" + reg + "); translator can fall back to Mic/MediaProjection.");
                return;
            }
            Method createSink = audioPolicyClass.getDeclaredMethod("createAudioRecordSink", audioMixClass);
            AudioRecord rec = (AudioRecord) createSink.invoke(policy, mix);
            if (rec == null || rec.getState() != AudioRecord.STATE_INITIALIZED) {
                if (rec != null) try { rec.release(); } catch (Throwable ignored) {}
                unregisterSinglePolicy(policy);
                logCat("WARN", "Teammate translator AudioRecord sink uninitialized.");
                return;
            }
            rec.startRecording();
            teammateCapturePolicy = policy;
            teammateCaptureRecord = rec;
            teammateCaptureSessionId = rec.getAudioSessionId();
            teammateCaptureActive = true;

            teammateCaptureThread = new Thread(() -> {
                short[] buf = new short[640]; // 40ms @ 16kHz mono
                logCat("HAL", "Teammate Voice Capture -> Translator Relay ACTIVE (16kHz mono on :" + translatorRelayPort + ")");
                while (running.get() && teammateCaptureActive && translatorRelay.hasClients()) {
                    AudioRecord r = teammateCaptureRecord;
                    if (r == null) break;
                    int n = r.read(buf, 0, buf.length);
                    if (n > 0) {
                        translatorRelay.publishAudioFrame(buf, n, sampleRate, 1);
                    } else if (n < 0) {
                        break;
                    }
                }
            }, "TeammateTranslatorCapture");
            teammateCaptureThread.setDaemon(true);
            teammateCaptureThread.start();
        } catch (Throwable t) {
            stopTeammateCapture();
            logCat("WARN", "Teammate translator capture unavailable: " + rootCauseMessage(t));
        }
    }

    private synchronized void stopTeammateCapture() {
        teammateCaptureActive = false;
        teammateCaptureSessionId = -1;
        Thread th = teammateCaptureThread;
        teammateCaptureThread = null;
        if (th != null && th != Thread.currentThread()) {
            th.interrupt();
            try { th.join(250L); } catch (InterruptedException ignored) {}
        }
        AudioRecord rec = teammateCaptureRecord;
        teammateCaptureRecord = null;
        if (rec != null) {
            try { rec.stop(); } catch (Throwable ignored) {}
            try { rec.release(); } catch (Throwable ignored) {}
        }
        Object pol = teammateCapturePolicy;
        teammateCapturePolicy = null;
        unregisterSinglePolicy(pol);
    }

    private synchronized void stopAudioPipeline() {
        audioStartRequested.set(false);
        policyActive = false;
        liveMusicRms = 0f;
        liveMicRms = 0f;
        liveOutPeak = 0f;
        liveDuckPct = 0;

        Thread pump = audioPumpThread;
        audioPumpThread = null;
        if (pump != null && pump != Thread.currentThread()) {
            pump.interrupt();
            try { pump.join(450L); } catch (InterruptedException ignored) {}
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
        int retries = 0;
        while (running.get()) {
            try (ServerSocket server = new ServerSocket()) {
                server.setReuseAddress(true);
                server.bind(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), ipcPort));
                retries = 0;
                logCat("IPC", "IPC Server listening on 127.0.0.1:" + ipcPort);
                while (running.get()) {
                    try {
                        Socket client = server.accept();
                        client.setSoTimeout(3000);
                        handleIpcClient(client);
                    } catch (Throwable t) {
                        if (running.get()) {
                            logCat("WARN", "IPC accept warning: " + t.getMessage());
                        }
                    }
                }
            } catch (Throwable t) {
                retries++;
                lastError = "IPC Server bind failed on port " + ipcPort + ": " + t.getMessage();
                logCat("ERR", lastError);
                if (!running.get() || retries > 10) break;
                try {
                    Thread.sleep(1000L);
                } catch (InterruptedException ignored) {
                    if (!running.get()) break;
                }
            }
        }
    }

    private void handleIpcClient(Socket client) {
        try (Socket s = client;
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true)) {

            String line = in.readLine();
            if (line == null) return;
            String trimmed = line.trim();
            String upper = trimmed.toUpperCase(Locale.US);

            if ("PING".equals(upper)) {
                out.println("PONG");
            } else if ("STATUS".equals(upper) || "FEATURES".equals(upper)) {
                out.println(buildStatusJson().toString());
            } else if (upper.startsWith("SET ")) {
                String payload = trimmed.substring(4).trim();
                JSONObject req = new JSONObject(payload);
                boolean prevDual = dualRenderSpeaker;
                boolean prevGameCap = captureGameAudio;
                boolean prevAll = captureAllApps;
                boolean prevMono = forceMonoInject;
                int prevRate = preferredSampleRate;

                applyJsonConfigFields(req);
                if (policyActive && (prevDual != dualRenderSpeaker || prevGameCap != captureGameAudio
                        || prevAll != captureAllApps || prevMono != forceMonoInject || prevRate != preferredSampleRate)) {
                    lastWorkingConfig = null;
                    stopAudioPipeline();
                }
                saveStateFile();
                evaluateMicAndSyncPipeline(true);
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if (upper.startsWith("PRESET ")) {
                applyNamedPreset(trimmed.substring(7).trim());
                lastWorkingConfig = null;
                saveStateFile();
                evaluateMicAndSyncPipeline(true);
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if (upper.startsWith("MANUAL_CONNECT")) {
                String arg = trimmed.length() > 14 ? trimmed.substring(14).trim() : "";
                if (!arg.isEmpty()) {
                    manualTargetPkg = arg;
                    manualTargetUid = resolvePackageUid(arg);
                    manualTargetLabel = resolveFriendlyAppLabel(arg);
                }
                enabled = true;
                manualOverride = true;
                targetMode = "manual";
                saveStateFile();
                logCat("IPC", "Manual connect triggered (pkg=" + manualTargetPkg + ", uid=" + manualTargetUid + ")");
                evaluateMicAndSyncPipeline(true);
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if (upper.startsWith("ENABLE ")) {
                String v = trimmed.substring(7).trim();
                enabled = "1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v);
                saveStateFile();
                evaluateMicAndSyncPipeline(true);
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if (upper.startsWith("GAIN ")) {
                gain = clampFloat(Float.parseFloat(trimmed.substring(5).trim()), 0f, 1f);
                saveStateFile();
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if (upper.startsWith("MIX_MIC ")) {
                String v = trimmed.substring(8).trim();
                mixRealMic = "1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v);
                saveStateFile();
                evaluateMicAndSyncPipeline(true);
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if ("RESTART_AUDIO".equals(upper)) {
                lastWorkingConfig = null;
                consecutiveRecoverFailures = 0;
                stopAudioPipeline();
                if (enabled) evaluateMicAndSyncPipeline(true);
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if ("DETECT_AUDIO".equals(upper)) {
                BridgeAudioProbe.MicConsumerInfo snap = detectExternalMicConsumers(true);
                if (snap.detected && !snap.pkg.isEmpty()) {
                    logCat("WATCHER", "Manual Probe: mic held by " + snap.pkg + " (" + snap.sourceName + "), output=" + lastOutputHealthLabel);
                } else {
                    logCat("WATCHER", "Manual Probe: no external mic consumer; output=" + lastOutputHealthLabel);
                }
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if (upper.startsWith("TRANSLATOR_RELAY ")) {
                String v = trimmed.substring(17).trim();
                translatorRelayEnabled = "1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v);
                if (translatorRelayEnabled) {
                    translatorRelay.start(translatorRelayPort);
                } else {
                    stopTeammateCapture();
                    translatorRelay.stop();
                }
                saveStateFile();
                syncTeammateTranslatorCapture();
                writeLiveStatusSnapshot();
                out.println(buildStatusJson().toString());
            } else if (upper.startsWith("LOGS")) {
                String filter = trimmed.length() > 4 ? trimmed.substring(4).trim() : "";
                out.println(getLogsJson(filter).toString());
            } else if ("CLEAR_LOGS".equals(upper)) {
                synchronized (logRing) {
                    logRing.clear();
                }
                logCat("IPC", "Daemon log ring cleared.");
                out.println(getLogsJson("").toString());
            } else if ("LIST_DEVICES".equals(upper)) {
                out.println(getAudioDevicesJson().toString());
            } else if ("LIST_PACKAGES".equals(upper)) {
                out.println(getInstalledTargetPackagesJson().toString());
            } else if ("DIAGNOSTICS".equals(upper)) {
                out.println(buildFullDiagnosticsJson().toString());
            } else if ("STOP".equals(upper)) {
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
            logCat("WARN", "IPC client error: " + t.getMessage());
        }
    }

    private String computeBridgePhase() {
        if (!enabled) return "DISABLED";
        if (lastError != null && !lastError.isEmpty() && !policyActive) return "ERROR";
        if (policyActive) return manualOverride ? "MANUAL_ROUTING" : "ROUTING";
        if (autoOnMic) return "WAITING_FOR_MIC";
        return "ERROR";
    }

    private JSONObject buildStatusJson() {
        JSONObject obj = new JSONObject();
        try {
            obj = buildConfigJson();
            obj.put("ok", true);
            obj.put("version", DAEMON_VERSION);
            obj.put("feature_count", FEATURE_COUNT);
            obj.put("running", running.get());
            obj.put("policy_active", policyActive);
            obj.put("bridge_phase", computeBridgePhase());
            obj.put("mic_in_use", externalMicActive);
            obj.put("active_mic_pkg", activeMicPkg == null ? "" : activeMicPkg);
            obj.put("active_mic_label", activeMicLabel == null ? "" : activeMicLabel);
            obj.put("active_mic_uid", activeMicUid);
            obj.put("active_mic_source", activeMicSource == null ? "" : activeMicSource);
            obj.put("active_input_device", activeInputDeviceName == null ? "" : activeInputDeviceName);
            obj.put("real_mic_silenced", realMicSilenced);
            obj.put("shell_record_op", shellRecordAudioOp == null ? "" : shellRecordAudioOp);
            obj.put("comm_device", commDeviceDesc == null ? "" : commDeviceDesc);
            obj.put("audio_mode", currentAudioMode);
            obj.put("spotui_uid", resolvedTargetUid);
            obj.put("sample_rate", activeSampleRate);
            obj.put("consumer_sample_rate", activeConsumerSampleRate);
            obj.put("capture_channels", activeCaptureChannels);
            obj.put("inject_channels", activeInjectChannels);
            obj.put("music_rms", Math.round(liveMusicRms * 1000.0) / 1000.0);
            obj.put("mic_rms", Math.round(liveMicRms * 1000.0) / 1000.0);
            obj.put("out_peak", Math.round(liveOutPeak * 1000.0) / 1000.0);
            obj.put("duck_pct", liveDuckPct);
            boolean actualOut = policyActive && (liveMusicRms > 0.002f || liveMicRms > 0.002f || liveOutPeak > 0.006f);
            obj.put("actual_output_active", actualOut);
            obj.put("output_health_label", lastOutputHealthLabel == null ? "" : lastOutputHealthLabel);
            obj.put("playback_active_count", playbackActiveCount);
            obj.put("music_stream_active", musicStreamActive);
            obj.put("non_root_uid", Process.myUid());
            obj.put("execution_privilege", audioProbe.getExecutionPrivilegeLabel());
            obj.put("translator_relay_active", translatorRelay.isServerActive());
            obj.put("translator_clients", translatorRelay.getClientCount());
            obj.put("teammate_capture_active", teammateCaptureActive);
            obj.put("translator_rms", Math.round(translatorRelay.getLiveRms() * 1000.0) / 1000.0);
            obj.put("frames_pumped", framesPumped);
            obj.put("silence_frames", silenceFramesPumped);
            obj.put("underrun_count", underrunCount);
            obj.put("clip_count", clipCount);
            obj.put("policy_rebuilds", policyRebuilds);
            obj.put("uptime_sec", Math.max(0L, (System.currentTimeMillis() - startedAtMs) / 1000L));
            obj.put("last_error", lastError == null ? "" : lastError);
            obj.put("pid", Process.myPid());
            obj.put("uid", Process.myUid());
        } catch (Throwable ignored) {
        }
        return obj;
    }

    private JSONObject getLogsJson(String filter) {
        JSONObject obj = new JSONObject();
        try {
            JSONArray arr = new JSONArray();
            String f = filter == null ? "" : filter.trim().toLowerCase(Locale.US);
            synchronized (logRing) {
                for (String line : logRing) {
                    if (f.isEmpty() || line.toLowerCase(Locale.US).contains(f)) {
                        arr.put(line);
                    }
                }
            }
            obj.put("ok", true);
            obj.put("count", arr.length());
            obj.put("logs", arr);
        } catch (Throwable ignored) {
        }
        return obj;
    }

    private JSONObject getAudioDevicesJson() {
        return audioProbe.getAudioDevicesJson(audioManager);
    }

    private JSONObject getInstalledTargetPackagesJson() {
        return audioProbe.getInstalledTargetPackagesJson(systemContext, TARGET_PACKAGE);
    }

    private JSONObject buildFullDiagnosticsJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("status", buildStatusJson());
            obj.put("devices", getAudioDevicesJson().optJSONArray("devices"));
            obj.put("logs", getLogsJson("").optJSONArray("logs"));
            obj.put("ok", true);
        } catch (Throwable ignored) {
        }
        return obj;
    }

    private static boolean safeEq(String a, String b) {
        if (a == null) return b == null;
        return a.equals(b);
    }

    private void logCat(String category, String message) {
        String entry = "[" + timeFmt.format(new Date()) + "][" + category + "] " + message;
        synchronized (logRing) {
            while (logRing.size() >= MAX_LOG_RING) {
                logRing.removeFirst();
            }
            logRing.addLast(entry);
        }
        System.out.println(entry);
    }
}
