package com.music.spotui

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.music.spotui.audio.AudioEffectController
import com.music.spotui.audio.SpatialWideningAudioProcessor
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.export.NovaAcExportCoordinator
import com.music.spotui.data.export.NovaAcExportManager
import com.music.spotui.data.export.ParallelNovaAcPipeline
import com.music.spotui.data.preferences.BackupPref
import com.music.spotui.util.BackupHelper
import com.music.spotui.util.DevConsoleManager
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = MyApplication::class)
class OomMitigationAndBackgroundNovaAcTest {

    @After
    fun tearDown() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        BackupPref.setAutoBackupEnabled(ctx, false)
        BackupPref.setDirectoryUri(ctx, null)
        DevConsoleManager.clearLogs()
        NovaAcExportCoordinator.requestCancel()
        NovaAcExportCoordinator.clearTerminalState()
    }

    @Test
    fun devConsole_capsBufferAt1000_truncatesHugeStackTraces_andTrimsForMemoryPressure() {
        DevConsoleManager.clearLogs()
        val deepCause = RuntimeException("A".repeat(4000)).apply {
            stackTrace = Array(80) { idx ->
                StackTraceElement("com.music.spotui.FakeClass", "step$idx", "Fake.kt", idx + 1)
            }
        }
        DevConsoleManager.log(DevConsoleManager.LogLevel.ERROR, "OomTest", "Deep stack", deepCause)
        val loggedTrace = DevConsoleManager.logs.value.firstOrNull { it.tag == "OomTest" }?.exceptionDetails
        assertNotNull(loggedTrace)
        assertTrue(
            "Expected truncated trace <= 2530 chars, got ${loggedTrace!!.length}",
            loggedTrace.length <= 2530,
        )
        assertTrue(loggedTrace.endsWith("…[truncated]"))

        repeat(1050) { idx ->
            DevConsoleManager.log(DevConsoleManager.LogLevel.INFO, "RingTest", "entry_$idx")
        }
        assertTrue("Expected log cap <= 1000, got ${DevConsoleManager.logs.value.size}", DevConsoleManager.logs.value.size <= 1000)

        val removed = DevConsoleManager.trimForMemoryPressure(keepRecent = 120)
        assertTrue("Expected trimForMemoryPressure to evict entries, removed=$removed", removed > 0)
        assertEquals(120, DevConsoleManager.logs.value.size)
    }

    @Test
    fun parallelNovaAcPipeline_memoryBudgetRespectsCeilingAndHeadroom() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val budget = ParallelNovaAcPipeline.computeMemoryBudgetBytes(ctx)
        assertTrue(
            "Expected budget within [8 MiB, 96 MiB], got $budget",
            budget in (8L * 1024L * 1024L)..(96L * 1024L * 1024L),
        )
    }

    @Test
    fun backupHelper_autoBackupNoOpsSafelyWhenDisabledOrMissingDir() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        BackupPref.setAutoBackupEnabled(ctx, false)
        assertFalse(BackupHelper.performAutoBackupIfDue(ctx, force = false))

        BackupPref.setAutoBackupEnabled(ctx, true)
        BackupPref.setDirectoryUri(ctx, null)
        assertFalse(BackupHelper.performAutoBackupIfDue(ctx, force = true))
    }

    @Test
    fun audioEffectController_deduplicatesIdenticalRapidSpatialSyncLogs() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DevConsoleManager.clearLogs()
        val spatial = SpatialWideningAudioProcessor()
        AudioEffectController.attachSoftwareProcessors(dsp = null, harmonic = null, spatial = spatial)

        repeat(12) {
            AudioEffectController.syncAll(ctx)
        }
        val spatialLogs = DevConsoleManager.logs.value.filter { it.message.startsWith("Spatial 3D sync:") }
        assertTrue(
            "Expected throttled/deduped Spatial 3D sync logs (<= 2), got ${spatialLogs.size}",
            spatialLogs.size <= 2,
        )
    }

    @Test
    fun myApplication_trimMemoryCaches_runsCleanlyAcrossSubsystems() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val summary = MyApplication.trimMemoryCaches(ctx, aggressive = true)
        assertTrue(summary.contains("Trimmed"))
    }

    @Test
    fun novaAcExportCoordinator_enqueuesRejectsDuplicateAndSupportsCancel() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        NovaAcExportCoordinator.clearTerminalState()

        val tempDest = File(ctx.cacheDir, "coord_test_${System.currentTimeMillis()}.novaac")
        val sampleSongs = listOf(
            SongsModel(
                id = 101,
                title = "Background Track",
                album = "Test Album",
                singer = "Test Artist",
                coverUri = "",
                url = "song_101",
                spotifyTrackId = "",
                explicit = false,
                durationMs = 180_000,
                artistIds = "",
            ),
        )
        val plan = NovaAcExportManager.planFullAudioArchive(
            context = ctx,
            collectionName = "Test Collection",
            sourceType = "playlist",
            selectedSongs = sampleSongs,
            mode = NovaAcExportManager.AudioPayloadMode.METADATA_ONLY,
            securityMode = NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE,
        )

        val jobId = NovaAcExportCoordinator.enqueueExport(
            context = ctx,
            destination = Uri.fromFile(tempDest),
            plan = plan,
            autoStartService = false,
        )
        assertNotNull(jobId)
        val stateAfterEnqueue = NovaAcExportCoordinator.state.value
        assertTrue(stateAfterEnqueue.isRunning)
        assertEquals("Test Collection", stateAfterEnqueue.collectionName)
        assertEquals("playlist", stateAfterEnqueue.sourceType)

        // Second concurrent export should be rejected cleanly while active
        val duplicate = NovaAcExportCoordinator.enqueueExport(
            context = ctx,
            destination = Uri.fromFile(tempDest),
            plan = plan,
            autoStartService = false,
        )
        assertNull(duplicate)

        NovaAcExportCoordinator.requestCancel()
        assertTrue(NovaAcExportCoordinator.state.value.cancelRequested)

        // Simulate execution to verify cancellation/completion unwinds cleanly
        val executed = NovaAcExportCoordinator.executePendingExport(ctx)
        assertTrue(executed)

        val deadline = System.currentTimeMillis() + 5_000L
        while (NovaAcExportCoordinator.state.value.isRunning && System.currentTimeMillis() < deadline) {
            Thread.sleep(50L)
        }
        assertFalse(NovaAcExportCoordinator.state.value.isRunning)
        NovaAcExportCoordinator.clearTerminalState()
        assertNull(NovaAcExportCoordinator.state.value.jobId)
        tempDest.delete()
    }
}
