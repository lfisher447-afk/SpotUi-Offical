package com.spotui.bridge;

import android.annotation.SuppressLint;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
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
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Privileged Android AudioPolicy loopback + microphone stream injection daemon.
 * Executed via app_process under UID 2000 (ADB / fOxygen / AxManager / Shizuku shell) or UID 0 (root):
 *   CLASSPATH="$MODDIR/bridge.dex" app_process /system/bin com.spotui.bridge.MicBridgeDaemon "$MODDIR"
 */
public final class MicBridgeDaemon {

    private static final String TARGET_PACKAGE = "com.music.spotui";
    private static final String SHELL_PACKAGE = "com.android.shell";
    private static final int IPC_PORT = 8765;
    private static final int MAX_LOG_RING = 100;

    // Hidden AOSP AudioMixingRule / AudioMix constants
    private static final int RULE_MATCH_ATTRIBUTE_USAGE = 0x1;
    private static final int RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET = 0x2;
    private static final int RULE_MATCH_UID = 0x4;
    private static final int MIX_ROLE_PLAYERS = 0;
    private static final int MIX_ROLE_INJECTOR = 1;
    private static final int ROUTE_FLAG_RENDER = 0x1;
    private static final int ROUTE_FLAG_LOOP_BACK = 0x2;

    private final File modDir;
    private final File stateFile;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicBoolean audioStartRequested = new AtomicBoolean(false);
    private final Deque<String> logRing = new ArrayDeque<>(MAX_LOG_RING);
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private volatile boolean enabled = false;
    private volatile float gain = 0.85f;
    private volatile boolean mixRealMic = true;
    private volatile long lastStateModified = -1L;

    private volatile boolean policyActive = false;
    private volatile int resolvedTargetUid = -1;
    private volatile int activeSampleRate = 0;
    private volatile int activeCaptureChannels = 1;
    private volatile int activeInjectChannels = 1;
    private volatile String lastError = "";

    private Context systemContext;
    private Context policyContext;
    private AudioManager audioManager;

    private Object activeCapturePolicy;
    private Object activeInjectPolicy;
    private AudioRecord loopbackSink;
    private AudioTrack injectTrack;
    private AudioRecord realMicRecord;
    private Thread audioPumpThread;

    /**
     * Wraps system/package Context with an explicit UID-matched AttributionSource & opPackageName
     * so Android 12–16 (API 31–36) AudioRecord/AudioPolicy checks accept UID 2000 (com.android.shell)
     * instead of rejecting systemContext's "android" package identity.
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
    }

    private void run() {
        log("MicBridgeDaemon starting (PID=" + Process.myPid() + ", UID=" + Process.myUid()
                + ", SDK=" + Build.VERSION.SDK_INT + ", MODDIR=" + modDir.getAbsolutePath() + ")");

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log("Shutdown signal received; stopping audio bridge.");
            running.set(false);
            stopAudioPipeline();
        }, "MicBridgeShutdown"));

        bypassHiddenApiRestrictions();
        initContextAndAudioManager();
        loadOrCreateStateFile();

        Thread ipcThread = new Thread(this::runIpcServer, "MicBridgeIPC");
        ipcThread.setDaemon(false);
        ipcThread.start();

        Thread watcherThread = new Thread(this::runStateWatcher, "MicBridgeStateWatch");
        watcherThread.setDaemon(true);
        watcherThread.start();

        syncPipelineWithState();

        while (running.get()) {
            try {
                Thread.sleep(500L);
            } catch (InterruptedException ignored) {
                if (!running.get()) break;
            }
        }
        stopAudioPipeline();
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

        try {
            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Object at = null;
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
                    log("createPackageContext(com.android.shell) fallback to systemContext: " + rootCauseMessage(t2));
                }
            }
        }
        return new ShellContextWrapper(base, effectivePkg);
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

    private synchronized void loadOrCreateStateFile() {
        try {
            if (!stateFile.exists()) {
                saveStateFile();
                return;
            }
            byte[] data;
            try (FileInputStream fis = new FileInputStream(stateFile)) {
                data = new byte[(int) Math.min(stateFile.length(), 16384)];
                int read = fis.read(data);
                if (read <= 0) return;
                String raw = new String(data, 0, read, StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(raw);
                enabled = json.optBoolean("enabled", false);
                gain = (float) Math.max(0.0, Math.min(1.0, json.optDouble("gain", 0.85)));
                mixRealMic = json.optBoolean("mix_mic", true);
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
            obj.put("gain", Math.round(gain * 100.0) / 100.0);
            obj.put("mix_mic", mixRealMic);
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

    private void runStateWatcher() {
        while (running.get()) {
            try {
                Thread.sleep(250L);
                if (stateFile.exists()) {
                    long mod = stateFile.lastModified();
                    if (mod != lastStateModified) {
                        boolean prevEnabled = enabled;
                        boolean prevMix = mixRealMic;
                        loadOrCreateStateFile();
                        if (prevEnabled != enabled || prevMix != mixRealMic) {
                            log("State updated via file watcher: enabled=" + enabled + ", gain=" + gain + ", mix_mic=" + mixRealMic);
                            syncPipelineWithState();
                        }
                    }
                }
            } catch (InterruptedException ignored) {
                if (!running.get()) break;
            } catch (Throwable t) {
                log("State watcher error: " + t.getMessage());
            }
        }
    }

    private synchronized void syncPipelineWithState() {
        if (enabled) {
            if (!policyActive || audioPumpThread == null || !audioPumpThread.isAlive()) {
                startAudioPipeline();
            } else {
                if (mixRealMic && realMicRecord == null && activeSampleRate > 0) {
                    openRealMicIfPermitted(activeSampleRate);
                } else if (!mixRealMic && realMicRecord != null) {
                    closeRealMic();
                }
            }
        } else {
            if (policyActive || audioPumpThread != null) {
                stopAudioPipeline();
            }
        }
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

        // For MIX_ROLE_PLAYERS (capture), AOSP AudioPolicy.createAudioRecordSink calls
        // AudioFormat.inChannelMaskFromOutChannelMask(mix.getFormat().getChannelMask()),
        // which REQUIRES an OUT channel mask (CHANNEL_OUT_STEREO / CHANNEL_OUT_MONO).
        final int[][] maskPairs = new int[][]{
                {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_IN_MONO},
                {AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_IN_STEREO},
                {AudioFormat.CHANNEL_OUT_MONO, AudioFormat.CHANNEL_IN_MONO},
        };
        final int[] sampleRates = new int[]{48000, 44100, 16000};

        boolean registered = false;
        String lastStageFailure = "No AudioPolicy combination succeeded";

        outer:
        for (int rate : sampleRates) {
            for (int[] masks : maskPairs) {
                int capMask = masks[0];
                int injMask = masks[1];

                // 1) Preferred combined AudioPolicy (target UID + dual speaker render -> global)
                boolean[][] opts = new boolean[][]{
                        {true, true, true, false},   // matchUid, dualRender, excludeSelf, splitPolicy
                        {false, true, true, false},  // all USAGE_MEDIA, dualRender, excludeSelf, combined
                        {false, false, false, false},// all USAGE_MEDIA, loopback only, no exclude, combined
                        {false, true, false, true},  // split capture & inject AudioPolicies (dualRender)
                        {false, false, false, true}, // split capture & inject AudioPolicies (loopback only)
                };
                for (boolean[] opt : opts) {
                    if (opt[0] && resolvedTargetUid <= 0) continue;
                    String err = tryRegisterPipeline(rate, capMask, injMask, opt[0], opt[1], opt[2], opt[3]);
                    if (err == null) {
                        activeSampleRate = rate;
                        registered = true;
                        break outer;
                    }
                    lastStageFailure = err;
                }
            }
            // Last-chance direct REMOTE_SUBMIX sink + separate inject policy at this rate
            String submixErr = tryDirectSubmixFallback(rate);
            if (submixErr == null) {
                activeSampleRate = rate;
                registered = true;
                break;
            }
            lastStageFailure = submixErr;
        }

        if (!registered) {
            lastError = "AudioPolicy failed under UID=" + Process.myUid()
                    + " (" + policyContext.getOpPackageName() + "): " + lastStageFailure;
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
        log("Audio bridge ACTIVE at " + activeSampleRate + " Hz (" + capCh + "ch->" + injCh + "ch"
                + ", targetUid=" + resolvedTargetUid + ", mix_mic=" + mixRealMic + ", gain=" + gain + ")");
    }

    /**
     * @return null on success, or a diagnostic failure string on failure.
     */
    private String tryRegisterPipeline(
            int sampleRate,
            int captureOutMask,
            int injectInMask,
            boolean matchTargetUid,
            boolean dualRenderSpeaker,
            boolean excludeSelfUid,
            boolean splitPolicies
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
            Object captureMix = audioMixBuilderClass.getDeclaredMethod("build").invoke(captureMixBuilder);

            stage = "buildInjectMix";
            Object injectRuleBuilder = mixingRuleBuilderClass.getDeclaredConstructor().newInstance();
            invokeIfPresent(mixingRuleBuilderClass, injectRuleBuilder, "setTargetMixRole", new Class[]{int.class}, MIX_ROLE_INJECTOR);

            AudioAttributes micAttr = buildCaptureAttr(MediaRecorder.AudioSource.MIC);
            AudioAttributes commAttr = buildCaptureAttr(MediaRecorder.AudioSource.VOICE_COMMUNICATION);
            if (micAttr != null) {
                invokeAddMixRule(mixingRuleBuilderClass, injectRuleBuilder, RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET, micAttr);
            }
            if (commAttr != null) {
                invokeAddMixRule(mixingRuleBuilderClass, injectRuleBuilder, RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET, commAttr);
            }
            if (excludeSelfUid) {
                invokeIfPresent(mixingRuleBuilderClass, injectRuleBuilder, "excludeMixRule",
                        new Class[]{int.class, Object.class}, RULE_MATCH_UID, Process.myUid());
            }

            Object injectRule = mixingRuleBuilderClass.getDeclaredMethod("build").invoke(injectRuleBuilder);

            AudioFormat injectFormat = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(injectInMask)
                    .build();

            Object injectMixBuilder = audioMixBuilderClass.getDeclaredConstructor(mixingRuleClass).newInstance(injectRule);
            audioMixBuilderClass.getDeclaredMethod("setFormat", AudioFormat.class).invoke(injectMixBuilder, injectFormat);
            audioMixBuilderClass.getDeclaredMethod("setRouteFlags", int.class).invoke(injectMixBuilder, ROUTE_FLAG_LOOP_BACK);
            Object injectMix = audioMixBuilderClass.getDeclaredMethod("build").invoke(injectMixBuilder);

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
                    String msg = stage + " returned " + res;
                    logAttempt(sampleRate, captureOutMask, injectInMask, matchTargetUid, dualRenderSpeaker, false, msg);
                    return msg;
                }
                injPolicy = null;

                stage = "createAudioRecordSink";
                Method createSink = audioPolicyClass.getDeclaredMethod("createAudioRecordSink", audioMixClass);
                candidateSink = (AudioRecord) createSink.invoke(capPolicy, captureMix);

                stage = "createAudioTrackSource";
                Method createSource = audioPolicyClass.getDeclaredMethod("createAudioTrackSource", audioMixClass);
                candidateInject = (AudioTrack) createSource.invoke(capPolicy, injectMix);
            } else {
                stage = "registerCapturePolicy";
                Object capBuilder = policyCtor.newInstance(policyContext);
                invokeIfPresent(audioPolicyBuilderClass, capBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
                addMix.invoke(capBuilder, captureMix);
                capPolicy = buildPolicy.invoke(capBuilder);
                int res1 = (Integer) regMethod.invoke(audioManager, capPolicy);
                if (res1 != 0) {
                    String msg = stage + " returned " + res1;
                    logAttempt(sampleRate, captureOutMask, injectInMask, matchTargetUid, dualRenderSpeaker, true, msg);
                    return msg;
                }

                stage = "createAudioRecordSink(split)";
                Method createSink = audioPolicyClass.getDeclaredMethod("createAudioRecordSink", audioMixClass);
                candidateSink = (AudioRecord) createSink.invoke(capPolicy, captureMix);

                stage = "registerInjectPolicy";
                Object injBuilder = policyCtor.newInstance(policyContext);
                invokeIfPresent(audioPolicyBuilderClass, injBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
                addMix.invoke(injBuilder, injectMix);
                injPolicy = buildPolicy.invoke(injBuilder);
                int res2 = (Integer) regMethod.invoke(audioManager, injPolicy);
                if (res2 != 0) {
                    cleanupPolicies(capPolicy, injPolicy, candidateSink, null);
                    String msg = stage + " returned " + res2;
                    logAttempt(sampleRate, captureOutMask, injectInMask, matchTargetUid, dualRenderSpeaker, true, msg);
                    return msg;
                }

                stage = "createAudioTrackSource(split)";
                Method createSource = audioPolicyClass.getDeclaredMethod("createAudioTrackSource", audioMixClass);
                candidateInject = (AudioTrack) createSource.invoke(injPolicy, injectMix);
            }

            stage = "verifyState";
            if (candidateSink == null || candidateSink.getState() != AudioRecord.STATE_INITIALIZED) {
                cleanupPolicies(capPolicy, injPolicy, candidateSink, candidateInject);
                String msg = "sink uninitialized (state=" + (candidateSink == null ? "null" : candidateSink.getState()) + ")";
                logAttempt(sampleRate, captureOutMask, injectInMask, matchTargetUid, dualRenderSpeaker, splitPolicies, msg);
                return msg;
            }
            if (candidateInject == null || candidateInject.getState() != AudioTrack.STATE_INITIALIZED) {
                cleanupPolicies(capPolicy, injPolicy, candidateSink, candidateInject);
                String msg = "injectTrack uninitialized (state=" + (candidateInject == null ? "null" : candidateInject.getState()) + ")";
                logAttempt(sampleRate, captureOutMask, injectInMask, matchTargetUid, dualRenderSpeaker, splitPolicies, msg);
                return msg;
            }

            stage = "startStreams";
            candidateSink.startRecording();
            candidateInject.play();

            this.activeCapturePolicy = capPolicy;
            this.activeInjectPolicy = injPolicy;
            this.loopbackSink = candidateSink;
            this.injectTrack = candidateInject;
            this.activeCaptureChannels = (captureOutMask == AudioFormat.CHANNEL_OUT_STEREO) ? 2 : 1;
            this.activeInjectChannels = (injectInMask == AudioFormat.CHANNEL_IN_STEREO) ? 2 : 1;
            log("Registered AudioPolicy (" + (splitPolicies ? "split" : "combined")
                    + ", rate=" + sampleRate
                    + ", capCh=" + activeCaptureChannels
                    + ", injCh=" + activeInjectChannels
                    + ", uidMatch=" + matchTargetUid
                    + ", dualSpeaker=" + dualRenderSpeaker + ")");
            return null;
        } catch (Throwable t) {
            String detail = "[" + stage + "] " + rootCauseMessage(t);
            logAttempt(sampleRate, captureOutMask, injectInMask, matchTargetUid, dualRenderSpeaker, splitPolicies, detail);
            cleanupPolicies(capPolicy, injPolicy, candidateSink, candidateInject);
            return detail;
        }
    }

    /**
     * Secondary fallback: registers the injector AudioPolicy for MIC/VOICE_COMMUNICATION and attempts
     * to read system media output directly via REMOTE_SUBMIX AudioRecord with ShellContextWrapper.
     */
    @SuppressLint("MissingPermission")
    private String tryDirectSubmixFallback(int sampleRate) {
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

            // Capture rule with LOOP_BACK | RENDER
            stage = "submixCapturePolicy";
            Object captureRuleBuilder = mixingRuleBuilderClass.getDeclaredConstructor().newInstance();
            invokeIfPresent(mixingRuleBuilderClass, captureRuleBuilder, "setTargetMixRole", new Class[]{int.class}, MIX_ROLE_PLAYERS);
            invokeAddMixRule(mixingRuleBuilderClass, captureRuleBuilder, RULE_MATCH_ATTRIBUTE_USAGE,
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build());
            Object captureRule = mixingRuleBuilderClass.getDeclaredMethod("build").invoke(captureRuleBuilder);

            Object captureMixBuilder = audioMixBuilderClass.getDeclaredConstructor(mixingRuleClass).newInstance(captureRule);
            audioMixBuilderClass.getDeclaredMethod("setFormat", AudioFormat.class).invoke(
                    captureMixBuilder,
                    new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
            );
            audioMixBuilderClass.getDeclaredMethod("setRouteFlags", int.class)
                    .invoke(captureMixBuilder, ROUTE_FLAG_LOOP_BACK | ROUTE_FLAG_RENDER);
            Object captureMix = audioMixBuilderClass.getDeclaredMethod("build").invoke(captureMixBuilder);

            Object capBuilder = policyCtor.newInstance(policyContext);
            invokeIfPresent(audioPolicyBuilderClass, capBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
            addMix.invoke(capBuilder, captureMix);
            capPolicy = buildPolicy.invoke(capBuilder);
            int resCap = (Integer) regMethod.invoke(audioManager, capPolicy);
            if (resCap != 0) {
                return stage + " returned " + resCap;
            }

            stage = "directSubmixAudioRecord";
            int minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = sampleRate * 4 / 10;
            AudioRecord.Builder recBuilder = new AudioRecord.Builder()
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                            .build())
                    .setBufferSizeInBytes(Math.max(minBuf * 2, 8192));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                recBuilder.setContext(policyContext);
            }
            AudioAttributes submixAttr = buildCaptureAttr(MediaRecorder.AudioSource.REMOTE_SUBMIX);
            boolean setViaAttr = false;
            if (submixAttr != null) {
                try {
                    Method setAttrMethod = AudioRecord.Builder.class.getDeclaredMethod("setAudioAttributes", AudioAttributes.class);
                    setAttrMethod.invoke(recBuilder, submixAttr);
                    setViaAttr = true;
                } catch (Throwable ignored) {
                }
            }
            if (!setViaAttr) {
                recBuilder.setAudioSource(MediaRecorder.AudioSource.REMOTE_SUBMIX);
            }
            submixSink = recBuilder.build();
            if (submixSink.getState() != AudioRecord.STATE_INITIALIZED) {
                cleanupPolicies(capPolicy, null, submixSink, null);
                return stage + " uninitialized";
            }

            stage = "submixInjectPolicy";
            Object injectRuleBuilder = mixingRuleBuilderClass.getDeclaredConstructor().newInstance();
            invokeIfPresent(mixingRuleBuilderClass, injectRuleBuilder, "setTargetMixRole", new Class[]{int.class}, MIX_ROLE_INJECTOR);
            AudioAttributes micAttr = buildCaptureAttr(MediaRecorder.AudioSource.MIC);
            if (micAttr != null) {
                invokeAddMixRule(mixingRuleBuilderClass, injectRuleBuilder, RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET, micAttr);
            }
            Object injectRule = mixingRuleBuilderClass.getDeclaredMethod("build").invoke(injectRuleBuilder);
            Object injectMixBuilder = audioMixBuilderClass.getDeclaredConstructor(mixingRuleClass).newInstance(injectRule);
            audioMixBuilderClass.getDeclaredMethod("setFormat", AudioFormat.class).invoke(
                    injectMixBuilder,
                    new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build()
            );
            audioMixBuilderClass.getDeclaredMethod("setRouteFlags", int.class).invoke(injectMixBuilder, ROUTE_FLAG_LOOP_BACK);
            Object injectMix = audioMixBuilderClass.getDeclaredMethod("build").invoke(injectMixBuilder);

            Object injBuilder = policyCtor.newInstance(policyContext);
            invokeIfPresent(audioPolicyBuilderClass, injBuilder, "setLooper", new Class[]{Looper.class}, Looper.getMainLooper());
            addMix.invoke(injBuilder, injectMix);
            injPolicy = buildPolicy.invoke(injBuilder);
            int resInj = (Integer) regMethod.invoke(audioManager, injPolicy);
            if (resInj != 0) {
                cleanupPolicies(capPolicy, injPolicy, submixSink, null);
                return stage + " returned " + resInj;
            }

            Method createSource = audioPolicyClass.getDeclaredMethod("createAudioTrackSource", audioMixClass);
            candidateInject = (AudioTrack) createSource.invoke(injPolicy, injectMix);
            if (candidateInject == null || candidateInject.getState() != AudioTrack.STATE_INITIALIZED) {
                cleanupPolicies(capPolicy, injPolicy, submixSink, candidateInject);
                return stage + " injectTrack uninitialized";
            }

            submixSink.startRecording();
            candidateInject.play();

            this.activeCapturePolicy = capPolicy;
            this.activeInjectPolicy = injPolicy;
            this.loopbackSink = submixSink;
            this.injectTrack = candidateInject;
            this.activeCaptureChannels = 2;
            this.activeInjectChannels = 1;
            log("Registered direct REMOTE_SUBMIX fallback at " + sampleRate + " Hz");
            return null;
        } catch (Throwable t) {
            String detail = "[" + stage + "] " + rootCauseMessage(t);
            log("Fallback directSubmix (" + sampleRate + "Hz) failed: " + detail);
            cleanupPolicies(capPolicy, injPolicy, submixSink, candidateInject);
            return detail;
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
        String injLabel = (injMask == AudioFormat.CHANNEL_IN_STEREO) ? "IN_STEREO" : "IN_MONO";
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

    @SuppressLint("MissingPermission")
    private void openRealMicIfPermitted(int sampleRate) {
        closeRealMic();
        int[] sources = new int[]{MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.CAMCORDER};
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
                    rec.startRecording();
                    realMicRecord = rec;
                    log("Opened hardware voice mic source=" + src + " at " + sampleRate + " Hz for mixing.");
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
        if (rec != null) {
            try { rec.stop(); } catch (Throwable ignored) {}
            try { rec.release(); } catch (Throwable ignored) {}
        }
    }

    private void runPcmPumpLoop(int sampleRate, int captureChannels, int injectChannels) {
        final int framesPerChunk = Math.max(256, sampleRate / 50); // 20 ms chunks
        final short[] musicBuf = new short[framesPerChunk * captureChannels];
        final short[] micBuf = new short[framesPerChunk]; // real mic is always mono
        final short[] outBuf = new short[framesPerChunk * injectChannels];
        boolean loggedFirstFrame = false;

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

            int framesToWrite;
            if (readMusicShorts > 0) {
                framesToWrite = readMusicShorts / captureChannels;
                if (framesToWrite <= 0) continue;
                if (!loggedFirstFrame) {
                    loggedFirstFrame = true;
                    log("PCM pump streaming (" + captureChannels + "ch -> " + injectChannels + "ch, " + framesToWrite + " frames)");
                }
            } else {
                // No playback audio buffered right now; check if real mic has audio to pass through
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
                        short m = micBuf[i];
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

            float g = gain;
            AudioRecord mic = mixRealMic ? realMicRecord : null;
            int readMic = 0;
            if (mic != null) {
                try {
                    readMic = mic.read(micBuf, 0, framesToWrite, AudioRecord.READ_NON_BLOCKING);
                } catch (Throwable ignored) {
                    readMic = 0;
                }
            }

            if (captureChannels == 2 && injectChannels == 1) {
                for (int i = 0; i < framesToWrite; i++) {
                    float monoMusic = ((musicBuf[2 * i] + musicBuf[2 * i + 1]) * 0.5f) * g;
                    if (i < readMic) {
                        monoMusic += micBuf[i];
                    }
                    outBuf[i] = clampPcm16(monoMusic);
                }
            } else if (captureChannels == 2 && injectChannels == 2) {
                for (int i = 0; i < framesToWrite; i++) {
                    float m = (i < readMic) ? micBuf[i] : 0f;
                    outBuf[2 * i] = clampPcm16(musicBuf[2 * i] * g + m);
                    outBuf[2 * i + 1] = clampPcm16(musicBuf[2 * i + 1] * g + m);
                }
            } else if (captureChannels == 1 && injectChannels == 2) {
                for (int i = 0; i < framesToWrite; i++) {
                    float val = musicBuf[i] * g + ((i < readMic) ? micBuf[i] : 0f);
                    short s = clampPcm16(val);
                    outBuf[2 * i] = s;
                    outBuf[2 * i + 1] = s;
                }
            } else {
                for (int i = 0; i < framesToWrite; i++) {
                    float val = musicBuf[i] * g + ((i < readMic) ? micBuf[i] : 0f);
                    outBuf[i] = clampPcm16(val);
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

    private static short clampPcm16(float sample) {
        if (sample > 32767f) return 32767;
        if (sample < -32768f) return -32768;
        return (short) sample;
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
                if (req.has("gain")) gain = (float) Math.max(0.0, Math.min(1.0, req.getDouble("gain")));
                if (req.has("mix_mic")) mixRealMic = req.getBoolean("mix_mic");
                saveStateFile();
                syncPipelineWithState();
                out.println(buildStatusJson().toString());
            } else if (trimmed.toUpperCase(Locale.US).startsWith("ENABLE ")) {
                String v = trimmed.substring(7).trim();
                enabled = "1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v);
                saveStateFile();
                syncPipelineWithState();
                out.println(buildStatusJson().toString());
            } else if (trimmed.toUpperCase(Locale.US).startsWith("GAIN ")) {
                gain = Math.max(0f, Math.min(1f, Float.parseFloat(trimmed.substring(5).trim())));
                saveStateFile();
                out.println(buildStatusJson().toString());
            } else if (trimmed.toUpperCase(Locale.US).startsWith("MIX_MIC ")) {
                String v = trimmed.substring(8).trim();
                mixRealMic = "1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v);
                saveStateFile();
                syncPipelineWithState();
                out.println(buildStatusJson().toString());
            } else if ("RESTART_AUDIO".equalsIgnoreCase(trimmed)) {
                if (enabled) startAudioPipeline();
                out.println(buildStatusJson().toString());
            } else if ("LOGS".equalsIgnoreCase(trimmed)) {
                out.println(getLogsJson().toString());
            } else if ("STOP".equalsIgnoreCase(trimmed)) {
                enabled = false;
                saveStateFile();
                running.set(false);
                out.println("{\"ok\":true,\"stopping\":true}");
            } else {
                out.println("{\"ok\":false,\"error\":\"unknown_command\"}");
            }
        } catch (Throwable t) {
            log("IPC client error: " + t.getMessage());
        }
    }

    private JSONObject buildStatusJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("ok", true);
            obj.put("running", running.get());
            obj.put("enabled", enabled);
            obj.put("gain", Math.round(gain * 100.0) / 100.0);
            obj.put("mix_mic", mixRealMic);
            obj.put("policy_active", policyActive);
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
