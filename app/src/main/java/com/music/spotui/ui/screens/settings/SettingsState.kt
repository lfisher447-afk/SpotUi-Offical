package com.music.spotui.ui.screens.settings

import android.content.Context
import android.content.Intent
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.metrolist.innertube.network.AuthSessionStore
import com.metrolist.spotify.SpotiFlac
import com.music.spotui.accessibility.AccessibilityHelper
import com.music.spotui.accessibility.GameTranslatorEngine
import com.music.spotui.audio.UiSoundEngine
import com.music.spotui.data.BatteryOptimizationHelper
import com.music.spotui.data.cache.CacheStorageManager
import com.music.spotui.data.export.NovaAcExportManager
import com.music.spotui.data.preferences.BackupPref
import com.music.spotui.data.preferences.FloaterHapticStrength
import com.music.spotui.data.preferences.LosslessTimeout
import com.music.spotui.data.preferences.NavigationMode
import com.music.spotui.data.preferences.StreamQuality
import com.music.spotui.data.preferences.getCellularLosslessTimeout
import com.music.spotui.data.preferences.getCellularQuality
import com.music.spotui.data.preferences.getCornerRadiusDp
import com.music.spotui.data.preferences.getCrossfadeMs
import com.music.spotui.data.preferences.getDnsPreset
import com.music.spotui.data.preferences.getDownloadLosslessTimeout
import com.music.spotui.data.preferences.getDownloadQuality
import com.music.spotui.data.preferences.getFloaterAutoHideMs
import com.music.spotui.data.preferences.getFloaterHapticStrength
import com.music.spotui.data.preferences.getGeminiApiKey
import com.music.spotui.data.preferences.getGeminiModel
import com.music.spotui.data.preferences.getNavigationMode
import com.music.spotui.data.preferences.getPlaybackPitchPref
import com.music.spotui.data.preferences.getPlaybackSpeedPref
import com.music.spotui.data.preferences.getProxyUrls
import com.music.spotui.data.preferences.getUpdateRepoUrl
import com.music.spotui.data.preferences.getWifiLosslessTimeout
import com.music.spotui.data.preferences.getWifiQuality
import com.music.spotui.data.preferences.isAdvancedSettingsEnabled
import com.music.spotui.data.preferences.isAutoDownloadUpdatesEnabled
import com.music.spotui.data.preferences.isAutoPlayEnabled
import com.music.spotui.data.preferences.isBackgroundExitNotificationEnabled
import com.music.spotui.data.preferences.isCompactUiEnabled
import com.music.spotui.data.preferences.isExplicitBadgeVisible
import com.music.spotui.data.preferences.isExplicitContentAllowed
import com.music.spotui.data.preferences.isFloaterEqAnd3dEnabled
import com.music.spotui.data.preferences.isFloaterHapticsEnabled
import com.music.spotui.data.preferences.isFloaterStartExpanded
import com.music.spotui.data.preferences.isGaplessPlaybackEnabled
import com.music.spotui.data.preferences.isGeminiFreeMode
import com.music.spotui.data.preferences.isIpRotationEnabled
import com.music.spotui.data.preferences.isOneUiHeaderEnabled
import com.music.spotui.data.preferences.isOneUiSquircleIcons
import com.music.spotui.data.preferences.isPlayerVideoPreviewEnabled
import com.music.spotui.data.preferences.isPreferExplicitVersions
import com.music.spotui.data.preferences.isPreloadEnabled
import com.music.spotui.data.preferences.isSkipSilenceEnabled
import com.music.spotui.data.preferences.isStreamBypassProxyEnabled
import com.music.spotui.data.preferences.isVideoFallbackEnabled
import com.music.spotui.data.preferences.isWebClientPoTokenEnabled
import com.music.spotui.data.preferences.isWebPlaybackEnabled
import com.music.spotui.data.preferences.isYoutubeMusicWebEnabled
import com.music.spotui.data.update.AutoUpdaterLogger
import com.music.spotui.data.update.UpdateChecker
import com.music.spotui.data.update.UpdateDownloader
import com.music.spotui.data.youtube.YouTubeMusicSync
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.ui.theme.ExpressiveThemePreset
import com.music.spotui.ui.theme.ThemePreferences
import com.music.spotui.util.BackupHelper
import com.music.spotui.util.DefaultLinkHelper
import com.music.spotui.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.eclipse.Mrbean.client.MrbeanNetworkSettings
import org.eclipse.Mrbean.client.MrbeanNovaAcController
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune

enum class SettingsSideTab(
    val shortLabel: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val icon: ImageVector,
    val searchKeywords: List<String> = emptyList(),
) {
    STYLE(
        shortLabel = "Style",
        title = "Expressive Style & UI",
        subtitle = "Themes, SongPlay shapes, tactile chimes, typography & AI",
        badge = "M3E",
        icon = Icons.Rounded.Palette,
        searchKeywords = listOf("theme", "noel", "prism", "color", "sound", "chime", "icon", "font", "ui", "gemini", "navigation", "corner"),
    ),
    AUDIO(
        shortLabel = "Audio",
        title = "3D Studio & Quality",
        subtitle = "7-Band EQ, Advanced 8D Audio, SpotFlac & Crossfade",
        badge = "8D",
        icon = Icons.Rounded.GraphicEq,
        searchKeywords = listOf("eq", "8d", "spatial", "spotflac", "lossless", "deezer", "qobuz", "tidal", "crossfade", "volume", "quality", "verify", "pitch", "speed"),
    ),
    BRIDGE(
        shortLabel = "Bridge",
        title = "CODM & fOxygen Bridge",
        subtitle = "Music-to-Mic v3, 53 Engine Vars, Manual Connect & Logs",
        badge = "CODM",
        icon = Icons.Rounded.Mic,
        searchKeywords = listOf("codm", "foxygen", "axmanager", "axeron", "bridge", "mic", "keepalive", "dsp", "manual", "zip", "audiopolicy", "logs"),
    ),
    TRANSLATE(
        shortLabel = "Translate",
        title = "Game Audio & Floater",
        subtitle = "Internal game audio capture, Vosk ASR, 7 engines & Floater overlay",
        badge = "LIVE",
        icon = Icons.Rounded.Translate,
        searchKeywords = listOf("translate", "translation", "vosk", "ml kit", "lingva", "libre", "caption", "game", "voice", "language", "lexicon", "capture", "floater", "overlay", "bubble", "haptic", "accessibility", "resize"),
    ),
    TURBO(
        shortLabel = "Turbo",
        title = "NovaAc, MrBean & Net",
        subtitle = "Uncapped NovaAc workers, 8x HTTP/2 slices, DoH, YTM & Cache",
        badge = "MAX",
        icon = Icons.Rounded.Bolt,
        searchKeywords = listOf("mrbean", "download", "cache", "novaac", "worker", "lightning", "uncapped", "storage", "slice", "chunk", "pool", "dns", "doh", "proxy", "potoken", "youtube", "cookie", "sync", "oauth", "explicit", "benchmark", "split"),
    ),
    SYSTEM(
        shortLabel = "System",
        title = "Updates, Backup & OS",
        subtitle = "Build-number updater, Backup v2, Settings Export, Modules & Console",
        badge = "OS",
        icon = Icons.Rounded.Tune,
        searchKeywords = listOf("update", "updater", "build", "backup", "restore", "export", "settings", "battery", "permission", "roadmap", "patch", "module", "yt-dlp", "ffmpeg", "innertube", "shazam", "lyrics", "log", "console", "diagnostic", "account"),
    ),
    ALL(
        shortLabel = "All",
        title = "All SpotUI Settings",
        subtitle = "Full scrollable configuration dashboard",
        badge = "ALL",
        icon = Icons.Rounded.Apps,
        searchKeywords = emptyList(),
    ),
}

@Immutable
data class SettingsQuickTopic(
    val label: String,
    val keywords: String,
    val tab: SettingsSideTab,
    val sectionId: String? = null,
)

val settingsQuickTopics = listOf(
    SettingsQuickTopic("Advanced 8D Audio", "8d spatial holographic binaural eq offload harmonic", SettingsSideTab.AUDIO, "audio_dsp"),
    SettingsQuickTopic("CODM Mic Bridge v3", "codm foxygen axmanager mic bridge keepalive manual connect logs zip", SettingsSideTab.BRIDGE, "bridge_mic_studio"),
    SettingsQuickTopic("SpotFlac Verify", "spotflac lossless verify mirror deezer qobuz", SettingsSideTab.AUDIO, "audio_quality"),
    SettingsQuickTopic("Game Translator", "game voice translator vosk mlkit lingva libre caption", SettingsSideTab.TRANSLATE, "translations"),
    SettingsQuickTopic("Floater Overlay", "floater accessibility volume resize haptic", SettingsSideTab.TRANSLATE, "oneui_floater"),
    SettingsQuickTopic("NovaAc Lightning", "novaac mrbean worker uncapped speed lightning export benchmark", SettingsSideTab.TURBO, "novaac_controller"),
    SettingsQuickTopic("Backup & Settings Export", "backup restore export settings json category v2", SettingsSideTab.SYSTEM, "backup_export"),
    SettingsQuickTopic("Updater & Modules", "update build apk patch notes ytdlp modules logs", SettingsSideTab.SYSTEM, "updates_roadmap"),
)

class SettingsSectionSpec(
    val id: String,
    val title: String,
    val subtitle: String,
    val tabs: Set<SettingsSideTab>,
    val keywords: List<String> = emptyList(),
    val sectionGroupLabel: String? = null,
    val defaultExpanded: Boolean = true,
    val onResetToDefaults: ((Context) -> String)? = null,
    val content: @Composable ColumnScope.(highlightQuery: String) -> Unit,
)

fun fuzzyScoreSection(spec: SettingsSectionSpec, query: String): Int {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return 1
    val haystackTitle = spec.title.lowercase()
    val haystackSub = spec.subtitle.lowercase()
    val haystackKeywords = spec.keywords.joinToString(" ").lowercase()
    val fullHaystack = "$haystackTitle $haystackSub $haystackKeywords"

    if (haystackTitle == q) return 100
    if (haystackTitle.contains(q)) return 85
    if (haystackKeywords.contains(q)) return 75
    if (haystackSub.contains(q)) return 65

    val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.size > 1 && tokens.all { fullHaystack.contains(it) }) return 55

    // Fuzzy subsequence check on title + keywords
    var qi = 0
    for (ch in "$haystackTitle $haystackKeywords") {
        if (qi < q.length && ch == q[qi]) qi++
    }
    if (qi == q.length && q.length >= 2) return 30
    return 0
}

fun highlightSearchMatch(
    text: String,
    query: String,
    highlightColor: Color,
): AnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        val lowerText = text.lowercase()
        val lowerQ = q.lowercase()
        var start = 0
        while (start < lowerText.length) {
            val idx = lowerText.indexOf(lowerQ, start)
            if (idx < 0) break
            addStyle(
                style = SpanStyle(
                    color = Color.Black,
                    background = highlightColor.copy(alpha = 0.85f),
                    fontWeight = FontWeight.ExtraBold,
                ),
                start = idx,
                end = idx + lowerQ.length,
            )
            start = idx + lowerQ.length.coerceAtLeast(1)
        }
    }
}

@Stable
class SettingsScreenState(
    val context: Context,
    val scope: CoroutineScope,
    val paneScrollState: ScrollState,
    val railScrollState: ScrollState,
    initialTabValue: SettingsSideTab,
    initialQueryValue: String,
) {
    var activeSideTab by mutableStateOf(initialTabValue)
    var searchQuery by mutableStateOf(initialQueryValue)
    var focusedSectionId by mutableStateOf<String?>(null)

    private val expandedMap = mutableStateMapOf<String, Boolean>()

    fun isExpanded(sectionId: String, defaultExpanded: Boolean): Boolean =
        expandedMap[sectionId] ?: defaultExpanded

    fun setExpanded(sectionId: String, expanded: Boolean) {
        expandedMap[sectionId] = expanded
    }

    var advancedSettingsEnabled by mutableStateOf(isAdvancedSettingsEnabled(context))
    var wifiQ by mutableStateOf(getWifiQuality(context))
    var cellQ by mutableStateOf(getCellularQuality(context))
    var dlQ by mutableStateOf(getDownloadQuality(context))
    var wifiLosslessTimeout by mutableStateOf(getWifiLosslessTimeout(context))
    var cellLosslessTimeout by mutableStateOf(getCellularLosslessTimeout(context))
    var dlLosslessTimeout by mutableStateOf(getDownloadLosslessTimeout(context))
    var crossfadeMs by mutableStateOf(getCrossfadeMs(context).toFloat())
    var gaplessPlayback by mutableStateOf(isGaplessPlaybackEnabled(context))
    var videoFallback by mutableStateOf(isVideoFallbackEnabled(context))
    var autoPlay by mutableStateOf(isAutoPlayEnabled(context))
    var preloadNextStream by mutableStateOf(isPreloadEnabled(context))
    var spotifyWebPlayback by mutableStateOf(isWebPlaybackEnabled(context))
    var youtubeMusicWeb by mutableStateOf(isYoutubeMusicWebEnabled(context))
    var playerVideoPreview by mutableStateOf(isPlayerVideoPreviewEnabled(context))
    var batteryOptExempt by mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimization(context))
    var accessibilityMiniPlayerEnabled by mutableStateOf(AccessibilityHelper.isServiceEnabled(context))
    var floaterEq3dHook by mutableStateOf(isFloaterEqAnd3dEnabled(context))
    var floaterStartExpanded by mutableStateOf(isFloaterStartExpanded(context))
    var floaterHaptics by mutableStateOf(isFloaterHapticsEnabled(context))
    var floaterHapticStrength by mutableStateOf(getFloaterHapticStrength(context))
    var floaterAutoHideMs by mutableStateOf(getFloaterAutoHideMs(context))
    var updateRepoUrl by mutableStateOf(getUpdateRepoUrl(context))
    var isDefaultLinkHandler by mutableStateOf(DefaultLinkHelper.isAppDefaultLinkHandler(context))
    var showDefaultGuide by mutableStateOf(false)
    var showProviderStatusDialog by mutableStateOf(false)
    var providerStatuses by mutableStateOf(emptyList<SpotiFlac.ProviderStatus>())
    var isRefreshingStatuses by mutableStateOf(false)
    var dialogPipelineReport by mutableStateOf<SpotiFlac.SpotFlacVerificationReport?>(null)
    var dialogPipelineBusy by mutableStateOf(false)

    var backupDirUri by mutableStateOf(BackupPref.getDirectoryUri(context))
    var folderName by mutableStateOf(BackupHelper.getFolderDisplayName(context, backupDirUri))
    var isAutoBackup by mutableStateOf(BackupPref.isAutoBackupEnabled(context))
    var isRestoring by mutableStateOf(false)
    var isBackingUp by mutableStateOf(false)

    var cacheSizeStr by mutableStateOf("Calculating…")
    var cacheDetailStr by mutableStateOf("")
    var isOptimizingCache by mutableStateOf(false)

    var navigationMode by mutableStateOf(getNavigationMode(context))
    var compactUi by mutableStateOf(isCompactUiEnabled(context))
    var cornerRadiusDp by mutableStateOf(getCornerRadiusDp(context))
    var novaAcImportStatus by mutableStateOf<String?>(null)

    var mrbeanEnabled by mutableStateOf(MrbeanNetworkSettings.isEnabled(context))
    var mrbeanConcurrentDownloads by mutableStateOf(MrbeanNetworkSettings.maxConcurrentDownloads(context).toFloat())
    var mrbeanParallelChunks by mutableStateOf(MrbeanNetworkSettings.parallelChunksPerFile(context).toFloat())
    var mrbeanIoBufferKb by mutableStateOf(MrbeanNetworkSettings.ioBufferKb(context))
    var mrbeanHttp2 by mutableStateOf(MrbeanNetworkSettings.http2Multiplexing(context))
    var mrbeanPrefetchAsync by mutableStateOf(MrbeanNetworkSettings.prefetchMetadataInParallel(context))
    var mrbeanCandidateLimit by mutableStateOf(MrbeanNetworkSettings.candidateLimit(context).toFloat())
    var mrbeanConnectSeconds by mutableStateOf(MrbeanNetworkSettings.connectTimeoutMs(context) / 1_000f)
    var mrbeanReadSeconds by mutableStateOf(MrbeanNetworkSettings.readTimeoutMs(context) / 1_000f)
    var mrbeanChunkMiB by mutableStateOf(MrbeanNetworkSettings.chunkMiB(context).toFloat())
    var mrbeanRetries by mutableStateOf(MrbeanNetworkSettings.rangeRetries(context).toFloat())

    var novaAcMrbeanSnapshot by mutableStateOf(MrbeanNovaAcController.snapshot(context))
    var novaAcMrbeanSummary by mutableStateOf(MrbeanNovaAcController.lastSummary(context))
    var novaAcRecoveries by mutableStateOf(NovaAcExportManager.listRecoverableArchives(context))
    var pendingNovaAcRecoveryId by mutableStateOf<String?>(null)
    var novaAcRecoveryStatus by mutableStateOf("")

    var activeThemePreset by mutableStateOf(ThemePreferences.preset(context))
    var themeStatus by mutableStateOf("")
    var accessibilityHighContrast by mutableStateOf(ThemePreferences.highContrast(context))
    var accessibilityTextScale by mutableStateOf(ThemePreferences.textScale(context))
    var accessibilityReduceMotion by mutableStateOf(ThemePreferences.reduceMotion(context))
    var accessibilityTouchTargets by mutableStateOf(ThemePreferences.minimumTouchTarget(context))
    var accessibilityMonoAudio by mutableStateOf(ThemePreferences.monoAudio(context))
    var accessibilityBalance by mutableStateOf(ThemePreferences.audioBalance(context))

    var youtubeOAuthClientId by mutableStateOf(YouTubeMusicSync.clientId(context))
    var youtubeSyncStatus by mutableStateOf(YouTubeMusicSync.status(context))
    var youtubeSyncBusy by mutableStateOf(false)

    var geminiFreeMode by mutableStateOf(isGeminiFreeMode(context))
    var geminiApiKey by mutableStateOf(getGeminiApiKey(context))
    var geminiModel by mutableStateOf(com.music.spotui.data.preferences.getGeminiModel(context))

    var explicitAllowed by mutableStateOf(isExplicitContentAllowed(context))
    var preferExplicit by mutableStateOf(isPreferExplicitVersions(context))
    var explicitBadgeVisible by mutableStateOf(isExplicitBadgeVisible(context))
    var oneUiHeader by mutableStateOf(isOneUiHeaderEnabled(context))
    var oneUiSquircle by mutableStateOf(isOneUiSquircleIcons(context))

    var dnsPreset by mutableStateOf(getDnsPreset(context))
    var webClientPoToken by mutableStateOf(isWebClientPoTokenEnabled(context))
    var proxyUrlsInput by mutableStateOf(getProxyUrls(context))
    var ipRotationEnabled by mutableStateOf(isIpRotationEnabled(context))
    var streamBypassProxy by mutableStateOf(isStreamBypassProxyEnabled(context))
    var activeProxyCount by mutableStateOf(AuthSessionStore.activeProxyCount())
    var proxyStatusNote by mutableStateOf("")

    var hasNotifPerm by mutableStateOf(PermissionHelper.hasNotificationPermission(context))
    var hasMediaPerm by mutableStateOf(PermissionHelper.hasMediaReadPermission(context))
    var hasBluetoothPerm by mutableStateOf(PermissionHelper.hasBluetoothConnectPermission(context))
    var exitMiniNotifEnabled by mutableStateOf(isBackgroundExitNotificationEnabled(context))

    var playbackSpeed by mutableStateOf(getPlaybackSpeedPref(context))
    var playbackPitch by mutableStateOf(getPlaybackPitchPref(context))
    var skipSilence by mutableStateOf(isSkipSilenceEnabled(context))

    var ytSessionVerifyBusy by mutableStateOf(false)
    var ytSessionSummary by mutableStateOf("")
    var manualUpdateBusy by mutableStateOf(false)
    var manualUpdateStatus by mutableStateOf("")
    var manualUpdateInfo by mutableStateOf<UpdateChecker.UpdateInfo?>(null)
    var autoDownloadUpdates by mutableStateOf(isAutoDownloadUpdatesEnabled(context))
    var showUpdaterConflictLogs by mutableStateOf(false)
    var settingsAutoOpenedVersion by mutableStateOf<String?>(null)
    var settingsInstallPermNeeded by mutableStateOf(false)
    var settingsInstallError by mutableStateOf<String?>(null)
    var showPatchNotesModal by mutableStateOf(false)

    // Launchers wired by rememberSettingsScreenState
    lateinit var dirPickerLauncher: ManagedActivityResultLauncher<android.net.Uri?, android.net.Uri?>
    lateinit var restoreFileLauncher: ManagedActivityResultLauncher<Array<String>, android.net.Uri?>
    lateinit var novaAcImportLauncher: ManagedActivityResultLauncher<Array<String>, android.net.Uri?>
    lateinit var novaAcRecoveryDeliveryLauncher: ManagedActivityResultLauncher<String, android.net.Uri?>
    lateinit var themeJsonLauncher: ManagedActivityResultLauncher<Array<String>, android.net.Uri?>
    lateinit var themeImageLauncher: ManagedActivityResultLauncher<Array<String>, android.net.Uri?>
    lateinit var notifPermissionLauncher: ManagedActivityResultLauncher<Array<String>, Map<String, Boolean>>
    lateinit var mediaPermissionLauncher: ManagedActivityResultLauncher<Array<String>, Map<String, Boolean>>
    lateinit var bluetoothPermissionLauncher: ManagedActivityResultLauncher<Array<String>, Map<String, Boolean>>
    lateinit var batchPermissionLauncher: ManagedActivityResultLauncher<Array<String>, Map<String, Boolean>>
    lateinit var batteryOptLauncher: ManagedActivityResultLauncher<Intent, ActivityResult>
    lateinit var unknownSourcesLauncher: ManagedActivityResultLauncher<Intent, ActivityResult>

    fun refreshCacheSummary() {
        val summary = CacheStorageManager.summarize(context)
        cacheSizeStr = summary.displaySize
        cacheDetailStr = summary.detail
    }

    fun refreshNovaAcRecoveries() {
        novaAcRecoveries = NovaAcExportManager.listRecoverableArchives(context)
        novaAcMrbeanSnapshot = MrbeanNovaAcController.snapshot(context)
        novaAcMrbeanSummary = MrbeanNovaAcController.lastSummary(context)
    }

    fun refreshMrbeanState() {
        val snap = MrbeanNetworkSettings.snapshot(context)
        mrbeanEnabled = snap.enabled
        mrbeanConcurrentDownloads = snap.maxConcurrentDownloads.toFloat()
        mrbeanParallelChunks = snap.parallelChunksPerFile.toFloat()
        mrbeanIoBufferKb = snap.ioBufferKb
        mrbeanHttp2 = snap.http2Multiplexing
        mrbeanPrefetchAsync = snap.prefetchMetadataInParallel
        mrbeanCandidateLimit = snap.candidateLimit.toFloat()
        mrbeanConnectSeconds = snap.connectTimeoutMs / 1_000f
        mrbeanReadSeconds = snap.readTimeoutMs / 1_000f
        mrbeanChunkMiB = snap.chunkMiB.toFloat()
        mrbeanRetries = snap.rangeRetries.toFloat()
    }

    fun reloadFromPreferences() {
        advancedSettingsEnabled = isAdvancedSettingsEnabled(context)
        wifiQ = getWifiQuality(context)
        cellQ = getCellularQuality(context)
        dlQ = getDownloadQuality(context)
        wifiLosslessTimeout = getWifiLosslessTimeout(context)
        cellLosslessTimeout = getCellularLosslessTimeout(context)
        dlLosslessTimeout = getDownloadLosslessTimeout(context)
        crossfadeMs = getCrossfadeMs(context).toFloat()
        gaplessPlayback = isGaplessPlaybackEnabled(context)
        videoFallback = isVideoFallbackEnabled(context)
        autoPlay = isAutoPlayEnabled(context)
        preloadNextStream = isPreloadEnabled(context)
        spotifyWebPlayback = isWebPlaybackEnabled(context)
        youtubeMusicWeb = isYoutubeMusicWebEnabled(context)
        playerVideoPreview = isPlayerVideoPreviewEnabled(context)
        updateRepoUrl = getUpdateRepoUrl(context)
        backupDirUri = BackupPref.getDirectoryUri(context)
        folderName = BackupHelper.getFolderDisplayName(context, backupDirUri)
        isAutoBackup = BackupPref.isAutoBackupEnabled(context)
        playbackSpeed = getPlaybackSpeedPref(context)
        playbackPitch = getPlaybackPitchPref(context)
        skipSilence = isSkipSilenceEnabled(context)
        navigationMode = getNavigationMode(context)
        compactUi = isCompactUiEnabled(context)
        cornerRadiusDp = getCornerRadiusDp(context)
        novaAcMrbeanSnapshot = MrbeanNovaAcController.snapshot(context)
        novaAcMrbeanSummary = MrbeanNovaAcController.lastSummary(context)
        activeThemePreset = ThemePreferences.preset(context)
        accessibilityHighContrast = ThemePreferences.highContrast(context)
        accessibilityTextScale = ThemePreferences.textScale(context)
        accessibilityReduceMotion = ThemePreferences.reduceMotion(context)
        accessibilityTouchTargets = ThemePreferences.minimumTouchTarget(context)
        accessibilityMonoAudio = ThemePreferences.monoAudio(context)
        accessibilityBalance = ThemePreferences.audioBalance(context)
        floaterEq3dHook = isFloaterEqAnd3dEnabled(context)
        floaterStartExpanded = isFloaterStartExpanded(context)
        floaterHaptics = isFloaterHapticsEnabled(context)
        floaterHapticStrength = getFloaterHapticStrength(context)
        floaterAutoHideMs = getFloaterAutoHideMs(context)
        explicitAllowed = isExplicitContentAllowed(context)
        preferExplicit = isPreferExplicitVersions(context)
        explicitBadgeVisible = isExplicitBadgeVisible(context)
        oneUiHeader = isOneUiHeaderEnabled(context)
        oneUiSquircle = isOneUiSquircleIcons(context)
        dnsPreset = getDnsPreset(context)
        webClientPoToken = isWebClientPoTokenEnabled(context)
        proxyUrlsInput = getProxyUrls(context)
        ipRotationEnabled = isIpRotationEnabled(context)
        streamBypassProxy = isStreamBypassProxyEnabled(context)
        activeProxyCount = AuthSessionStore.activeProxyCount()
        exitMiniNotifEnabled = isBackgroundExitNotificationEnabled(context)
        autoDownloadUpdates = isAutoDownloadUpdatesEnabled(context)
        refreshMrbeanState()
        SongPlayer.refreshPlaybackTuning(context)
        SongPlayer.refreshAudioEffects(context)
    }

    fun launchSystemInstallerFallback(completed: UpdateDownloader.DownloadState.Completed) {
        when (val res = UpdateDownloader.openFileProviderFallbackInstaller(context, completed)) {
            is UpdateDownloader.InstallLaunchResult.Launched -> {
                settingsInstallPermNeeded = false
                settingsInstallError = null
            }
            is UpdateDownloader.InstallLaunchResult.PermissionRequired -> {
                settingsInstallPermNeeded = true
                unknownSourcesLauncher.launch(UpdateDownloader.buildUnknownAppSourcesIntent(context, newTask = false))
            }
            is UpdateDownloader.InstallLaunchResult.Failed -> {
                settingsInstallError = res.reason
            }
        }
    }
}

@Composable
fun rememberSettingsScreenState(
    initialTab: SettingsSideTab? = null,
    initialSectionId: String? = null,
): SettingsScreenState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val paneScrollState = rememberScrollState()
    val railScrollState = rememberScrollState()

    val consumedTarget = remember {
        val pending = SettingsDeepLinkStore.consumePendingTarget()
        val resolvedTab = initialTab ?: pending?.tabName?.let { raw ->
            runCatching { SettingsSideTab.valueOf(raw.uppercase()) }.getOrNull()
        } ?: SettingsSideTab.STYLE
        val resolvedSection = initialSectionId ?: pending?.sectionId
        resolvedTab to resolvedSection
    }

    var savedTabName by rememberSaveable { mutableStateOf(consumedTarget.first.name) }
    var savedSearchQuery by rememberSaveable { mutableStateOf("") }

    val state = remember(context) {
        SettingsScreenState(
            context = context,
            scope = scope,
            paneScrollState = paneScrollState,
            railScrollState = railScrollState,
            initialTabValue = runCatching { SettingsSideTab.valueOf(savedTabName) }.getOrDefault(SettingsSideTab.STYLE),
            initialQueryValue = savedSearchQuery,
        ).apply {
            focusedSectionId = consumedTarget.second
            consumedTarget.second?.let { setExpanded(it, true) }
        }
    }

    LaunchedEffect(state.activeSideTab) { savedTabName = state.activeSideTab.name }
    LaunchedEffect(state.searchQuery) { savedSearchQuery = state.searchQuery }

    state.unknownSourcesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (UpdateDownloader.canRequestPackageInstalls(context)) {
            state.settingsInstallPermNeeded = false
            val completed = (UpdateDownloader.state.value as? UpdateDownloader.DownloadState.Completed)
                ?: (UpdateDownloader.state.value as? UpdateDownloader.DownloadState.Failed)?.fallbackCompleted
                ?: UpdateDownloader.peekLatestCompleted()
            if (completed != null) {
                when (val res = UpdateDownloader.installApk(context, completed)) {
                    is UpdateDownloader.InstallLaunchResult.Launched -> state.settingsInstallError = null
                    is UpdateDownloader.InstallLaunchResult.PermissionRequired -> state.settingsInstallPermNeeded = true
                    is UpdateDownloader.InstallLaunchResult.Failed -> state.settingsInstallError = res.reason
                }
            }
        }
    }

    state.dirPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            BackupPref.setDirectoryUri(context, uri.toString())
            state.backupDirUri = uri.toString()
            state.folderName = BackupHelper.getFolderDisplayName(context, uri.toString())
            scope.launch {
                val autoOk = BackupHelper.performAutoBackup(context)
                val msg = if (autoOk) "Backup folder set to ${state.folderName} (Auto-backup created)" else "Backup folder set to ${state.folderName}"
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    state.restoreFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            state.isRestoring = true
            scope.launch {
                val (success, message) = BackupHelper.restoreFromFileUri(context, uri)
                state.isRestoring = false
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                if (success) state.reloadFromPreferences()
            }
        }
    }

    state.novaAcImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            NovaAcExportManager.inspectHeader(context, uri)
                .onSuccess { header ->
                    state.novaAcImportStatus = header.compatibilityWarning
                        ?: "Compatible NovaAc v${header.formatVersion}: ${header.trackCount} tracks from ${header.collectionName}."
                }
                .onFailure { error ->
                    state.novaAcImportStatus = "Unable to inspect NovaAc file: ${error.message ?: "invalid file"}"
                }
        }
    }

    state.novaAcRecoveryDeliveryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val recoveryId = state.pendingNovaAcRecoveryId
        state.pendingNovaAcRecoveryId = null
        if (uri != null && !recoveryId.isNullOrBlank()) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    NovaAcExportManager.retryRecoveryDelivery(context, uri, recoveryId)
                }
                state.novaAcRecoveryStatus = result.fold(
                    onSuccess = { delivered ->
                        "Recovery ${delivered.recoveryId.take(8)} delivered ${delivered.archiveBytes / (1024 * 1024)} MiB${if (delivered.deliveryVerified) " and verified" else "; provider readback unavailable"}."
                    },
                    onFailure = { error -> "Recovery delivery failed: ${error.message ?: "unknown error"}" },
                )
                state.refreshNovaAcRecoveries()
            }
        }
    }

    state.themeJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            ThemePreferences.importJson(context, uri)
                .onSuccess { spec ->
                    state.activeThemePreset = ExpressiveThemePreset.CUSTOM_JSON
                    state.themeStatus = "Applied ${spec.name} from validated Material JSON."
                }
                .onFailure { state.themeStatus = "Theme import failed: ${it.message ?: "invalid JSON"}" }
        }
    }

    state.themeImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            ThemePreferences.importImage(context, uri)
                .onSuccess { spec ->
                    state.activeThemePreset = ExpressiveThemePreset.IMAGE_DERIVED
                    state.themeStatus = "Applied ${spec.name}; colors were derived locally on this device."
                }
                .onFailure { state.themeStatus = "Image palette import failed: ${it.message ?: "unreadable image"}" }
        }
    }

    state.notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { state.hasNotifPerm = PermissionHelper.hasNotificationPermission(context) }

    state.mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { state.hasMediaPerm = PermissionHelper.hasMediaReadPermission(context) }

    state.bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { state.hasBluetoothPerm = PermissionHelper.hasBluetoothConnectPermission(context) }

    state.batchPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        state.hasNotifPerm = PermissionHelper.hasNotificationPermission(context)
        state.hasMediaPerm = PermissionHelper.hasMediaReadPermission(context)
        state.hasBluetoothPerm = PermissionHelper.hasBluetoothConnectPermission(context)
    }

    state.batteryOptLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        state.batteryOptExempt = BatteryOptimizationHelper.isIgnoringBatteryOptimization(context)
    }

    LaunchedEffect(Unit) {
        AutoUpdaterLogger.initialize(context)
        GameTranslatorEngine.hydratePreferences(context)
        state.refreshCacheSummary()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val appCtx = context.applicationContext
                scope.launch(Dispatchers.IO) {
                    val def = DefaultLinkHelper.isAppDefaultLinkHandler(appCtx)
                    val yt = YouTubeMusicSync.status(appCtx)
                    val bat = BatteryOptimizationHelper.isIgnoringBatteryOptimization(appCtx)
                    val acc = AccessibilityHelper.isServiceEnabled(appCtx)
                    val notif = PermissionHelper.hasNotificationPermission(appCtx)
                    val media = PermissionHelper.hasMediaReadPermission(appCtx)
                    val bt = PermissionHelper.hasBluetoothConnectPermission(appCtx)
                    withContext(Dispatchers.Main) {
                        state.isDefaultLinkHandler = def
                        state.youtubeSyncStatus = yt
                        state.batteryOptExempt = bat
                        state.accessibilityMiniPlayerEnabled = acc
                        state.hasNotifPerm = notif
                        state.hasMediaPerm = media
                        state.hasBluetoothPerm = bt
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return state
}

@Composable
fun SettingsTelemetryStatusPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (active) AppPalette.copy(alpha = 0.16f) else Color(0xFF161A26),
        border = BorderStroke(1.dp, if (active) AppPalette.copy(alpha = 0.48f) else Color(0xFF282F42)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = label,
                color = if (active) AppPalette else Color(0xFF9EA8BA),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
fun SettingsCollapsibleSection(
    sectionId: String,
    title: String,
    subtitle: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    highlightQuery: String = "",
    onResetToDefaults: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val accessibilityContext = LocalContext.current
    val reduceMotion = ThemePreferences.reduceMotion(accessibilityContext)
    val expandedPadding = if (ThemePreferences.minimumTouchTarget(accessibilityContext)) 18.dp else 14.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF191D29), Color(0xFF131620)),
                ),
            )
            .border(
                width = 1.dp,
                color = if (expanded) AppPalette.copy(alpha = 0.55f) else Color(0xFF272D3E),
                shape = RoundedCornerShape(22.dp),
            )
            .testTag("settings_section_$sectionId"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable {
                    UiSoundEngine.playTapChime(accessibilityContext)
                    onExpandedChange(!expanded)
                }
                .semantics {
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title"
                }
                .padding(horizontal = 14.dp, vertical = expandedPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = highlightSearchMatch(title, highlightQuery, AppPalette),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = highlightSearchMatch(subtitle, highlightQuery, AppPalette),
                    color = Color(0xFFB3BAC8),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (expanded) AppPalette.copy(alpha = 0.18f) else Color(0xFF212636)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = AppPalette,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (reduceMotion) EnterTransition.None else expandVertically(),
            exit = if (reduceMotion) ExitTransition.None else shrinkVertically(),
        ) {
            Column(modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
                content()
                if (onResetToDefaults != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                UiSoundEngine.playTapChime(accessibilityContext)
                                onResetToDefaults()
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_reset_$sectionId"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.RestartAlt,
                                contentDescription = "Reset $title to defaults",
                                tint = Color(0xFFFFB74D),
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Reset section defaults", color = Color(0xFFFFB74D), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsSectionHeader(text: String) {
    Row(
        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(AppPalette),
        )
        Text(
            text = text,
            color = AppPalette,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.4.sp,
        )
    }
}

@Composable
fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit,
) {
    val targetContext = LocalContext.current
    val verticalPadding = if (ThemePreferences.minimumTouchTarget(targetContext)) 12.dp else 8.dp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = Color.White, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color(0xFFB3B3B3), fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = {
                UiSoundEngine.playToggleSound(targetContext, it)
                onCheckedChange(it)
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AppPalette,
                uncheckedThumbColor = Color(0xFFB3B3B3),
                uncheckedTrackColor = Color(0xFF333333),
            ),
        )
    }
}

@Composable
fun SettingsPermissionStatusRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    testTag: String,
    onAction: () -> Unit,
) {
    val ctx = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF12161D))
            .clickable {
                UiSoundEngine.playTapChime(ctx)
                onAction()
            }
            .testTag(testTag)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color(0xFFB3B8C4), fontSize = 11.sp)
        }
        Text(
            text = if (granted) "Granted" else "Allow",
            color = if (granted) Color(0xFF81C784) else AppPalette,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun SettingsQualityPicker(
    title: String,
    selected: StreamQuality,
    showFlacWarning: Boolean = false,
    losslessTimeout: LosslessTimeout? = null,
    onSelectTimeout: ((LosslessTimeout) -> Unit)? = null,
    onSelect: (StreamQuality) -> Unit,
) {
    val ctx = LocalContext.current
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        StreamQuality.values().forEach { q ->
            val isSel = q == selected
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            UiSoundEngine.playTapChime(ctx)
                            onSelect(q)
                        }
                        .background(if (isSel) Color(0xFF1A1A20) else Color.Transparent)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(q.label, color = Color.White, fontSize = 15.sp)
                        Text(q.detail, color = Color(0xFFB3B3B3), fontSize = 12.sp)
                    }
                    if (isSel) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected",
                            tint = AppPalette,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (isSel && q == StreamQuality.LOSSLESS) {
                    if (showFlacWarning) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Lossless streams are resolved per-session and aren't cached to disk, which may add a few seconds of loading time when playing music.",
                            color = Color(0xFFFFB74D),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0x33FFB74D))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                    if (losslessTimeout != null && onSelectTimeout != null) {
                        Spacer(Modifier.height(8.dp))
                        Text("Lossless resolution wait time", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LosslessTimeout.values().forEach { t ->
                                val selectedT = t == losslessTimeout
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            UiSoundEngine.playTapChime(ctx)
                                            onSelectTimeout(t)
                                        }
                                        .background(if (selectedT) AppPalette.copy(alpha = 0.2f) else Color(0xFF1E1E24))
                                        .border(1.dp, if (selectedT) AppPalette else Color.Transparent, RoundedCornerShape(8.dp))
                                        .padding(vertical = 8.dp, horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(t.label, color = if (selectedT) Color.White else Color(0xFFB3B3B3), fontSize = 13.sp, fontWeight = if (selectedT) FontWeight.Bold else FontWeight.Normal)
                                        Text(t.detail, color = Color(0xFF999999), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}
