package echo.music.dsp.core

import echo.music.dsp.core.models.FilterType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * RBJ Audio EQ Cookbook second-order IIR biquad filter coefficient calculator and sample processor.
 */
class BiquadFilter(
    var b0: Double = 1.0,
    var b1: Double = 0.0,
    var b2: Double = 0.0,
    var a1: Double = 0.0,
    var a2: Double = 0.0,
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }

    fun process(input: Double): Double {
        val out = b0 * input + z1
        z1 = b1 * input - a1 * out + z2
        z2 = b2 * input - a2 * out
        return out
    }

    fun magnitudeDbAt(freqHz: Double, sampleRate: Double): Double {
        val w = 2.0 * PI * freqHz / sampleRate
        val cosW = cos(w)
        val cos2W = cos(2.0 * w)
        val sinW = sin(w)
        val sin2W = sin(2.0 * w)
        val numRe = b0 + b1 * cosW + b2 * cos2W
        val numIm = -(b1 * sinW + b2 * sin2W)
        val denRe = 1.0 + a1 * cosW + a2 * cos2W
        val denIm = -(a1 * sinW + a2 * sin2W)
        val numMag2 = numRe * numRe + numIm * numIm
        val denMag2 = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-18)
        return 10.0 * kotlin.math.log10((numMag2 / denMag2).coerceAtLeast(1e-18))
    }

    companion object {
        fun calculateCoefficients(
            type: FilterType,
            sampleRate: Double,
            frequency: Double,
            gainDb: Double,
            q: Double,
        ): BiquadFilter {
            val sr = sampleRate.coerceAtLeast(8000.0)
            val freq = frequency.coerceIn(10.0, sr * 0.49)
            val safeQ = q.coerceIn(0.1, 24.0)
            return when (type) {
                FilterType.PK -> calculatePeakingCoefficients(sr, freq, gainDb, safeQ)
                FilterType.LSC -> calculateLowShelfCoefficients(sr, freq, gainDb, safeQ)
                FilterType.HSC -> calculateHighShelfCoefficients(sr, freq, gainDb, safeQ)
                FilterType.LP -> calculateLowPassCoefficients(sr, freq, safeQ)
                FilterType.HP -> calculateHighPassCoefficients(sr, freq, safeQ)
                FilterType.BP -> calculateBandPassCoefficients(sr, freq, safeQ)
                FilterType.NO -> calculateNotchCoefficients(sr, freq, safeQ)
                FilterType.AP -> calculateAllPassCoefficients(sr, freq, safeQ)
            }
        }

        fun calculatePeakingCoefficients(sr: Double, freq: Double, gainDb: Double, q: Double): BiquadFilter {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha / a
            return BiquadFilter(
                b0 = (1.0 + alpha * a) / a0,
                b1 = (-2.0 * cosW0) / a0,
                b2 = (1.0 - alpha * a) / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha / a) / a0,
            )
        }

        fun calculateLowShelfCoefficients(sr: Double, freq: Double, gainDb: Double, q: Double): BiquadFilter {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
            return BiquadFilter(
                b0 = (a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0,
                b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)) / a0,
                b2 = (a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0,
                a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW0)) / a0,
                a2 = ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0,
            )
        }

        fun calculateHighShelfCoefficients(sr: Double, freq: Double, gainDb: Double, q: Double): BiquadFilter {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
            return BiquadFilter(
                b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0,
                b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) / a0,
                b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0,
                a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) / a0,
                a2 = ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0,
            )
        }

        private fun calculateLowPassCoefficients(sr: Double, freq: Double, q: Double): BiquadFilter {
            val w0 = 2.0 * PI * freq / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            return BiquadFilter(
                b0 = ((1.0 - cosW0) / 2.0) / a0,
                b1 = (1.0 - cosW0) / a0,
                b2 = ((1.0 - cosW0) / 2.0) / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0,
            )
        }

        private fun calculateHighPassCoefficients(sr: Double, freq: Double, q: Double): BiquadFilter {
            val w0 = 2.0 * PI * freq / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            return BiquadFilter(
                b0 = ((1.0 + cosW0) / 2.0) / a0,
                b1 = -(1.0 + cosW0) / a0,
                b2 = ((1.0 + cosW0) / 2.0) / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0,
            )
        }

        private fun calculateBandPassCoefficients(sr: Double, freq: Double, q: Double): BiquadFilter {
            val w0 = 2.0 * PI * freq / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            return BiquadFilter(
                b0 = alpha / a0,
                b1 = 0.0,
                b2 = -alpha / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0,
            )
        }

        private fun calculateNotchCoefficients(sr: Double, freq: Double, q: Double): BiquadFilter {
            val w0 = 2.0 * PI * freq / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            return BiquadFilter(
                b0 = 1.0 / a0,
                b1 = (-2.0 * cosW0) / a0,
                b2 = 1.0 / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0,
            )
        }

        private fun calculateAllPassCoefficients(sr: Double, freq: Double, q: Double): BiquadFilter {
            val w0 = 2.0 * PI * freq / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            return BiquadFilter(
                b0 = (1.0 - alpha) / a0,
                b1 = (-2.0 * cosW0) / a0,
                b2 = (1.0 + alpha) / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0,
            )
        }
    }
}
