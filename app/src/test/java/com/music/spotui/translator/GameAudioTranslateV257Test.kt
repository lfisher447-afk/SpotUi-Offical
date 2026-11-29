package com.music.spotui.translator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class GameAudioTranslateV257Test {

    @Test
    fun isSpeechLikeFrame_distinguishesSilenceAndUltrasonicHissFromSpeechFormants() {
        val sampleRate = 16_000
        val count = 1024

        // Quiet silence should fail noise gate immediately
        val silence = ShortArray(count)
        val (silenceSpeech, silenceZcr) = GameVoiceTranslatorEngine.isSpeechLikeFrame(
            samples = silence,
            count = count,
            rms = 0.005f,
            noiseGateLevel = 0.02f,
        )
        assertFalse(silenceSpeech)
        assertEquals(0, silenceZcr)

        // ~600 Hz vocal fundamental / formant sine wave should be classified as speech-band
        val vocalSamples = ShortArray(count) { i ->
            (sin(2.0 * PI * 600.0 * i / sampleRate) * 14_000.0).toInt().toShort()
        }
        val (vocalSpeech, vocalZcr) = GameVoiceTranslatorEngine.isSpeechLikeFrame(
            samples = vocalSamples,
            count = count,
            rms = 0.30f,
            noiseGateLevel = 0.02f,
        )
        assertTrue("Expected ~600 Hz frame to be classified as speech (zcr=$vocalZcr)", vocalSpeech)
        assertTrue(vocalZcr in 500..700)

        // ~6.5 kHz high-frequency hiss at low voice energy should be rejected (outside speech ZCR band)
        val hissSamples = ShortArray(count) { i ->
            (sin(2.0 * PI * 6500.0 * i / sampleRate) * 3_000.0).toInt().toShort()
        }
        val (hissSpeech, hissZcr) = GameVoiceTranslatorEngine.isSpeechLikeFrame(
            samples = hissSamples,
            count = count,
            rms = 0.035f,
            noiseGateLevel = 0.02f,
        )
        assertFalse("Expected 6.5 kHz low-level hiss to be filtered (zcr=$hissZcr)", hissSpeech)
    }

    @Test
    fun lookupSmart_handlesAccentsAndMultiClauseCallouts() {
        // Accent-insensitive exact lookup
        val noAccent = GamingCalloutLexicon.lookupSmart("reviveme", "auto")
        assertNotNull(noAccent)
        assertEquals("es", noAccent?.detectedLangCode)
        assertEquals("Revive me", noAccent?.englishMeaning)

        // Multi-token tactical utterance phrase stitching
        val multi = GamingCalloutLexicon.lookupSmart("necesito municion, detras de nosotros!", "auto")
        assertNotNull(multi)
        assertEquals("es", multi?.detectedLangCode)
        assertTrue(multi!!.englishMeaning.contains("Need ammo"))
        assertTrue(multi.englishMeaning.contains("Behind us"))
    }
}
