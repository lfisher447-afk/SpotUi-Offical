package com.music.spotui.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.metrolist.spotify.SpotiFlac
import com.metrolist.spotify.Spotify
import com.music.spotui.audio.AudioEffectController
import com.music.spotui.audio.BluetoothAudioInspector
import com.music.spotui.data.cache.CacheStorageManager
import com.music.spotui.data.preferences.resetFloaterGeometry
import com.music.spotui.data.update.AutoUpdaterLogger
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.screens.diagnostics.AuthAndSigningInspectorPanel
import com.music.spotui.ui.screens.diagnostics.AudioDspAndBluetoothPanel
import com.music.spotui.ui.screens.diagnostics.AutomatedFaultDetectorPanel
import com.music.spotui.ui.screens.diagnostics.CrashAndGeometryInspectorPanel
import com.music.spotui.ui.screens.diagnostics.DiagnosticsLiveLoggerPanel
import com.music.spotui.ui.screens.diagnostics.DiagnosticsOverviewPanel
import com.music.spotui.ui.screens.diagnostics.DiagnosticsTelemetrySparklinesPanel
import com.music.spotui.ui.screens.diagnostics.NetworkAndEndpointProberPanel
import com.music.spotui.ui.screens.diagnostics.StorageAndBenchmarkPanel
import com.music.spotui.ui.screens.SpotifyLogin.adblock.AdvancedAdBlocker
import com.music.spotui.ui.screens.SpotifyLogin.webview.WebViewKit
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.util.AppDiagnostics
import com.music.spotui.util.CrashHandler
import com.music.spotui.util.DevConsoleManager
import com.music.spotui.util.HealthScanReport
import com.music.spotui.util.Logger
import com.music.spotui.util.SystemHealthChecker
import com.music.spotui.util.diagnostics.DiagnosticsExporter
import com.music.spotui.util.diagnostics.DiagnosticsTelemetryTracker
import com.music.spotui.util.diagnostics.FaultDetectionEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperConsoleScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val logs by DevConsoleManager.logs.collectAsStateWithLifecycle()
    val diagnostics by DevConsoleManager.diagnostics.collectAsStateWithLifecycle()
    val uiFaults by DevConsoleManager.faults.collectAsStateWithLifecycle()
    val bookmarkedIds by DevConsoleManager.bookmarkedIds.collectAsStateWithLifecycle()
    val deduplicateAdjacent by DevConsoleManager.deduplicateAdjacent.collectAsStateWithLifecycle()
    val isStreamPaused by DevConsoleManager.isStreamPaused.collectAsStateWithLifecycle()
    val telemetrySnap by DiagnosticsTelemetryTracker.snapshot.collectAsStateWithLifecycle()
    val telemetrySeries by DiagnosticsTelemetryTracker.series.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var healthReport by remember { mutableStateOf<HealthScanReport?>(null) }
    var faultAudit by remember { mutableStateOf<FaultDetectionEngine.FaultAuditReport?>(null) }
    var btReport by remember { mutableStateOf<BluetoothAudioInspector.BluetoothSpecsReport?>(null) }
    var probeResults by remember { mutableStateOf<List<DiagnosticsTelemetryTracker.EndpointProbeResult>>(emptyList()) }
    var cacheSummary by remember { mutableStateOf(CacheStorageManager.summarize(context)) }
    var benchmarkResult by remember { mutableStateOf<DiagnosticsTelemetryTracker.StorageBenchmarkResult?>(null) }

    var isScanning by remember { mutableStateOf(false) }
    var isProbingNetwork by remember { mutableStateOf(false) }
    var isRefreshingBt by remember { mutableStateOf(false) }
    var isBenchmarking by remember { mutableStateOf(false) }
    var fixingHealthId by remember { mutableStateOf<String?>(null) }
    var fixingFaultId by remember { mutableStateOf<String?>(null) }

    var selectedLogForDialog by remember { mutableStateOf<DevConsoleManager.LogEntry?>(null) }
    var showDiskLogDialog by remember { mutableStateOf(false) }
    var diskLogText by remember { mutableStateOf("") }
    var diskLogBytes by remember { mutableStateOf(AppDiagnostics.logFileSizeBytes(context)) }
    var showClearLogsDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showCrashDialog by remember { mutableStateOf(false) }
    var latestCrashText by remember { mutableStateOf<String?>(null) }
    var hasCrashReports by remember { mutableStateOf(CrashHandler.hasCrashReport(context)) }

    var forceFlac by remember { mutableStateOf(DevConsoleManager.forceLosslessFlac.value) }
    var forceYt by remember { mutableStateOf(DevConsoleManager.forceYoutubeEngine.value) }
    var strictSanitize by remember { mutableStateOf(DevConsoleManager.strictSanitization.value) }
    var oneUiOpt by remember { mutableStateOf(DevConsoleManager.oneUiOptimizations.value) }
    var highPerfBuf by remember { mutableStateOf(DevConsoleManager.highPerformanceBuffer.value) }
    var watchdogOn by remember { mutableStateOf(DevConsoleManager.watchdogEnabled.value) }

    fun runFullScan(forceRefresh: Boolean = false) {
        if (isScanning) return
        isScanning = true
        scope.launch {
            DiagnosticsTelemetryTracker.sampleNow(context)
            healthReport = SystemHealthChecker.runFullScan(context, forceRefresh = forceRefresh)
            faultAudit = FaultDetectionEngine.runAudit(context)
            cacheSummary = CacheStorageManager.summarize(context)
            hasCrashReports = CrashHandler.hasCrashReport(context)
            isScanning = false
        }
    }

    fun refreshBt(forceLog: Boolean = false) {
        if (isRefreshingBt) return
        isRefreshingBt = true
        scope.launch {
            btReport = BluetoothAudioInspector.inspect(context, forceLog = forceLog)
            isRefreshingBt = false
        }
    }

    fun exportWithFormat(format: DiagnosticsExporter.ExportFormat, shareSheet: Boolean) {
        val payload = DiagnosticsExporter.buildExport(
            context = context,
            format = format,
            healthReport = healthReport,
            faultAudit = faultAudit,
            btReport = btReport,
        )
        if (!shareSheet) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("SpotUIDiagnostics", payload))
            Toast.makeText(context, "Copied ${format.label} to clipboard", Toast.LENGTH_SHORT).show()
            return
        }
        val file = DiagnosticsExporter.writeExportFile(context, payload, format.ext)
        runCatching {
            val intent = if (file != null) {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                Intent(Intent.ACTION_SEND).apply {
                    type = format.mime
                    putExtra(Intent.EXTRA_SUBJECT, "SpotUI Diagnostic Bundle (${format.label})")
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, payload.take(8_000))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "SpotUI Diagnostic Bundle")
                    putExtra(Intent.EXTRA_TEXT, payload.take(16_000))
                }
            }
            context.startActivity(Intent.createChooser(intent, "Share ${format.label}"))
        }.onFailure {
            Toast.makeText(context, "Unable to open share sheet", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        AutoUpdaterLogger.initialize(context)
        runFullScan(forceRefresh = false)
        refreshBt(forceLog = false)
    }

    LaunchedEffect(selectedTab, logs.size) {
        diskLogBytes = AppDiagnostics.logFileSizeBytes(context)
    }

    LaunchedEffect(selectedTab) {
        while (selectedTab in listOf(0, 3, 7)) {
            DiagnosticsTelemetryTracker.sampleNow(context)
            hasCrashReports = CrashHandler.hasCrashReport(context)
            if (selectedTab == 7) {
                btReport = BluetoothAudioInspector.inspect(context, forceLog = false)
            }
            delay(1_500L)
        }
    }

    val totalFaultCount = (faultAudit?.faults?.size ?: 0) + uiFaults.count { !it.resolved }
    val tabLabels = listOf(
        "Overview",
        if (totalFaultCount > 0) "Faults ($totalFaultCount)" else "Faults",
        "Logger (${logs.size})",
        "Telemetry",
        "Network",
        "Auth & Keys",
        "Storage",
        "Audio & BT",
        "Crash & UI",
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Diagnostic Studio & Logger",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }, modifier = Modifier.testTag("dev_console_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                actions = {
                    IconButton(
                        onClick = { exportWithFormat(DiagnosticsExporter.ExportFormat.JSON_REDACTED, shareSheet = false) },
                        modifier = Modifier.testTag("dev_console_copy_all_button"),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy Safe JSON Report", tint = AppPalette)
                    }
                    IconButton(
                        onClick = { showExportDialog = true },
                        modifier = Modifier.testTag("dev_console_share_logs_button"),
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Export Diagnostic Bundle", tint = Color(0xFF8AB4F8))
                    }
                    IconButton(
                        onClick = { showClearLogsDialog = true },
                        modifier = Modifier.testTag("dev_console_clear_logs_button"),
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Clear Logs", tint = Color(0xFFFF6B6B))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF17171F)),
            )
        },
        containerColor = AppBackground,
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color(0xFF17171F),
                contentColor = AppPalette,
                edgePadding = 8.dp,
            ) {
                tabLabels.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (idx == 1 && totalFaultCount > 0) Color(0xFFFFB74D) else Color.Unspecified,
                            )
                        },
                        modifier = Modifier.testTag("dev_tab_$idx"),
                    )
                }
            }

            when (selectedTab) {
                0 -> DiagnosticsOverviewPanel(
                    telemetrySnap = telemetrySnap,
                    healthReport = healthReport,
                    faultAudit = faultAudit,
                    isScanning = isScanning,
                    fixingId = fixingHealthId,
                    onRescanAll = { runFullScan(forceRefresh = true) },
                    onRunAllSafeFixes = {
                        scope.launch {
                            val fixed = FaultDetectionEngine.runAllSafeFixes(context, faultAudit)
                            Toast.makeText(context, "Applied ${fixed.size} safe auto-fix(es)", Toast.LENGTH_SHORT).show()
                            runFullScan(forceRefresh = true)
                        }
                    },
                    onFixHealthCheck = { check ->
                        val fn = check.autoFix ?: return@DiagnosticsOverviewPanel
                        fixingHealthId = check.id
                        scope.launch {
                            val msg = runCatching { fn(context) }.getOrElse { "Fix failed: ${it.message}" }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            fixingHealthId = null
                            runFullScan(forceRefresh = true)
                        }
                    },
                    onOpenExportModal = { showExportDialog = true },
                    onJumpToFaults = { selectedTab = 1 },
                )
                1 -> AutomatedFaultDetectorPanel(
                    faultAudit = faultAudit,
                    uiFaults = uiFaults,
                    isScanning = isScanning,
                    fixingFaultId = fixingFaultId,
                    onRescanAudit = { runFullScan(forceRefresh = true) },
                    onApplyFaultFix = { fault ->
                        val fn = fault.autoFix ?: return@AutomatedFaultDetectorPanel
                        fixingFaultId = fault.id
                        scope.launch {
                            val msg = runCatching { fn(context) }.getOrElse { "Fix failed: ${it.message}" }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            fixingFaultId = null
                            runFullScan(forceRefresh = true)
                        }
                    },
                    onFixAllSafe = {
                        scope.launch {
                            val fixed = FaultDetectionEngine.runAllSafeFixes(context, faultAudit)
                            Toast.makeText(context, "Applied ${fixed.size} safe auto-fix(es)", Toast.LENGTH_SHORT).show()
                            runFullScan(forceRefresh = true)
                        }
                    },
                    onResolveUiFault = { DevConsoleManager.markFaultResolved(it) },
                    onClearUiFaults = { DevConsoleManager.clearFaults() },
                )
                2 -> DiagnosticsLiveLoggerPanel(
                    allLogs = logs,
                    diagnostics = diagnostics,
                    bookmarkedIds = bookmarkedIds,
                    deduplicateAdjacent = deduplicateAdjacent,
                    isStreamPaused = isStreamPaused,
                    diskLogBytes = diskLogBytes,
                    onToggleStreamPause = { DevConsoleManager.setStreamPaused(!isStreamPaused) },
                    onToggleDeduplicate = { DevConsoleManager.setDeduplicateAdjacent(it) },
                    onToggleBookmark = { DevConsoleManager.toggleBookmark(it) },
                    onClearBookmarks = { DevConsoleManager.clearBookmarks() },
                    onOpenDiskLog = {
                        diskLogText = DiagnosticsExporter.readPersistedTail(context)
                        showDiskLogDialog = true
                    },
                    onEmitProbeLogs = {
                        Logger.info("LoggerCheck", "Manual probe recorded to Console & Disk")
                        val t = SongPlayer.telemetrySnapshot(context)
                        DevConsoleManager.logDsp("DSP Probe: src=${t.activeSource} swDsp=${t.softwareDspActive} session=#${t.sessionId}")
                        Toast.makeText(context, "Recorded probe entries", Toast.LENGTH_SHORT).show()
                    },
                    onSelectLog = { selectedLogForDialog = it },
                )
                3 -> DiagnosticsTelemetrySparklinesPanel(
                    snap = telemetrySnap,
                    series = telemetrySeries,
                    forceFlac = forceFlac,
                    forceYt = forceYt,
                    strictSanitize = strictSanitize,
                    oneUiOpt = oneUiOpt,
                    highPerfBuf = highPerfBuf,
                    watchdogOn = watchdogOn,
                    onSampleNow = { DiagnosticsTelemetryTracker.sampleNow(context) },
                    onResetSeries = { DiagnosticsTelemetryTracker.resetSeries() },
                    onForceFlac = { forceFlac = it; DevConsoleManager.forceLosslessFlac.value = it },
                    onForceYt = { forceYt = it; DevConsoleManager.forceYoutubeEngine.value = it },
                    onStrictSanitize = { strictSanitize = it; DevConsoleManager.strictSanitization.value = it },
                    onOneUiOpt = { oneUiOpt = it; DevConsoleManager.oneUiOptimizations.value = it },
                    onHighPerfBuf = { highPerfBuf = it; DevConsoleManager.highPerformanceBuffer.value = it },
                    onWatchdogOn = { watchdogOn = it; DevConsoleManager.watchdogEnabled.value = it },
                )
                4 -> NetworkAndEndpointProberPanel(
                    snap = telemetrySnap,
                    probeResults = probeResults,
                    isProbing = isProbingNetwork,
                    onRunProbes = {
                        if (!isProbingNetwork) {
                            isProbingNetwork = true
                            scope.launch {
                                probeResults = DiagnosticsTelemetryTracker.probeAllEndpoints(context)
                                DiagnosticsTelemetryTracker.sampleNow(context)
                                isProbingNetwork = false
                            }
                        }
                    },
                    onClearSpotify429 = {
                        Spotify.clearRateLimitCooldowns()
                        DiagnosticsTelemetryTracker.sampleNow(context)
                        Toast.makeText(context, "Cleared Spotify 429 cooldowns", Toast.LENGTH_SHORT).show()
                    },
                    onClearSpotiFlacCooldowns = {
                        SpotiFlac.clearCooldowns()
                        SpotiFlac.clearStatusCache()
                        Toast.makeText(context, "Cleared SpotiFlac mirror cooldowns", Toast.LENGTH_SHORT).show()
                    },
                )
                5 -> AuthAndSigningInspectorPanel(
                    onFlushCookies = {
                        WebViewKit.flushCookies()
                        Toast.makeText(context, "Flushed CookieManager jar", Toast.LENGTH_SHORT).show()
                    },
                    onReloadAdBlocker = {
                        AdvancedAdBlocker.reloadFromStorage(context)
                        Toast.makeText(context, "Reloaded WebView auth safe-list", Toast.LENGTH_SHORT).show()
                    },
                    onClearUpdaterLogs = { AutoUpdaterLogger.clear(context) },
                )
                6 -> StorageAndBenchmarkPanel(
                    cacheSummary = cacheSummary,
                    benchmarkResult = benchmarkResult,
                    isBenchmarking = isBenchmarking,
                    onRunBenchmark = {
                        if (!isBenchmarking) {
                            isBenchmarking = true
                            scope.launch {
                                benchmarkResult = DiagnosticsTelemetryTracker.runStorageBenchmark(context)
                                isBenchmarking = false
                            }
                        }
                    },
                    onPurgeOrphans = {
                        val n = CacheStorageManager.purgeOrphanedTempFiles(context, maxAgeMs = 0L)
                        cacheSummary = CacheStorageManager.summarize(context)
                        Toast.makeText(context, "Purged $n orphaned artifact(s)", Toast.LENGTH_SHORT).show()
                    },
                    onTrimCache = {
                        val freed = CacheStorageManager.autoEvictExcessCache(context, 400L * 1024L * 1024L)
                        cacheSummary = CacheStorageManager.summarize(context)
                        Toast.makeText(context, "Freed ${CacheStorageManager.humanBytes(freed)}", Toast.LENGTH_SHORT).show()
                    },
                    onClearCategory = { cat ->
                        CacheStorageManager.clearCache(context, cat)
                        cacheSummary = CacheStorageManager.summarize(context)
                        Toast.makeText(context, "Cleared $cat cache", Toast.LENGTH_SHORT).show()
                    },
                )
                7 -> AudioDspAndBluetoothPanel(
                    btReport = btReport,
                    isRefreshingBt = isRefreshingBt,
                    onRefreshBt = { refreshBt(forceLog = true) },
                    onApplyBtFix = { conflict ->
                        val fn = conflict.applyFix ?: return@AudioDspAndBluetoothPanel
                        val msg = runCatching { fn(context) }.getOrElse { "Fix error: ${it.message}" }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        refreshBt(forceLog = true)
                    },
                    onResyncDsp = {
                        AudioEffectController.syncSoftwareProcessors(context)
                        Toast.makeText(context, "Synced software DSP processors", Toast.LENGTH_SHORT).show()
                    },
                )
                8 -> CrashAndGeometryInspectorPanel(
                    hasCrashReports = hasCrashReports,
                    onOpenCrashDump = {
                        latestCrashText = CrashHandler.getLatestCrashReport(context)
                        showCrashDialog = true
                    },
                    onClearCrashDumps = {
                        CrashHandler.clearAllCrashReports(context)
                        hasCrashReports = false
                        Toast.makeText(context, "Cleared stored crash logs", Toast.LENGTH_SHORT).show()
                    },
                    onResetFloaterGeometry = {
                        resetFloaterGeometry(context)
                        Toast.makeText(context, "Reset Floater & Bubble coordinates", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            containerColor = Color(0xFF17171F),
            title = { Text("Export Diagnostic Bundle", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose export format:", color = Color(0xFF9EA8BC), fontSize = 12.sp)
                    DiagnosticsExporter.ExportFormat.entries.forEach { fmt ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = {
                                    showExportDialog = false
                                    exportWithFormat(fmt, shareSheet = true)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Text("Share ${fmt.label}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    showExportDialog = false
                                    exportWithFormat(fmt, shareSheet = false)
                                },
                                border = BorderStroke(1.dp, Color(0xFF394258)),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Copy", color = Color.White, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) { Text("Close", color = Color.Gray) }
            },
        )
    }

    selectedLogForDialog?.let { log ->
        AlertDialog(
            onDismissRequest = { selectedLogForDialog = null },
            containerColor = Color(0xFF17171F),
            title = { Text("[${log.level}] ${log.tag}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Time: ${log.timestamp} · Channel: ${log.category.label} · Thread: ${log.threadName}", color = Color(0xFF9EA8BC), fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(log.message, color = Color.White, fontSize = 12.5.sp)
                    log.exceptionDetails?.let { stack ->
                        Spacer(Modifier.height(10.dp))
                        Text(stack, color = Color(0xFFFF8B94), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("LogEntry", "${log.timestamp} [${log.level}] ${log.tag}: ${log.message}\n${log.exceptionDetails.orEmpty()}"))
                    Toast.makeText(context, "Copied entry", Toast.LENGTH_SHORT).show()
                }) { Text("Copy", color = AppPalette) }
            },
            dismissButton = {
                TextButton(onClick = { selectedLogForDialog = null }) { Text("Close", color = Color.Gray) }
            },
        )
    }

    if (showCrashDialog) {
        val crashReport = latestCrashText ?: "No crash dump available."
        AlertDialog(
            onDismissRequest = { showCrashDialog = false },
            containerColor = Color(0xFF17171F),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.BugReport, contentDescription = null, tint = Color(0xFFFF5252))
                    Spacer(Modifier.width(8.dp))
                    Text("Latest Crash Report", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Box(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).background(Color.Black, RoundedCornerShape(8.dp)).padding(8.dp)) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item(key = "crash_txt") {
                            Text(crashReport, color = Color(0xFFFFCDD2), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("SpotUICrashDump", crashReport))
                    Toast.makeText(context, "Crash dump copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy", color = AppPalette) }
            },
            dismissButton = {
                TextButton(onClick = { showCrashDialog = false }) { Text("Close", color = Color.Gray) }
            },
        )
    }

    if (showDiskLogDialog) {
        AlertDialog(
            onDismissRequest = { showDiskLogDialog = false },
            containerColor = Color(0xFF17171F),
            title = { Text("Persisted Diagnostics Tail", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Box(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).background(Color.Black, RoundedCornerShape(8.dp)).padding(8.dp)) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item(key = "disk_tail") {
                            Text(diskLogText, color = Color(0xFFCFD6E4), fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDiskLogDialog = false }) { Text("Close", color = AppPalette) }
            },
        )
    }

    if (showClearLogsDialog) {
        AlertDialog(
            onDismissRequest = { showClearLogsDialog = false },
            containerColor = Color(0xFF17171F),
            title = { Text("Clear Diagnostic Logs", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = { Text("Choose whether to clear the live memory buffer only or wipe persisted disk diagnostics too.", color = Color(0xFFCFD6E4), fontSize = 12.5.sp) },
            confirmButton = {
                TextButton(onClick = {
                    DevConsoleManager.clearAllLogs(context)
                    diskLogBytes = AppDiagnostics.logFileSizeBytes(context)
                    showClearLogsDialog = false
                }) { Text("Wipe Memory + Disk", color = Color(0xFFFF6B6B)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        DevConsoleManager.clearLogs()
                        showClearLogsDialog = false
                    }) { Text("Memory Only", color = AppPalette) }
                    TextButton(onClick = { showClearLogsDialog = false }) { Text("Cancel", color = Color.Gray) }
                }
            },
        )
    }
}

@Composable
fun DiagnosticBadge(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Color(0xFFB3B3B3), fontSize = 10.sp)
        Text(value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun DevToggleRow(label: String, state: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = state,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = AppPalette,
                uncheckedThumbColor = Color.Gray,
                uncheckedTrackColor = Color.DarkGray,
            ),
        )
    }
}
