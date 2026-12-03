package com.music.spotui.ui.screens.diagnostics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.MyApplication
import com.music.spotui.data.preferences.getDnsPreset
import com.music.spotui.data.preferences.getHeapPerformanceMode
import com.music.spotui.data.preferences.getMediaDiskCacheLimitMb
import com.music.spotui.ui.screens.DevToggleRow
import com.music.spotui.ui.screens.DiagnosticBadge
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.util.diagnostics.DiagnosticsTelemetryTracker
import com.metrolist.innertube.network.AuthSessionStore

@Composable
internal fun DiagnosticsTelemetrySparklinesPanel(
    snap: DiagnosticsTelemetryTracker.TelemetrySnapshot,
    series: DiagnosticsTelemetryTracker.TelemetrySeries,
    forceFlac: Boolean,
    forceYt: Boolean,
    strictSanitize: Boolean,
    oneUiOpt: Boolean,
    highPerfBuf: Boolean,
    watchdogOn: Boolean,
    onSampleNow: () -> Unit,
    onResetSeries: () -> Unit,
    onForceFlac: (Boolean) -> Unit,
    onForceYt: (Boolean) -> Unit,
    onStrictSanitize: (Boolean) -> Unit,
    onOneUiOpt: (Boolean) -> Unit,
    onHighPerfBuf: (Boolean) -> Unit,
    onWatchdogOn: (Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    val heapMode = getHeapPerformanceMode(ctx)
    val diskLimitMb = getMediaDiskCacheLimitMb(ctx)
    val diskQuotaText = if (diskLimitMb <= 0) "Unlimited" else "${diskLimitMb} MB"

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "tel_controls") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF171C28),
                border = BorderStroke(1.dp, AppPalette.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("REAL-TIME TELEMETRY ENGINE", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        Text("${snap.heapUsedMb.toInt()} / ${snap.heapMaxMb.toInt()} MB Heap · ${snap.activeThreads} Threads", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("Tier: ${heapMode.label} · Disk Cache: $diskQuotaText", color = Color(0xFF9EA8BC), fontSize = 11.sp)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val summary = MyApplication.trimMemoryCaches(ctx, aggressive = true)
                                onSampleNow()
                                Toast.makeText(ctx, summary, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("diagnostics_free_ram_button"),
                        ) {
                            Text("Free RAM", color = Color(0xFF81C784), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onSampleNow,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("diagnostics_sample_now_button"),
                        ) {
                            Text("Sample", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onResetSeries,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("diagnostics_reset_series_button"),
                        ) {
                            Text("Reset", color = Color.White, fontSize = 11.sp)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        DiagnosticBadge("ExoPlayer", snap.exoStateLabel)
                        DiagnosticBadge("Buffer", "${snap.bufferPct}%")
                        DiagnosticBadge("Session", "#${snap.sessionId}")
                        DiagnosticBadge("SW DSP", if (snap.swDspActive) "Active" else "Standby")
                    }
                }
            }
        }

        item(key = "chart_heap") {
            TelemetrySparklineCard(
                title = "JVM Heap Memory (MB)",
                currentValue = "${"%.1f".format(snap.heapUsedMb)} MB (${snap.heapPercent}%)",
                values = series.heapUsedMb,
                lineColor = Color(0xFF4CAF50),
                testTagName = "sparkline_heap",
            )
        }
        item(key = "chart_threads") {
            TelemetrySparklineCard(
                title = "Active JVM Threads",
                currentValue = "${snap.activeThreads} threads",
                values = series.threadCount,
                lineColor = Color(0xFF64B5F6),
                testTagName = "sparkline_threads",
            )
        }
        item(key = "chart_dl") {
            TelemetrySparklineCard(
                title = "MrBean Download Throughput (KB/s)",
                currentValue = "${snap.mrbeanDlKbps.toInt()} KB/s",
                values = series.dlSpeedKbps,
                lineColor = AppPalette,
                testTagName = "sparkline_dl_speed",
            )
        }
        item(key = "chart_rtt") {
            TelemetrySparklineCard(
                title = "HTTP / API Round-Trip Latency (ms)",
                currentValue = "${snap.lastApiRttMs.toInt()} ms",
                values = series.apiRttMs,
                lineColor = Color(0xFFFFB74D),
                testTagName = "sparkline_api_rtt",
            )
        }

        item(key = "runtime_flags") {
            Column(
                modifier = Modifier.fillMaxWidth().background(Color(0xFF1A1E2A), RoundedCornerShape(12.dp)).padding(14.dp),
            ) {
                Text("RUNTIME ENGINE SWITCHES", color = Color(0xFF9EA8BC), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                DevToggleRow("Force Lossless FLAC", forceFlac, onForceFlac)
                DevToggleRow("Force YouTube Fallback Engine", forceYt, onForceYt)
                DevToggleRow("Strict Stream Sanitization", strictSanitize, onStrictSanitize)
                DevToggleRow("Samsung One UI Optimizations", oneUiOpt, onOneUiOpt)
                DevToggleRow("High-Performance Audio Buffering", highPerfBuf, onHighPerfBuf)
                DevToggleRow("Stream & Focus Watchdog", watchdogOn, onWatchdogOn)
            }
        }
    }
}

@Composable
private fun TelemetrySparklineCard(
    title: String,
    currentValue: String,
    values: List<Float>,
    lineColor: Color,
    testTagName: String,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF161A25),
        border = BorderStroke(1.dp, Color(0xFF252D40)),
        modifier = Modifier.fillMaxWidth().testTag(testTagName),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Color(0xFFD0D6E2), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(currentValue, color = lineColor, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .background(Color(0xFF0E121B), RoundedCornerShape(8.dp)),
            ) {
                val points = if (values.size >= 2) values else listOf(0f, values.firstOrNull() ?: 0f)
                val minV = points.minOrNull() ?: 0f
                val maxV = (points.maxOrNull() ?: 1f).coerceAtLeast(minV + 1f)
                val span = (maxV - minV).coerceAtLeast(1f)
                val pad = 8f
                val w = (size.width - pad * 2f).coerceAtLeast(1f)
                val h = (size.height - pad * 2f).coerceAtLeast(1f)

                // Mid baseline
                drawLine(
                    color = Color(0xFF222A3D),
                    start = Offset(pad, size.height / 2f),
                    end = Offset(size.width - pad, size.height / 2f),
                    strokeWidth = 1f,
                )

                val path = Path()
                points.forEachIndexed { idx, v ->
                    val x = pad + (idx.toFloat() / (points.size - 1).coerceAtLeast(1)) * w
                    val norm = ((v - minV) / span).coerceIn(0f, 1f)
                    val y = size.height - pad - (norm * h)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 3f, cap = StrokeCap.Round),
                )
            }
        }
    }
}

@Composable
internal fun NetworkAndEndpointProberPanel(
    snap: DiagnosticsTelemetryTracker.TelemetrySnapshot,
    probeResults: List<DiagnosticsTelemetryTracker.EndpointProbeResult>,
    isProbing: Boolean,
    onRunProbes: () -> Unit,
    onClearSpotify429: () -> Unit,
    onClearSpotiFlacCooldowns: () -> Unit,
) {
    val context = LocalContext.current
    val dohPreset = getDnsPreset(context)
    val proxyCount = AuthSessionStore.activeProxyCount()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "net_header") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF171C28),
                border = BorderStroke(1.dp, AppPalette.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.NetworkCheck, contentDescription = null, tint = AppPalette)
                            Column {
                                Text("NETWORK, DoH & RATE-LIMIT PROBER", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                                Text("DoH: ${dohPreset.displayName} · $proxyCount Proxy(s)", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Button(
                            enabled = !isProbing,
                            onClick = onRunProbes,
                            colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("network_probe_run_btn"),
                        ) {
                            if (isProbing) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.Black, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Probe All", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        DiagnosticBadge("Global 429", "${snap.spot429CooldownSec}s")
                        DiagnosticBadge("/me/top 429", "${snap.spotTop429Sec}s")
                        DiagnosticBadge("IP Rotate", if (AuthSessionStore.ipRotationEnabled) "On" else "Off")
                        DiagnosticBadge("Bypass Media", if (AuthSessionStore.streamBypassProxy) "On" else "Off")
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onClearSpotify429,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("net_clear_spotify_429_btn"),
                        ) {
                            Text("Reset Spotify 429", color = AppPalette, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onClearSpotiFlacCooldowns,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("net_clear_flac_cooldown_btn"),
                        ) {
                            Text("Reset SpotiFlac Cooldown", color = Color.White, fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }

        if (probeResults.isEmpty()) {
            item(key = "probe_empty") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF161A25),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.CloudQueue, contentDescription = null, tint = Color(0xFF9EA8BC))
                        Text("Tap 'Probe All' to measure live HTTP/2 latency to Spotify, YouTube, LRCLIB, and GitHub Releases.", color = Color(0xFFB7C0D1), fontSize = 12.sp)
                    }
                }
            }
        } else {
            items(probeResults, key = { it.id }) { probe ->
                val badgeColor = if (probe.reachable) Color(0xFF4CAF50) else Color(0xFFFF5252)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF1A1E2A),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth().testTag("probe_result_${probe.id}"),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(probe.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(probe.note, color = badgeColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Text(probe.url, color = Color(0xFF8C97AD), fontSize = 10.sp)
                        }
                        Text("${probe.latencyMs}ms", color = badgeColor, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}
