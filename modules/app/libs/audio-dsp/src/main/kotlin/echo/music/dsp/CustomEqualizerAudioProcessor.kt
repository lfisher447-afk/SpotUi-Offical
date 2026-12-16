package echo.music.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import echo.music.dsp.core.BiquadFilter
import echo.music.dsp.core.models.ParametricEQ
import java.nio.ByteBuffer
import kotlin.math.pow

@UnstableApi
class CustomEqualizerAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var currentEq: ParametricEQ = ParametricEQ()

    @Volatile
    private var limiterEnabled: Boolean = true

    private var preampLinear: Double = 1.0
    private var channelFilters: Array<Array<BiquadFilter>> = emptyArray()
    private val limiter = PeakLimiter()

    @Volatile
    var activeSampleRate: Int = 48_000
        private set

    fun setEnabled(isEnabled: Boolean) {
        enabled = isEnabled
    }

    fun isEnabled(): Boolean = enabled

    fun setLimiterEnabled(isEnabled: Boolean) {
        limiterEnabled = isEnabled
    }

    fun lastGainReductionDb(): Float = limiter.lastGainReductionDb

    fun applyParametricEQ(eq: ParametricEQ) {
        currentEq = eq
        preampLinear = 10.0.pow(eq.preamp.coerceIn(-24.0, 24.0) / 20.0)
        rebuildFilters(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
    }

    private fun rebuildFilters(sampleRate: Int, channelCount: Int) {
        if (sampleRate <= 0 || channelCount <= 0) {
            channelFilters = emptyArray()
            return
        }
        activeSampleRate = sampleRate
        limiter.configure(sampleRate.toDouble())
        val activeBands = currentEq.bands.filter { it.enabled }
        channelFilters = Array(channelCount) {
            Array(activeBands.size) { idx ->
                val band = activeBands[idx]
                BiquadFilter.calculateCoefficients(
                    type = band.filterType,
                    sampleRate = sampleRate.toDouble(),
                    frequency = band.frequency,
                    gainDb = band.gain,
                    q = band.q,
                )
            }
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        rebuildFilters(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun isActive(): Boolean = inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val output = replaceOutputBuffer(remaining)
        if (!enabled || channelFilters.isEmpty()) {
            output.put(inputBuffer)
            output.flip()
            return
        }

        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val filters = channelFilters
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT

        if (isFloat) {
            val frames = remaining / (4 * channels)
            for (f in 0 until frames) {
                if (channels == 2 && filters.size >= 2) {
                    var l = inputBuffer.float.toDouble() * preampLinear
                    var r = inputBuffer.float.toDouble() * preampLinear
                    for (b in filters[0]) l = b.process(l)
                    for (b in filters[1]) r = b.process(r)
                    if (limiterEnabled) {
                        val (ll, rr) = limiter.processStereo(l, r)
                        l = ll; r = rr
                    }
                    output.putFloat(l.coerceIn(-1.0, 1.0).toFloat())
                    output.putFloat(r.coerceIn(-1.0, 1.0).toFloat())
                } else {
                    for (ch in 0 until channels) {
                        var s = inputBuffer.float.toDouble() * preampLinear
                        if (ch < filters.size) {
                            for (b in filters[ch]) s = b.process(s)
                        }
                        if (limiterEnabled) s = limiter.processMono(s)
                        output.putFloat(s.coerceIn(-1.0, 1.0).toFloat())
                    }
                }
            }
        } else {
            val frames = remaining / (2 * channels)
            for (f in 0 until frames) {
                if (channels == 2 && filters.size >= 2) {
                    var l = (inputBuffer.short.toDouble() / 32768.0) * preampLinear
                    var r = (inputBuffer.short.toDouble() / 32768.0) * preampLinear
                    for (b in filters[0]) l = b.process(l)
                    for (b in filters[1]) r = b.process(r)
                    if (limiterEnabled) {
                        val (ll, rr) = limiter.processStereo(l, r)
                        l = ll; r = rr
                    }
                    output.putShort((l.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort())
                    output.putShort((r.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort())
                } else {
                    for (ch in 0 until channels) {
                        var s = (inputBuffer.short.toDouble() / 32768.0) * preampLinear
                        if (ch < filters.size) {
                            for (b in filters[ch]) s = b.process(s)
                        }
                        if (limiterEnabled) s = limiter.processMono(s)
                        output.putShort((s.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort())
                    }
                }
            }
        }
        output.flip()
    }

    override fun onFlush() {
        channelFilters.forEach { ch -> ch.forEach { it.reset() } }
        limiter.reset()
    }

    override fun onReset() {
        channelFilters = emptyArray()
        limiter.reset()
    }
}
