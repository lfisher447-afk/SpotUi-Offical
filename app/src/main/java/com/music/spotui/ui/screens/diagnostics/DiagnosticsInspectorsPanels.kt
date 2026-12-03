package com.music.spotui.ui.screens.diagnostics

import android.content.Context
import android.content.res.Configuration
import android.webkit.CookieManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.innertube.network.AuthSessionStore
import com.music.spotui.accessibility.AccessibilityHelper
import com.music.spotui.audio.AudioEffectController
import com.music.spotui.audio.BluetoothAudioInspector
import com.music.spotui.data.api.SpotifySession
import com.music.spotui.data.cache.CacheStorageManager
import com.music.spotui.data.preferences.FLOATER_OVERLAY_PREFS_NAME
import com.music.spotui.data.preferences.getDeezerArl
import com.music.spotui.data.preferences.getEqPreset
import com.music.spotui.data.preferences.getSpatialProfile
import com.music.spotui.data.preferences.isEqEnabled
import com.music.spotui.data.preferences.isEqSpatialEnabled
import com.music.spotui.data.preferences.isSpatial8dEnabled
import com.music.spotui.data.update.AutoUpdaterLogger
import com.music.spotui.data.update.UpdateDownloader
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.screens.DiagnosticBadge
import com.music.spotui.ui.screens.SpotifyLogin.adblock.AdvancedAdBlocker
import com.music.spotui.ui.screens.SpotifyLogin.module.AuthWebStudioEngine
import com.music.spotui.ui.screens.SpotifyLogin.webview.WebViewKit
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.util.CheckSeverity
import com.music.spotui.util.CrashHandler
import com.music.spotui.util.diagnostics.DiagnosticsTelemetryTracker

@Composable
internal fun AuthAndSigningInspectorPanel(
    onFlushCookies: () -> Unit,
    onReloadAdBlocker: () -> Unit,
    onClearUpdaterLogs: () -> Unit,
) {
    val context = LocalContext.current
    val spDc = SpotifySession.spDc(context)
    val webSpCookie = runCatching { CookieManager.getInstance().getCookie("https://open.spotify.com") }.getOrNull().orEmpty()
    val ytmState = AuthSessionStore.authStateFlow.value
    val deezerArl = getDeezerArl(context)
    val signingCert = UpdateDownloader.getInstalledSigningCertInfo(context)
    val canInstall = UpdateDownloader.canRequestPackageInstalls(context)
    val updaterEntries = AutoUpdaterLogger.entries.value
    val webStudio = AuthWebStudioEngine.state.value

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "auth_tokens") {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF171C28), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = AppPalette)
                        Text("AUTH TOKENS & WEBVIEW COOKIE JAR (REDACTED)", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    InspectorLine("Spotify sp_dc", if (spDc.isNotBlank()) "Present (${spDc.take(6)}… · ${spDc.length} chars)" else "Not set")
                    InspectorLine("WebView Cookie Sync", if (webSpCookie.contains("sp_dc=")) "Synced on open.spotify.com" else "Standby / Cookie empty")
                    InspectorLine("YTM Playback Context", if (ytmState.hasPlaybackLoginContext) "Authenticated" else "Guest / Visitor")
                    InspectorLine("YTM PoToken", if (!ytmState.poToken.isNullOrBlank()) "Ready (${ytmState.poToken!!.take(6)}…)" else "On-Demand")
                    InspectorLine("Deezer HiFi ARL", if (deezerArl.isNotBlank()) "Present (${deezerArl.length} hex)" else "Not linked")
                    InspectorLine("WebView Provider", WebViewKit.getWebViewPackageSummary())
                    InspectorLine("AdBlocker Guard", "${AdvancedAdBlocker.domainRuleCount()} rules · ${webStudio.blockedRequests}/${webStudio.totalRequests} blocked")

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onFlushCookies, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("auth_flush_cookies_btn")) {
                            Text("Flush Cookies", color = AppPalette, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = onReloadAdBlocker, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("auth_reload_adblock_btn")) {
                            Text("Reload Safe-List", color = Color.White, fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }

        item(key = "signing_info") {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF171C28), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("APK SIGNING & UPDATER AUDIT", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    InspectorLine("Signing Key ID", signingCert?.shortId ?: "Unavailable")
                    InspectorLine("Install Unknown Apps", if (canInstall) "Granted" else "Permission Needed")
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Updater Events (${updaterEntries.size})", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        if (updaterEntries.isNotEmpty()) {
                            TextButton(onClick = onClearUpdaterLogs, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Clear", color = Color(0xFFFF8B94), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        items(updaterEntries.take(25), key = { it.id }) { e ->
            Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFF151924), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text("${e.formattedTime} [${e.severity.label}] (${e.stage})", color = AppPalette, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    Text(e.message, color = Color.White, fontSize = 11.5.sp)
                    if (e.details.isNotBlank()) Text(e.details, color = Color(0xFF9EA8BC), fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
internal fun StorageAndBenchmarkPanel(
    cacheSummary: CacheStorageManager.Summary,
    benchmarkResult: DiagnosticsTelemetryTracker.StorageBenchmarkResult?,
    isBenchmarking: Boolean,
    onRunBenchmark: () -> Unit,
    onPurgeOrphans: () -> Unit,
    onTrimCache: () -> Unit,
    onClearCategory: (CacheStorageManager.CacheCategory) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "storage_overview") {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF171C28), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Storage, contentDescription = null, tint = AppPalette)
                        Column {
                            Text("DISK CACHE & SAF BREAKDOWN", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Total Cache: ${cacheSummary.displaySize}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    val total = cacheSummary.totalBytes.coerceAtLeast(1L).toFloat()
                    StorageBarRow("Media Pre-Buffer", cacheSummary.mediaBytes, total, AppPalette)
                    StorageBarRow("Artwork Disk Cache", cacheSummary.artworkBytes, total, Color(0xFF64B5F6))
                    StorageBarRow("NovaAc Staging/Recovery", cacheSummary.novaAcTempBytes, total, Color(0xFFFFCA28))
                    StorageBarRow("Orphaned .part / 0B (${cacheSummary.orphanedPartCount})", cacheSummary.orphanedPartBytes, total, Color(0xFFFF5252))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onPurgeOrphans,
                            colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("storage_purge_orphans_btn"),
                        ) {
                            Text("Purge 0B/.part", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onTrimCache,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("storage_trim_cache_btn"),
                        ) {
                            Text("Trim to 400 MB", color = Color.White, fontSize = 11.5.sp)
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { onClearCategory(CacheStorageManager.CacheCategory.ARTWORK) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text("Clear Art", color = Color(0xFF9EA8BC), fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = { onClearCategory(CacheStorageManager.CacheCategory.MEDIA) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text("Clear Media", color = Color(0xFF9EA8BC), fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = { onClearCategory(CacheStorageManager.CacheCategory.NOVAAC_TEMP) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = Color(0xFFFF8B94), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("NovaAc", color = Color(0xFFFF8B94), fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        item(key = "storage_bench") {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF171C28), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Speed, contentDescription = null, tint = AppPalette)
                            Column {
                                Text("LIVE DISK I/O BENCHMARK", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                                Text("Tests sequential 8 MB write/read speed", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Button(
                            enabled = !isBenchmarking,
                            onClick = onRunBenchmark,
                            colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("storage_run_benchmark_btn"),
                        ) {
                            if (isBenchmarking) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.Black, strokeWidth = 2.dp)
                            } else {
                                Text("Run I/O Test", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (benchmarkResult != null) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            DiagnosticBadge("Write", "${"%.1f".format(benchmarkResult.writeMbPerSec)} MB/s")
                            DiagnosticBadge("Read", "${"%.1f".format(benchmarkResult.readMbPerSec)} MB/s")
                            DiagnosticBadge("Free Space", "${benchmarkResult.internalFreeMb} MB")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AudioDspAndBluetoothPanel(
    btReport: BluetoothAudioInspector.BluetoothSpecsReport?,
    isRefreshingBt: Boolean,
    onRefreshBt: () -> Unit,
    onApplyBtFix: (BluetoothAudioInspector.BluetoothConflict) -> Unit,
    onResyncDsp: () -> Unit,
) {
    val context = LocalContext.current
    val caps = AudioEffectController.capabilityReport()
    val eqOn = isEqEnabled(context)
    val spOn = isEqSpatialEnabled(context)
    val adv8d = isSpatial8dEnabled(context)
    val appVol = SongPlayer.getAppVolumePercent(context)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "dsp_chain") {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF171C28), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = AppPalette)
                            Text("AUDIO DSP & HAL INSPECTOR", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        OutlinedButton(onClick = onResyncDsp, modifier = Modifier.heightIn(min = 48.dp).testTag("dsp_resync_btn")) {
                            Text("Resync DSP", color = AppPalette, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        DiagnosticBadge("Route", caps.activeRoute.label)
                        DiagnosticBadge("EQ", if (eqOn) getEqPreset(context) else "Off")
                        DiagnosticBadge("3D", if (spOn) getSpatialProfile(context).label else "Off")
                        DiagnosticBadge("8D Mode", if (adv8d) "Active" else "Off")
                    }
                    InspectorLine("Active Sink Device", caps.activeDeviceName)
                    InspectorLine("In-App Master Gain", "$appVol% (independent of OS volume)")
                    InspectorLine("Software DSP Chain", if (caps.softwareDspAttached) "Attached (32-bit PCM)" else "Standby")
                    InspectorLine("BT-Safe Bypass", if (caps.bluetoothSafeBypassActive) "Active (zero HW mute risk)" else "Off")
                    InspectorLine("Hardware Spatializer", caps.systemSpatializerLabel)
                }
            }
        }

        item(key = "bt_sink") {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF171C28), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.BluetoothAudio, contentDescription = null, tint = AppPalette)
                            Column {
                                Text("BLUETOOTH ROUTE SPECS", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                                Text(btReport?.deviceName ?: "Probing…", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Button(
                            enabled = !isRefreshingBt,
                            onClick = onRefreshBt,
                            colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("bt_probe_btn"),
                        ) {
                            Text(if (isRefreshingBt) "…" else "Probe", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    btReport?.let { r ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            DiagnosticBadge("Codec", r.codecName)
                            DiagnosticBadge("Rate", r.sampleRateKhz)
                            DiagnosticBadge("Depth", r.bitsPerSample)
                            DiagnosticBadge("Conflicts", "${r.issueCount}")
                        }
                        InspectorLine("Transport", r.transportLabel)
                        InspectorLine("Supported Rates", r.supportedRates)
                    }
                }
            }
        }

        val conflicts = btReport?.conflicts.orEmpty()
        items(conflicts, key = { "bt_conf_${it.id}" }) { c ->
            val tint = if (c.severity == CheckSeverity.FAIL) Color(0xFFFF5252) else Color(0xFFFFB74D)
            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF201C24), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.title, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(c.explanation, color = Color(0xFFD0D3DC), fontSize = 11.sp)
                    }
                    if (c.fixLabel != null && c.applyFix != null) {
                        TextButton(onClick = { onApplyBtFix(c) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Default.Build, contentDescription = null, tint = AppPalette, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(c.fixLabel, color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CrashAndGeometryInspectorPanel(
    hasCrashReports: Boolean,
    onOpenCrashDump: () -> Unit,
    onClearCrashDumps: () -> Unit,
    onResetFloaterGeometry: () -> Unit,
) {
    val context = LocalContext.current
    val metrics = context.resources.displayMetrics
    val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val prefix = if (isLandscape) "landscape" else "portrait"
    val floaterPrefs = context.getSharedPreferences(FLOATER_OVERLAY_PREFS_NAME, Context.MODE_PRIVATE)
    val fx = floaterPrefs.getInt("${prefix}_x", 20)
    val fy = floaterPrefs.getInt("${prefix}_y", 100)
    val fw = floaterPrefs.getInt("${prefix}_w_exp", -1)
    val fh = floaterPrefs.getInt("${prefix}_h_exp", -1)
    val bx = floaterPrefs.getInt("game_trans_bubble_x", 24)
    val by = floaterPrefs.getInt("game_trans_bubble_y", 120)
    val crashFiles = CrashHandler.getAllCrashReportFiles(context)
    val threads = AuthWebStudioEngine.snapshotThreads()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "window_geometry") {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF171C28), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("FLOATER & WINDOW GEOMETRY VALIDATOR", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    InspectorLine("Viewport", "${metrics.widthPixels}x${metrics.heightPixels}px (${if (isLandscape) "Landscape" else "Portrait"})")
                    InspectorLine("Accessibility Service", if (AccessibilityHelper.isServiceEnabled(context)) "Active" else "Standby")
                    InspectorLine("Floater Coords ($prefix)", "x=$fx, y=$fy · customW=$fw, customH=$fh")
                    InspectorLine("Game Bubble Coords", "x=$bx, y=$by")

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onResetFloaterGeometry,
                            colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("geom_reset_floater_btn"),
                        ) {
                            Text("Clamp & Reset Coords", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { AccessibilityHelper.openAccessibilitySettings(context) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text("Accessibility OS", color = Color.White, fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }

        item(key = "crash_dumps") {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF171C28), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.BugReport, contentDescription = null, tint = if (hasCrashReports) Color(0xFFFF5252) else Color(0xFF4CAF50))
                        Text("CRASH / ANR ARCHIVE (${crashFiles.size})", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = hasCrashReports,
                            onClick = onOpenCrashDump,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F), contentColor = Color.White),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("geom_view_crash_btn"),
                        ) {
                            Text("Inspect Latest Crash", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            enabled = crashFiles.isNotEmpty(),
                            onClick = onClearCrashDumps,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text("Purge Crashes", color = Color(0xFFFF8B94), fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }

        item(key = "thread_header") {
            Text("LIVE JVM THREAD SNAPSHOT (${threads.size} SAMPLED)", color = Color(0xFF9EA8BC), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        itemsIndexed(threads.take(20), key = { index, t -> "thread_${index}_${t.name}_${t.topFrame}" }) { _, t ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF141822)).padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${t.name} [${t.state}]", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(t.topFrame, color = Color(0xFF8C97AD), fontSize = 9.5.sp)
                }
                Text("P${t.priority}", color = AppPalette, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun InspectorLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color(0xFF9EA8BC), fontSize = 11.5.sp)
        Text(value, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StorageBarRow(label: String, bytes: Long, totalBytes: Float, barColor: Color) {
    val frac = (bytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color(0xFFD0D6E2), fontSize = 11.5.sp)
            Text(CacheStorageManager.humanBytes(bytes), color = barColor, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
        }
        LinearProgressIndicator(
            progress = { frac },
            color = barColor,
            trackColor = Color(0xFF232B3D),
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
        )
    }
}
