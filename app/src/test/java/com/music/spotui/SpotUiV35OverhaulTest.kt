package com.music.spotui

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.test.core.app.ApplicationProvider
import com.music.spotui.audio.SpatialWideningAudioProcessor
import com.music.spotui.data.api.TranslationApi
import com.music.spotui.data.bridge.AxModulePackager
import com.music.spotui.data.preferences.Spatial8dMotionMode
import com.music.spotui.data.preferences.SpatialProfile
import com.music.spotui.data.youtube.YouTubeMusicSync
import com.music.spotui.translator.MultiEngineTranslationRouter
import com.music.spotui.util.DevConsoleManager
import com.music.spotui.util.DevConsoleManager.LogCategory
import org.eclipse.Mrbean.jetty.JettyMrbeanRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = MyApplication::class)
class SpotUiV35OverhaulTest {

    private fun buildStereoFloatPcm(frames: Int = 2048, sampleRate: Int = 48_000): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(frames * 2 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val l = (0.35f * sin(2.0 * PI * 440.0 * i / sampleRate)).toFloat()
            val r = (0.30f * sin(2.0 * PI * 660.0 * i / sampleRate)).toFloat()
            buf.putFloat(l)
            buf.putFloat(r)
        }
        buf.flip()
        return buf
    }

    @Test
    fun spatial8dMotionModesProcessStereoAndUpdateLiveAzimuth() {
        val proc = SpatialWideningAudioProcessor().apply {
            enabled = true
            width = 0.90f
            profile = SpatialProfile.IMMERSIVE
            roomDelayMs = 14f
            advanced8dEnabled = true
            advanced8dDepth = 1.0f
            orbitSpeedHz = 0.25f
            motionMode = Spatial8dMotionMode.ORBIT_360
        }
        proc.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        proc.flush()

        repeat(12) {
            proc.queueInput(buildStereoFloatPcm(frames = 2048))
            val out = proc.output
            assertTrue(out.remaining() >= 2048 * 2 * 4)
            while (out.hasRemaining()) {
                assertTrue(out.float.isFinite())
            }
        }
        val orbitAzimuth = SpatialWideningAudioProcessor.liveAzimuthDeg.value
        assertTrue("Expected non-zero azimuth after ORBIT_360 frames, got $orbitAzimuth", orbitAzimuth != 0f)

        proc.motionMode = Spatial8dMotionMode.PENDULUM_SWEEP
        repeat(8) {
            proc.queueInput(buildStereoFloatPcm(frames = 2048))
            val out = proc.output
            while (out.hasRemaining()) {
                assertTrue(out.float.isFinite())
            }
        }
        val pendulumAz = SpatialWideningAudioProcessor.liveAzimuthDeg.value
        assertTrue("Pendulum azimuth must stay bounded within [-95, 95], got $pendulumAz", abs(pendulumAz) <= 95f)

        proc.motionMode = Spatial8dMotionMode.HOLOGRAPHIC_STATIC
        proc.queueInput(buildStereoFloatPcm(frames = 2048))
        val staticOut = proc.output
        while (staticOut.hasRemaining()) {
            assertTrue(staticOut.float.isFinite())
        }
        assertEquals(0f, SpatialWideningAudioProcessor.liveAzimuthDeg.value, 0.01f)
    }

    @Test
    fun translatorRouterDecodesEntitiesFiltersWarningsAndInfersScripts() {
        assertEquals(
            "Enemy \"A\" & 'B' <left>",
            MultiEngineTranslationRouter.decodeHtmlEntities("Enemy &quot;A&quot; &amp; &#39;B&#x27; &lt;left&gt;"),
        )

        val warningOnlyJson = """{"responseStatus":200,"responseData":{"translatedText":"MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS"},"matches":[]}"""
        assertNull(MultiEngineTranslationRouter.parseMyMemoryJson(warningOnlyJson))

        val validMyMemoryJson = """{"responseStatus":200,"responseData":{"translatedText":"Watch out &amp; rush B"},"matches":[{"translation":"Watch out & rush B","quality":92}]}"""
        assertEquals("Watch out & rush B", MultiEngineTranslationRouter.parseMyMemoryJson(validMyMemoryJson))

        val gtxJson = """{"sentences":[{"trans":"Rush B &#39;now&#39;"}],"src":"es"}"""
        assertEquals("Rush B 'now'", MultiEngineTranslationRouter.parseGoogleGtxJson(gtxJson))

        assertEquals("ar", TranslationApi.inferScriptLanguageFallback("يمين بسرعة"))
        assertEquals("ru", TranslationApi.inferScriptLanguageFallback("выходи туда"))
        assertEquals("ja", TranslationApi.inferScriptLanguageFallback("助けて"))
        assertEquals("ko", TranslationApi.inferScriptLanguageFallback("도와줘"))
    }

    @Test
    fun youtubeMusicSyncExtractsPlaylistIdsCleanly() {
        assertEquals(
            "PL1234567890abcd",
            YouTubeMusicSync.extractPlaylistIdOrRaw("https://music.youtube.com/playlist?list=VLPL1234567890abcd"),
        )
        assertEquals(
            "OLAK5uy_k9x87654321",
            YouTubeMusicSync.extractPlaylistIdOrRaw("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=OLAK5uy_k9x87654321"),
        )
        assertEquals(
            "PLabcdef123456",
            YouTubeMusicSync.extractPlaylistIdOrRaw("PLabcdef123456"),
        )
        assertNull(YouTubeMusicSync.extractPlaylistIdOrRaw("   "))
        assertNull(YouTubeMusicSync.extractPlaylistIdOrRaw("not a playlist url"))
    }

    @Test
    fun devConsoleRedactsTokensAndFiltersAll12Categories() {
        assertEquals(12, LogCategory.entries.size)
        DevConsoleManager.logFoxygen("f0xygen bridge probe active on UID 2000")
        DevConsoleManager.logTranslator("Translated teammate callout via Relay :8766")
        DevConsoleManager.logMrbean("JettyMrbeanRuntime initialized 52 org/eclipse/jetty resources")
        DevConsoleManager.logPlaylistSync("Playlist sync retry succeeded")
        DevConsoleManager.logAuth("Cookie header Cookie: sp_dc=supersecretcookie1234567890; Bearer abcdef1234567890abcdef")

        val foxygenLogs = DevConsoleManager.buildFilteredLogText(LogCategory.FOXYGEN, maxEntries = 20)
        assertTrue(foxygenLogs.contains("UID 2000"))
        assertFalse(foxygenLogs.contains("Translated teammate callout"))

        val authLogs = DevConsoleManager.buildFilteredLogText(LogCategory.AUTH, maxEntries = 20)
        assertFalse("Sensitive sp_dc cookie must be redacted", authLogs.contains("supersecretcookie1234567890"))
        assertTrue(authLogs.contains("<redacted>"))
    }

    @Test
    fun axModuleAssetsNonRootCommandAndJettyResourcesPresent() {
        val cmd = AxModulePackager.buildNonRootAdbCommand()
        assertTrue(cmd.contains("nonroot_adb_setup.sh"))
        assertTrue(cmd.contains("com.foxygen.manager"))

        val context: Context = ApplicationProvider.getApplicationContext()
        val axFiles = context.assets.list("ax_module")?.toSet().orEmpty()
        assertTrue(axFiles.contains("module.prop"))
        assertTrue(axFiles.contains("service.sh"))
        assertTrue(axFiles.contains("action.sh"))
        assertTrue(axFiles.contains("bridge.dex"))

        val modFiles = context.assets.list("ax_module/modules")?.toSet().orEmpty()
        assertEquals(
            setOf(
                "env_detect.sh",
                "probe_audio.sh",
                "ipc_ctl.sh",
                "watchdog.sh",
                "export_logs.sh",
                "nonroot_adb_setup.sh",
            ),
            modFiles,
        )

        JettyMrbeanRuntime.ensureInitialized(context)
        val snap = JettyMrbeanRuntime.snapshot.value
        assertTrue("Expected initialized JettyMrbeanRuntime", snap.initialized)
        assertNotNull(JettyMrbeanRuntime.resolveMimeType("html"))
    }
}
