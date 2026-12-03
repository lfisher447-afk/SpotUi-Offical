package com.music.spotui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.music.spotui.data.update.UpdateChecker
import com.music.spotui.data.update.UpdateDownloader
import com.music.spotui.data.update.UpdateDownloader.identityKey
import com.music.spotui.ui.screens.SpotifyLogin.module.AuthWebStudioEngine
import com.music.spotui.util.BackupHelper
import com.music.spotui.util.SettingsExportCategory
import com.music.spotui.util.SettingsExportManager
import kotlinx.coroutines.test.runTest
import org.eclipse.Mrbean.client.MrbeanNovaAcController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = MyApplication::class)
class SpotUiV257UpgradeTest {

    @Test
    fun updateChecker_triggersSameVersionHigherBuildNumberAndParsesBuildMetadata() {
        // Same version v2.5.7 but newer GitHub CI buildNumber must trigger update
        assertTrue(
            UpdateChecker.isUpdateAvailable(
                remoteVersion = "2.5.7",
                remoteBuildNumber = 202611280L,
                installedVersion = "2.5.7",
                installedBuildNumber = 202611270L,
            ),
        )
        // Same version with equal or lower buildNumber must NOT trigger update
        assertFalse(
            UpdateChecker.isUpdateAvailable(
                remoteVersion = "2.5.7",
                remoteBuildNumber = 202611270L,
                installedVersion = "2.5.7",
                installedBuildNumber = 202611270L,
            ),
        )
        assertFalse(
            UpdateChecker.isUpdateAvailable(
                remoteVersion = "2.5.7",
                remoteBuildNumber = 202611260L,
                installedVersion = "2.5.7",
                installedBuildNumber = 202611270L,
            ),
        )
        // Higher semantic version still triggers even without explicit buildNumber
        assertTrue(
            UpdateChecker.isUpdateAvailable(
                remoteVersion = "2.5.8",
                remoteBuildNumber = 0L,
                installedVersion = "2.5.7",
                installedBuildNumber = 202611270L,
            ),
        )

        val releaseBody = """
            ## Download & Integrity
            - **Build Number:** `202611295`
            - **APK:** `SpotUI-v2.5.7-release.apk`
        """.trimIndent()
        assertEquals(202611295L, UpdateChecker.extractBuildNumber(releaseBody))

        val stateA = UpdateDownloader.DownloadState.Downloading(
            version = "2.5.7",
            fileName = "a.apk",
            downloadedBytes = 10L,
            totalBytes = 100L,
            progressFraction = 0.1f,
            speedBytesPerSec = 100L,
            etaSeconds = 1L,
            buildNumber = 202611270L,
            fingerprint = "1001:t1:2.5.7:b202611270",
        )
        val stateB = stateA.copy(
            buildNumber = 202611280L,
            fingerprint = "1002:t2:2.5.7:b202611280",
        )
        assertNotEquals(stateA.identityKey(), stateB.identityKey())
    }

    @Test
    fun settingsExportManager_preservesAllTypedPreferencesRespectsSensitiveOptOutAndSelectiveImport() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        ctx.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE).edit()
            .putInt("crossfade_ms", 4200)
            .putBoolean("auto_play", true)
            .apply()

        ctx.getSharedPreferences("spotui_pro_audio_prefs", Context.MODE_PRIVATE).edit()
            .putFloat("bass_boost_db", 5.5f)
            .apply()

        ctx.getSharedPreferences("mrbean_novaac_controller", Context.MODE_PRIVATE).edit()
            .putInt("worker_count", 16)
            .putBoolean("uncapped_speed_mode", true)
            .apply()

        ctx.getSharedPreferences("spotify_session", Context.MODE_PRIVATE).edit()
            .putString("sp_dc", "secret_token_xyz")
            .apply()

        // Default export excludes SESSION_SECRETS
        val safeJson = SettingsExportManager.exportSettingsJson(
            context = ctx,
            categories = SettingsExportCategory.defaultExportCategories,
            includeSessionSecrets = false,
            appVersionName = "2.5.7",
            appBuildNumber = 202611270L,
        )
        val safeInspect = SettingsExportManager.inspectSettingsJson(safeJson)
        assertTrue(safeInspect.valid)
        assertTrue(safeInspect.totalKeys >= 4)
        assertFalse(safeInspect.categoryKeyCounts.containsKey(SettingsExportCategory.SESSION_SECRETS))
        assertFalse(safeJson.contains("secret_token_xyz"))

        // Mutate preferences before selective restore
        ctx.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE).edit()
            .putInt("crossfade_ms", 0)
            .putBoolean("auto_play", false)
            .apply()
        ctx.getSharedPreferences("mrbean_novaac_controller", Context.MODE_PRIVATE).edit()
            .putInt("worker_count", 2)
            .putBoolean("uncapped_speed_mode", false)
            .apply()

        // Restore ONLY TURBO_NOVAAC (leave AUDIO_DSP modified)
        val turboImport = SettingsExportManager.importSettingsJson(
            context = ctx,
            jsonString = safeJson,
            selectedCategories = setOf(SettingsExportCategory.TURBO_NOVAAC),
        )
        assertTrue(turboImport.success)
        assertEquals(16, ctx.getSharedPreferences("mrbean_novaac_controller", Context.MODE_PRIVATE).getInt("worker_count", 0))
        assertTrue(ctx.getSharedPreferences("mrbean_novaac_controller", Context.MODE_PRIVATE).getBoolean("uncapped_speed_mode", false))
        assertEquals(0, ctx.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE).getInt("crossfade_ms", -1))

        // Restore AUDIO_DSP and verify typed Float + Int + Boolean round-trip
        val audioImport = SettingsExportManager.importSettingsJson(
            context = ctx,
            jsonString = safeJson,
            selectedCategories = setOf(SettingsExportCategory.AUDIO_DSP),
        )
        assertTrue(audioImport.success)
        assertEquals(4200, ctx.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE).getInt("crossfade_ms", 0))
        assertTrue(ctx.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE).getBoolean("auto_play", false))
        assertEquals(5.5f, ctx.getSharedPreferences("spotui_pro_audio_prefs", Context.MODE_PRIVATE).getFloat("bass_boost_db", 0f), 0.001f)
    }

    @Test
    fun backupHelper_v2ExportsEverythingInspectsAndRestoresV1AndV2Backups() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        ctx.getSharedPreferences("FollowedArtists", Context.MODE_PRIVATE).edit()
            .putString("artist_1", "Daft Punk")
            .apply()
        ctx.getSharedPreferences("ListeningHistory", Context.MODE_PRIVATE).edit()
            .putString("entries", """[{"title":"Instant Crush","artist":"Daft Punk"}]""")
            .apply()
        ctx.getSharedPreferences("mrbean_novaac_controller", Context.MODE_PRIVATE).edit()
            .putInt("worker_count", 24)
            .apply()

        val v2Json = BackupHelper.createFullBackupJson(
            context = ctx,
            includeSettings = true,
            includeRoomDatabase = true,
            includeSessionSecrets = false,
        )
        val inspection = BackupHelper.inspectBackupJson(v2Json)
        assertTrue(inspection.valid)
        assertEquals(2, inspection.version)
        assertEquals(1, inspection.followedArtistsCount)
        assertEquals(1, inspection.historyCount)
        assertTrue(inspection.settingsKeyCount > 0)

        // Wipe prefs then restore from v2 snapshot
        ctx.getSharedPreferences("FollowedArtists", Context.MODE_PRIVATE).edit().clear().apply()
        ctx.getSharedPreferences("ListeningHistory", Context.MODE_PRIVATE).edit().clear().apply()
        ctx.getSharedPreferences("mrbean_novaac_controller", Context.MODE_PRIVATE).edit().clear().apply()

        val (restoredOk, _) = BackupHelper.restoreFromJson(ctx, v2Json)
        assertTrue(restoredOk)
        assertEquals("Daft Punk", ctx.getSharedPreferences("FollowedArtists", Context.MODE_PRIVATE).getString("artist_1", ""))
        assertTrue(ctx.getSharedPreferences("ListeningHistory", Context.MODE_PRIVATE).getString("entries", "")!!.contains("Instant Crush"))
        assertEquals(24, ctx.getSharedPreferences("mrbean_novaac_controller", Context.MODE_PRIVATE).getInt("worker_count", 0))

        // Verify v1 backward compatibility
        val v1Json = """
            {
              "app": "spotui",
              "version": 1,
              "type": "spotui_backup",
              "timestamp": 1700000000000,
              "data": {
                "likedSongs": ["track_legacy_1"],
                "settings": { "crossfadeMs": 2500 }
              }
            }
        """.trimIndent()
        val v1Inspect = BackupHelper.inspectBackupJson(v1Json)
        assertTrue(v1Inspect.valid)
        assertEquals(1, v1Inspect.version)
        assertEquals(1, v1Inspect.likedSongsCount)
        val (v1Ok, _) = BackupHelper.restoreFromJson(ctx, v1Json)
        assertTrue(v1Ok)
    }

    @Test
    fun mrbeanNovaAcController_supportsLightningProfileWorkersClampingAndUncappedMode() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        MrbeanNovaAcController.setProfile(ctx, MrbeanNovaAcController.Profile.LIGHTNING)
        MrbeanNovaAcController.setWorkerCount(ctx, 999)
        MrbeanNovaAcController.setUncappedSpeedMode(ctx, false)
        MrbeanNovaAcController.setSkipPostReadbackVerify(ctx, true)

        val snap = MrbeanNovaAcController.snapshot(ctx)
        assertEquals(MrbeanNovaAcController.Profile.LIGHTNING, snap.profile)
        assertEquals(MrbeanNovaAcController.MAX_WORKERS, snap.configuredWorkerCount)
        assertEquals(MrbeanNovaAcController.MAX_WORKERS, snap.effectiveWorkerCount)
        assertEquals(1 * 1024 * 1024, snap.archiveBufferBytes)
        assertEquals(1 * 1024 * 1024, snap.deliveryBufferBytes)
        assertEquals(1 * 1024 * 1024, snap.framePlaintextBytes)
        assertTrue(snap.zeroDeflateAudio)
        assertTrue(snap.skipPostReadbackVerify)

        // Switching to BALANCED without uncapped override scales back buffers, while uncapped overrides them
        MrbeanNovaAcController.setProfile(ctx, MrbeanNovaAcController.Profile.BALANCED)
        MrbeanNovaAcController.setUncappedSpeedMode(ctx, true)
        val uncappedSnap = MrbeanNovaAcController.snapshot(ctx)
        assertEquals(1 * 1024 * 1024, uncappedSnap.archiveBufferBytes)
        assertTrue(uncappedSnap.zeroDeflateAudio)

        // 0 = Auto computes bounded 2..4 worker pool size
        MrbeanNovaAcController.setWorkerCount(ctx, 0)
        val autoWorkers = MrbeanNovaAcController.effectiveWorkerCount(ctx)
        assertTrue(autoWorkers in 2..4)
    }

    @Test
    fun authWebStudioEngine_securityRulesStreamSnifferAndTerminalCommandsWork() {
        AuthWebStudioEngine.addWhitelistRule("studio-test.spotify.com")
        assertTrue(AuthWebStudioEngine.shouldAllowUrl("https://studio-test.spotify.com/authorize"))

        AuthWebStudioEngine.toggleBlocklistRule("blocked-tracker.example")
        assertFalse(AuthWebStudioEngine.shouldAllowUrl("https://cdn.blocked-tracker.example/pixel.js"))

        // Unblock restores access
        AuthWebStudioEngine.toggleBlocklistRule("blocked-tracker.example")
        assertTrue(AuthWebStudioEngine.shouldAllowUrl("https://cdn.blocked-tracker.example/pixel.js"))

        AuthWebStudioEngine.recordPageTiming("https://accounts.spotify.com/authorize", 420L)
        AuthWebStudioEngine.updateTabCount(3)
        assertEquals(3, AuthWebStudioEngine.state.value.activeTabCount)
        assertEquals(420L, AuthWebStudioEngine.state.value.lastLoadMs)

        AuthWebStudioEngine.runTerminalCommand("/status", "https://open.spotify.com", null)
        assertTrue(AuthWebStudioEngine.state.value.terminalLines.any { it.contains("Status: tabs=3") })
    }
}
