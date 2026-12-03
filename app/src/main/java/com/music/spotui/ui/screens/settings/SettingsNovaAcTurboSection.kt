package com.music.spotui.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.spotui.data.cache.CacheStorageManager
import com.music.spotui.data.export.MemoryGuard
import com.music.spotui.data.export.NativeNovaAc
import com.music.spotui.data.export.NovaAcExportCoordinator
import com.music.spotui.data.export.NovaAcExportManager
import com.music.spotui.ui.theme.AppPalette
import org.eclipse.Mrbean.client.MrbeanNovaAcController
import java.util.Locale
import kotlin.math.roundToInt

private val workerPresets = listOf(0, 1, 2, 3, 4)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsNovaAcTurboSection(
    snapshot: MrbeanNovaAcController.Snapshot,
    summaryText: String,
    recoveries: List<NovaAcExportManager.RecoverableArchive>,
    recoveryStatus: String,
    onSnapshotChanged: (MrbeanNovaAcController.Snapshot) -> Unit,
    onDeliverRecoveryAgain: (String) -> Unit,
    onPurgeRecovery: (String) -> Unit,
    onRefreshRecoveries: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val effectiveWorkers = snapshot.effectiveWorkerCount
    var purgeFeedback by remember { mutableStateOf("") }
    val bgExportState by NovaAcExportCoordinator.state.collectAsStateWithLifecycle()
    val memoryGuardState by MemoryGuard.state.collectAsStateWithLifecycle()
    val nativeAvailable = remember { NativeNovaAc.isAvailable }
    val poolStats = remember(bgExportState.isRunning, memoryGuardState) { NativeNovaAc.getBufferPoolStats() }
    val awaitingDestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri != null) {
            NovaAcExportCoordinator.completeAwaitingDestination(context, uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF151D22))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (bgExportState.isRunning ||
            bgExportState.awaitingDestination ||
            bgExportState.crashLoopPaused ||
            bgExportState.completedArchive != null ||
            bgExportState.failedProgress != null
        ) {
            val prog = bgExportState.progress
            val done = bgExportState.completedArchive
            val fail = bgExportState.failedProgress
            Surface(
                color = Color(0xFF101820),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    when {
                        fail != null -> Color(0xFFFFB4AB).copy(alpha = 0.45f)
                        bgExportState.awaitingDestination -> Color(0xFFFFD54F).copy(alpha = 0.55f)
                        done != null -> AppPalette.copy(alpha = 0.55f)
                        else -> Color(0xFF60A5FA).copy(alpha = 0.45f)
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("novaac_background_export_status_card"),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = when {
                            bgExportState.awaitingDestination ->
                                "Resumed NovaAc ready: ${bgExportState.collectionName}"
                            bgExportState.crashLoopPaused ->
                                "NovaAc resume paused: ${bgExportState.collectionName}"
                            fail != null -> "Background NovaAc failed: ${bgExportState.collectionName}"
                            done != null -> "Background NovaAc finished: ${bgExportState.collectionName}"
                            bgExportState.cancelRequested -> "Cancelling NovaAc: ${bgExportState.collectionName}…"
                            bgExportState.resumedFromCrash -> "Resuming NovaAc export: ${bgExportState.collectionName}"
                            else -> "Background NovaAc active: ${bgExportState.collectionName}"
                        },
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (bgExportState.awaitingDestination) {
                        Text(
                            text = bgExportState.crashNoticeMessage
                                ?: "Choose where to save ${bgExportState.awaitingDestinationFileName}",
                            color = Color(0xFFFFE082),
                            fontSize = 11.5.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = {
                                    awaitingDestLauncher.launch(
                                        bgExportState.awaitingDestinationFileName.ifBlank { "export.novaac" },
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("novaac_choose_dest_button"),
                            ) {
                                Text("Choose Save Location", color = AppPalette, fontWeight = FontWeight.Bold)
                            }
                            TextButton(
                                onClick = { NovaAcExportCoordinator.discardInterruptedCheckpoint(context) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("novaac_discard_resume_button"),
                            ) {
                                Text("Discard", color = Color(0xFFFFB4AB))
                            }
                        }
                    } else if (bgExportState.isRunning && prog != null) {
                        LinearProgressIndicator(
                            progress = { prog.fraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            color = AppPalette,
                            trackColor = Color(0xFF28313A),
                        )
                        val mb = prog.sourceBytesProcessed / (1024.0 * 1024.0)
                        val totalMb = prog.sourceBytesPlanned / (1024.0 * 1024.0)
                        val speedMb = prog.bytesPerSecond / (1024.0 * 1024.0)
                        Text(
                            text = String.format(
                                Locale.US,
                                "%d/%d tracks · %.1f / %.1f MiB · %.1f MiB/s (x%dw)",
                                prog.currentTrackIndex,
                                prog.totalTrackCount,
                                mb,
                                totalMb,
                                speedMb,
                                prog.activeWorkerCount,
                            ),
                            color = Color(0xFF9FA9BC),
                            fontSize = 11.sp,
                        )
                        TextButton(
                            onClick = { NovaAcExportCoordinator.requestCancel(context) },
                            enabled = !bgExportState.cancelRequested,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("novaac_bg_cancel_button"),
                        ) {
                            Text(
                                if (bgExportState.cancelRequested) "Cancelling…" else "Cancel Background Export",
                                color = Color(0xFFFFB4AB),
                            )
                        }
                    } else if (done != null) {
                        Text(
                            text = "${done.includedAudioTrackCount}/${done.trackCount} tracks · ${String.format(Locale.US, "%.1f MiB", done.archiveBytes / (1024.0 * 1024.0))}",
                            color = AppPalette,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        TextButton(
                            onClick = { NovaAcExportCoordinator.clearTerminalState() },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("novaac_bg_dismiss_button"),
                        ) {
                            Text("Dismiss", color = AppPalette)
                        }
                    } else if (fail != null) {
                        Text(fail.message, color = Color(0xFFFFB4AB), fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (bgExportState.crashLoopPaused || fail.failureCode == "CRASH_LOOP_GUARD") {
                                TextButton(
                                    onClick = { NovaAcExportCoordinator.resumeInterruptedExportManually(context) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("novaac_manual_resume_button"),
                                ) {
                                    Text("Resume Export", color = AppPalette, fontWeight = FontWeight.Bold)
                                }
                                TextButton(
                                    onClick = { NovaAcExportCoordinator.discardInterruptedCheckpoint(context) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("novaac_discard_resume_button"),
                                ) {
                                    Text("Discard", color = Color(0xFFFFB4AB))
                                }
                            } else {
                                TextButton(
                                    onClick = { NovaAcExportCoordinator.clearTerminalState() },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("novaac_bg_dismiss_button"),
                                ) {
                                    Text("Dismiss", color = Color(0xFFFFB4AB))
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.Bolt, contentDescription = "NovaAc Multi-Worker Controller", tint = AppPalette, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text("Off-Heap Parallel NovaAc Engine", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "Off-heap C++ Mbed TLS AES-256-GCM (256 KiB–1 MiB frames, 1–4 workers, <= 16 MiB native pool)",
                    color = Color(0xFF9FA9BC),
                    fontSize = 11.sp,
                )
            }
            Switch(
                checked = snapshot.enabled,
                onCheckedChange = { enabled ->
                    MrbeanNovaAcController.setEnabled(context, enabled)
                    onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                },
                modifier = Modifier.testTag("novaac_enabled_switch"),
                colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = AppPalette),
            )
        }

        if (snapshot.enabled) {
            Text("Throughput Profile", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MrbeanNovaAcController.Profile.entries.forEach { profile ->
                    val selected = snapshot.profile == profile
                    FilterChip(
                        selected = selected,
                        onClick = {
                            MrbeanNovaAcController.setProfile(context, profile)
                            onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                        },
                        label = { Text(profile.label, fontSize = 11.5.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AppPalette.copy(alpha = 0.22f),
                            selectedLabelColor = Color.White,
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("novaac_profile_${profile.name.lowercase()}"),
                    )
                }
            }

            Surface(
                color = Color(0xFF10161C),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, AppPalette.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${snapshot.profile.label}: ${snapshot.archiveBufferBytes / 1024} KiB payload · ${snapshot.deliveryBufferBytes / 1024} KiB delivery · ${snapshot.framePlaintextBytes / 1024} KiB AEAD frames · ${effectiveWorkers} active worker(s)${if (snapshot.zeroDeflateAudio) " · Zero-Deflate" else ""}",
                    color = Color(0xFFB7C4CE),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(10.dp),
                )
            }

            Surface(
                color = Color(0xFF0E151B),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (memoryGuardState.isPaused) Color(0xFFFFB74D).copy(alpha = 0.55f) else Color(0xFF283546)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("novaac_engine_telemetry_card"),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = if (nativeAvailable) {
                            "Engine: Native C++ ARMv8/Mbed TLS (.so active)"
                        } else {
                            "Engine: Bounded Kotlin Streaming Fallback"
                        },
                        color = if (nativeAvailable) AppPalette else Color(0xFF9ED4FF),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "ART Heap: %d%% (%.0f/%.0f MiB) · Native Pool: %.1f MiB · Guard: %s",
                            memoryGuardState.jvmUsedPct,
                            memoryGuardState.jvmUsedMb,
                            memoryGuardState.jvmMaxMb,
                            (poolStats?.activePoolBytes ?: memoryGuardState.nativePoolAllocatedBytes) / (1024f * 1024f),
                            if (memoryGuardState.isPaused) "Paused (>=75%)" else "Safe (<75%/60%)",
                        ),
                        color = Color(0xFFB7C4CE),
                        fontSize = 11.sp,
                    )
                }
            }

            // Worker Count Configuration (0 = Auto, 1..4 Bounded Parallel Workers)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Parallel Export Workers", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (snapshot.configuredWorkerCount == 0) {
                            "Auto ($effectiveWorkers bounded off-heap / streaming workers)"
                        } else {
                            "${snapshot.configuredWorkerCount} bounded worker(s) concurrent"
                        },
                        color = AppPalette,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            Slider(
                value = snapshot.configuredWorkerCount.toFloat(),
                onValueChange = { raw ->
                    MrbeanNovaAcController.setWorkerCount(context, raw.roundToInt())
                    onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                },
                valueRange = 0f..MrbeanNovaAcController.MAX_WORKERS.toFloat(),
                steps = MrbeanNovaAcController.MAX_WORKERS - 1,
                modifier = Modifier.testTag("novaac_worker_slider"),
                colors = SliderDefaults.colors(activeTrackColor = AppPalette, thumbColor = AppPalette),
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                workerPresets.forEach { preset ->
                    val isSelected = snapshot.configuredWorkerCount == preset
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            MrbeanNovaAcController.setWorkerCount(context, preset)
                            onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                        },
                        label = {
                            Text(if (preset == 0) "Auto ($effectiveWorkers)" else "${preset}w", fontSize = 11.sp)
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("novaac_workers_${preset}"),
                    )
                }
            }

            // Uncapped Speed Mode Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        val next = !snapshot.uncappedSpeedMode
                        MrbeanNovaAcController.setUncappedSpeedMode(context, next)
                        onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Turbo Export Speed Mode", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Scales AEAD frames up to 1 MiB and allocates 4 bounded off-heap workers under MemoryGuard", color = Color(0xFF9FA9BC), fontSize = 11.sp)
                }
                Switch(
                    checked = snapshot.uncappedSpeedMode,
                    onCheckedChange = { next ->
                        MrbeanNovaAcController.setUncappedSpeedMode(context, next)
                        onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                    },
                    modifier = Modifier.testTag("novaac_uncapped_switch"),
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = AppPalette),
                )
            }

            // Skip Post-Readback Verification Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        val next = !snapshot.skipPostReadbackVerify
                        MrbeanNovaAcController.setSkipPostReadbackVerify(context, next)
                        onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Skip Redundant Readback Verification", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Trusts inline AEAD encryption & cuts disk read I/O in half for ultra-fast bulk exports", color = Color(0xFF9FA9BC), fontSize = 11.sp)
                }
                Switch(
                    checked = snapshot.skipPostReadbackVerify,
                    onCheckedChange = { next ->
                        MrbeanNovaAcController.setSkipPostReadbackVerify(context, next)
                        onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                    },
                    modifier = Modifier.testTag("novaac_skip_verify_switch"),
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = AppPalette),
                )
            }

            // Direct Stream to Destination Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        val next = !snapshot.directStreamToDestination
                        MrbeanNovaAcController.setDirectStreamToDestination(context, next)
                        onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Direct Stream to Destination (Zero-Copy)", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Streams framed cipher output directly to destination with fd.sync() when recovery retention is off, cutting flash I/O in half", color = Color(0xFF9FA9BC), fontSize = 11.sp)
                }
                Switch(
                    checked = snapshot.directStreamToDestination,
                    onCheckedChange = { next ->
                        MrbeanNovaAcController.setDirectStreamToDestination(context, next)
                        onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                    },
                    modifier = Modifier.testTag("novaac_direct_stream_switch"),
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = AppPalette),
                )
            }

            // Keep Recovery Copies Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        val next = !snapshot.keepRecoveryCopies
                        MrbeanNovaAcController.setKeepRecoveryCopies(context, next)
                        onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Retain verified recovery copies", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Keep the private staged archive after delivery so it can be redelivered without re-exporting", color = Color(0xFF9FA9BC), fontSize = 11.sp)
                }
                Switch(
                    checked = snapshot.keepRecoveryCopies,
                    onCheckedChange = { keep ->
                        MrbeanNovaAcController.setKeepRecoveryCopies(context, keep)
                        onSnapshotChanged(MrbeanNovaAcController.snapshot(context))
                    },
                    modifier = Modifier.testTag("novaac_recovery_switch"),
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = AppPalette),
                )
            }
        }

        Text("Last NovaAc MrBean record", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(summaryText, color = Color(0xFFB7C4CE), fontSize = 11.sp)
        Text("Retained recovery archives: ${recoveries.size}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (recoveries.isEmpty()) {
            Text(
                "No verified staged archives are currently retained. Enable recovery retention before export to preserve a redelivery copy after success.",
                color = Color(0xFF9FA9BC),
                fontSize = 11.sp,
            )
        } else {
            recoveries.take(3).forEach { recovery ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF10161C))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(recovery.collectionName.ifBlank { "Unnamed NovaAc archive" }, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${recovery.archiveBytes / (1024 * 1024)} MiB · ID ${recovery.id.take(8)}${if (recovery.lastFailure.isNotBlank()) " · ${recovery.lastFailure}" else ""}",
                        color = Color(0xFF9FA9BC),
                        fontSize = 10.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { onDeliverRecoveryAgain(recovery.id) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Deliver again", color = AppPalette, fontSize = 11.sp) }
                        TextButton(
                            onClick = { onPurgeRecovery(recovery.id) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Purge", color = Color(0xFFFFB4AB), fontSize = 11.sp) }
                    }
                }
            }
        }
        if (recoveryStatus.isNotBlank()) {
            Text(recoveryStatus, color = Color(0xFFB7C4CE), fontSize = 11.sp)
        }
        if (purgeFeedback.isNotBlank()) {
            Text(purgeFeedback, color = AppPalette, fontSize = 11.sp)
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(
                onClick = onRefreshRecoveries,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("novaac_refresh_diagnostics_button"),
            ) {
                Text("Refresh archive diagnostics", color = AppPalette)
            }
            TextButton(
                onClick = {
                    val purged = CacheStorageManager.purgeOrphanedTempFiles(context, maxAgeMs = 0L)
                    purgeFeedback = if (purged > 0) {
                        "Purged $purged zero-byte / .part staging file(s)"
                    } else {
                        "No stale 0-byte or .part staging files found"
                    }
                    onRefreshRecoveries()
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("novaac_purge_orphans_button"),
            ) {
                Icon(
                    Icons.Rounded.CleaningServices,
                    contentDescription = "Purge 0-byte or partial staging files",
                    tint = Color(0xFFFFB4AB),
                    modifier = Modifier.size(16.dp).padding(end = 4.dp),
                )
                Text("Purge 0-byte/.part Staging", color = Color(0xFFFFB4AB))
            }
        }
    }
}
