package com.music.spotui.util.diagnostics

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebView
import com.metrolist.innertube.network.AuthSessionStore
import com.metrolist.spotify.SpotiFlac
import com.metrolist.spotify.Spotify
import com.music.spotui.accessibility.AccessibilityHelper
import com.music.spotui.audio.AudioEffectController
import com.music.spotui.audio.BluetoothAudioInspector
import com.music.spotui.data.BatteryOptimizationHelper
import com.music.spotui.data.api.SpotifySession
import com.music.spotui.data.cache.CacheStorageManager
import com.music.spotui.data.preferences.BackupPref
import com.music.spotui.data.preferences.FLOATER_OVERLAY_PREFS_NAME
import com.music.spotui.data.preferences.LocalLikedSongsStore
import com.music.spotui.data.preferences.getDeezerArl
import com.music.spotui.data.preferences.getDnsPreset
import com.music.spotui.data.preferences.getLikedSongIds
import com.music.spotui.data.preferences.getProxyUrls
import com.music.spotui.data.preferences.getUpdateRepoUrl
import com.music.spotui.data.preferences.isEqEnabled
import com.music.spotui.data.preferences.isEqSpatialEnabled
import com.music.spotui.data.preferences.resetFloaterGeometry
import com.music.spotui.data.preferences.resetUpdateRepoUrl
import com.music.spotui.data.preferences.setDeezerArl
import com.music.spotui.data.preferences.setProxyUrls
import com.music.spotui.data.update.AutoUpdaterLogger
import com.music.spotui.data.update.UpdateDownloader
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.screens.SpotifyLogin.adblock.AdvancedAdBlocker
import com.music.spotui.ui.screens.SpotifyLogin.webview.WebViewKit
import com.music.spotui.util.CrashHandler
import com.music.spotui.util.DevConsoleManager
import com.music.spotui.util.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.Mrbean.client.MrbeanNovaAcController
import java.io.File

/**
 * Automated Runtime Fault Detection & Auto-Repair Engine.
 * Evaluates 25+ deep subsystem invariants across NovaAc, Floater/Orientation,
 * Spotify/YTM/SpotiFlac rate limits, WebView rendering/auth domains, LikedSongs
 * consistency, DSP/Bluetooth HAL, Permissions, Battery, Storage, Updater, and Heap.
 */
object FaultDetectionEngine {

    enum class FaultSeverity(val label: String, val weight: Int) {
        CRITICAL("CRITICAL", 4),
        HIGH("HIGH", 3),
        MEDIUM("MEDIUM", 2),
        LOW("LOW", 1),
    }

    enum class FaultComponent(val label: String) {
        NOVAAC("NovaAc"),
        FLOATER("Floater & UI"),
        NETWORK("Network & 429"),
        WEBVIEW("WebView & Auth"),
        AUDIO_DSP("Audio & DSP"),
        LIBRARY("Library & DB"),
        STORAGE("Storage & Cache"),
        SYSTEM("OS & Updater"),
    }

    data class DetectedFault(
        val id: String,
        val component: FaultComponent,
        val severity: FaultSeverity,
        val title: String,
        val rootCause: String,
        val evidence: String,
        val autoFixLabel: String? = null,
        val isSafeAutoFix: Boolean = false,
        val autoFix: (suspend (Context) -> String)? = null,
    )

    data class FaultAuditReport(
        val scannedAtMs: Long,
        val durationMs: Long,
        val totalRulesEvaluated: Int,
        val faults: List<DetectedFault>,
    ) {
        val criticalCount: Int get() = faults.count { it.severity == FaultSeverity.CRITICAL }
        val highCount: Int get() = faults.count { it.severity == FaultSeverity.HIGH }
        val safeFixableCount: Int get() = faults.count { it.isSafeAutoFix && it.autoFix != null }
    }

    suspend fun runAudit(
        context: Context,
        skipNetwork: Boolean = false,
    ): FaultAuditReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val appCtx = context.applicationContext
        val faults = mutableListOf<DetectedFault>()
        var rulesEvaluated = 0

        fun addIfNotNull(fault: DetectedFault?) {
            rulesEvaluated++
            if (fault != null) faults += fault
        }

        // 1. NovaAc 0-byte or orphaned .part/.tmp archive files
        addIfNotNull(checkNovaAcZeroByteOrOrphans(appCtx))
        // 2. NovaAc slow / disabled worker configuration
        addIfNotNull(checkNovaAcWorkerTuning(appCtx))
        // 3. Floater & Translation bubble off-screen bounds in current orientation
        addIfNotNull(checkFloaterOrientationBounds(appCtx))
        // 4. Spotify global HTTP 429 cooldown
        addIfNotNull(checkSpotifyGlobal429())
        // 5. Spotify /me/top HTTP 429 cooldown
        addIfNotNull(checkSpotifyTop429())
        // 6. SpotiFlac lossless mirror cooldowns
        addIfNotNull(checkSpotiFlacCooldowns())
        // 7. LikedSongsStore vs legacy LikedSongIds consistency & corrupt JSON check
        addIfNotNull(checkLikedSongsStoreConsistency(appCtx))
        // 8. WebView Chromium provider & AdBlocker auth-domain guard
        addIfNotNull(checkWebViewAndAuthDomainGuard(appCtx))
        // 9. Spotify sp_dc cookie sync drift
        addIfNotNull(checkSpotifyCookieDrift(appCtx))
        // 10. YouTube InnerTube session health
        addIfNotNull(checkYouTubeSessionCold())
        // 11. Deezer ARL token validity
        addIfNotNull(checkDeezerArlFormat(appCtx))
        // 12. DNS / malformed proxy strings
        addIfNotNull(checkProxyConfiguration(appCtx))
        // 13. Battery optimization blocking background transitions
        addIfNotNull(checkBatteryOptimization(appCtx))
        // 14. Runtime permissions missing
        addIfNotNull(checkMissingPermissions(appCtx))
        // 15. Accessibility Floater service disabled while Floater hooks enabled
        addIfNotNull(checkAccessibilityServiceState(appCtx))
        // 16. Bluetooth audio / DSP HAL conflict
        addIfNotNull(checkBluetoothDspConflicts(appCtx))
        // 17. DSP enabled without active software attach
        addIfNotNull(checkDspSyncState(appCtx))
        // 18. ExoPlayer playback error state
        addIfNotNull(checkPlayerErrorState(appCtx))
        // 19. Media cache bloat > 750 MB
        addIfNotNull(checkCacheBloat(appCtx))
        // 20. Pending unread crash dumps
        addIfNotNull(checkPendingCrashDumps(appCtx))
        // 21. Updater repository URL malformed
        addIfNotNull(checkUpdaterRepoUrl(appCtx))
        // 22. Updater unknown-sources install permission missing
        addIfNotNull(checkUpdaterInstallPermission(appCtx))
        // 23. AutoUpdater signing conflict logged
        addIfNotNull(checkAutoUpdaterConflicts(appCtx))
        // 24. JVM heap saturation (>82%)
        addIfNotNull(checkHeapSaturation(appCtx))
        // 25. Auto-backup enabled without folder URI
        addIfNotNull(checkBackupConfigConsistency(appCtx))
        // 26. Unresolved runtime UI/component faults
        addIfNotNull(checkOpenComponentFaults())
        // 27. Duplicate queue entries
        addIfNotNull(checkQueueDuplicates())

        if (!skipNetwork) {
            // 28. Live LRCLIB / GitHub reachability hint could update latency series
            DiagnosticsTelemetryTracker.sampleNow(appCtx)
        }

        val sorted = faults.sortedByDescending { it.severity.weight }
        val durationMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        FaultAuditReport(
            scannedAtMs = System.currentTimeMillis(),
            durationMs = durationMs,
            totalRulesEvaluated = rulesEvaluated,
            faults = sorted,
        )
    }

    suspend fun runAllSafeFixes(
        context: Context,
        report: FaultAuditReport? = null,
    ): List<String> = withContext(Dispatchers.IO) {
        val audit = report ?: runAudit(context, skipNetwork = true)
        val results = mutableListOf<String>()
        audit.faults.filter { it.isSafeAutoFix && it.autoFix != null }.forEach { fault ->
            val msg = runCatching { fault.autoFix!!.invoke(context.applicationContext) }
                .getOrElse { "Failed fixing ${fault.id}: ${it.message}" }
            DevConsoleManager.logInfo("FaultEngine", "AutoFix [${fault.id}]: $msg")
            results += "${fault.title}: $msg"
        }
        results
    }

    private fun checkNovaAcZeroByteOrOrphans(context: Context): DetectedFault? {
        val dirs = listOf(
            File(context.cacheDir, "novaac_temp"),
            File(context.cacheDir, ".novaac_staging"),
            File(context.cacheDir, "novaac_recovery"),
            File(context.filesDir, "novaac_recovery"),
            File(context.filesDir, "downloads"),
            File(context.cacheDir, "updates"),
        )
        val broken = mutableListOf<File>()
        dirs.forEach { d ->
            if (d.exists() && d.isDirectory) {
                d.walkTopDown().forEach { f ->
                    if (f.isFile) {
                        val lower = f.name.lowercase()
                        val isZeroNova = (lower.endsWith(".novaac") || lower.endsWith(".novac")) && f.length() == 0L
                        val isPart = lower.endsWith(".part") || lower.endsWith(".partial") || lower.endsWith(".tmp")
                        if (isZeroNova || isPart) broken += f
                    }
                }
            }
        }
        if (broken.isEmpty()) return null
        return DetectedFault(
            id = "novaac_zero_byte_files",
            component = FaultComponent.NOVAAC,
            severity = FaultSeverity.HIGH,
            title = "Zero-Byte .novaac or Orphaned Staging Files (${broken.size})",
            rootCause = "Interrupted export or download left 0-byte .novaac or .part staging artifacts on disk.",
            evidence = broken.take(4).joinToString(", ") { "${it.name} (${it.length()}B)" },
            autoFixLabel = "Purge Broken Files",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                var removed = CacheStorageManager.purgeOrphanedTempFiles(ctx, maxAgeMs = 0L)
                dirs.forEach { d ->
                    d.listFiles()?.forEach { f ->
                        val lower = f.name.lowercase()
                        if (f.isFile && ((lower.endsWith(".novaac") || lower.endsWith(".novac")) && f.length() == 0L || lower.endsWith(".part") || lower.endsWith(".tmp"))) {
                            if (f.delete()) removed++
                        }
                    }
                }
                "Removed $removed zero-byte / partial staging file(s)."
            },
        )
    }

    private fun checkNovaAcWorkerTuning(context: Context): DetectedFault? {
        val snap = MrbeanNovaAcController.snapshot(context)
        val workersSafe = snap.effectiveWorkerCount in 2..MrbeanNovaAcController.MAX_WORKERS
        if (snap.enabled && workersSafe) return null
        return DetectedFault(
            id = "novaac_suboptimal_workers",
            component = FaultComponent.NOVAAC,
            severity = FaultSeverity.MEDIUM,
            title = "NovaAc Native Pipeline Tuning",
            rootCause = "Controller disabled or worker count=${snap.effectiveWorkerCount} outside bounded native range (2..4).",
            evidence = "enabled=${snap.enabled}, workers=${snap.effectiveWorkerCount}, profile=${snap.profile.name}, frameBytes=${snap.framePlaintextBytes}",
            autoFixLabel = "Set Bounded Native Auto (2-4w)",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                MrbeanNovaAcController.setEnabled(ctx, true)
                MrbeanNovaAcController.setProfile(ctx, MrbeanNovaAcController.Profile.FAST)
                MrbeanNovaAcController.setUncappedSpeedMode(ctx, false)
                MrbeanNovaAcController.setWorkerCount(ctx, 0) // Auto bounded 2..4 native workers
                "Restored NovaAc bounded native off-heap profile (512 KiB frames, Auto 2-4 workers)."
            },
        )
    }

    private fun checkFloaterOrientationBounds(context: Context): DetectedFault? {
        val metrics = context.resources.displayMetrics
        val screenW = metrics.widthPixels.coerceAtLeast(320)
        val screenH = metrics.heightPixels.coerceAtLeast(320)
        val orientation = context.resources.configuration.orientation
        val prefix = if (orientation == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait"
        val prefs = context.getSharedPreferences(FLOATER_OVERLAY_PREFS_NAME, Context.MODE_PRIVATE)

        val x = prefs.getInt("${prefix}_x", 20)
        val y = prefs.getInt("${prefix}_y", 100)
        val bx = prefs.getInt("game_trans_bubble_x", 24)
        val by = prefs.getInt("game_trans_bubble_y", 120)

        val outOfBounds = x < -40 || x > screenW - 60 || y < -20 || y > screenH - 60 ||
            bx < -40 || bx > screenW - 40 || by < -20 || by > screenH - 40
        if (!outOfBounds) return null

        return DetectedFault(
            id = "floater_out_of_bounds",
            component = FaultComponent.FLOATER,
            severity = FaultSeverity.HIGH,
            title = "Floater or Translation Bubble Off-Screen",
            rootCause = "Saved overlay coordinates exceed current ${prefix} viewport (${screenW}x${screenH}px).",
            evidence = "floater=($x,$y), bubble=($bx,$by), screen=${screenW}x${screenH}",
            autoFixLabel = "Clamp & Reset Coords",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                resetFloaterGeometry(ctx)
                "Reset Floater & translation bubble geometry to fit ${screenW}x${screenH}px cleanly."
            },
        )
    }

    private fun checkSpotifyGlobal429(): DetectedFault? {
        val now = System.currentTimeMillis()
        if (!Spotify.isGlobalRateLimited(now)) return null
        val remSec = ((Spotify.globalRateLimitUntilMs - now) / 1000L).coerceAtLeast(1L)
        return DetectedFault(
            id = "spotify_global_429",
            component = FaultComponent.NETWORK,
            severity = FaultSeverity.HIGH,
            title = "Spotify Global HTTP 429 Cooldown (${remSec}s)",
            rootCause = "Spotify API returned HTTP 429; outbound metadata/search calls are paused until cooldown expires.",
            evidence = "remaining=${remSec}s",
            autoFixLabel = "Clear 429 Cooldown",
            isSafeAutoFix = true,
            autoFix = {
                Spotify.clearRateLimitCooldowns()
                "Cleared Spotify HTTP 429 cooldown timers."
            },
        )
    }

    private fun checkSpotifyTop429(): DetectedFault? {
        val now = System.currentTimeMillis()
        if (Spotify.isGlobalRateLimited(now) || !Spotify.isTopEndpointRateLimited(now)) return null
        val remSec = ((Spotify.meTopRateLimitUntilMs - now) / 1000L).coerceAtLeast(1L)
        return DetectedFault(
            id = "spotify_top_429",
            component = FaultComponent.NETWORK,
            severity = FaultSeverity.MEDIUM,
            title = "Spotify Top Tracks/Artists Cooldown (${remSec}s)",
            rootCause = "/me/top endpoint hit rate limit; home recommendations may use fallback.",
            evidence = "remaining=${remSec}s",
            autoFixLabel = "Reset Cooldown",
            isSafeAutoFix = true,
            autoFix = {
                Spotify.clearRateLimitCooldowns()
                "Cleared Spotify /me/top cooldown."
            },
        )
    }

    private suspend fun checkSpotiFlacCooldowns(): DetectedFault? {
        val statuses = runCatching { SpotiFlac.getProviderStatuses() }.getOrElse { emptyList() }
        val cooling = statuses.count { it.isCooldown }
        if (cooling == 0) return null
        return DetectedFault(
            id = "spotiflac_cooldowns",
            component = FaultComponent.NETWORK,
            severity = FaultSeverity.LOW,
            title = "Lossless Mirror Cooldown Active ($cooling)",
            rootCause = "One or more SpotiFlac CDN mirrors returned HTTP 429/503 and are temporarily cooled down.",
            evidence = statuses.filter { it.isCooldown }.joinToString(", ") { it.name },
            autoFixLabel = "Clear Mirror Cooldowns",
            isSafeAutoFix = true,
            autoFix = {
                SpotiFlac.clearCooldowns()
                SpotiFlac.clearStatusCache()
                "Cleared all SpotiFlac mirror cooldowns."
            },
        )
    }

    private fun checkLikedSongsStoreConsistency(context: Context): DetectedFault? {
        val legacyCount = runCatching { getLikedSongIds(context).size }.getOrDefault(0)
        val localCount = runCatching { LocalLikedSongsStore.getLocallyLikedSongs(context).size }.getOrDefault(0)
        if (legacyCount == 0 && localCount == 0) return null
        val prefs = context.getSharedPreferences("LikedSongs", Context.MODE_PRIVATE)
        val rawMap = runCatching { prefs.all }.getOrDefault(emptyMap())
        val malformedKeys = rawMap.entries.count { (_, v) -> v !is Boolean && v !is Int && v !is Long && v !is String }
        if (malformedKeys == 0) return null
        return DetectedFault(
            id = "liked_songs_malformed",
            component = FaultComponent.LIBRARY,
            severity = FaultSeverity.MEDIUM,
            title = "Corrupt Entries in LikedSongs Prefs ($malformedKeys)",
            rootCause = "Unexpected preference types detected in LikedSongs SharedPreferences.",
            evidence = "legacyCount=$legacyCount, localTracks=$localCount, malformed=$malformedKeys",
            autoFixLabel = "Sanitize Prefs",
            isSafeAutoFix = true,
            autoFix = {
                LocalLikedSongsStore.bumpRevision()
                "Triggered LocalLikedSongsStore revision resync."
            },
        )
    }

    private fun checkWebViewAndAuthDomainGuard(context: Context): DetectedFault? {
        val pkg = WebViewKit.getWebViewPackageSummary()
        val criticalAuthUrls = listOf(
            "https://accounts.spotify.com/en/login",
            "https://accounts.google.com/v3/signin",
            "https://music.youtube.com/",
        )
        val blockedAuth = criticalAuthUrls.filter { !AdvancedAdBlocker.isAuthSafeUrl(it) || AdvancedAdBlocker.shouldBlock(it) }
        if (blockedAuth.isEmpty()) return null
        return DetectedFault(
            id = "webview_auth_blocked",
            component = FaultComponent.WEBVIEW,
            severity = FaultSeverity.CRITICAL,
            title = "Auth Safe-List Failure in WebView AdBlocker",
            rootCause = "AdBlocker filter is blocking core login domains, which triggers blank/black sign-in pages.",
            evidence = "provider=$pkg, blocked=${blockedAuth.joinToString()}",
            autoFixLabel = "Reload Auth Guard",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                AdvancedAdBlocker.reloadFromStorage(ctx)
                WebViewKit.flushCookies()
                "Reloaded AdvancedAdBlocker allowlists and flushed Chromium cookies."
            },
        )
    }

    private fun checkSpotifyCookieDrift(context: Context): DetectedFault? {
        val storedDc = SpotifySession.spDc(context)
        if (storedDc.isBlank()) return null
        val webCookie = runCatching {
            CookieManager.getInstance().getCookie("https://open.spotify.com")
        }.getOrNull().orEmpty()
        if (webCookie.isBlank() || webCookie.contains("sp_dc=")) return null
        return DetectedFault(
            id = "spotify_cookie_drift",
            component = FaultComponent.WEBVIEW,
            severity = FaultSeverity.LOW,
            title = "WebView Cookie Jar Missing sp_dc",
            rootCause = "SpotUI has an active sp_dc token, but the Chromium CookieManager jar for open.spotify.com does not.",
            evidence = "storedPrefix=${storedDc.take(6)}…, webCookieLen=${webCookie.length}",
            autoFixLabel = "Flush Cookies",
            isSafeAutoFix = true,
            autoFix = {
                WebViewKit.flushCookies()
                "Flushed Android CookieManager to persistent storage."
            },
        )
    }

    private fun checkYouTubeSessionCold(): DetectedFault? {
        val state = AuthSessionStore.authStateFlow.value
        val hasAny = state.hasPlaybackLoginContext ||
            !AuthSessionStore.visitorData.isNullOrBlank() ||
            !state.poToken.isNullOrBlank()
        if (hasAny) return null
        return DetectedFault(
            id = "yt_session_cold",
            component = FaultComponent.WEBVIEW,
            severity = FaultSeverity.LOW,
            title = "Cold YouTube InnerTube Session",
            rootCause = "No visitorData or PoToken cached yet; first fallback playback may take 1 extra handshake.",
            evidence = "fingerprint=${state.fingerprint.take(10)}",
        )
    }

    private fun checkDeezerArlFormat(context: Context): DetectedFault? {
        val arl = getDeezerArl(context)
        if (arl.isBlank()) return null
        val validHex = arl.length >= 64 && arl.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        if (validHex) return null
        return DetectedFault(
            id = "deezer_arl_malformed",
            component = FaultComponent.WEBVIEW,
            severity = FaultSeverity.MEDIUM,
            title = "Malformed Deezer ARL Cookie",
            rootCause = "Saved Deezer ARL (${arl.length} chars) does not match a 192-hex token and will fail FLAC auth.",
            evidence = "len=${arl.length}",
            autoFixLabel = "Clear Corrupt ARL",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                setDeezerArl(ctx, "")
                "Cleared invalid Deezer ARL token."
            },
        )
    }

    private fun checkProxyConfiguration(context: Context): DetectedFault? {
        val raw = getProxyUrls(context)
        if (raw.isBlank() || AuthSessionStore.activeProxyCount() > 0) return null
        return DetectedFault(
            id = "dns_proxy_malformed",
            component = FaultComponent.NETWORK,
            severity = FaultSeverity.HIGH,
            title = "Configured Proxies Unparseable (0 Active)",
            rootCause = "Proxy text is non-empty, yet AuthSessionStore parsed 0 valid endpoints. Requests may stall.",
            evidence = "doh=${getDnsPreset(context).name}, rawLen=${raw.length}",
            autoFixLabel = "Clear Invalid Proxies",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                setProxyUrls(ctx, "")
                "Cleared malformed proxy list and restored direct routing."
            },
        )
    }

    private fun checkBatteryOptimization(context: Context): DetectedFault? {
        if (BatteryOptimizationHelper.isIgnoringBatteryOptimization(context)) return null
        return DetectedFault(
            id = "battery_optimization_active",
            component = FaultComponent.SYSTEM,
            severity = FaultSeverity.MEDIUM,
            title = "Doze Battery Optimization Throttling Playback",
            rootCause = "Android may suspend background services or delay NovaAc exports when screen turns off.",
            evidence = "manufacturer=${Build.MANUFACTURER}",
            autoFixLabel = "Open Battery Settings",
            isSafeAutoFix = false,
            autoFix = { ctx ->
                val intent = BatteryOptimizationHelper.buildRequestOptimizationIntent(ctx).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { ctx.startActivity(intent) }
                "Opened battery exemption request."
            },
        )
    }

    private fun checkMissingPermissions(context: Context): DetectedFault? {
        val missing = PermissionHelper.missingRuntimePermissions(context)
        if (missing.isEmpty()) return null
        return DetectedFault(
            id = "missing_runtime_permissions",
            component = FaultComponent.SYSTEM,
            severity = FaultSeverity.MEDIUM,
            title = "Missing Runtime Permissions (${missing.size})",
            rootCause = "Notification, Bluetooth, or Media runtime permission is denied.",
            evidence = missing.joinToString { it.substringAfterLast('.') },
            autoFixLabel = "Open Permissions",
            isSafeAutoFix = false,
            autoFix = { ctx ->
                PermissionHelper.openAppPermissionSettings(ctx)
                "Opened App Permission settings."
            },
        )
    }

    private fun checkAccessibilityServiceState(context: Context): DetectedFault? {
        if (AccessibilityHelper.isServiceEnabled(context)) return null
        return DetectedFault(
            id = "accessibility_floater_off",
            component = FaultComponent.FLOATER,
            severity = FaultSeverity.LOW,
            title = "Accessibility Floater & Game Translator Standby",
            rootCause = "Accessibility service is not enabled; floating overlay & game translator bubble stay inactive.",
            evidence = "AccessibilityHelper.isServiceEnabled=false",
            autoFixLabel = "Open Accessibility",
            isSafeAutoFix = false,
            autoFix = { ctx ->
                AccessibilityHelper.openAccessibilitySettings(ctx)
                "Opened Android Accessibility settings."
            },
        )
    }

    private suspend fun checkBluetoothDspConflicts(context: Context): DetectedFault? {
        val bt = runCatching { BluetoothAudioInspector.inspect(context, forceLog = false) }.getOrNull() ?: return null
        val conflict = bt.conflicts.firstOrNull() ?: return null
        return DetectedFault(
            id = "dsp_bt_conflict_${conflict.id}",
            component = FaultComponent.AUDIO_DSP,
            severity = FaultSeverity.HIGH,
            title = "Bluetooth DSP Conflict: ${conflict.title}",
            rootCause = conflict.explanation,
            evidence = "${bt.deviceName} (${bt.codecName}, ${bt.sampleRateKhz})",
            autoFixLabel = conflict.fixLabel,
            isSafeAutoFix = conflict.applyFix != null,
            autoFix = conflict.applyFix?.let { fn -> { ctx -> fn(ctx) } },
        )
    }

    private fun checkDspSyncState(context: Context): DetectedFault? {
        val eqOn = isEqEnabled(context)
        val spOn = isEqSpatialEnabled(context)
        val caps = AudioEffectController.capabilityReport()
        if ((!eqOn && !spOn) || caps.softwareDspAttached) return null
        return DetectedFault(
            id = "dsp_unattached",
            component = FaultComponent.AUDIO_DSP,
            severity = FaultSeverity.LOW,
            title = "DSP Enabled While Audio Session Standby",
            rootCause = "EQ/3D Spatial is active in preferences, awaiting player attach.",
            evidence = "eq=$eqOn, spatial=$spOn, sessionId=${caps.sessionId}",
            autoFixLabel = "Sync Software DSP",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                AudioEffectController.syncSoftwareProcessors(ctx)
                "Synced software DSP filters."
            },
        )
    }

    private fun checkPlayerErrorState(context: Context): DetectedFault? {
        val err = runCatching { SongPlayer.telemetrySnapshot(context).lastError }.getOrNull()
        if (err.isNullOrBlank()) return null
        return DetectedFault(
            id = "exo_playback_error",
            component = FaultComponent.AUDIO_DSP,
            severity = FaultSeverity.HIGH,
            title = "ExoPlayer Reported Stream Error",
            rootCause = err,
            evidence = "lastError=${err.take(100)}",
            autoFixLabel = "Restart Stream",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                SongPlayer.restartCurrentTrackForQualityChange(ctx)
                "Cleared failed stream & restarted current track."
            },
        )
    }

    private fun checkCacheBloat(context: Context): DetectedFault? {
        val limitMb = com.music.spotui.data.preferences.getMediaDiskCacheLimitMb(context)
        if (limitMb <= 0) return null
        val summary = CacheStorageManager.summarize(context)
        val highWaterBytes = (limitMb.toLong() + (limitMb / 2L).coerceAtLeast(256L)) * 1024L * 1024L
        if (summary.totalBytes <= highWaterBytes) return null
        val targetBytes = limitMb.toLong() * 1024L * 1024L
        return DetectedFault(
            id = "cache_bloat",
            component = FaultComponent.STORAGE,
            severity = FaultSeverity.MEDIUM,
            title = "Disk Cache Exceeds Soft Quota (${summary.displaySize})",
            rootCause = "Cached artwork and pre-buffered media exceed configured ${limitMb} MB quota.",
            evidence = summary.detail,
            autoFixLabel = "Trim to ${limitMb} MB",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                val freed = CacheStorageManager.autoEvictExcessCache(ctx, targetBytes)
                "Freed ${CacheStorageManager.humanBytes(freed)} from disk cache."
            },
        )
    }

    private fun checkPendingCrashDumps(context: Context): DetectedFault? {
        if (!CrashHandler.hasCrashReport(context)) return null
        val count = CrashHandler.getAllCrashReportFiles(context).size
        return DetectedFault(
            id = "crash_dumps_pending",
            component = FaultComponent.SYSTEM,
            severity = FaultSeverity.HIGH,
            title = "Unread Native/JVM Crash Dump(s) ($count)",
            rootCause = "A prior session terminated unexpectedly and wrote a crash dump.",
            evidence = "crashFiles=$count",
            autoFixLabel = "Archive & Clear",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                CrashHandler.clearAllCrashReports(ctx)
                "Cleared $count stored crash report(s)."
            },
        )
    }

    private fun checkUpdaterRepoUrl(context: Context): DetectedFault? {
        val url = getUpdateRepoUrl(context).trim()
        if (url.startsWith("https://github.com/")) return null
        return DetectedFault(
            id = "updater_repo_invalid",
            component = FaultComponent.SYSTEM,
            severity = FaultSeverity.MEDIUM,
            title = "Invalid GitHub Update Repository URL",
            rootCause = "Configured repo URL '$url' is not a valid GitHub repository address.",
            evidence = "url=$url",
            autoFixLabel = "Restore Default Repo",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                resetUpdateRepoUrl(ctx)
                "Restored default GitHub repository URL."
            },
        )
    }

    private fun checkUpdaterInstallPermission(context: Context): DetectedFault? {
        if (UpdateDownloader.canRequestPackageInstalls(context)) return null
        return DetectedFault(
            id = "updater_unknown_sources_blocked",
            component = FaultComponent.SYSTEM,
            severity = FaultSeverity.LOW,
            title = "Install Unknown Apps Permission Missing",
            rootCause = "In-place APK updates require Android 'Install Unknown Apps' approval.",
            evidence = "canRequestPackageInstalls=false",
            autoFixLabel = "Grant Install Perm",
            isSafeAutoFix = false,
            autoFix = { ctx ->
                ctx.startActivity(UpdateDownloader.buildUnknownAppSourcesIntent(ctx).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                "Opened Install Unknown Apps prompt."
            },
        )
    }

    private fun checkAutoUpdaterConflicts(context: Context): DetectedFault? {
        AutoUpdaterLogger.initialize(context)
        val conflict = AutoUpdaterLogger.latestConflict.value ?: return null
        return DetectedFault(
            id = "updater_conflict_logged",
            component = FaultComponent.SYSTEM,
            severity = FaultSeverity.MEDIUM,
            title = "Recent Auto-Updater Conflict (${conflict.stage})",
            rootCause = conflict.message,
            evidence = conflict.details.ifBlank { conflict.formattedTime },
            autoFixLabel = "Acknowledge Log",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                AutoUpdaterLogger.clear(ctx)
                "Cleared Auto-Updater conflict history."
            },
        )
    }

    private fun checkHeapSaturation(context: Context): DetectedFault? {
        val thresholdPct = com.music.spotui.data.preferences.getHeapAlertThresholdPct(context)
        if (thresholdPct <= 0) return null
        val rt = Runtime.getRuntime()
        val maxMb = (rt.maxMemory() / (1024f * 1024f)).coerceAtLeast(1f)
        val usedMb = ((rt.totalMemory() - rt.freeMemory()) / (1024f * 1024f)).coerceAtLeast(0f)
        val pct = ((usedMb / maxMb) * 100f).toInt()
        if (pct < thresholdPct) return null
        return DetectedFault(
            id = "jvm_heap_saturation",
            component = FaultComponent.STORAGE,
            severity = FaultSeverity.CRITICAL,
            title = "JVM Heap Saturation ($pct%)",
            rootCause = "App heap is nearing Android OS largeHeap ceiling (${usedMb.toInt()}/${maxMb.toInt()} MB, alert >= $thresholdPct%).",
            evidence = "heapPct=$pct%, threads=${Thread.activeCount()}",
            autoFixLabel = "Trim RAM & Temp",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                val trimSummary = com.music.spotui.MyApplication.trimMemoryCaches(ctx, aggressive = true)
                CacheStorageManager.purgeOrphanedTempFiles(ctx, maxAgeMs = 0L)
                System.gc()
                "$trimSummary · Purged temp files & hinted GC."
            },
        )
    }

    private fun checkBackupConfigConsistency(context: Context): DetectedFault? {
        val autoOn = BackupPref.isAutoBackupEnabled(context)
        val dirUri = BackupPref.getDirectoryUri(context)
        if (!autoOn || !dirUri.isNullOrBlank()) return null
        return DetectedFault(
            id = "backup_dir_missing",
            component = FaultComponent.SYSTEM,
            severity = FaultSeverity.MEDIUM,
            title = "Auto-Backup Enabled Without Folder URI",
            rootCause = "Automatic v2 backup toggle is ON but no SAF directory is selected.",
            evidence = "isAutoBackupEnabled=true, directoryUri=null",
            autoFixLabel = "Reset Broken Toggle",
            isSafeAutoFix = true,
            autoFix = { ctx ->
                BackupPref.setAutoBackupEnabled(ctx, false)
                "Disabled orphaned auto-backup toggle until folder is chosen."
            },
        )
    }

    private fun checkOpenComponentFaults(): DetectedFault? {
        val open = DevConsoleManager.faults.value.filter { !it.resolved }
        if (open.isEmpty()) return null
        val first = open.first()
        return DetectedFault(
            id = "open_ui_faults",
            component = FaultComponent.FLOATER,
            severity = FaultSeverity.HIGH,
            title = "${open.size} Open Component/UI Fault(s)",
            rootCause = "${first.component}.${first.action}: ${first.reason}",
            evidence = first.autoFixHint.ifBlank { first.timestamp },
            autoFixLabel = "Resolve Faults",
            isSafeAutoFix = true,
            autoFix = {
                DevConsoleManager.clearFaults()
                "Marked ${open.size} component fault(s) resolved."
            },
        )
    }

    private fun checkQueueDuplicates(): DetectedFault? {
        val size = runCatching { SongPlayer.queueSize() }.getOrDefault(0)
        if (size <= 1) return null
        // Offer safe check only if queue is large (> 25)
        if (size < 25) return null
        return DetectedFault(
            id = "queue_hygiene_check",
            component = FaultComponent.AUDIO_DSP,
            severity = FaultSeverity.LOW,
            title = "Large Playback Queue ($size tracks)",
            rootCause = "Large queues may accumulate duplicate tracks during repeated shuffles/adds.",
            evidence = "queueSize=$size",
            autoFixLabel = "Deduplicate Queue",
            isSafeAutoFix = true,
            autoFix = {
                val removed = SongPlayer.deduplicateQueue()
                "Removed $removed duplicate track(s) from queue."
            },
        )
    }
}
