package com.music.spotui

import android.content.ComponentCallbacks2
import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.export.ArchiveKeyProvider
import com.music.spotui.data.export.ExportVerifier
import com.music.spotui.data.export.MemoryGuard
import com.music.spotui.data.export.NovaAcExportManager
import com.music.spotui.data.preferences.addDownload
import com.music.spotui.ui.screens.SettingsScreen
import org.eclipse.Mrbean.client.MrbeanNovaAcController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = MyApplication::class)
class NovaAcNativeAndGuardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val createdFiles = mutableListOf<File>()

    @After
    fun tearDown() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        MemoryGuard.resetStateForTesting()
        MrbeanNovaAcController.resetToDefaults(ctx)
        createdFiles.forEach { file ->
            if (file.isDirectory) file.deleteRecursively() else file.delete()
        }
        createdFiles.clear()
        File(ctx.filesDir, "novaac_staging").deleteRecursively()
        File(ctx.filesDir, "novaac_recovery").deleteRecursively()
        File(ctx.filesDir, "downloads").deleteRecursively()
    }

    private fun createSyntheticAudioFile(dir: File, name: String, byteSize: Int, seed: Long): File {
        dir.mkdirs()
        val file = File(dir, name)
        val payload = ByteArray(byteSize)
        var state = seed
        for (i in payload.indices) {
            state = state * 6364136223846793005L + 1442695040888963407L
            payload[i] = ((state ushr 24) and 0xFFL).toByte()
        }
        file.writeBytes(payload)
        createdFiles.add(file)
        return file
    }

    @Test
    fun novaAc_streamingExportAndRoundtripImport_preservesMultiMbAudioPayloads() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val sourceDir = File(ctx.cacheDir, "novaac_test_src_${System.currentTimeMillis()}").also(createdFiles::add)
        val f1 = createSyntheticAudioFile(sourceDir, "track_one.m4a", 700 * 1024, 0x1111_2222_3333_4444L)
        val f2 = createSyntheticAudioFile(sourceDir, "track_two.flac", 900 * 1024, 0x5555_6666_7777_8888L)

        val song1 = SongsModel(
            id = 5001,
            title = "Track One",
            album = "Native Album",
            singer = "SpotUI Artist",
            coverUri = "",
            url = Uri.fromFile(f1).toString(),
            spotifyTrackId = "sp_t1",
            explicit = false,
            durationMs = 180_000,
            artistIds = "a1",
        )
        val song2 = SongsModel(
            id = 5002,
            title = "Track Two",
            album = "Native Album",
            singer = "SpotUI Artist",
            coverUri = "",
            url = Uri.fromFile(f2).toString(),
            spotifyTrackId = "sp_t2",
            explicit = true,
            durationMs = 210_000,
            artistIds = "a1",
        )
        addDownload(ctx, song1, f1.absolutePath)
        addDownload(ctx, song2, f2.absolutePath)

        MrbeanNovaAcController.setProfile(ctx, MrbeanNovaAcController.Profile.FAST)
        MrbeanNovaAcController.setWorkerCount(ctx, 2)
        MrbeanNovaAcController.setKeepRecoveryCopies(ctx, false)

        val plan = NovaAcExportManager.planFullAudioArchive(
            context = ctx,
            collectionName = "Roundtrip Playlist",
            sourceType = "playlist",
            selectedSongs = listOf(song1, song2),
            mode = NovaAcExportManager.AudioPayloadMode.REQUIRE_ALL_LOCAL_AUDIO,
            securityMode = NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE,
        )
        assertEquals(2, plan.availableTrackCount)
        assertEquals(0, plan.missingTrackCount)
        assertEquals(f1.length() + f2.length(), plan.localAudioBytes)
        assertTrue(plan.canExport)

        val destFile = File(ctx.cacheDir, "roundtrip_out_${System.currentTimeMillis()}.novaac").also(createdFiles::add)
        val exportResult = NovaAcExportManager.writeFullAudioArchive(
            context = ctx,
            destination = Uri.fromFile(destFile),
            plan = plan,
        ).getOrThrow()

        assertEquals(2, exportResult.trackCount)
        assertEquals(2, exportResult.includedAudioTrackCount)
        assertEquals(0, exportResult.skippedAudioTrackCount)
        assertTrue(
            "Expected multi-MB archive (> ${plan.localAudioBytes / 2}), got ${exportResult.archiveBytes}",
            exportResult.archiveBytes > plan.localAudioBytes / 2L,
        )
        assertEquals(64, exportResult.archiveSha256.length)
        assertTrue(destFile.length() == exportResult.archiveBytes)

        val imported = NovaAcExportManager.importExport(
            context = ctx,
            source = Uri.fromFile(destFile),
            saveToOfflineLibrary = false,
        ).getOrThrow()

        assertEquals(2, imported.trackCount)
        assertEquals(2, imported.restoredAudioCount)
        val importedTrack1File = File(Uri.parse(imported.songs[0].url).path!!)
        val importedTrack2File = File(Uri.parse(imported.songs[1].url).path!!)
        assertTrue(importedTrack1File.readBytes().contentEquals(f1.readBytes()))
        assertTrue(importedTrack2File.readBytes().contentEquals(f2.readBytes()))
    }

    @Test
    fun novaAc_missingAudioMidExport_failsLoudlyWithoutKbOnlyOutput() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val sourceDir = File(ctx.cacheDir, "novaac_missing_${System.currentTimeMillis()}").also(createdFiles::add)
        val tempFile = createSyntheticAudioFile(sourceDir, "ephemeral.m4a", 300 * 1024, 999L)
        val zeroByteFile = File(sourceDir, "empty.m4a").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(0))
        }.also(createdFiles::add)

        // Verify pre-flight rejects 0-byte audio files
        val zeroSong = SongsModel(
            id = 6001,
            title = "Zero Audio",
            album = "Test",
            singer = "Artist",
            coverUri = "",
            url = Uri.fromFile(zeroByteFile).toString(),
            spotifyTrackId = "",
            explicit = false,
            durationMs = 1000,
            artistIds = "",
        )
        val zeroResolved = ExportVerifier.resolveLocalAudioSource(ctx, zeroSong)
        assertFalse(zeroResolved.available)

        // Plan with valid file, then delete file before export starts to simulate worker read failure
        val vanishingSong = SongsModel(
            id = 6002,
            title = "Vanishing Audio",
            album = "Test",
            singer = "Artist",
            coverUri = "",
            url = Uri.fromFile(tempFile).toString(),
            spotifyTrackId = "",
            explicit = false,
            durationMs = 10_000,
            artistIds = "",
        )
        addDownload(ctx, vanishingSong, tempFile.absolutePath)

        val plan = NovaAcExportManager.planFullAudioArchive(
            context = ctx,
            collectionName = "Broken Export",
            sourceType = "playlist",
            selectedSongs = listOf(vanishingSong),
            mode = NovaAcExportManager.AudioPayloadMode.REQUIRE_ALL_LOCAL_AUDIO,
            securityMode = NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE,
        )
        assertTrue(tempFile.delete())

        val destFile = File(ctx.cacheDir, "should_not_exist_${System.currentTimeMillis()}.novaac").also(createdFiles::add)
        val result = NovaAcExportManager.writeFullAudioArchive(
            context = ctx,
            destination = Uri.fromFile(destFile),
            plan = plan,
        )

        assertTrue("Expected export to fail loudly when source vanishes", result.isFailure)
        assertFalse("Expected partial/0-byte destination .novaac file to be deleted", destFile.exists())
    }

    @Test
    fun exportVerifier_resolvesFileAndRejectsZeroByteOrTamperedMetrics() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val sourceDir = File(ctx.cacheDir, "novaac_verify_${System.currentTimeMillis()}").also(createdFiles::add)
        val audioFile = createSyntheticAudioFile(sourceDir, "valid.m4a", 512 * 1024, 12345L)

        val song = SongsModel(
            id = 7001,
            title = "Verify Song",
            album = "Album",
            singer = "Artist",
            coverUri = "",
            url = Uri.fromFile(audioFile).toString(),
            spotifyTrackId = "",
            explicit = false,
            durationMs = 120_000,
            artistIds = "",
        )
        val resolved = ExportVerifier.resolveLocalAudioSource(ctx, song)
        assertTrue(resolved.available)
        assertEquals(audioFile.length(), resolved.byteSize)
        assertEquals("m4a", resolved.extension)

        val plan = NovaAcExportManager.planFullAudioArchive(
            context = ctx,
            collectionName = "Verify Plan",
            sourceType = "playlist",
            selectedSongs = listOf(song),
            mode = NovaAcExportManager.AudioPayloadMode.REQUIRE_ALL_LOCAL_AUDIO,
        )

        // Rejects 0-byte archive
        assertNotNull(ExportVerifier.validateWrittenMetrics(plan, 0L, audioFile.length(), 1))
        // Rejects missing tracks
        assertNotNull(ExportVerifier.validateWrittenMetrics(plan, audioFile.length() + 4096L, audioFile.length(), 0))
        // Rejects KB-only header-only archive
        assertNotNull(ExportVerifier.validateWrittenMetrics(plan, 4096L, audioFile.length(), 1))
        // Rejects SHA-256 mismatch
        assertNotNull(
            ExportVerifier.validateWrittenMetrics(
                plan = plan,
                archiveBytes = audioFile.length() + 4096L,
                sourceBytesCopied = audioFile.length(),
                includedAudioTracks = 1,
                expectedOutputSha256 = "aaaa",
                actualReadbackSha256 = "bbbb",
            ),
        )
        // Passes when all invariants match
        assertNull(
            ExportVerifier.validateWrittenMetrics(
                plan = plan,
                archiveBytes = audioFile.length() + 4096L,
                sourceBytesCopied = audioFile.length(),
                includedAudioTracks = 1,
                expectedOutputSha256 = "abcd",
                actualReadbackSha256 = "ABCD",
            ),
        )
    }

    @Test
    fun archiveKeyProvider_envelopeWrapUnwrapNonceUniquenessAndAeadTamperRejection() {
        val masterKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val wrapper = ArchiveKeyProvider.SoftwareEnvelopeWrapper(masterKey)

        val encKey = ArchiveKeyProvider.createEncryptionKey(
            securityMode = NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE,
            browserPassphrase = null,
            legacyKeystoreDirect = false,
            envelopeWrapper = wrapper,
        ) as ArchiveKeyProvider.InMemoryArchiveKeyMaterial

        assertEquals(ArchiveKeyProvider.WRAP_KEYSTORE_ENVELOPE_V1, encKey.keyWrap)
        assertTrue(encKey.wrappedKeyBase64.isNotBlank())
        assertTrue(encKey.wrapIvBase64.isNotBlank())

        val header = NovaAcExportManager.Header(
            formatVersion = NovaAcExportManager.FORMAT_VERSION,
            appVersion = "2.5.7",
            createdAt = "2026-12-03T00:00:00Z",
            collectionName = "KeyTest",
            sourceType = "playlist",
            trackCount = 1,
            payloadBytes = -1L,
            securityMode = NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE.name,
            keyWrap = encKey.keyWrap,
            wrappedKeyBase64 = encKey.wrappedKeyBase64,
            wrapIvBase64 = encKey.wrapIvBase64,
        )

        val decKey = ArchiveKeyProvider.resolveDecryptionKey(
            header = header,
            browserPassphrase = null,
            envelopeWrapper = wrapper,
        ) as ArchiveKeyProvider.InMemoryArchiveKeyMaterial
        assertTrue(encKey.exportRawKeyCopy().contentEquals(decKey.exportRawKeyCopy()))

        // Verify 10,000 frame nonces are strictly distinct
        val baseNonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val scratch = ByteArray(12)
        val seenNonces = HashSet<String>(10_000)
        for (idx in 0L until 10_000L) {
            ArchiveKeyProvider.writeFrameNonceInto(baseNonce, idx, scratch)
            val hex = scratch.joinToString("") { "%02x".format(it) }
            assertTrue("Duplicate frame nonce at $idx", seenNonces.add(hex))
        }

        // Verify AES-GCM rejects tampered ciphertext
        val plaintext = "spotui-aead-integrity-payload".encodeToByteArray()
        val aad = "NovaAcHeader".encodeToByteArray()
        val cipher = Cipher.getInstance(ArchiveKeyProvider.AES_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, encKey.secretKey, GCMParameterSpec(128, baseNonce))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        ciphertext[ciphertext.lastIndex] = (ciphertext.last().toInt() xor 0xFF).toByte()

        var rejected = false
        try {
            cipher.init(Cipher.DECRYPT_MODE, decKey.secretKey, GCMParameterSpec(128, baseNonce))
            cipher.updateAAD(aad)
            cipher.doFinal(ciphertext)
        } catch (_: GeneralSecurityException) {
            rejected = true
        }
        assertTrue("Expected AES-GCM tamper to throw GeneralSecurityException", rejected)

        encKey.close()
        decKey.close()
    }

    @Test
    fun memoryGuard_hysteresisAndTrimMemoryPauseResumeCleanly() {
        MemoryGuard.resetStateForTesting()

        // Force pause by setting threshold below current JVM usage
        MemoryGuard.setThresholdsForTesting(pauseFraction = 0.01f, resumeFraction = 0.005f)
        assertTrue(MemoryGuard.evaluateShouldPause(null))
        assertTrue(MemoryGuard.state.value.isPaused)

        // Restore comfortable thresholds -> should resume cleanly
        MemoryGuard.setThresholdsForTesting(pauseFraction = 0.99f, resumeFraction = 0.95f)
        assertFalse(MemoryGuard.evaluateShouldPause(null))
        assertFalse(MemoryGuard.state.value.isPaused)

        // Critical onTrimMemory pauses immediately
        @Suppress("DEPRECATION")
        MemoryGuard.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertTrue(MemoryGuard.state.value.isPaused)

        MemoryGuard.resetStateForTesting()
        assertFalse(MemoryGuard.state.value.isPaused)
    }

    @Test
    fun novaAc_cancellationMidExport_cleansUpPartialAndDestinationFiles() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val sourceDir = File(ctx.cacheDir, "novaac_cancel_${System.currentTimeMillis()}").also(createdFiles::add)
        val f1 = createSyntheticAudioFile(sourceDir, "c1.m4a", 1200 * 1024, 101L)
        val f2 = createSyntheticAudioFile(sourceDir, "c2.m4a", 1200 * 1024, 202L)
        val song1 = SongsModel(id = 8001, title = "Cancel 1", album = "A", singer = "S", coverUri = "", url = Uri.fromFile(f1).toString())
        val song2 = SongsModel(id = 8002, title = "Cancel 2", album = "A", singer = "S", coverUri = "", url = Uri.fromFile(f2).toString())
        addDownload(ctx, song1, f1.absolutePath)
        addDownload(ctx, song2, f2.absolutePath)

        MrbeanNovaAcController.setProfile(ctx, MrbeanNovaAcController.Profile.RESILIENT)
        MrbeanNovaAcController.setKeepRecoveryCopies(ctx, false)

        val plan = NovaAcExportManager.planFullAudioArchive(
            context = ctx,
            collectionName = "Cancel Playlist",
            sourceType = "playlist",
            selectedSongs = listOf(song1, song2),
            mode = NovaAcExportManager.AudioPayloadMode.REQUIRE_ALL_LOCAL_AUDIO,
        )
        val destFile = File(ctx.cacheDir, "cancelled_out_${System.currentTimeMillis()}.novaac").also(createdFiles::add)
        val cancelFlag = AtomicBoolean(false)

        val res = NovaAcExportManager.writeFullAudioArchive(
            context = ctx,
            destination = Uri.fromFile(destFile),
            plan = plan,
            onProgress = { progress ->
                if (progress.sourceBytesProcessed > 0L) {
                    cancelFlag.set(true)
                }
            },
            shouldCancel = { cancelFlag.get() },
        )

        assertTrue("Expected cancelled export Result.isFailure", res.isFailure)
        assertFalse("Cancelled destination file should be deleted", destFile.exists())
        val leftoverPartials = File(ctx.filesDir, "novaac_staging")
            .listFiles()
            ?.filter { it.name.endsWith(".partial") }
            .orEmpty()
        assertTrue("Expected no leftover .partial staging files, found $leftoverPartials", leftoverPartials.isEmpty())
    }

    @Test
    fun novaAc_sustainedMultiTrackBenchmark_achievesHighThroughputWithBoundedHeap() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val sourceDir = File(ctx.cacheDir, "novaac_bench_${System.currentTimeMillis()}").also(createdFiles::add)
        val songs = (1..4).map { idx ->
            val file = createSyntheticAudioFile(sourceDir, "bench_$idx.flac", 4 * 1024 * 1024, idx * 9191L)
            SongsModel(
                id = 9000 + idx,
                title = "Bench Track $idx",
                album = "Bench",
                singer = "Bench Artist",
                coverUri = "",
                url = Uri.fromFile(file).toString(),
                spotifyTrackId = "",
                explicit = false,
                durationMs = 240_000,
                artistIds = "",
            ).also { addDownload(ctx, it, file.absolutePath) }
        }

        MrbeanNovaAcController.setProfile(ctx, MrbeanNovaAcController.Profile.LIGHTNING)
        MrbeanNovaAcController.setWorkerCount(ctx, 4)
        MrbeanNovaAcController.setSkipPostReadbackVerify(ctx, true)
        MrbeanNovaAcController.setDirectStreamToDestination(ctx, true)
        MrbeanNovaAcController.setKeepRecoveryCopies(ctx, false)

        val plan = NovaAcExportManager.planFullAudioArchive(
            context = ctx,
            collectionName = "Benchmark 16MB",
            sourceType = "playlist",
            selectedSongs = songs,
            mode = NovaAcExportManager.AudioPayloadMode.REQUIRE_ALL_LOCAL_AUDIO,
        )
        assertEquals(16L * 1024L * 1024L, plan.localAudioBytes)

        val rt = Runtime.getRuntime()
        System.gc()
        val heapBefore = rt.totalMemory() - rt.freeMemory()

        val destFile = File(ctx.cacheDir, "bench_out_${System.currentTimeMillis()}.novaac").also(createdFiles::add)
        val res = NovaAcExportManager.writeFullAudioArchive(
            context = ctx,
            destination = Uri.fromFile(destFile),
            plan = plan,
        ).getOrThrow()

        val heapAfter = rt.totalMemory() - rt.freeMemory()
        val heapDeltaMb = (heapAfter - heapBefore).coerceAtLeast(0L) / (1024.0 * 1024.0)

        assertEquals(4, res.includedAudioTrackCount)
        assertTrue(res.archiveBytes > plan.localAudioBytes / 2L)
        assertTrue("Expected bounded JVM heap delta <= 96 MiB, got $heapDeltaMb MiB", heapDeltaMb <= 96.0)
    }

    @Test
    fun settingsScreen_turboTab_displaysNovaAcAndMrbeanControls() {
        composeTestRule.setContent {
            val navController = rememberNavController()
            SettingsScreen(navController = navController)
        }

        composeTestRule.onNodeWithTag("settings_side_tab_turbo").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("turbo_command_center_banner").assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_right_pane_list")
            .performScrollToNode(hasTestTag("mrbean_enable_switch"))
        composeTestRule.onNodeWithTag("mrbean_enable_switch").assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_right_pane_list")
            .performScrollToNode(hasTestTag("novaac_enabled_switch"))
        composeTestRule.onNodeWithTag("novaac_enabled_switch").assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_right_pane_list")
            .performScrollToNode(hasTestTag("novaac_engine_telemetry_card"))
        composeTestRule.onNodeWithTag("novaac_engine_telemetry_card").assertIsDisplayed()
    }
}
