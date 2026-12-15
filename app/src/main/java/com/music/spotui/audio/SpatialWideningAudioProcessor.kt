package com.music.spotui.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.music.spotui.data.preferences.Spatial8dMotionMode
import com.music.spotui.data.preferences.SpatialProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * SpotUI 3D Holographic Binaural Soundstage & Selectable 8D Orbit Engine (v3.5).
 *
 * Delivers an unmistakable out-of-head 3D & 8D soundstage over headphones, Bluetooth earbuds,
 * and stereo speakers without hollowness, bass smear, or clipping:
 * 1. 2-Pole Cascaded Sub-Bass Mono Anchor keeps kick/sub punch tight and centered.
 * 2. Vivid Mid/Side Stage Expansion + Asymmetric Haas Micro-Delay widens the stereo horizon
 *    cleanly beyond the ears while protecting vocal focus.
 * 3. Tapped Early-Reflection Acoustic Matrix + 3-Stage Schroeder All-Pass Diffuser builds
 *    genuine physical room/hall/cinema envelopment.
 * 4. Outer-Ear Pinna HRTF Contours (+concha presence ~3.2 kHz / elevation notch ~7.6 kHz /
 *    rear-hemisphere notch ~6.4 kHz) externalize sound in front of and behind the listener.
 * 5. Selectable 8D Motion Engine ([motionMode], [orbitSpeedHz], [advanced8dDepth]):
 *    - [Spatial8dMotionMode.ORBIT_360]: Full 360° circular Woodworth ITD (0..0.68ms) + ILD
 *      contralateral head-shadow LP sweep + front/rear Pinna crossfade.
 *    - [Spatial8dMotionMode.PENDULUM_SWEEP]: Wide L <-> Center <-> R front-stage sweep.
 *    - [Spatial8dMotionMode.HOLOGRAPHIC_STATIC]: Zero-orbit stationary 8D binaural dome.
 */
@UnstableApi
class SpatialWideningAudioProcessor : BaseAudioProcessor() {
    companion object {
        private val _liveAzimuthDeg = MutableStateFlow(0f)
        val liveAzimuthDeg: StateFlow<Float> = _liveAzimuthDeg.asStateFlow()

        private val _liveMotionMode = MutableStateFlow(Spatial8dMotionMode.ORBIT_360)
        val liveMotionMode: StateFlow<Spatial8dMotionMode> = _liveMotionMode.asStateFlow()
    }

    @Volatile var enabled: Boolean = false
    @Volatile var width: Float = 0f
    @Volatile var profile: SpatialProfile = SpatialProfile.IMMERSIVE
    @Volatile var monoMix: Boolean = false
    @Volatile var balance: Float = 0f
    @Volatile var headphoneCrossfeed: Boolean = false
    @Volatile var autoHeadphoneHrtf: Boolean = false
    @Volatile var roomDelayMs: Float = 12f
    @Volatile var advanced8dEnabled: Boolean = false
    @Volatile var advanced8dDepth: Float = 0.85f
    @Volatile var motionMode: Spatial8dMotionMode = Spatial8dMotionMode.ORBIT_360
    @Volatile var orbitSpeedHz: Float = 0.18f
    @Volatile var elevationDepth: Float = 0.70f
    @Volatile var correlationGuard: Boolean = true
    @Volatile var azimuthSpread: Float = 1.0f
    @Volatile var reflectionDensity: Float = 1.0f
    @Volatile var airShimmer: Float = 0.45f
    @Volatile var subBassCrossoverHz: Float = 110f
    @Volatile var frontRearBalance: Float = 0.55f

    @Volatile var activeDescription: String = "Bypassed"
        private set
    @Volatile var spatialModeLabel: String = "Bypassed"
        private set
    @Volatile var processedFrames: Long = 0L
        private set
    @Volatile var currentCorrelation: Float = 1f
        private set
    @Volatile var currentAzimuthDeg: Float = 0f
        private set

    private var sampleRate = 48_000
    private var channelCount = 0
    private var encoding = C.ENCODING_INVALID

    // Circular stereo delay buffers (~42ms+ at up to 192kHz -> 8192 samples power-of-two)
    private val bufMask = 8191
    private val delayL = FloatArray(bufMask + 1)
    private val delayR = FloatArray(bufMask + 1)
    private val reflectBufL = FloatArray(bufMask + 1)
    private val reflectBufR = FloatArray(bufMask + 1)
    private var writePos = 0

    // 3-Stage Cascaded Schroeder All-Pass Decorrelator Tanks (pre-allocated, zero GC)
    private val apMask1 = 1023
    private val apMask2 = 2047
    private val apMask3 = 4095
    private val apL1 = FloatArray(apMask1 + 1)
    private val apR1 = FloatArray(apMask1 + 1)
    private val apL2 = FloatArray(apMask2 + 1)
    private val apR2 = FloatArray(apMask2 + 1)
    private val apL3 = FloatArray(apMask3 + 1)
    private val apR3 = FloatArray(apMask3 + 1)
    private var apPos1 = 0
    private var apPos2 = 0
    private var apPos3 = 0

    // 2-pole cascaded sub-110 Hz mono-bass anchor + air absorption LP
    private var bassLp1L = 0f
    private var bassLp2L = 0f
    private var bassLp1R = 0f
    private var bassLp2R = 0f
    private var airLpL = 0f
    private var airLpR = 0f

    // Biquad head-shadow (contralateral ILD low-pass), front outer-ear Pinna, & rear-hemisphere notch
    private val shadowFilterL = ScalarBiquad()
    private val shadowFilterR = ScalarBiquad()
    private val pinnaPeakL = ScalarBiquad()
    private val pinnaPeakR = ScalarBiquad()
    private val pinnaNotchL = ScalarBiquad()
    private val pinnaNotchR = ScalarBiquad()
    private val rearPinnaNotchL = ScalarBiquad()
    private val rearPinnaNotchR = ScalarBiquad()

    // Dedicated Woodworth ITD fractional orbit ring buffers (~2.6ms..10ms @ up to 192kHz)
    private val orbitMask = 511
    private val orbitBufL = FloatArray(orbitMask + 1)
    private val orbitBufR = FloatArray(orbitMask + 1)
    private var orbitWritePos = 0

    // Real-time stereo correlation estimator
    private var corrLR = 0f
    private var corrPower = 1e-6f

    // 8D Orbit LFO & live azimuth telemetry state
    private var orbitPhase = 0.0
    private var telemetryEmitCounter = 0
    private var lastFilterSampleRate = 0
    private var lastFilterProfile: SpatialProfile? = null
    private var lastFilterElevation = -1f

    // Smooth control gain ramps (~6ms) eliminating clicks/zipper noise
    private var smoothedMix = 0f
    private var smoothedWidth = 0f
    private var smoothedCrossfeed = 0f
    private var smoothedBalance = 0f
    private var smoothedAdvanced8d = 0f
    private var smoothedElevation = 0.70f
    private var smoothedHeadphoneMode = 1f

    fun telemetrySummary(): String {
        val srKhz = if (sampleRate > 0) "${sampleRate / 1000}kHz" else "--"
        val encLabel = when (encoding) {
            C.ENCODING_PCM_16BIT -> "16-bit"
            C.ENCODING_PCM_24BIT -> "24-bit"
            C.ENCODING_PCM_32BIT -> "32-bit"
            C.ENCODING_PCM_FLOAT -> "Float32"
            else -> "Idle"
        }
        val corrStr = if (enabled && !monoMix) " · corr ${String.format("%.2f", currentCorrelation)}" else ""
        return "$activeDescription · $srKhz $encLabel$corrStr · ${processedFrames / 1000}k frames"
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_24BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_32BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!supported) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate.coerceIn(8000, 192000)
        channelCount = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        forceUpdateStaticBiquads()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return

        val explicitHrtf = headphoneCrossfeed
        val targetActive = channelCount == 2 && (enabled || monoMix || explicitHrtf || abs(balance) > 0.001f)
        val stillRamping = channelCount == 2 && (smoothedMix > 0.002f || smoothedCrossfeed > 0.002f || abs(smoothedBalance) > 0.002f)

        if (!targetActive && !stillRamping) {
            spatialModeLabel = "Bypassed"
            activeDescription = if (channelCount == 2) "Stereo bypass" else "Bypass: ${channelCount}-channel source"
            val output = replaceOutputBuffer(bytes)
            copyBuffer(inputBuffer, output, bytes)
            output.flip()
            return
        }

        if (sampleRate != lastFilterSampleRate || profile != lastFilterProfile || abs(elevationDepth - lastFilterElevation) > 0.01f) {
            forceUpdateStaticBiquads()
        }

        val isHeadphoneTarget = autoHeadphoneHrtf || headphoneCrossfeed || profile == SpatialProfile.BINAURAL_HEADPHONES
        val activeMotion = motionMode
        _liveMotionMode.value = activeMotion
        spatialModeLabel = when {
            monoMix -> "Mono Mix"
            enabled && advanced8dEnabled && isHeadphoneTarget -> "8D ${activeMotion.shortLabel} (HRTF)"
            enabled && advanced8dEnabled -> "8D ${activeMotion.shortLabel} (Speaker)"
            enabled && isHeadphoneTarget -> "Headphone Binaural 3D"
            enabled -> "Speaker 3D Soundstage"
            headphoneCrossfeed -> "HRTF Crossfeed"
            else -> "Stereo Balance"
        }

        activeDescription = buildString {
            when {
                monoMix -> append("Mono mix")
                enabled -> {
                    val label = if (profile.label.contains("3D", ignoreCase = true)) profile.label else "${profile.label} 3D"
                    append("$label (${(width.coerceIn(0f, 1f) * 100).roundToInt()}%)")
                    append(if (isHeadphoneTarget) " · Headphones HRTF" else " · Speaker Stage")
                    if (advanced8dEnabled) append(" · 8D ${activeMotion.shortLabel}")
                }
                headphoneCrossfeed -> append("HRTF Crossfeed")
                else -> append("Stereo balance")
            }
            if (headphoneCrossfeed && enabled) append(" · Crossfeed")
            if (abs(balance) > 0.001f) {
                append(if (balance > 0f) " · R ${(balance * 100).roundToInt()}%" else " · L ${(-balance * 100).roundToInt()}%")
            }
        }

        val targetMix = if (enabled && !monoMix) 1f else 0f
        val targetWidth = width.coerceIn(0f, 1f)
        // Crossfeed only narrows/blends when explicitly toggled (or gently as natural Binaural headphone anchor)
        val targetCf = when {
            monoMix -> 0f
            headphoneCrossfeed -> 1f
            enabled && isHeadphoneTarget && profile == SpatialProfile.BINAURAL_HEADPHONES -> 0.35f
            else -> 0f
        }
        val targetBal = balance.coerceIn(-1f, 1f)
        val targetAdvanced8d = if (enabled && !monoMix && advanced8dEnabled) advanced8dDepth.coerceIn(0.25f, 1.50f) else 0f
        val targetElev = elevationDepth.coerceIn(0f, 1f)
        val targetHpMode = if (isHeadphoneTarget) 1f else 0f

        inputBuffer.order(ByteOrder.nativeOrder())
        val output = replaceOutputBuffer(bytes).order(ByteOrder.nativeOrder())
        when (encoding) {
            C.ENCODING_PCM_FLOAT -> processFloat(inputBuffer, output, targetMix, targetWidth, targetCf, targetBal, targetAdvanced8d, targetElev, targetHpMode)
            C.ENCODING_PCM_16BIT -> processPcm16(inputBuffer, output, targetMix, targetWidth, targetCf, targetBal, targetAdvanced8d, targetElev, targetHpMode)
            C.ENCODING_PCM_24BIT -> processPcm24(inputBuffer, output, targetMix, targetWidth, targetCf, targetBal, targetAdvanced8d, targetElev, targetHpMode)
            C.ENCODING_PCM_32BIT -> processPcm32(inputBuffer, output, targetMix, targetWidth, targetCf, targetBal, targetAdvanced8d, targetElev, targetHpMode)
            else -> copyBuffer(inputBuffer, output, bytes)
        }
        output.flip()
    }

    private fun processFloat(
        input: ByteBuffer,
        output: ByteBuffer,
        targetMix: Float,
        targetWidth: Float,
        targetCf: Float,
        targetBal: Float,
        targetOrbit: Float,
        targetElev: Float,
        targetHpMode: Float,
    ) {
        while (input.remaining() >= 8) {
            val (left, right) = transform(input.float, input.float, targetMix, targetWidth, targetCf, targetBal, targetOrbit, targetElev, targetHpMode)
            output.putFloat(left)
            output.putFloat(right)
            processedFrames++
        }
    }

    private fun processPcm16(
        input: ByteBuffer,
        output: ByteBuffer,
        targetMix: Float,
        targetWidth: Float,
        targetCf: Float,
        targetBal: Float,
        targetOrbit: Float,
        targetElev: Float,
        targetHpMode: Float,
    ) {
        while (input.remaining() >= 4) {
            val left = input.short.toFloat() / Short.MAX_VALUE
            val right = input.short.toFloat() / Short.MAX_VALUE
            val (outLeft, outRight) = transform(left, right, targetMix, targetWidth, targetCf, targetBal, targetOrbit, targetElev, targetHpMode)
            output.putShort(toPcm16(outLeft))
            output.putShort(toPcm16(outRight))
            processedFrames++
        }
    }

    private fun processPcm24(
        input: ByteBuffer,
        output: ByteBuffer,
        targetMix: Float,
        targetWidth: Float,
        targetCf: Float,
        targetBal: Float,
        targetOrbit: Float,
        targetElev: Float,
        targetHpMode: Float,
    ) {
        while (input.remaining() >= 6) {
            val left = readPcm24(input)
            val right = readPcm24(input)
            val (outLeft, outRight) = transform(left, right, targetMix, targetWidth, targetCf, targetBal, targetOrbit, targetElev, targetHpMode)
            writePcm24(output, outLeft)
            writePcm24(output, outRight)
            processedFrames++
        }
    }

    private fun processPcm32(
        input: ByteBuffer,
        output: ByteBuffer,
        targetMix: Float,
        targetWidth: Float,
        targetCf: Float,
        targetBal: Float,
        targetOrbit: Float,
        targetElev: Float,
        targetHpMode: Float,
    ) {
        while (input.remaining() >= 8) {
            val left = (input.int.toDouble() / 2147483647.0).toFloat()
            val right = (input.int.toDouble() / 2147483647.0).toFloat()
            val (outLeft, outRight) = transform(left, right, targetMix, targetWidth, targetCf, targetBal, targetOrbit, targetElev, targetHpMode)
            output.putInt((outLeft.coerceIn(-1f, 1f).toDouble() * 2147483647.0).roundToInt())
            output.putInt((outRight.coerceIn(-1f, 1f).toDouble() * 2147483647.0).roundToInt())
            processedFrames++
        }
    }

    private fun readPcm24(buf: ByteBuffer): Float {
        val b0 = buf.get().toInt() and 0xFF
        val b1 = buf.get().toInt() and 0xFF
        val b2 = buf.get().toInt()
        val raw = b0 or (b1 shl 8) or (b2 shl 16)
        return raw.toFloat() / 8388607f
    }

    private fun writePcm24(buf: ByteBuffer, sample: Float) {
        val q = (sample.coerceIn(-1f, 1f) * 8388607f).roundToInt().coerceIn(-8388608, 8388607)
        buf.put((q and 0xFF).toByte())
        buf.put(((q ushr 8) and 0xFF).toByte())
        buf.put(((q ushr 16) and 0xFF).toByte())
    }

    private fun readDelayInterp(buffer: FloatArray, delaySamples: Float): Float {
        val d = delaySamples.coerceIn(0f, (bufMask - 2).toFloat())
        val i0 = d.toInt()
        val frac = d - i0
        val idx0 = (writePos - i0) and bufMask
        val idx1 = (writePos - i0 - 1) and bufMask
        val s0 = buffer[idx0]
        val s1 = buffer[idx1]
        return s0 + (s1 - s0) * frac
    }

    private fun readOrbitInterp(buffer: FloatArray, delaySamples: Float): Float {
        val d = delaySamples.coerceIn(0f, (orbitMask - 2).toFloat())
        val i0 = d.toInt()
        val frac = d - i0
        val idx0 = (orbitWritePos - i0) and orbitMask
        val idx1 = (orbitWritePos - i0 - 1) and orbitMask
        val s0 = buffer[idx0]
        val s1 = buffer[idx1]
        return s0 + (s1 - s0) * frac
    }

    private fun transform(
        rawLeft: Float,
        rawRight: Float,
        targetMix: Float,
        targetWidth: Float,
        targetCf: Float,
        targetBal: Float,
        targetAdvanced8d: Float,
        targetElev: Float,
        targetHpMode: Float,
    ): Pair<Float, Float> {
        val left = if (rawLeft.isFinite()) rawLeft.coerceIn(-2f, 2f) else 0f
        val right = if (rawRight.isFinite()) rawRight.coerceIn(-2f, 2f) else 0f

        val sr = sampleRate.toFloat().coerceAtLeast(8000f)
        val ctrlAlpha = (280f / sr).coerceIn(0.002f, 0.06f)
        smoothedMix += (targetMix - smoothedMix) * ctrlAlpha
        smoothedWidth += (targetWidth - smoothedWidth) * ctrlAlpha
        smoothedCrossfeed += (targetCf - smoothedCrossfeed) * ctrlAlpha
        smoothedBalance += (targetBal - smoothedBalance) * ctrlAlpha
        smoothedAdvanced8d += (targetAdvanced8d - smoothedAdvanced8d) * ctrlAlpha
        smoothedElevation += (targetElev - smoothedElevation) * ctrlAlpha
        smoothedHeadphoneMode += (targetHpMode - smoothedHeadphoneMode) * ctrlAlpha

        // Real-time stereo correlation tracker (~25ms window)
        val corrAlpha = (250f / sr).coerceIn(0.001f, 0.04f)
        corrLR += ((left * right) - corrLR) * corrAlpha
        corrPower += (((left * left + right * right) * 0.5f) - corrPower) * corrAlpha
        val instantCorr = (corrLR / (corrPower + 1e-6f)).coerceIn(-1f, 1f)
        currentCorrelation = instantCorr

        delayL[writePos] = left
        delayR[writePos] = right

        // 2-pole cascaded configurable mono-bass anchor + air absorption LP
        val bassHz = subBassCrossoverHz.coerceIn(75f, 160f).toDouble()
        val bassAlpha = ((2.0 * PI * bassHz) / sr).toFloat().coerceIn(0.002f, 0.22f)
        val airAlpha = (14500f / sr).coerceIn(0.08f, 0.65f)
        bassLp1L += (left - bassLp1L) * bassAlpha
        bassLp2L += (bassLp1L - bassLp2L) * bassAlpha
        bassLp1R += (right - bassLp1R) * bassAlpha
        bassLp2R += (bassLp1R - bassLp2R) * bassAlpha

        val shadowL = shadowFilterL.process(left)
        val shadowR = shadowFilterR.process(right)

        var l: Float
        var r: Float
        if (monoMix) {
            val mono = (left + right) * 0.5f
            l = mono
            r = mono
        } else {
            l = left
            r = right
            if (smoothedMix > 0.0005f) {
                val hpFactor = smoothedHeadphoneMode.coerceIn(0f, 1f)
                val speakerSafetyScale = 0.84f + 0.16f * hpFactor
                val widthCurve = (0.42f + 0.58f * smoothedWidth) * smoothedMix
                val baseIntensity = (widthCurve * profileMultiplier(profile) * speakerSafetyScale).coerceIn(0f, 1.75f)
                // Tighter correlation floor on loudspeakers (+0.02) vs headphones (-0.18) to prevent phase cancellation
                val corrThreshold = -0.18f + 0.20f * (1f - hpFactor)
                val corrFactor = if (correlationGuard && instantCorr < corrThreshold) {
                    (1f + (instantCorr - corrThreshold) * (0.60f + 0.25f * (1f - hpFactor))).coerceIn(0.42f, 1f)
                } else {
                    1f
                }
                val intensity = (baseIntensity * corrFactor).coerceIn(0f, 1.75f)

                val mid = (left + right) * 0.5f
                val side = (left - right) * 0.5f
                val lowMono = (bassLp2L + bassLp2R) * 0.5f
                val lowSide = (bassLp2L - bassLp2R) * 0.5f
                val sideHigh = side - lowSide

                // 1. Vivid M/S stage expansion + Haas stereo micro-delay
                val haasMs = profileHaasMs(profile) * (0.42f + 0.58f * smoothedWidth)
                val haasDelaySamples = ((haasMs / 1000f) * sr).coerceIn(1f, 280f)
                val delayedHighR = readDelayInterp(delayR, haasDelaySamples) - lowMono
                val delayedHighL = readDelayInterp(delayL, haasDelaySamples * 1.18f) - lowMono
                val haasInject = (0.34f * intensity * (0.48f + 0.52f * hpFactor)).coerceIn(0f, 0.48f)

                val expandedSide = side + sideHigh * (intensity * 1.74f)
                val centerFocusBoost = profileCenterFocus(profile) * intensity.coerceAtMost(1f)

                var stageL = mid * (1f + centerFocusBoost * 0.10f) + expandedSide +
                    (lowMono - bassLp2L) * 0.58f * intensity - delayedHighR * haasInject
                var stageR = mid * (1f + centerFocusBoost * 0.10f) - expandedSide +
                    (lowMono - bassLp2R) * 0.58f * intensity - delayedHighL * haasInject

                // Write clean high-passed stage into early-reflection ring buffer
                val reflInL = stageL - lowMono
                val reflInR = stageR - lowMono
                reflectBufL[writePos] = reflInL
                reflectBufR[writePos] = reflInR

                // 2. Audible Early Reflections + 3-Stage Schroeder Diffuser Tank
                val srScale = sr / 48000f
                val roomScale = (roomDelayMs / 12f).coerceIn(0.35f, 2.5f) * profileRoomFactor(profile)
                val tap1L = readDelayInterp(reflectBufL, 336f * srScale * roomScale)
                val tap1R = readDelayInterp(reflectBufR, 408f * srScale * roomScale)
                val tap2L = readDelayInterp(reflectBufR, 624f * srScale * roomScale)
                val tap2R = readDelayInterp(reflectBufL, 744f * srScale * roomScale)
                val tap3L = readDelayInterp(reflectBufL, 1008f * srScale * roomScale)
                val tap3R = readDelayInterp(reflectBufR, 1176f * srScale * roomScale)

                val earlyL = tap1L * 0.46f + tap2L * 0.34f + tap3L * 0.20f
                val earlyR = tap1R * 0.46f + tap2R * 0.34f + tap3R * 0.20f

                val dL1 = (149f * srScale * roomScale).roundToInt().coerceIn(19, apMask1 - 2)
                val dR1 = (173f * srScale * roomScale).roundToInt().coerceIn(23, apMask1 - 2)
                val dL2 = (313f * srScale * roomScale).roundToInt().coerceIn(41, apMask2 - 2)
                val dR2 = (349f * srScale * roomScale).roundToInt().coerceIn(47, apMask2 - 2)
                val dL3 = (541f * srScale * roomScale).roundToInt().coerceIn(71, apMask3 - 2)
                val dR3 = (593f * srScale * roomScale).roundToInt().coerceIn(79, apMask3 - 2)

                val apOutL1 = stepAllPass(apL1, apMask1, apPos1, dL1, earlyL, 0.54f)
                val apOutR1 = stepAllPass(apR1, apMask1, apPos1, dR1, earlyR, 0.54f)
                val apOutL2 = stepAllPass(apL2, apMask2, apPos2, dL2, apOutL1, 0.48f)
                val apOutR2 = stepAllPass(apR2, apMask2, apPos2, dR2, apOutR1, 0.48f)
                val apOutL3 = stepAllPass(apL3, apMask3, apPos3, dL3, apOutL2, 0.42f)
                val apOutR3 = stepAllPass(apR3, apMask3, apPos3, dR3, apOutR2, 0.42f)

                airLpL += ((apOutL3 * 0.58f + earlyL * 0.42f) - airLpL) * airAlpha
                airLpR += ((apOutR3 * 0.58f + earlyR * 0.42f) - airLpR) * airAlpha

                val wetRoom = (profileReflectionAmount(profile) * reflectionDensity.coerceIn(0.2f, 1.5f) *
                    (0.48f + 0.78f * smoothedElevation) * intensity * (0.76f + 0.24f * hpFactor)).coerceIn(0f, 0.74f)
                stageL = stageL * (1f - wetRoom * 0.14f) + (airLpL * 0.76f + airLpR * 0.24f) * wetRoom
                stageR = stageR * (1f - wetRoom * 0.14f) + (airLpR * 0.76f + airLpL * 0.24f) * wetRoom

                // 3. Outer-ear Pinna HRTF contour (full pinna notch only on headphones; speakers keep natural room pinna)
                val conchaL = pinnaPeakL.process(stageL)
                val conchaR = pinnaPeakR.process(stageR)
                val fullPinnaL = pinnaNotchL.process(conchaL)
                val fullPinnaR = pinnaNotchR.process(conchaR)
                val rearPinnaL = rearPinnaNotchL.process(conchaL)
                val rearPinnaR = rearPinnaNotchR.process(conchaR)

                val pinnaMix = (smoothedElevation * (0.65f + 0.35f * smoothedMix)).coerceIn(0f, 1f)
                if (pinnaMix > 0.02f) {
                    val hpTargetL = fullPinnaL * hpFactor + conchaL * (1f - hpFactor) * 0.65f + stageL * (1f - hpFactor) * 0.35f
                    val hpTargetR = fullPinnaR * hpFactor + conchaR * (1f - hpFactor) * 0.65f + stageR * (1f - hpFactor) * 0.35f
                    stageL += (hpTargetL - stageL) * pinnaMix * 0.92f
                    stageR += (hpTargetR - stageR) * pinnaMix * 0.92f
                }

                // 4. Selectable 8D Engine: 360° Smooth Orbit, Pendulum Sweep, or Holographic Static
                if (smoothedAdvanced8d > 0.002f) {
                    val spread = azimuthSpread.coerceIn(0.4f, 1.5f)
                    val shimmer = airShimmer.coerceIn(0f, 1f)
                    val frontBias = frontRearBalance.coerceIn(0f, 1f)
                    val rearWeight = (1.15f - frontBias * 0.75f).coerceIn(0.35f, 1.15f)
                    val holoDepth = (smoothedAdvanced8d * corrFactor * (0.62f + 0.38f * smoothedWidth)).coerceIn(0f, 1.45f)

                    val highStageL = stageL - lowMono
                    val highStageR = stageR - lowMono
                    orbitBufL[orbitWritePos] = highStageL
                    orbitBufR[orbitWritePos] = highStageR

                    val activeMode = motionMode
                    if (activeMode != Spatial8dMotionMode.HOLOGRAPHIC_STATIC) {
                        orbitPhase = (orbitPhase + (orbitSpeedHz.coerceIn(0.06f, 0.45f) / sr)) % 1.0
                    }

                    val thetaRad = when (activeMode) {
                        Spatial8dMotionMode.ORBIT_360 -> orbitPhase * 2.0 * PI
                        Spatial8dMotionMode.PENDULUM_SWEEP -> sin(orbitPhase * 2.0 * PI) * (PI * 0.48)
                        Spatial8dMotionMode.HOLOGRAPHIC_STATIC -> 0.0
                    }
                    val azimuthDeg = ((thetaRad * 180.0 / PI).toFloat()).let { d ->
                        val norm = ((d % 360f) + 360f) % 360f
                        if (norm > 180f) norm - 360f else norm
                    }
                    currentAzimuthDeg = azimuthDeg
                    telemetryEmitCounter++
                    val emitStride = (sampleRate / 20).coerceAtLeast(1024)
                    if (telemetryEmitCounter >= emitStride) {
                        telemetryEmitCounter = 0
                        _liveAzimuthDeg.value = azimuthDeg
                    }

                    val stMid = (stageL + stageR) * 0.5f
                    val stSide = (stageL - stageR) * 0.5f
                    val stHighMid = stMid - lowMono
                    val stHighSide = stSide - (bassLp2L - bassLp2R) * 0.25f

                    if (activeMode == Spatial8dMotionMode.HOLOGRAPHIC_STATIC) {
                        // Stationary holographic 8D dome (zero dizzying orbit)
                        val microItdL = readDelayInterp(reflectBufL, (0.00038f * spread * sr).coerceIn(2f, 128f))
                        val microItdR = readDelayInterp(reflectBufR, (0.00054f * spread * sr).coerceIn(3f, 160f))
                        val reflGain = (0.28f * holoDepth * reflectionDensity.coerceIn(0.2f, 1.5f)).coerceAtMost(0.44f)
                        val surroundDiffL = (airLpL * 0.64f - airLpR * 0.36f) * reflGain
                        val surroundDiffR = (airLpR * 0.64f - airLpL * 0.36f) * reflGain
                        val rearShadowL = (rearPinnaL - stMid) * (0.18f * rearWeight * hpFactor * holoDepth)
                        val rearShadowR = (rearPinnaR - stMid) * (0.18f * rearWeight * hpFactor * holoDepth)
                        val vocalFocusGain = 1f + (0.07f * (0.5f + 0.5f * frontBias) * holoDepth).coerceAtMost(0.11f)
                        val wideSideArc = tanh((stHighSide * (1f + 0.55f * spread * holoDepth)).toDouble()).toFloat()
                        val airHarmonicL = (microItdL - shadowL * 0.16f) * (0.14f + 0.20f * shimmer) * holoDepth
                        val airHarmonicR = (microItdR - shadowR * 0.16f) * (0.14f + 0.20f * shimmer) * holoDepth

                        stageL = lowMono + stHighMid * vocalFocusGain + wideSideArc + surroundDiffL + rearShadowL + airHarmonicL
                        stageR = lowMono + stHighMid * vocalFocusGain - wideSideArc + surroundDiffR + rearShadowR + airHarmonicR
                    } else {
                        // Unmistakable Binaural 8D Orbit / Pendulum Sweep with continuous Woodworth ITD + ILD + Shadow + Rear Pinna
                        val sweepAmount = (holoDepth * 0.72f).coerceIn(0.20f, 0.96f)
                        val pan = (sin(thetaRad).toFloat() * spread.coerceIn(0.65f, 1.35f)).coerceIn(-1f, 1f)
                        val frontness = cos(thetaRad).toFloat() // +1 front, -1 rear
                        val rearFrac = ((1f - frontness) * 0.5f).coerceIn(0f, 1f) * rearWeight.coerceAtMost(1.0f)

                        // Woodworth spherical head interaural time delay (max ~0.68ms on far ear, 0ms on near ear)
                        val maxItdSamples = 0.00068f * sr * sweepAmount
                        val delaySamplesL = if (pan > 0f) (pan * maxItdSamples) + 1f else 1f
                        val delaySamplesR = if (pan < 0f) (-pan * maxItdSamples) + 1f else 1f
                        val itdHighL = readOrbitInterp(orbitBufL, delaySamplesL)
                        val itdHighR = readOrbitInterp(orbitBufR, delaySamplesR)

                        // Ear amplitude ILD + contralateral low-pass head shadow
                        val gainL = (1f - pan * 0.46f * sweepAmount + (-pan).coerceAtLeast(0f) * 0.14f * sweepAmount).coerceIn(0.32f, 1.18f)
                        val gainR = (1f + pan * 0.46f * sweepAmount + pan.coerceAtLeast(0f) * 0.14f * sweepAmount).coerceIn(0.32f, 1.18f)
                        val shadowBlendL = (pan.coerceAtLeast(0f) * 0.52f * sweepAmount).coerceIn(0f, 0.58f)
                        val shadowBlendR = ((-pan).coerceAtLeast(0f) * 0.52f * sweepAmount).coerceIn(0f, 0.58f)

                        val shadowedL = itdHighL * (1f - shadowBlendL) + (shadowL - lowMono) * shadowBlendL
                        val shadowedR = itdHighR * (1f - shadowBlendR) + (shadowR - lowMono) * shadowBlendR

                        // Subtle contralateral crosstalk preserves natural stereo continuity during sweep
                        val crossLeak = 0.14f * sweepAmount
                        val orbL = (shadowedL * gainL + shadowedR * crossLeak * (1f - pan.coerceAtLeast(0f)))
                        val orbR = (shadowedR * gainR + shadowedL * crossLeak * (1f - (-pan).coerceAtLeast(0f)))

                        // Front <-> Rear Pinna contour & warm diffuse air enclosure
                        val rearMorphL = (rearPinnaL - stMid) * (0.28f * rearFrac * hpFactor * sweepAmount)
                        val rearMorphR = (rearPinnaR - stMid) * (0.28f * rearFrac * hpFactor * sweepAmount)
                        val airDepthGain = (0.20f + 0.18f * shimmer + 0.14f * rearFrac) * sweepAmount
                        val airEnvL = (airLpL * 0.65f + airLpR * 0.35f) * airDepthGain
                        val airEnvR = (airLpR * 0.65f + airLpL * 0.35f) * airDepthGain

                        stageL = lowMono + orbL + rearMorphL + airEnvL
                        stageR = lowMono + orbR + rearMorphR + airEnvR
                    }
                } else {
                    if (currentAzimuthDeg != 0f) {
                        currentAzimuthDeg = 0f
                        _liveAzimuthDeg.value = 0f
                    }
                }

                // Makeup gain preserving perceived punch when ambient room spreads energy
                val loudnessMakeup = 1f + intensity.coerceAtMost(1.25f) * 0.08f
                l = stageL * loudnessMakeup
                r = stageR * loudnessMakeup
            }

            // Optional Headphone Crossfeed (only active when explicitly enabled or Binaural gentle anchor)
            if (smoothedCrossfeed > 0.0005f) {
                val itDelayMs = if (profile == SpatialProfile.BINAURAL_HEADPHONES) 0.42f else 0.30f
                val itdSamples = (itDelayMs / 1000f) * sr
                val crossRtoL = readDelayInterp(delayR, itdSamples)
                val crossLtoR = readDelayInterp(delayL, itdSamples)
                val cfGain = (0.20f * smoothedCrossfeed).coerceIn(0f, 0.24f)
                val bleedL = shadowR * 0.64f + crossRtoL * 0.36f
                val bleedR = shadowL * 0.64f + crossLtoR * 0.36f
                l = l * (1f - cfGain * 0.34f) + bleedL * cfGain
                r = r * (1f - cfGain * 0.34f) + bleedR * cfGain
            }
        }

        writePos = (writePos + 1) and bufMask
        orbitWritePos = (orbitWritePos + 1) and orbitMask
        apPos1 = (apPos1 + 1) and apMask1
        apPos2 = (apPos2 + 1) and apMask2
        apPos3 = (apPos3 + 1) and apMask3

        if (smoothedBalance > 0.0005f) {
            l *= 1f - smoothedBalance
        } else if (smoothedBalance < -0.0005f) {
            r *= 1f + smoothedBalance
        }

        l = softLimit(l)
        r = softLimit(r)
        return l to r
    }

    private inline fun stepAllPass(
        buf: FloatArray,
        mask: Int,
        writeIdx: Int,
        delayLen: Int,
        input: Float,
        g: Float,
    ): Float {
        val readIdx = (writeIdx - delayLen) and mask
        val delayed = buf[readIdx]
        val v = (input + g * delayed).coerceIn(-4f, 4f)
        buf[writeIdx] = v
        return delayed - g * v
    }

    private fun forceUpdateStaticBiquads() {
        val sr = sampleRate.toFloat().coerceAtLeast(8000f)
        lastFilterSampleRate = sampleRate
        lastFilterProfile = profile
        lastFilterElevation = elevationDepth

        val shadowHz = if (profile == SpatialProfile.BINAURAL_HEADPHONES) 820f else 980f
        shadowFilterL.configureLowPass(sr, shadowHz, 0.707f)
        shadowFilterR.configureLowPass(sr, shadowHz, 0.707f)

        val elev = elevationDepth.coerceIn(0f, 1f)
        // Pronounced outer-ear concha presence (+4.2 dB @ 3.2 kHz scaled by elevationDepth)
        val peakGainDb = 4.2f * elev
        pinnaPeakL.configurePeaking(sr, 3200f, 1.15f, peakGainDb)
        pinnaPeakR.configurePeaking(sr, 3200f, 1.15f, peakGainDb)

        // Front outer-ear Pinna elevation notch (-4.8 dB @ 7.6 kHz)
        val notchDb = -4.8f * elev
        pinnaNotchL.configurePeaking(sr, 7600f, 1.85f, notchDb)
        pinnaNotchR.configurePeaking(sr, 7600f, 1.85f, notchDb)

        // Rear-hemisphere Pinna elevation dip (-7.2 dB @ 6.4 kHz, used for click-free 8D Orbit crossfades)
        val rearNotchDb = -7.2f * elev
        rearPinnaNotchL.configurePeaking(sr, 6400f, 1.80f, rearNotchDb)
        rearPinnaNotchR.configurePeaking(sr, 6400f, 1.80f, rearNotchDb)
    }

    private fun softLimit(x: Float): Float {
        if (!x.isFinite()) return 0f
        val threshold = 0.90f
        val ax = abs(x)
        if (ax <= threshold) return x
        val excess = ax - threshold
        val shaped = threshold + (1f - threshold) * tanh(excess / (1f - threshold))
        return if (x >= 0f) shaped.coerceAtMost(0.998f) else (-shaped).coerceAtLeast(-0.998f)
    }

    private fun copyBuffer(src: ByteBuffer, dst: ByteBuffer, size: Int) {
        val position = src.position()
        for (index in 0 until size) dst.put(src.get(position + index))
        src.position(position + size)
    }

    private fun toPcm16(value: Float): Short =
        (value.coerceIn(-1f, 1f) * Short.MAX_VALUE).roundToInt().toShort()

    private fun profileMultiplier(profile: SpatialProfile): Float = when (profile) {
        SpatialProfile.STUDIO -> 0.94f
        SpatialProfile.WIDE -> 1.38f
        SpatialProfile.IMMERSIVE -> 1.48f
        SpatialProfile.CINEMA -> 1.26f
        SpatialProfile.CONCERT_HALL -> 1.35f
        SpatialProfile.BINAURAL_HEADPHONES -> 1.44f
    }

    private fun profileHaasMs(profile: SpatialProfile): Float = when (profile) {
        SpatialProfile.STUDIO -> 0.55f
        SpatialProfile.WIDE -> 1.25f
        SpatialProfile.IMMERSIVE -> 1.55f
        SpatialProfile.CINEMA -> 1.90f
        SpatialProfile.CONCERT_HALL -> 2.30f
        SpatialProfile.BINAURAL_HEADPHONES -> 0.85f
    }

    private fun profileCenterFocus(profile: SpatialProfile): Float = when (profile) {
        SpatialProfile.STUDIO -> 0.65f
        SpatialProfile.WIDE -> 0.25f
        SpatialProfile.IMMERSIVE -> 0.35f
        SpatialProfile.CINEMA -> 0.55f
        SpatialProfile.CONCERT_HALL -> 0.30f
        SpatialProfile.BINAURAL_HEADPHONES -> 0.45f
    }

    private fun profileReflectionAmount(profile: SpatialProfile): Float = when (profile) {
        SpatialProfile.STUDIO -> 0.18f
        SpatialProfile.WIDE -> 0.30f
        SpatialProfile.IMMERSIVE -> 0.42f
        SpatialProfile.CINEMA -> 0.52f
        SpatialProfile.CONCERT_HALL -> 0.60f
        SpatialProfile.BINAURAL_HEADPHONES -> 0.40f
    }

    private fun profileRoomFactor(profile: SpatialProfile): Float = when (profile) {
        SpatialProfile.STUDIO -> 0.62f
        SpatialProfile.WIDE -> 0.98f
        SpatialProfile.IMMERSIVE -> 1.22f
        SpatialProfile.CINEMA -> 1.55f
        SpatialProfile.CONCERT_HALL -> 1.92f
        SpatialProfile.BINAURAL_HEADPHONES -> 0.88f
    }

    private fun clearDelayState() {
        delayL.fill(0f)
        delayR.fill(0f)
        reflectBufL.fill(0f)
        reflectBufR.fill(0f)
        orbitBufL.fill(0f)
        orbitBufR.fill(0f)
        apL1.fill(0f); apR1.fill(0f)
        apL2.fill(0f); apR2.fill(0f)
        apL3.fill(0f); apR3.fill(0f)
        writePos = 0
        orbitWritePos = 0
        apPos1 = 0; apPos2 = 0; apPos3 = 0
        bassLp1L = 0f; bassLp2L = 0f
        bassLp1R = 0f; bassLp2R = 0f
        airLpL = 0f; airLpR = 0f
        shadowFilterL.resetState(); shadowFilterR.resetState()
        pinnaPeakL.resetState(); pinnaPeakR.resetState()
        pinnaNotchL.resetState(); pinnaNotchR.resetState()
        rearPinnaNotchL.resetState(); rearPinnaNotchR.resetState()
    }

    override fun onFlush() {
        super.onFlush()
        clearDelayState()
    }

    override fun onReset() {
        super.onReset()
        clearDelayState()
        channelCount = 0
        encoding = C.ENCODING_INVALID
    }

    private class ScalarBiquad {
        private var b0 = 1f
        private var b1 = 0f
        private var b2 = 0f
        private var a1 = 0f
        private var a2 = 0f
        private var z1 = 0f
        private var z2 = 0f

        fun resetState() {
            z1 = 0f
            z2 = 0f
        }

        fun configureLowPass(sampleRate: Float, cutoffHz: Float, q: Float) {
            val w0 = (2.0 * PI * cutoffHz.coerceIn(40f, sampleRate * 0.45f) / sampleRate).toDouble()
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2.0 * q.coerceAtLeast(0.2f))
            val a0 = 1.0 + alpha
            b0 = (((1.0 - cosW0) * 0.5) / a0).toFloat()
            b1 = ((1.0 - cosW0) / a0).toFloat()
            b2 = b0
            a1 = ((-2.0 * cosW0) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun configurePeaking(sampleRate: Float, centerHz: Float, q: Float, gainDb: Float) {
            if (abs(gainDb) < 0.05f) {
                b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
                return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = (2.0 * PI * centerHz.coerceIn(60f, sampleRate * 0.45f) / sampleRate).toDouble()
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2.0 * q.coerceAtLeast(0.2f))
            val a0 = 1.0 + alpha / a
            b0 = ((1.0 + alpha * a) / a0).toFloat()
            b1 = ((-2.0 * cosW0) / a0).toFloat()
            b2 = ((1.0 - alpha * a) / a0).toFloat()
            a1 = ((-2.0 * cosW0) / a0).toFloat()
            a2 = ((1.0 - alpha / a) / a0).toFloat()
        }

        fun process(input: Float): Float {
            val out = b0 * input + z1
            z1 = b1 * input - a1 * out + z2
            z2 = b2 * input - a2 * out
            return if (out.isFinite()) out else input
        }
    }
}
