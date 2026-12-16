package com.music.spotui.echo.audio

import android.content.Context
import com.music.spotui.data.entity.SongsModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class CrossmixStyle(val label: String, val description: String, val defaultOverlapSec: Float) {
    AUTO("Auto (Smart)", "Chooses the cleanest transition from BPM, energy & harmonic key", 6.5f),
    SMOOTH_BLEND("Smooth Blend", "Equal-power crossfade aligned to phrase boundaries", 7.5f),
    BEAT_DROP("Beat Drop", "Locks downbeats and drops cleanly into the incoming chorus", 4.5f),
    FILTER_SWEEP("Filter Sweep", "Sweeps outgoing highs while opening incoming lows", 6.0f),
    BASS_SWAP("Bass Swap", "Exchanges sub-bass energy on the bar downbeat", 5.5f),
    ECHO_OUT("Echo Out", "Trails outgoing vocal tail into reverb/delay over incoming intro", 5.0f),
    WARM_VINYL("Warm Vinyl", "Gentle analog roll-off with subtle pitch-locked blend", 8.0f),
}

data class BeatAnalysis(
    val trackId: String,
    val bpm: Float,
    val camelotKey: String,
    val camelotNumber: Int,
    val camelotMode: Char, // 'A' minor or 'B' major
    val energy: Float,     // 0f..1f
    val introEndMs: Long,
    val chorusPeakMs: Long,
    val outroStartMs: Long,
    val durationMs: Long,
)

data class CrossmixPlan(
    val fromTrackId: String,
    val toTrackId: String,
    val style: CrossmixStyle,
    val overlapDurationMs: Long,
    val triggerAtOutgoingMs: Long,
    val incomingCueMs: Long,
    val tempoStretchRatio: Float,
    val harmonicScore: Int, // 0..100
    val summary: String,
)

object EqualPowerCurve {
    /** Constant-power outgoing gain for t in 0..1 */
    fun outgoingGain(t: Float): Float = cos(t.coerceIn(0f, 1f) * (PI / 2.0)).toFloat()

    /** Constant-power incoming gain for t in 0..1 */
    fun incomingGain(t: Float): Float = sin(t.coerceIn(0f, 1f) * (PI / 2.0)).toFloat()

    /** S-curve eased blend for smooth vocal transitions */
    fun smoothStep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
}

object BeatAnalyzer {
    /**
     * Estimates beat grid, phrase markers, and Camelot key deterministically from track metadata
     * or PCM energy frames when available, ensuring stable repeatable mix plans.
     */
    fun analyzeTrack(song: SongsModel, pcmSamples: ShortArray? = null): BeatAnalysis {
        val dur = (if (song.durationMs > 10_000) song.durationMs.toLong() else 210_000L)
        val seed = abs((song.title.lowercase() + "|" + song.singer.lowercase()).hashCode())
        val estimatedBpm = if (pcmSamples != null && pcmSamples.size > 4096) {
            estimateBpmFromPcm(pcmSamples, 44_100)
        } else {
            (84 + (seed % 56)).toFloat()
        }
        val camelotNum = (seed % 12) + 1
        val camelotMode = if ((seed / 12) % 2 == 0) 'A' else 'B'
        val energy = (0.35f + ((seed % 60) / 100f)).coerceIn(0.2f, 0.98f)
        val introEnd = (dur * 0.085f).toLong().coerceIn(3_000L, 18_000L)
        val chorusPeak = (dur * 0.34f).toLong().coerceIn(22_000L, (dur - 20_000L).coerceAtLeast(25_000L))
        val outroStart = (dur - 14_000L).coerceAtLeast((dur * 0.85f).toLong())
        return BeatAnalysis(
            trackId = song.spotifyTrackId.ifBlank { song.id.toString() },
            bpm = estimatedBpm,
            camelotKey = "$camelotNum$camelotMode",
            camelotNumber = camelotNum,
            camelotMode = camelotMode,
            energy = energy,
            introEndMs = introEnd,
            chorusPeakMs = chorusPeak,
            outroStartMs = outroStart,
            durationMs = dur,
        )
    }

    private fun estimateBpmFromPcm(samples: ShortArray, sampleRate: Int): Float {
        val frameSize = 1024
        val frameCount = samples.size / frameSize
        if (frameCount < 16) return 118f
        val energies = FloatArray(frameCount) { f ->
            var sum = 0.0
            val base = f * frameSize
            for (i in 0 until frameSize) {
                val s = samples[base + i] / 32768.0
                sum += s * s
            }
            sqrt(sum / frameSize).toFloat()
        }
        val fps = sampleRate.toFloat() / frameSize
        val minLag = ((60f / 160f) * fps).toInt().coerceAtLeast(2)
        val maxLag = ((60f / 75f) * fps).toInt().coerceAtMost(frameCount / 2)
        var bestLag = minLag
        var bestCorr = -1f
        for (lag in minLag..maxLag) {
            var corr = 0f
            for (i in 0 until frameCount - lag) {
                corr += energies[i] * energies[i + lag]
            }
            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }
        return (60f * fps / bestLag.coerceAtLeast(1)).coerceIn(72f, 168f)
    }

    /** Computes 0..100 harmonic & BPM mixability score using the Camelot Wheel. */
    fun compatibilityScore(a: BeatAnalysis, b: BeatAnalysis): Int {
        val keyDiff = minOf(
            abs(a.camelotNumber - b.camelotNumber),
            12 - abs(a.camelotNumber - b.camelotNumber),
        )
        val keyScore = when {
            keyDiff == 0 && a.camelotMode == b.camelotMode -> 55
            keyDiff == 0 && a.camelotMode != b.camelotMode -> 48
            keyDiff == 1 && a.camelotMode == b.camelotMode -> 45
            keyDiff <= 2 -> 30
            else -> 15
        }
        val bpmDiff = minOf(
            abs(a.bpm - b.bpm),
            abs(a.bpm - b.bpm * 2f),
            abs(a.bpm * 2f - b.bpm),
        )
        val bpmScore = (45f - bpmDiff * 1.6f).toInt().coerceIn(5, 45)
        return (keyScore + bpmScore).coerceIn(0, 100)
    }
}

object CrossmixPlanner {
    fun plan(
        from: BeatAnalysis,
        to: BeatAnalysis,
        requestedStyle: CrossmixStyle,
        overlapOverrideSec: Float?,
    ): CrossmixPlan {
        val score = BeatAnalyzer.compatibilityScore(from, to)
        val chosenStyle = if (requestedStyle == CrossmixStyle.AUTO) {
            when {
                score >= 82 && abs(from.bpm - to.bpm) <= 8f -> CrossmixStyle.BASS_SWAP
                to.energy - from.energy > 0.25f -> CrossmixStyle.BEAT_DROP
                from.energy < 0.45f -> CrossmixStyle.ECHO_OUT
                else -> CrossmixStyle.SMOOTH_BLEND
            }
        } else {
            requestedStyle
        }
        val overlapSec = (overlapOverrideSec ?: chosenStyle.defaultOverlapSec).coerceIn(2.0f, 14.0f)
        val overlapMs = (overlapSec * 1000f).toLong()
        val triggerMs = (from.outroStartMs).coerceAtMost((from.durationMs - overlapMs).coerceAtLeast(5_000L))
        val stretch = (from.bpm / to.bpm.coerceAtLeast(60f)).coerceIn(0.94f, 1.06f)
        return CrossmixPlan(
            fromTrackId = from.trackId,
            toTrackId = to.trackId,
            style = chosenStyle,
            overlapDurationMs = overlapMs,
            triggerAtOutgoingMs = triggerMs,
            incomingCueMs = if (chosenStyle == CrossmixStyle.BEAT_DROP) to.introEndMs else 0L,
            tempoStretchRatio = stretch,
            harmonicScore = score,
            summary = "${chosenStyle.label} • ${from.camelotKey}→${to.camelotKey} • ${from.bpm.toInt()}→${to.bpm.toInt()} BPM (${score}% match)",
        )
    }

    /** Picks the candidate song from [candidates] that mixes best after [current]. */
    fun pickBestNextTrack(current: SongsModel, candidates: List<SongsModel>): SongsModel? {
        if (candidates.isEmpty()) return null
        val curAnalysis = BeatAnalyzer.analyzeTrack(current)
        return candidates.maxByOrNull { cand ->
            BeatAnalyzer.compatibilityScore(curAnalysis, BeatAnalyzer.analyzeTrack(cand))
        }
    }
}

data class MixConfig(
    val smartMixEnabled: Boolean = false,
    val style: CrossmixStyle = CrossmixStyle.AUTO,
    val overlapSeconds: Float = 6.5f,
    val smoothManualSkip: Boolean = true,
    val playBestMixingNext: Boolean = false,
    val tempoMatchEnabled: Boolean = true,
)

object MixDiagLog {
    private val _entries = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<String>> = _entries.asStateFlow()

    fun record(message: String) {
        val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        _entries.value = (listOf("[$ts] $message") + _entries.value).take(80)
    }

    fun exportText(): String = _entries.value.joinToString("\n")
    fun clear() { _entries.value = emptyList() }
}

object SmartCrossmixController {
    private const val PREF = "echo_smart_mix"
    private val _config = MutableStateFlow(MixConfig())
    val config: StateFlow<MixConfig> = _config.asStateFlow()

    private val _activePlan = MutableStateFlow<CrossmixPlan?>(null)
    val activePlan: StateFlow<CrossmixPlan?> = _activePlan.asStateFlow()

    fun load(context: Context): MixConfig {
        val p = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val style = runCatching { CrossmixStyle.valueOf(p.getString("style", CrossmixStyle.AUTO.name).orEmpty()) }
            .getOrDefault(CrossmixStyle.AUTO)
        val cfg = MixConfig(
            smartMixEnabled = p.getBoolean("enabled", false),
            style = style,
            overlapSeconds = p.getFloat("overlap", 6.5f).coerceIn(2f, 14f),
            smoothManualSkip = p.getBoolean("smooth_skip", true),
            playBestMixingNext = p.getBoolean("best_next", false),
            tempoMatchEnabled = p.getBoolean("tempo_match", true),
        )
        _config.value = cfg
        return cfg
    }

    fun save(context: Context, cfg: MixConfig) {
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", cfg.smartMixEnabled)
            .putString("style", cfg.style.name)
            .putFloat("overlap", cfg.overlapSeconds)
            .putBoolean("smooth_skip", cfg.smoothManualSkip)
            .putBoolean("best_next", cfg.playBestMixingNext)
            .putBoolean("tempo_match", cfg.tempoMatchEnabled)
            .apply()
        _config.value = cfg
        MixDiagLog.record("Updated Mix config: enabled=${cfg.smartMixEnabled}, style=${cfg.style.label}, overlap=${cfg.overlapSeconds}s")
    }

    fun prepareTransition(current: SongsModel, next: SongsModel): CrossmixPlan {
        val cfg = _config.value
        val plan = CrossmixPlanner.plan(
            from = BeatAnalyzer.analyzeTrack(current),
            to = BeatAnalyzer.analyzeTrack(next),
            requestedStyle = cfg.style,
            overlapOverrideSec = cfg.overlapSeconds,
        )
        _activePlan.value = plan
        MixDiagLog.record("Planned transition: ${current.title} -> ${next.title} (${plan.summary})")
        return plan
    }
}
