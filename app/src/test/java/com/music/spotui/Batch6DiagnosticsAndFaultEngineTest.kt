package com.music.spotui

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.metrolist.spotify.Spotify
import com.music.spotui.data.preferences.BackupPref
import com.music.spotui.data.preferences.FLOATER_OVERLAY_PREFS_NAME
import com.music.spotui.data.preferences.getUpdateRepoUrl
import com.music.spotui.data.preferences.resetFloaterGeometry
import com.music.spotui.data.preferences.setUpdateRepoUrl
import com.music.spotui.ui.screens.SpotifyLogin.adblock.AdvancedAdBlocker
import com.music.spotui.util.DevConsoleManager
import com.music.spotui.util.diagnostics.DiagnosticsExporter
import com.music.spotui.util.diagnostics.DiagnosticsTelemetryTracker
import com.music.spotui.util.diagnostics.FaultDetectionEngine
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = MyApplication::class)
class Batch6DiagnosticsAndFaultEngineTest {

    @After
    fun tearDown() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Spotify.clearRateLimitCooldowns()
        resetFloaterGeometry(ctx)
        BackupPref.setAutoBackupEnabled(ctx, false)
        setUpdateRepoUrl(ctx, "https://github.com/lfisher447-afk/SpotUi-Offical")
        DevConsoleManager.clearBookmarks()
        DevConsoleManager.setDeduplicateAdjacent(false)
        DevConsoleManager.clearFaults()
        File(ctx.cacheDir, "novaac_temp").deleteRecursively()
    }

    @Test
    fun spotifyRateLimitCooldown_tracksGlobalAndTopEndpointsAndResetsCleanly() {
        Spotify.clearRateLimitCooldowns()
        assertFalse(Spotify.isGlobalRateLimited())
        assertFalse(Spotify.isTopEndpointRateLimited())

        Spotify.recordRateLimitCooldown(retryAfterSec = 30L, isTopEndpoint = true)
        assertFalse(Spotify.isGlobalRateLimited())
        assertTrue(Spotify.isTopEndpointRateLimited())

        Spotify.recordRateLimitCooldown(retryAfterSec = 45L, isTopEndpoint = false)
        assertTrue(Spotify.isGlobalRateLimited())
        assertTrue(Spotify.isTopEndpointRateLimited())

        Spotify.clearRateLimitCooldowns()
        assertFalse(Spotify.isGlobalRateLimited())
        assertFalse(Spotify.isTopEndpointRateLimited())
    }

    @Test
    fun advancedAdBlocker_allowsAllSpotifyGoogleAndYouTubeAuthDomains() {
        val safeUrls = listOf(
            "https://accounts.spotify.com/en/login",
            "https://tospotify.com/redirect",
            "https://spotify.app.link/auth",
            "https://accounts.google.com/v3/signin",
            "https://oauth2.googleapis.com/token",
            "https://play.google.com/log",
            "https://music.youtube.com/",
            "https://youtubei.googleapis.com/youtubei/v1/browse",
            "https://fonts.gstatic.com/s/roboto.woff2",
            "https://gvt1.com/edgedl/release",
        )
        safeUrls.forEach { url ->
            assertTrue("Expected auth-safe allowlist for $url", AdvancedAdBlocker.isAuthSafeUrl(url))
        }
    }

    @Test
    fun faultDetectionEngine_detectsInjectedFaultsAcrossSubsystemsAndAppliesSafeAutoFixes() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        // 1. Create a 0-byte .novaac file and an orphaned .part file
        val tempDir = File(ctx.cacheDir, "novaac_temp").apply { mkdirs() }
        val zeroNova = File(tempDir, "broken_export.novaac").apply { writeBytes(ByteArray(0)) }
        val partFile = File(tempDir, "stalled.part").apply { writeBytes(ByteArray(64)) }

        // 2. Corrupt Floater & Bubble bounds for current orientation
        val isLand = ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val prefix = if (isLand) "landscape" else "portrait"
        ctx.getSharedPreferences(FLOATER_OVERLAY_PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt("${prefix}_x", 99_999)
            .putInt("${prefix}_y", 99_999)
            .putInt("game_trans_bubble_x", -500)
            .commit()

        // 3. Trigger Spotify 429 cooldown + Auto-backup without folder URI + malformed repo URL
        Spotify.recordRateLimitCooldown(retryAfterSec = 25L, isTopEndpoint = false)
        BackupPref.setAutoBackupEnabled(ctx, true)
        BackupPref.setDirectoryUri(ctx, null)
        setUpdateRepoUrl(ctx, "http://insecure-invalid.example/repo")

        val report = FaultDetectionEngine.runAudit(ctx, skipNetwork = true)
        assertTrue(report.totalRulesEvaluated >= 25)
        val detectedIds = report.faults.map { it.id }.toSet()
        assertTrue("Expected novaac_zero_byte_files in $detectedIds", "novaac_zero_byte_files" in detectedIds)
        assertTrue("Expected floater_out_of_bounds in $detectedIds", "floater_out_of_bounds" in detectedIds)
        assertTrue("Expected spotify_global_429 in $detectedIds", "spotify_global_429" in detectedIds)
        assertTrue("Expected backup_dir_missing in $detectedIds", "backup_dir_missing" in detectedIds)
        assertTrue("Expected updater_repo_invalid in $detectedIds", "updater_repo_invalid" in detectedIds)

        // Run automated safe repairs and verify all 5 faults resolve
        val repairResults = FaultDetectionEngine.runAllSafeFixes(ctx, report)
        assertTrue(repairResults.isNotEmpty())
        assertFalse(zeroNova.exists())
        assertFalse(partFile.exists())
        assertFalse(Spotify.isGlobalRateLimited())
        assertFalse(BackupPref.isAutoBackupEnabled(ctx))
        assertEquals("https://github.com/lfisher447-afk/SpotUi-Offical", getUpdateRepoUrl(ctx))

        val postFixReport = FaultDetectionEngine.runAudit(ctx, skipNetwork = true)
        val remainingIds = postFixReport.faults.map { it.id }.toSet()
        assertFalse("novaac_zero_byte_files" in remainingIds)
        assertFalse("floater_out_of_bounds" in remainingIds)
        assertFalse("spotify_global_429" in remainingIds)
        assertFalse("backup_dir_missing" in remainingIds)
        assertFalse("updater_repo_invalid" in remainingIds)
    }

    @Test
    fun devConsoleManager_bookmarksAndAdjacentDeduplicationWorkCorrectly() {
        DevConsoleManager.clearLogs()
        DevConsoleManager.logInfo("Auth", "Testing sp_dc=super_secret_token_999")
        DevConsoleManager.logWarning("Network", "Retry HTTP 503")
        DevConsoleManager.logWarning("Network", "Retry HTTP 503")
        DevConsoleManager.logWarning("Network", "Retry HTTP 503")

        val logs = DevConsoleManager.logs.value
        val latest = logs.last()
        DevConsoleManager.toggleBookmark(latest.id)
        assertTrue(latest.id in DevConsoleManager.bookmarkedIds.value)

        val folded = DevConsoleManager.foldAdjacentDuplicates(logs.takeLast(4))
        assertTrue(folded.any { it.repeatCount == 3 && it.entry.message == "Retry HTTP 503" })

        DevConsoleManager.toggleBookmark(latest.id)
        assertFalse(latest.id in DevConsoleManager.bookmarkedIds.value)
    }

    @Test
    fun diagnosticsExporter_producesValidRedactedJsonMarkdownAndCsv() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DiagnosticsTelemetryTracker.sampleNow(ctx)
        DevConsoleManager.logInfo(
            "Auth",
            "Loaded session sp_dc=topsecret_cookie_value&access_token=bearer_abc_123",
        )
        val audit = FaultDetectionEngine.runAudit(ctx, skipNetwork = true)

        val redactedJsonStr = DiagnosticsExporter.buildExport(
            context = ctx,
            format = DiagnosticsExporter.ExportFormat.JSON_REDACTED,
            faultAudit = audit,
        )
        val root = JSONObject(redactedJsonStr)
        assertEquals("spotui-diagnostics-v2", root.getString("schema"))
        assertTrue(root.getBoolean("redacted"))
        assertFalse(redactedJsonStr.contains("topsecret_cookie_value"))
        assertFalse(redactedJsonStr.contains("bearer_abc_123"))

        val markdown = DiagnosticsExporter.buildExport(
            context = ctx,
            format = DiagnosticsExporter.ExportFormat.MARKDOWN,
            faultAudit = audit,
        )
        assertTrue(markdown.contains("SpotUI Diagnostic Incident Report"))

        val csv = DiagnosticsExporter.buildExport(
            context = ctx,
            format = DiagnosticsExporter.ExportFormat.CSV_TELEMETRY,
            faultAudit = audit,
        )
        assertTrue(csv.startsWith("id,timestamp,category,level,thread,tag,message"))
    }
}
