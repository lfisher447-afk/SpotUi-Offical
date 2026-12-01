package com.music.spotui.ui.screens.diagnostics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.ui.screens.DiagnosticBadge
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.util.CheckSeverity
import com.music.spotui.util.DevConsoleManager
import com.music.spotui.util.HealthCheckResult
import com.music.spotui.util.HealthScanReport
import com.music.spotui.util.diagnostics.DiagnosticsTelemetryTracker
import com.music.spotui.util.diagnostics.FaultDetectionEngine

@Composable
internal fun DiagnosticsOverviewPanel(
    telemetrySnap: DiagnosticsTelemetryTracker.TelemetrySnapshot,
    healthReport: HealthScanReport?,
    faultAudit: FaultDetectionEngine.FaultAuditReport?,
    isScanning: Boolean,
    fixingId: String?,
    onRescanAll: () -> Unit,
    onRunAllSafeFixes: () -> Unit,
    onFixHealthCheck: (HealthCheckResult) -> Unit,
    onOpenExportModal: () -> Unit,
    onJumpToFaults: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "overview_hero") {
            val totalChecks = (healthReport?.checks?.size ?: 0) + (faultAudit?.totalRulesEvaluated ?: 0)
            val problemCount = (healthReport?.failCount ?: 0) + (faultAudit?.criticalCount ?: 0) + (faultAudit?.highCount ?: 0)
            val safeFixes = faultAudit?.safeFixableCount ?: 0
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF171C28),
                border = BorderStroke(1.dp, AppPalette.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().testTag("diag_overview_hero_card"),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("SPOTUI DIAGNOSTIC STUDIO", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            Text(
                                text = when {
                                    isScanning -> "Scanning $totalChecks checks & invariants…"
                                    problemCount == 0 -> "System Nominal ($totalChecks checks)"
                                    else -> "$problemCount Priority Fault(s) Detected"
                                },
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        Button(
                            enabled = !isScanning,
                            onClick = onRescanAll,
                            colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("diag_overview_rescan_btn"),
                        ) {
                            if (isScanning) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.Black, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Scan All", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        DiagnosticBadge("Heap", "${telemetrySnap.heapPercent}%")
                        DiagnosticBadge("Threads", "${telemetrySnap.activeThreads}")
                        DiagnosticBadge("NovaAc", "${telemetrySnap.novaAcWorkers}w")
                        DiagnosticBadge("429 Wait", "${telemetrySnap.spot429CooldownSec}s")
                        DiagnosticBadge("WV Block", "${telemetrySnap.webViewBlockedRequests}")
                    }

                    val healthFraction = if (healthReport != null && healthReport.checks.isNotEmpty()) {
                        healthReport.okCount.toFloat() / healthReport.checks.size.toFloat()
                    } else 0f
                    LinearProgressIndicator(
                        progress = { healthFraction.coerceIn(0f, 1f) },
                        color = if (problemCount == 0) Color(0xFF4CAF50) else Color(0xFFFFB74D),
                        trackColor = Color(0xFF232B3D),
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = safeFixes > 0 && !isScanning,
                            onClick = onRunAllSafeFixes,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E3A2F), contentColor = Color(0xFF81C784)),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("diag_fix_all_safe_btn"),
                        ) {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Fix Safe ($safeFixes)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onJumpToFaults,
                            border = BorderStroke(1.dp, Color(0xFF394258)),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("diag_jump_faults_btn"),
                        ) {
                            Text("Faults (${faultAudit?.faults?.size ?: 0})", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onOpenExportModal,
                            border = BorderStroke(1.dp, AppPalette.copy(alpha = 0.55f)),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("diag_open_export_btn"),
                        ) {
                            Text("Export…", color = AppPalette, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (healthReport != null) {
            item(key = "health_header") {
                Text(
                    text = "21-POINT SYSTEM HEALTH (${healthReport.okCount} OK · ${healthReport.warnCount} WARN · ${healthReport.failCount} FAIL · ${healthReport.durationMs}ms)",
                    color = Color(0xFF9EA8BC),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            items(healthReport.checks, key = { it.id }) { check ->
                val tint = when (check.severity) {
                    CheckSeverity.OK -> Color(0xFF4CAF50)
                    CheckSeverity.WARNING -> Color(0xFFFFC107)
                    CheckSeverity.FAIL -> Color(0xFFFF5252)
                }
                val icon = when (check.severity) {
                    CheckSeverity.OK -> Icons.Default.CheckCircle
                    CheckSeverity.WARNING -> Icons.Default.Warning
                    CheckSeverity.FAIL -> Icons.Default.Error
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1A1E2A))
                        .padding(12.dp)
                        .testTag("health_row_${check.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(icon, contentDescription = check.severity.name, tint = tint, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text("[${check.category}] ${check.title}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(check.summary, color = tint, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(check.detail, color = Color(0xFFA8B0C2), fontSize = 11.sp)
                    }
                    if (check.autoFix != null && check.fixLabel != null) {
                        val busy = fixingId == check.id
                        TextButton(
                            enabled = !busy,
                            onClick = { onFixHealthCheck(check) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("health_fix_${check.id}"),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = AppPalette, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Healing, contentDescription = null, tint = AppPalette, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(check.fixLabel, color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AutomatedFaultDetectorPanel(
    faultAudit: FaultDetectionEngine.FaultAuditReport?,
    uiFaults: List<DevConsoleManager.ComponentFault>,
    isScanning: Boolean,
    fixingFaultId: String?,
    onRescanAudit: () -> Unit,
    onApplyFaultFix: (FaultDetectionEngine.DetectedFault) -> Unit,
    onFixAllSafe: () -> Unit,
    onResolveUiFault: (String) -> Unit,
    onClearUiFaults: () -> Unit,
) {
    var selectedSeverity by remember { mutableStateOf<FaultDetectionEngine.FaultSeverity?>(null) }
    var selectedComponent by remember { mutableStateOf<FaultDetectionEngine.FaultComponent?>(null) }

    val filtered = remember(faultAudit, selectedSeverity, selectedComponent) {
        faultAudit?.faults.orEmpty().filter { f ->
            (selectedSeverity == null || f.severity == selectedSeverity) &&
                (selectedComponent == null || f.component == selectedComponent)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "fault_controls") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF171B26),
                border = BorderStroke(1.dp, Color(0xFF2B3245)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("AUTOMATED FAULT DETECTOR", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            Text(
                                "${faultAudit?.totalRulesEvaluated ?: 27} rules · ${faultAudit?.faults?.size ?: 0} active issue(s)",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                enabled = (faultAudit?.safeFixableCount ?: 0) > 0 && !isScanning,
                                onClick = onFixAllSafe,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E3A2F), contentColor = Color(0xFF81C784)),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("fault_panel_fix_all_btn"),
                            ) {
                                Text("Fix All Safe", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                enabled = !isScanning,
                                onClick = onRescanAudit,
                                colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("fault_panel_rescan_btn"),
                            ) {
                                Text("Audit", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = selectedSeverity == null,
                            onClick = { selectedSeverity = null },
                            label = { Text("All Severities", fontSize = 11.sp) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                        FaultDetectionEngine.FaultSeverity.entries.forEach { sev ->
                            FilterChip(
                                selected = selectedSeverity == sev,
                                onClick = { selectedSeverity = if (selectedSeverity == sev) null else sev },
                                label = { Text(sev.label, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AppPalette.copy(alpha = 0.2f)),
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = selectedComponent == null,
                            onClick = { selectedComponent = null },
                            label = { Text("All Subsystems", fontSize = 11.sp) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                        FaultDetectionEngine.FaultComponent.entries.forEach { comp ->
                            FilterChip(
                                selected = selectedComponent == comp,
                                onClick = { selectedComponent = if (selectedComponent == comp) null else comp },
                                label = { Text(comp.label, fontSize = 11.sp) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "fault_empty") {
                Box(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF15251C)).padding(14.dp),
                ) {
                    Text(
                        "Zero matching subsystem faults detected across NovaAc, Floater, Network, WebView, DSP, and Storage.",
                        color = Color(0xFF81C784),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { fault ->
                val sevColor = when (fault.severity) {
                    FaultDetectionEngine.FaultSeverity.CRITICAL -> Color(0xFFFF4D4D)
                    FaultDetectionEngine.FaultSeverity.HIGH -> Color(0xFFFF8A65)
                    FaultDetectionEngine.FaultSeverity.MEDIUM -> Color(0xFFFFCA28)
                    FaultDetectionEngine.FaultSeverity.LOW -> Color(0xFF64B5F6)
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF1E1B24),
                    border = BorderStroke(1.dp, sevColor.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth().testTag("detected_fault_${fault.id}"),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "[${fault.severity.label}] ${fault.component.label}",
                                color = sevColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            if (fault.isSafeAutoFix) {
                                Text("SAFE AUTO-FIX", color = Color(0xFF81C784), fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(fault.title, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                        Text(fault.rootCause, color = Color(0xFFD0D6E2), fontSize = 11.5.sp)
                        Text("Evidence: ${fault.evidence}", color = Color(0xFF93A1BC), fontSize = 10.5.sp)
                        if (fault.autoFix != null && fault.autoFixLabel != null) {
                            val busy = fixingFaultId == fault.id
                            Button(
                                enabled = !busy,
                                onClick = { onApplyFaultFix(fault) },
                                colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp).testTag("apply_fault_fix_${fault.id}"),
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.Black, strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(fault.autoFixLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "ui_fault_ledger_hdr") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "RUNTIME UI & COMPONENT FAULTS (${uiFaults.count { !it.resolved }} open)",
                    color = Color(0xFFFF8B94),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (uiFaults.isNotEmpty()) {
                    TextButton(onClick = onClearUiFaults, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Clear Ledger", color = Color(0xFFFF6B6B), fontSize = 11.sp)
                    }
                }
            }
        }
        items(uiFaults, key = { "ui_${it.id}" }) { fault ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (fault.resolved) Color(0xFF161922) else Color(0xFF26181D))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${fault.timestamp} · ${fault.component}.${fault.action}${if (fault.resolved) " (Resolved)" else ""}",
                        color = if (fault.resolved) Color(0xFF81C784) else Color(0xFFFF7676),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(fault.reason, color = Color.White, fontSize = 11.5.sp)
                }
                if (!fault.resolved) {
                    TextButton(onClick = { onResolveUiFault(fault.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Resolve", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
