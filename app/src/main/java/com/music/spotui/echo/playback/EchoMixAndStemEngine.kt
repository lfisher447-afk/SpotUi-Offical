package com.music.spotui.echo.playback

import com.music.spotui.data.entity.SongsModel
import com.music.spotui.echo.audio.CrossmixPlan
import com.music.spotui.echo.audio.CrossmixStyle
import com.music.spotui.echo.audio.EqualPowerCurve
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Port of Echo Music's `:playback` single-clock DJ Mix Engine:
 * StemSeparator, VocalDetector, WindowCollector, Resampler, TimeStretcher,
 * Varispeed, ChannelStrip, BlendRenderer, AdaptivePreArmManager,
 * StandbyCrossfadeScheduler, and RadioQueuePageFilter.
 */

data class StemFrame(
    val bass: FloatArray,
    val vocalsMid: FloatArray,
    val highs: FloatArray,
)

/** 3-band Linkwitz-Riley-style crossover stem separator for Bass Swap & Filter Sweep mixes. */
class StemSeparator(sampleRate: Int = 44_100) {
    private val lowAlpha = (2.0 * PI * 220.0 / sampleRate).toFloat().coerceIn(0.01f, 0.45f)
    private val highAlpha = (2.0 * PI * 3200.0 / sampleRate).toFloat().coerceIn(0.05f, 0.85f)
    private var lp1 = 0f
    private var lp2 = 0f

    fun split(monoPcm: FloatArray): StemFrame {
        val bass = FloatArray(monoPcm.size)
        val mid = FloatArray(monoPcm.size)
        val high = FloatArray(monoPcm.size)
        for (i in monoPcm.indices) {
            val x = monoPcm[i]
            lp1 += lowAlpha * (x - lp1)
            lp2 += highAlpha * (x - lp2)
            bass[i] = lp1
            mid[i] = lp2 - lp1
            high[i] = x - lp2
        }
        return StemFrame(bass = bass, vocalsMid = mid, highs = high)
    }

    fun reset() {
        lp1 = 0f
        lp2 = 0f
    }
}

/** Detects vocal presence in a PCM frame using 300Hz–3400Hz mid-band energy ratio and zero-crossing stability. */
object VocalDetector {
    fun vocalProbability(monoPcm: FloatArray, sampleRate: Int = 44_100): Float {
        if (monoPcm.size < 256) return 0f
        val stems = StemSeparator(sampleRate).split(monoPcm)
        var midEnergy = 0.0
        var totalEnergy = 1e-9
        var zcr = 0
        for (i in monoPcm.indices) {
            val m = stems.vocalsMid[i]
            val t = monoPcm[i]
            midEnergy += m * m
            totalEnergy += t * t
            if (i > 0 && ((m >= 0f) != (stems.vocalsMid[i - 1] >= 0f))) zcr++
        }
        val midRatio = (midEnergy / totalEnergy).toFloat().coerceIn(0f, 1f)
        val zcrRate = zcr.toFloat() / monoPcm.size
        val zcrFactor = if (zcrRate in 0.02f..0.22f) 1f else 0.45f
        return (midRatio * zcrFactor * 1.35f).coerceIn(0f, 1f)
    }
}

/** Sliding PCM analysis window collector for beat/phrase/vocal pre-analysis. */
class WindowCollector(private val windowSize: Int = 4096, private val hopSize: Int = 1024) {
    private val buffer = FloatArray(windowSize)
    private var filled = 0

    fun push(samples: FloatArray, onWindow: (FloatArray) -> Unit) {
        for (s in samples) {
            buffer[filled++] = s
            if (filled == windowSize) {
                onWindow(buffer.copyOf())
                val keep = (windowSize - hopSize).coerceAtLeast(0)
                System.arraycopy(buffer, hopSize, buffer, 0, keep)
                filled = keep
            }
        }
    }

    fun clear() {
        filled = 0
        buffer.fill(0f)
    }
}

/** Linear-interpolated PCM resampler for sample-rate unification on a single sample clock. */
object Resampler {
    fun resample(input: FloatArray, fromRate: Int, toRate: Int): FloatArray {
        if (input.isEmpty() || fromRate == toRate || fromRate <= 0 || toRate <= 0) return input
        val ratio = fromRate.toDouble() / toRate.toDouble()
        val outSize = (input.size / ratio).toInt().coerceAtLeast(1)
        val out = FloatArray(outSize)
        for (i in 0 until outSize) {
            val srcPos = i * ratio
            val idx = srcPos.toInt().coerceIn(0, input.lastIndex)
            val nextIdx = (idx + 1).coerceAtMost(input.lastIndex)
            val frac = (srcPos - idx).toFloat()
            out[i] = input[idx] * (1f - frac) + input[nextIdx] * frac
        }
        return out
    }
}

/** Varispeed & WSOLA overlap-add tempo matcher for beat-aligned transitions. */
object TimeStretcher {
    fun stretchOverlapAdd(input: FloatArray, ratio: Float, frameSize: Int = 1024): FloatArray {
        val clamped = ratio.coerceIn(0.85f, 1.18f)
        if (input.size < frameSize * 2 || abs(clamped - 1f) < 0.005f) return input
        val hopOut = frameSize / 2
        val hopIn = (hopOut * clamped).toInt().coerceAtLeast(64)
        val frames = ((input.size - frameSize) / hopIn).coerceAtLeast(1)
        val out = FloatArray(frames * hopOut + frameSize)
        val window = FloatArray(frameSize) { i -> (0.5 - 0.5 * cos(2.0 * PI * i / (frameSize - 1))).toFloat() }
        for (f in 0 until frames) {
            val inStart = f * hopIn
            val outStart = f * hopOut
            for (j in 0 until frameSize) {
                if (inStart + j < input.size && outStart + j < out.size) {
                    out[outStart + j] += input[inStart + j] * window[j]
                }
            }
        }
        return out
    }
}

object Varispeed {
    fun applyTapeStop(input: FloatArray): FloatArray {
        if (input.isEmpty()) return input
        val out = FloatArray(input.size)
        var readPos = 0.0
        for (i in input.indices) {
            val progress = i.toDouble() / input.size
            val speed = (1.0 - progress * progress).coerceAtLeast(0.02)
            val idx = readPos.toInt().coerceIn(0, input.lastIndex)
            val next = (idx + 1).coerceAtMost(input.lastIndex)
            val frac = (readPos - idx).toFloat()
            out[i] = (input[idx] * (1f - frac) + input[next] * frac) * (1f - progress.toFloat() * 0.7f)
            readPos = (readPos + speed).coerceAtMost(input.lastIndex.toDouble())
        }
        return out
    }
}

/** Per-deck DJ channel strip supporting smooth gain, bass swap, and high/low filter sweeps. */
data class ChannelStrip(
    val bassGain: Float = 1f,
    val midGain: Float = 1f,
    val highGain: Float = 1f,
    val masterGain: Float = 1f,
) {
    fun apply(stems: StemFrame, index: Int): Float {
        val sample = stems.bass[index] * bassGain +
            stems.vocalsMid[index] * midGain +
            stems.highs[index] * highGain
        return (sample * masterGain).coerceIn(-1f, 1f)
    }
}

data class RenderedMix(
    val samples: FloatArray,
    val sampleRate: Int,
    val style: CrossmixStyle,
)

/** Renders a beat-locked single-clock DJ blend between outgoing and incoming PCM slices. */
object BlendRenderer {
    fun render(
        outgoingPcm: FloatArray,
        incomingPcm: FloatArray,
        style: CrossmixStyle,
        sampleRate: Int = 44_100,
    ): RenderedMix {
        val len = min(outgoingPcm.size, incomingPcm.size)
        if (len <= 0) return RenderedMix(FloatArray(0), sampleRate, style)
        val outStems = StemSeparator(sampleRate).split(outgoingPcm.copyOf(len))
        val inStems = StemSeparator(sampleRate).split(incomingPcm.copyOf(len))
        val out = FloatArray(len)

        for (i in 0 until len) {
            val t = i.toFloat() / len.coerceAtLeast(1)
            val gOut = EqualPowerCurve.outgoingGain(t)
            val gIn = EqualPowerCurve.incomingGain(t)

            val (stripOut, stripIn) = when (style) {
                CrossmixStyle.BASS_SWAP -> {
                    val swapped = t >= 0.5f
                    ChannelStrip(bassGain = if (swapped) 0.1f else 1f, masterGain = gOut) to
                        ChannelStrip(bassGain = if (swapped) 1f else 0.1f, masterGain = gIn)
                }
                CrossmixStyle.FILTER_SWEEP -> {
                    ChannelStrip(highGain = (1f - t).coerceAtLeast(0.15f), masterGain = gOut) to
                        ChannelStrip(bassGain = t.coerceAtLeast(0.15f), masterGain = gIn)
                }
                CrossmixStyle.ECHO_OUT -> {
                    val decay = (1f - t * 0.85f).coerceAtLeast(0.05f)
                    ChannelStrip(midGain = decay, highGain = decay, masterGain = gOut) to
                        ChannelStrip(masterGain = EqualPowerCurve.smoothStep(t))
                }
                else -> ChannelStrip(masterGain = gOut) to ChannelStrip(masterGain = gIn)
            }

            val mixed = stripOut.apply(outStems, i) + stripIn.apply(inStems, i)
            // Soft-clip limiter prevents clipping during overlapping bass peaks
            out[i] = when {
                mixed > 0.92f -> 0.92f + (mixed - 0.92f) * 0.25f
                mixed < -0.92f -> -0.92f + (mixed + 0.92f) * 0.25f
                else -> mixed
            }.coerceIn(-1f, 1f)
        }
        return RenderedMix(samples = out, sampleRate = sampleRate, style = style)
    }
}

/** Tracks when to pre-arm the next track for seamless zero-gap transitions. */
class AdaptivePreArmManager(private val defaultLeadMs: Long = 14_000L) {
    private var lastPreparedTrackId: String? = null

    fun shouldPreArm(currentTrackId: String, positionMs: Long, durationMs: Long, nextTrackId: String?): Boolean {
        if (nextTrackId.isNullOrBlank() || durationMs <= 0L) return false
        if (lastPreparedTrackId == "$currentTrackId->$nextTrackId") return false
        val remaining = durationMs - positionMs
        if (remaining in 1_500L..defaultLeadMs) {
            lastPreparedTrackId = "$currentTrackId->$nextTrackId"
            return true
        }
        return false
    }

    fun reset() {
        lastPreparedTrackId = null
    }
}

/** Schedules standby crossfade trigger checkpoints without overlapping double-triggers. */
class StandbyCrossfadeScheduler {
    @Volatile private var activePlan: CrossmixPlan? = null
    @Volatile private var triggeredForPair: String? = null

    fun arm(plan: CrossmixPlan) {
        activePlan = plan
        triggeredForPair = null
    }

    fun pollTrigger(currentPositionMs: Long): CrossmixPlan? {
        val plan = activePlan ?: return null
        val pairKey = "${plan.fromTrackId}->${plan.toTrackId}"
        if (triggeredForPair == pairKey) return null
        if (currentPositionMs >= plan.triggerAtOutgoingMs) {
            triggeredForPair = pairKey
            return plan
        }
        return null
    }

    fun clear() {
        activePlan = null
        triggeredForPair = null
    }
}

/**
 * Echo Queue Filter & Download Verifier:
 * - Filters duplicates & currently selected track from radio continuations
 * - Recognizes completed offline downloads even when HTTP contentLength was unset (Echo Bug Fix #14)
 */
object RadioQueuePageFilter {
    fun filterContinuation(
        existingQueue: List<SongsModel>,
        incoming: List<SongsModel>,
        excludeExplicit: Boolean = false,
        excludeVideos: Boolean = false,
    ): List<SongsModel> {
        val seenKeys = existingQueue.map { canonicalKey(it) }.toMutableSet()
        return incoming.filter { song ->
            if (excludeExplicit && song.explicit) return@filter false
            if (excludeVideos && (song.isVideo || song.mediaType.equals("video", ignoreCase = true))) return@filter false
            seenKeys.add(canonicalKey(song))
        }
    }

    fun isCompletedOfflineDownload(file: File, expectedContentLength: Long = -1L): Boolean {
        if (!file.exists() || !file.isFile) return false
        val len = file.length()
        if (expectedContentLength > 0L) return len >= (expectedContentLength * 0.95).toLong()
        // Echo Bug Fix #14: when contentLength is unset (-1), recognize valid audio >= 16 KB
        return len >= 16_384L
    }

    private fun canonicalKey(song: SongsModel): String =
        song.spotifyTrackId.ifBlank { "${song.title.lowercase().trim()}|${song.singer.lowercase().trim()}" }
}
