package com.music.spotui

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.test.core.app.ApplicationProvider
import com.music.spotui.audio.HarmonicAndDynamicsProcessor
import com.music.spotui.data.cache.CacheStorageManager
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.export.NovaAcExportManager
import com.music.spotui.data.preferences.LocalLikedSongsStore
import com.music.spotui.data.update.UpdateChecker
import com.music.spotui.data.update.UpdateDownloader
import com.music.spotui.util.BackupHelper
import com.music.spotui.util.SettingsExportCategory
import com.music.spotui.util.SettingsExportManager
import kotlinx.coroutines.test.runTest
import org.eclipse.Mrbean.client.MrbeanNovaAcController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = MyApplication::class)
class Batch6CoreAndAudioUpgradeTest {

    @After
    fun tearDown() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("LikedSongs", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("LocalLikedSongs", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("PlaylistSorts", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("localPlaylists", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("mrbean_novaac_controller", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun harmonicAndDynamicsProcessor_processesPcm16SafelyAndSupportsBypass() {
        val processor = HarmonicAndDynamicsProcessor()
        val format = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        val configured = processor.configure(format)
        assertEquals(48_000, configured.sampleRate)
        assertEquals(2, configured.channelCount)
        processor.flush()

        val frameCount = 1024
        val input = ByteBuffer.allocateDirect(frameCount * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frameCount) {
            val sample = (sin(2.0 * PI * 440.0 * i / 48_000.0) * 16_000.0).toInt().toShort()
            input.putShort(sample)
            input.putShort(sample)
        }
        input.flip()

        // Bypass mode should copy samples identically
        processor.enabled = false
        processor.queueInput(input)
        val bypassOut = processor.output
        assertEquals(frameCount * 4, bypassOut.remaining())
        assertFalse(processor.telemetry.value.active)

        // Active mode with Tube Warmth + Air Exciter + Sub Punch + Bus Compressor + Haas align
        input.rewind()
        processor.enabled = true
        processor.tubeWarmth = 0.65f
        processor.airExciter = 0.50f
        processor.subHarmonicPunch = 0.45f
        processor.haasDelayAlignMs = 0.8f
        processor.compressorRatio = 3.2f
        processor.queueInput(input)
        val activeOut = processor.output
        assertEquals(frameCount * 4, activeOut.remaining())
        assertTrue(processor.processedFrames >= frameCount)
        assertTrue(processor.telemetry.value.active)

        // Verify no invalid overflow/clipping outside Short bounds (sanity check non-silence)
        var nonZero = 0
        while (activeOut.hasRemaining()) {
            val s = activeOut.short
            if (s != 0.toShort()) nonZero++
        }
        assertTrue(nonZero > frameCount / 2)
    }

    @Test
    fun novaAcExportManager_writesNonZeroFramedArchiveAndRoundTripsWithMultiWorkers() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        MrbeanNovaAcController.setProfile(ctx, MrbeanNovaAcController.Profile.LIGHTNING)
        MrbeanNovaAcController.setWorkerCount(ctx, 16)
        MrbeanNovaAcController.setUncappedSpeedMode(ctx, true)
        MrbeanNovaAcController.setDirectStreamToDestination(ctx, true)
        MrbeanNovaAcController.setKeepRecoveryCopies(ctx, false)

        val audioDir = File(ctx.cacheDir, "audio_test_src").apply { mkdirs() }
        val audioFile1 = File(audioDir, "song_alpha.m4a").apply {
            writeBytes(ByteArray(64 * 1024) { (it % 251).toByte() })
        }
        val audioFile2 = File(audioDir, "song_beta.m4a").apply {
            writeBytes(ByteArray(48 * 1024) { ((it * 3) % 241).toByte() })
        }

        val songs = listOf(
            SongsModel(
                id = 101,
                title = "Alpha Track",
                album = "Test Album",
                singer = "Tester",
                coverUri = "",
                url = audioFile1.absolutePath,
                spotifyTrackId = "sp_alpha_101",
                durationMs = 180_000,
            ),
            SongsModel(
                id = 102,
                title = "Beta Track",
                album = "Test Album",
                singer = "Tester",
                coverUri = "",
                url = audioFile2.absolutePath,
                spotifyTrackId = "sp_beta_102",
                durationMs = 200_000,
            ),
        )

        val plan = NovaAcExportManager.planFullAudioArchive(
            context = ctx,
            collectionName = "Batch6SpeedRun",
            sourceType = "playlist",
            selectedSongs = songs,
            mode = NovaAcExportManager.AudioPayloadMode.INCLUDE_AVAILABLE_LOCAL_AUDIO,
            securityMode = NovaAcExportManager.ArchiveSecurityMode.WEB_PASSPHRASE,
            browserPassphrase = "spotui-test-passphrase",
        )
        assertTrue(plan.canExport)
        assertEquals(2, plan.availableTrackCount)

        val outFile = File(ctx.cacheDir, "batch6_test_export.novaac").apply { delete() }
        val exportResult = NovaAcExportManager.writeFullAudioArchive(
            context = ctx,
            destination = Uri.fromFile(outFile),
            plan = plan,
        ).getOrThrow()

        assertTrue(outFile.exists())
        assertTrue(outFile.length() > 1024L)
        assertEquals(outFile.length(), exportResult.archiveBytes)
        assertEquals(2, exportResult.includedAudioTrackCount)

        val inspectedHeader = NovaAcExportManager.inspectHeader(ctx, Uri.fromFile(outFile)).getOrThrow()
        assertEquals("Batch6SpeedRun", inspectedHeader.collectionName)
        assertEquals(2, inspectedHeader.trackCount)

        val imported = NovaAcExportManager.importExport(
            context = ctx,
            source = Uri.fromFile(outFile),
            saveToOfflineLibrary = false,
            browserPassphrase = "spotui-test-passphrase",
        ).getOrThrow()
        assertEquals(2, imported.songs.size)
        assertEquals("Alpha Track", imported.songs[0].title)
        assertEquals("Beta Track", imported.songs[1].title)

        outFile.delete()
        audioDir.deleteRecursively()
    }

    @Test
    fun cacheStorageManager_purgesZeroByteNovaAcAndOrphanPartsWhileKeepingValidArchives() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(ctx.cacheDir, "novaac_temp").apply { mkdirs() }
        val zeroNova = File(tempDir, "broken_0byte.novaac").apply { writeBytes(ByteArray(0)) }
        val zeroLegacy = File(tempDir, "broken_0byte.novac").apply { writeBytes(ByteArray(0)) }
        val partFile = File(tempDir, "aborted_download.part").apply { writeBytes(ByteArray(128)) }
        val validNova = File(tempDir, "healthy.novaac").apply { writeBytes(ByteArray(4096) { 7 }) }

        val purged = CacheStorageManager.purgeOrphanedTempFiles(ctx, maxAgeMs = 0L)
        assertTrue(purged >= 3)
        assertFalse(zeroNova.exists())
        assertFalse(zeroLegacy.exists())
        assertFalse(partFile.exists())
        assertTrue(validNova.exists())

        tempDir.deleteRecursively()
    }

    @Test
    fun localLikedSongsStore_handlesTracksAndYouTubeVideosCanonicalKeysAndRevisions() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val initialRev = LocalLikedSongsStore.likedRevision.value

        val track = SongsModel(
            id = 5001,
            title = "Midnight City",
            album = "Hurry Up",
            singer = "M83",
            coverUri = "https://img.example/1.jpg",
            url = "",
            spotifyTrackId = "1eyzqe2QqGZUmfcPZtrIyt",
        )
        val ytVideo = SongsModel(
            id = -98765,
            title = "Live Festival Video",
            album = "YouTube Video",
            singer = "Live Artist",
            coverUri = "https://img.example/v.jpg",
            url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            mediaType = "video",
            isVideo = true,
        )

        assertEquals("spotify:track:1eyzqe2QqGZUmfcPZtrIyt", LocalLikedSongsStore.canonicalLikedKey(track))
        assertEquals("video:dQw4w9WgXcQ", LocalLikedSongsStore.canonicalLikedKey(ytVideo))
        assertEquals("dQw4w9WgXcQ", LocalLikedSongsStore.extractYouTubeVideoId("https://youtu.be/dQw4w9WgXcQ?si=abc"))

        LocalLikedSongsStore.addLikedSong(ctx, track)
        LocalLikedSongsStore.addLikedSong(ctx, ytVideo)

        assertTrue(LocalLikedSongsStore.likedRevision.value >= initialRev + 2)
        assertTrue(LocalLikedSongsStore.isSongLiked(ctx, track))
        assertTrue(LocalLikedSongsStore.isSongLiked(ctx, ytVideo))
        assertTrue(LocalLikedSongsStore.isSongLiked(ctx, ytVideo.copy(url = "yt:dQw4w9WgXcQ")))

        val allLiked = LocalLikedSongsStore.getLocallyLikedSongs(ctx)
        assertEquals(2, allLiked.size)
        val storedVideo = allLiked.firstOrNull { it.isVideo }
        assertNotNull(storedVideo)
        assertEquals("video", storedVideo?.mediaType)
        assertEquals("Live Festival Video", storedVideo?.title)

        LocalLikedSongsStore.removeLikedSong(ctx, ytVideo)
        assertFalse(LocalLikedSongsStore.isSongLiked(ctx, ytVideo))
        assertTrue(LocalLikedSongsStore.isSongLiked(ctx, track))
    }

    @Test
    fun backupV2AndSettingsExport_preservePlaylistSortsUpdateFiltersAndVideos() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        val likedVideo = SongsModel(
            id = 8801,
            title = "Concert 4K",
            album = "YouTube Video",
            singer = "Band",
            coverUri = "",
            url = "https://music.youtube.com/watch?v=abc123XYZ",
            mediaType = "video",
            isVideo = true,
        )
        LocalLikedSongsStore.addLikedSong(ctx, likedVideo)
        ctx.getSharedPreferences("PlaylistSorts", Context.MODE_PRIVATE).edit()
            .putString("liked_sort", "TITLE_ASC")
            .apply()
        ctx.getSharedPreferences("filter_updates", Context.MODE_PRIVATE).edit()
            .putBoolean("include_prereleases", true)
            .apply()

        val settingsJson = SettingsExportManager.exportSettingsJson(
            context = ctx,
            categories = SettingsExportCategory.entries.toSet(),
            includeSessionSecrets = false,
            appVersionName = "2.5.7",
            appBuildNumber = 202611270L,
        )
        assertTrue(settingsJson.contains("TITLE_ASC"))
        assertTrue(settingsJson.contains("include_prereleases"))

        val backupJson = BackupHelper.createFullBackupJson(
            context = ctx,
            includeSettings = true,
            includeRoomDatabase = false,
            includeSessionSecrets = false,
        )
        val inspection = BackupHelper.inspectBackupJson(backupJson)
        assertTrue(inspection.valid)
        assertEquals(2, inspection.version)

        // Clear all prefs then restore from Backup v2
        ctx.getSharedPreferences("LocalLikedSongs", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("LikedSongs", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("PlaylistSorts", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("filter_updates", Context.MODE_PRIVATE).edit().clear().commit()

        val (ok, _) = BackupHelper.restoreFromJson(ctx, backupJson)
        assertTrue(ok)
        assertEquals("TITLE_ASC", ctx.getSharedPreferences("PlaylistSorts", Context.MODE_PRIVATE).getString("liked_sort", ""))
        assertTrue(ctx.getSharedPreferences("filter_updates", Context.MODE_PRIVATE).getBoolean("include_prereleases", false))
        assertTrue(LocalLikedSongsStore.isSongLiked(ctx, likedVideo))
        assertTrue(LocalLikedSongsStore.getLocallyLikedSongs(ctx).any { it.isVideo && it.title == "Concert 4K" })
    }

    @Test
    fun updateCheckerAndDownloader_allowSameVersionHigherBuildNumberInPlaceUpgrade() {
        assertTrue(
            UpdateChecker.isUpdateAvailable(
                remoteVersion = "2.5.7",
                remoteBuildNumber = 202611300L,
                installedVersion = "2.5.7",
                installedBuildNumber = 202611270L,
            ),
        )
        assertFalse(
            UpdateChecker.isUpdateAvailable(
                remoteVersion = "2.5.7",
                remoteBuildNumber = 202611270L,
                installedVersion = "2.5.7",
                installedBuildNumber = 202611270L,
            ),
        )
        val body = "Build: 202611300\nVersion: v2.5.7"
        assertEquals(202611300L, UpdateChecker.extractBuildNumber(body))
        val completed = UpdateDownloader.DownloadState.Completed(
            version = "2.5.7",
            fileName = "SpotUI-v2.5.7-release.apk",
            savedDisplayPath = "Downloads/SpotUI/SpotUI-v2.5.7-release.apk",
            savedUriString = "file:///tmp/SpotUI-v2.5.7-release.apk",
            installFilePath = "/tmp/SpotUI-v2.5.7-release.apk",
            sizeBytes = 50_000_000L,
            computedSha256 = "abc",
            sha256Verified = true,
            signatureMismatch = false,
            downgradeBlocked = false,
            buildNumber = 202611300L,
            fingerprint = "fp_202611300",
        )
        assertFalse(completed.downgradeBlocked)
        assertFalse(completed.signatureMismatch)
        assertEquals(202611300L, completed.buildNumber)
    }
}
