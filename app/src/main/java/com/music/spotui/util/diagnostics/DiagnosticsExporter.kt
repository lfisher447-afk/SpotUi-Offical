package com.music.spotui.util.diagnostics

import android.content.Context
import android.os.Build
import com.music.spotui.BuildConfig
import com.music.spotui.accessibility.AccessibilityHelper
import com.music.spotui.audio.AudioEffectController
import com.music.spotui.audio.BluetoothAudioInspector
import com.music.spotui.data.cache.CacheStorageManager
import com.music.spotui.data.preferences.getDnsPreset
import com.music.spotui.data.preferences.getEqPreset
import com.music.spotui.data.preferences.getSpatialProfile
import com.music.spotui.data.preferences.isEqEnabled
import com.music.spotui.data.preferences.isEqSpatialEnabled
import com.music.spotui.data.update.AutoUpdaterLogger
import com.music.spotui.data.update.UpdateChecker
import com.music.spotui.data.update.UpdateDownloader
import com.music.spotui.di.SongPlayer
import com.music.spotui.util.AppDiagnostics
import com.music.spotui.util.DevConsoleManager
import com.music.spotui.util.HealthScanReport
import org.eclipse.Mrbean.client.MrbeanNovaAcController
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Multi-format diagnostic exporter:
 * - Full Structured JSON Bundle
 * - Redacted Safe JSON Bundle
 * - Markdown Incident Report (GitHub Issues ready)
 * - CSV Telemetry & Log Sheet
 */
object DiagnosticsExporter {

    enum class ExportFormat(val label: String, val ext: String, val mime: String) {
        JSON_REDACTED("Safe JSON (Redacted)", "json", "application/json"),
        JSON_FULL("Full JSON Bundle", "json", "application/json"),
        MARKDOWN("Markdown Incident", "md", "text/markdown"),
        CSV_TELEMETRY("CSV Telemetry + Logs", "csv", "text/csv"),
    }

    fun buildExport(
        context: Context,
        format: ExportFormat,
        healthReport: HealthScanReport? = null,
        faultAudit: FaultDetectionEngine.FaultAuditReport? = null,
        btReport: BluetoothAudioInspector.BluetoothSpecsReport? = null,
    ): String = when (format) {
        ExportFormat.JSON_REDACTED -> buildJsonBundle(context, redact = true, healthReport, faultAudit, btReport)
        ExportFormat.JSON_FULL -> buildJsonBundle(context, redact = false, healthReport, faultAudit, btReport)
        ExportFormat.MARKDOWN -> buildMarkdownReport(context, healthReport, faultAudit, btReport)
        ExportFormat.CSV_TELEMETRY -> buildCsvExport()
    }

    private fun buildJsonBundle(
        context: Context,
        redact: Boolean,
        healthReport: HealthScanReport?,
        faultAudit: FaultDetectionEngine.FaultAuditReport?,
        btReport: BluetoothAudioInspector.BluetoothSpecsReport?,
    ): String {
        val appCtx = context.applicationContext
        val snap = DiagnosticsTelemetryTracker.sampleNow(appCtx)
        val series = DiagnosticsTelemetryTracker.series.value
        val cache = CacheStorageManager.summarize(appCtx)
        val novaSnap = MrbeanNovaAcController.snapshot(appCtx)
        val dspCaps = AudioEffectController.capabilityReport()
        val logs = DevConsoleManager.logs.value

        val root = JSONObject().apply {
            put("schema", "spotui-diagnostics-v2")
            put("redacted", redact)
            put("exportedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            put(
                "app",
                JSONObject().apply {
                    put("package", appCtx.packageName)
                    put("versionName", BuildConfig.VERSION_NAME)
                    put("versionCode", BuildConfig.VERSION_CODE)
                    put("sdk", Build.VERSION.SDK_INT)
                    put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
                    put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
                },
            )
            put(
                "telemetry",
                JSONObject().apply {
                    put("heapUsedMb", snap.heapUsedMb)
                    put("heapMaxMb", snap.heapMaxMb)
                    put("heapPercent", snap.heapPercent)
                    put("activeThreads", snap.activeThreads)
                    put("exoState", snap.exoStateLabel)
                    put("bufferPct", snap.bufferPct)
                    put("sessionId", snap.sessionId)
                    put("swDspActive", snap.swDspActive)
                    put("hwFxActive", snap.hwFxActive)
                    put("novaAcWorkers", novaSnap.effectiveWorkerCount)
                    put("novaAcUncapped", novaSnap.uncappedSpeedMode)
                    put("mrbeanDlKbps", snap.mrbeanDlKbps)
                    put("lastApiRttMs", snap.lastApiRttMs)
                    put("spotifyGlobal429Sec", snap.spot429CooldownSec)
                    put("spotifyTop429Sec", snap.spotTop429Sec)
                    put("webViewProvider", snap.webViewProvider)
                    put("webViewBlocked", snap.webViewBlockedRequests)
                    put("heapSeries", JSONArray(series.heapUsedMb))
                    put("rttSeries", JSONArray(series.apiRttMs))
                    put("dlSeries", JSONArray(series.dlSpeedKbps))
                },
            )
            put(
                "audioDsp",
                JSONObject().apply {
                    put("eqEnabled", isEqEnabled(appCtx))
                    put("eqPreset", getEqPreset(appCtx))
                    put("spatialEnabled", isEqSpatialEnabled(appCtx))
                    put("spatialProfile", getSpatialProfile(appCtx).label)
                    put("floaterEnabled", AccessibilityHelper.isServiceEnabled(appCtx))
                    put("inAppVolumePct", SongPlayer.getAppVolumePercent(appCtx))
                    put("route", dspCaps.activeRoute.label)
                    put("deviceName", dspCaps.activeDeviceName)
                    put("btSafeBypass", dspCaps.bluetoothSafeBypassActive)
                },
            )
            put(
                "storage",
                JSONObject().apply {
                    put("totalBytes", cache.totalBytes)
                    put("mediaBytes", cache.mediaBytes)
                    put("artworkBytes", cache.artworkBytes)
                    put("novaAcTempBytes", cache.novaAcTempBytes)
                    put("orphanedPartCount", cache.orphanedPartCount)
                    put("dnsPreset", getDnsPreset(appCtx).name)
                },
            )
            if (btReport != null) {
                put(
                    "bluetooth",
                    JSONObject().apply {
                        put("deviceName", btReport.deviceName)
                        put("codec", btReport.codecName)
                        put("sampleRate", btReport.sampleRateKhz)
                        put("bitDepth", btReport.bitsPerSample)
                        put("issueCount", btReport.issueCount)
                    },
                )
            }
            if (healthReport != null) {
                put(
                    "health21",
                    JSONObject().apply {
                        put("ok", healthReport.okCount)
                        put("warn", healthReport.warnCount)
                        put("fail", healthReport.failCount)
                        put("durationMs", healthReport.durationMs)
                    },
                )
            }
            if (faultAudit != null) {
                val arr = JSONArray()
                faultAudit.faults.forEach { f ->
                    arr.put(
                        JSONObject().apply {
                            put("id", f.id)
                            put("component", f.component)
                            put("severity", f.severity.name)
                            put("title", f.title)
                            put("rootCause", if (redact) redactText(f.rootCause) else f.rootCause)
                            put("evidence", if (redact) redactText(f.evidence) else f.evidence)
                            put("hasAutoFix", f.autoFix != null)
                        },
                    )
                }
                put("detectedFaults", arr)
            }
            val logsArr = JSONArray()
            logs.takeLast(400).forEach { entry ->
                logsArr.put(
                    JSONObject().apply {
                        put("id", entry.id)
                        put("ts", entry.timestamp)
                        put("lvl", entry.level.name)
                        put("cat", entry.category.label)
                        put("thread", entry.threadName)
                        put("tag", entry.tag)
                        put("msg", if (redact) redactText(entry.message) else entry.message)
                    },
                )
            }
            put("logs", logsArr)
        }
        return root.toString(2)
    }

    private fun buildMarkdownReport(
        context: Context,
        healthReport: HealthScanReport?,
        faultAudit: FaultDetectionEngine.FaultAuditReport?,
        btReport: BluetoothAudioInspector.BluetoothSpecsReport?,
    ): String = buildString {
        val snap = DiagnosticsTelemetryTracker.sampleNow(context)
        val cert = UpdateDownloader.getInstalledSigningCertInfo(context)
        val latestUpdate = UpdateChecker.latestAvailable.value
        appendLine("# SpotUI Diagnostic Incident Report")
        appendLine("- **Version:** `v${BuildConfig.VERSION_NAME}` (build `${BuildConfig.VERSION_CODE}`)")
        appendLine("- **Device:** `${Build.MANUFACTURER} ${Build.MODEL}` (Android API `${Build.VERSION.SDK_INT}`)")
        appendLine("- **Heap:** `${"%.1f".format(snap.heapUsedMb)} / ${"%.1f".format(snap.heapMaxMb)} MB` (${snap.heapPercent}%) | **Threads:** `${snap.activeThreads}`")
        appendLine("- **Signing Key ID:** `${cert?.shortId ?: "unknown"}`")
        if (latestUpdate != null) {
            appendLine("- **Latest Remote Release:** `v${latestUpdate.version}` (b`${latestUpdate.buildNumber}`)")
        }
        appendLine()

        if (faultAudit != null) {
            appendLine("## Automated Fault Audit (${faultAudit.faults.size} issue(s), scanned in ${faultAudit.durationMs}ms)")
            if (faultAudit.faults.isEmpty()) {
                appendLine("- All automated checks clean.")
            } else {
                faultAudit.faults.forEach { f ->
                    appendLine("- **[${f.severity.name}] `${f.component}` — ${f.title}**: ${redactText(f.rootCause)} _(Evidence: ${redactText(f.evidence)})_")
                }
            }
            appendLine()
        }

        if (healthReport != null) {
            appendLine("## 21-Point Health Summary (${healthReport.okCount} OK · ${healthReport.warnCount} WARN · ${healthReport.failCount} FAIL)")
            healthReport.checks.filter { it.severity.name != "OK" }.forEach { c ->
                appendLine("- **[${c.severity}] ${c.title}**: ${c.summary} — ${redactText(c.detail)}")
            }
            appendLine()
        }

        if (btReport != null) {
            appendLine("## Bluetooth / Audio Sink")
            appendLine("- `${btReport.deviceName}` · `${btReport.codecName}` · `${btReport.sampleRateKhz}` · `${btReport.bitsPerSample}`")
            appendLine()
        }

        appendLine("## Recent Auto-Updater Events (${AutoUpdaterLogger.entries.value.size})")
        AutoUpdaterLogger.entries.value.take(15).forEach { e ->
            appendLine("- `${e.formattedTime}` **[${e.severity.label}]** (${e.stage}) ${redactText(e.message)}")
        }
        appendLine()

        appendLine("## Recent Console Logs (Redacted)")
        appendLine("```text")
        DevConsoleManager.logs.value.takeLast(80).forEach { l ->
            appendLine("${l.timestamp} [${l.category.label}/${l.level}] ${l.tag}: ${redactText(l.message)}")
        }
        appendLine("```")
    }

    private fun buildCsvExport(): String = buildString {
        appendLine("id,timestamp,category,level,thread,tag,message")
        DevConsoleManager.logs.value.forEach { entry ->
            val msg = redactText(entry.message).replace("\"", "\"\"")
            val tag = entry.tag.replace("\"", "\"\"")
            val thread = entry.threadName.replace("\"", "\"\"")
            appendLine("${entry.id},\"${entry.timestamp}\",\"${entry.category.label}\",\"${entry.level.name}\",\"$thread\",\"$tag\",\"$msg\"")
        }
    }

    fun writeExportFile(context: Context, content: String, ext: String): File? = runCatching {
        val dir = File(context.cacheDir, "logs").apply { mkdirs() }
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        File(dir, "spotui-diagnostics-$stamp.$ext").apply { writeText(content) }
    }.getOrNull()

    fun redactText(input: String): String = input
        .replace(Regex("(?i)(sp_dc|sp_key|arl|SAPISID|__Secure-3PAPISID|token|cookie|authorization|bearer)\\s*[:=]\\s*[^\\s,;\"']+"), "$1=[REDACTED]")
        .replace(Regex("(https?://[^\\s?#]+)\\?[^\\s\"']+"), "$1?[REDACTED_QUERY]")
        .replace(Regex("[\r\n]+"), " ")

    fun readPersistedTail(context: Context): String = AppDiagnostics.readRecent(context, maxCharacters = 48_000)
}
