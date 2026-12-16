package echo.music.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Sample-accurate smooth gain ducking processor for Automix / Crossmix transitions.
 */
@UnstableApi
class AutomixDuckAudioProcessor : BaseAudioProcessor() {
    @Volatile private var targetGain: Float = 1f
    private var currentGain: Float = 1f
    private var stepPerFrame: Float = 0.002f

    fun setDuckGain(gain: Float, rampMs: Float = 45f) {
        targetGain = gain.coerceIn(0f, 1.5f)
        val sr = inputAudioFormat.sampleRate.takeIf { it > 0 } ?: 48_000
        val frames = (sr * (rampMs.coerceAtLeast(1f) / 1000f)).coerceAtLeast(1f)
        stepPerFrame = kotlin.math.abs(targetGain - currentGain) / frames
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun isActive(): Boolean = inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val output = replaceOutputBuffer(remaining)
        if (currentGain == 1f && targetGain == 1f) {
            output.put(inputBuffer)
            output.flip()
            return
        }
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val frames = remaining / ((if (isFloat) 4 else 2) * channels)
        for (f in 0 until frames) {
            if (currentGain < targetGain) {
                currentGain = (currentGain + stepPerFrame).coerceAtMost(targetGain)
            } else if (currentGain > targetGain) {
                currentGain = (currentGain - stepPerFrame).coerceAtLeast(targetGain)
            }
            for (c in 0 until channels) {
                if (isFloat) {
                    output.putFloat((inputBuffer.float * currentGain).coerceIn(-1f, 1f))
                } else {
                    output.putShort((inputBuffer.short * currentGain).toInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }
        output.flip()
    }
}

/**
 * Mid/Side stereo widener audio processor (0.0 = mono, 1.0 = neutral, 2.0 = wide stereo).
 */
@UnstableApi
class StereoWidenerAudioProcessor : BaseAudioProcessor() {
    @Volatile var enabled: Boolean = false
    @Volatile var width: Float = 1.0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.channelCount != 2 ||
            (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT)
        ) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun isActive(): Boolean = inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val output = replaceOutputBuffer(remaining)
        val w = width.coerceIn(0f, 2f)
        if (!enabled || kotlin.math.abs(w - 1f) < 0.01f) {
            output.put(inputBuffer)
            output.flip()
            return
        }
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val frames = remaining / (if (isFloat) 8 else 4)
        for (f in 0 until frames) {
            val l = if (isFloat) inputBuffer.float else inputBuffer.short / 32768f
            val r = if (isFloat) inputBuffer.float else inputBuffer.short / 32768f
            val mid = (l + r) * 0.5f
            val side = (l - r) * 0.5f * w
            val outL = (mid + side).coerceIn(-1f, 1f)
            val outR = (mid - side).coerceIn(-1f, 1f)
            if (isFloat) {
                output.putFloat(outL)
                output.putFloat(outR)
            } else {
                output.putShort((outL * 32767f).toInt().toShort())
                output.putShort((outR * 32767f).toInt().toShort())
            }
        }
        output.flip()
    }
}

/**
 * Lightweight stereo spatial reverb & optional 8D slow orbital panner.
 */
@UnstableApi
class SpatialReverbAudioProcessor : BaseAudioProcessor() {
    @Volatile var enabled: Boolean = false
    @Volatile var wetMix: Float = 0.22f
    @Volatile var roomSize: Float = 0.55f
    @Volatile var orbit8DEnabled: Boolean = false
    @Volatile var orbitSpeedHz: Float = 0.12f

    private var delayL = FloatArray(2048)
    private var delayR = FloatArray(2311)
    private var idxL = 0
    private var idxR = 0
    private var orbitPhase = 0.0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.channelCount != 2 ||
            (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT)
        ) return AudioProcessor.AudioFormat.NOT_SET
        val scale = (inputAudioFormat.sampleRate / 48_000f).coerceIn(0.5f, 4f)
        delayL = FloatArray((1687 * scale).toInt().coerceAtLeast(256))
        delayR = FloatArray((2053 * scale).toInt().coerceAtLeast(256))
        idxL = 0
        idxR = 0
        return inputAudioFormat
    }

    override fun isActive(): Boolean = inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val output = replaceOutputBuffer(remaining)
        if (!enabled && !orbit8DEnabled) {
            output.put(inputBuffer)
            output.flip()
            return
        }
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val frames = remaining / (if (isFloat) 8 else 4)
        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8_000).toDouble()
        val wet = if (enabled) wetMix.coerceIn(0f, 0.75f) else 0f
        val dry = 1f - wet * 0.5f
        val feedback = (0.25f + roomSize.coerceIn(0f, 1f) * 0.55f)
        val phaseInc = 2.0 * PI * orbitSpeedHz.coerceIn(0.02f, 0.8f) / sr

        for (f in 0 until frames) {
            var l = if (isFloat) inputBuffer.float else inputBuffer.short / 32768f
            var r = if (isFloat) inputBuffer.float else inputBuffer.short / 32768f

            if (orbit8DEnabled) {
                val pan = sin(orbitPhase).toFloat() // -1..1
                val angle = (pan + 1f) * 0.25f * PI.toFloat()
                val gl = cos(angle.toDouble()).toFloat() * 1.15f
                val gr = sin(angle.toDouble()).toFloat() * 1.15f
                val mono = (l + r) * 0.5f
                l = (l * 0.55f + mono * 0.45f) * gl
                r = (r * 0.55f + mono * 0.45f) * gr
                orbitPhase += phaseInc
                if (orbitPhase >= 2.0 * PI) orbitPhase -= 2.0 * PI
            }

            if (wet > 0.001f) {
                val dL = delayL[idxL]
                val dR = delayR[idxR]
                delayL[idxL] = (l + dR * feedback).coerceIn(-1f, 1f)
                delayR[idxR] = (r + dL * feedback).coerceIn(-1f, 1f)
                idxL = (idxL + 1) % delayL.size
                idxR = (idxR + 1) % delayR.size
                l = dry * l + wet * dL
                r = dry * r + wet * dR
            }

            val outL = l.coerceIn(-1f, 1f)
            val outR = r.coerceIn(-1f, 1f)
            if (isFloat) {
                output.putFloat(outL)
                output.putFloat(outR)
            } else {
                output.putShort((outL * 32767f).toInt().toShort())
                output.putShort((outR * 32767f).toInt().toShort())
            }
        }
        output.flip()
    }

    override fun onFlush() {
        delayL.fill(0f)
        delayR.fill(0f)
        idxL = 0
        idxR = 0
    }
}
