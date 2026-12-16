package echo.music.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * Transparent soft-knee envelope peak limiter that prevents digital clipping
 * when parametric EQ boosts or preamp gains push peaks above 0 dBFS.
 */
class PeakLimiter(
    private var sampleRate: Double = 48_000.0,
    private var ceiling: Double = 0.985,
    attackMs: Double = 0.8,
    releaseMs: Double = 60.0,
) {
    private var envelope = 0.0
    private var attackCoeff = 0.0
    private var releaseCoeff = 0.0

    @Volatile
    var lastGainReductionDb: Float = 0f
        private set

    init {
        configure(sampleRate, attackMs, releaseMs)
    }

    fun configure(newSampleRate: Double, attackMs: Double = 0.8, releaseMs: Double = 60.0) {
        sampleRate = newSampleRate.coerceAtLeast(8_000.0)
        attackCoeff = exp(-1.0 / (sampleRate * (attackMs.coerceAtLeast(0.1) / 1000.0)))
        releaseCoeff = exp(-1.0 / (sampleRate * (releaseMs.coerceAtLeast(5.0) / 1000.0)))
    }

    fun reset() {
        envelope = 0.0
        lastGainReductionDb = 0f
    }

    fun processStereo(left: Double, right: Double): Pair<Double, Double> {
        val peak = max(abs(left), abs(right))
        envelope = if (peak > envelope) {
            attackCoeff * envelope + (1.0 - attackCoeff) * peak
        } else {
            releaseCoeff * envelope + (1.0 - releaseCoeff) * peak
        }
        val gain = if (envelope > ceiling) ceiling / envelope else 1.0
        lastGainReductionDb = if (gain < 0.999) {
            (20.0 * kotlin.math.log10(gain.coerceAtLeast(1e-6))).toFloat()
        } else {
            0f
        }
        return (left * gain).coerceIn(-1.0, 1.0) to (right * gain).coerceIn(-1.0, 1.0)
    }

    fun processMono(sample: Double): Double {
        val peak = abs(sample)
        envelope = if (peak > envelope) {
            attackCoeff * envelope + (1.0 - attackCoeff) * peak
        } else {
            releaseCoeff * envelope + (1.0 - releaseCoeff) * peak
        }
        val gain = if (envelope > ceiling) ceiling / envelope else 1.0
        lastGainReductionDb = if (gain < 0.999) {
            (20.0 * kotlin.math.log10(gain.coerceAtLeast(1e-6))).toFloat()
        } else {
            0f
        }
        return (sample * gain).coerceIn(-1.0, 1.0)
    }
}
