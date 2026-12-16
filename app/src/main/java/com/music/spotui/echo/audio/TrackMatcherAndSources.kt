package com.music.spotui.echo.audio

import com.music.echo.metadata.cleaner.MetadataCleaner
import com.music.echo.unison.Unison
import com.music.youlyplus.YouLyPlus
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * Strict track matcher ported from Echo Music (Bug fixes #4 and #26):
 * - Enforces core-title matching
 * - Rejects alternate versions (Slowed, Sped Up, Nightcore, Remix, Acoustic, Live, Karaoke,
 *   Instrumental, 8D, Cover, Soundtrack, Remake) unless explicitly requested in the target title.
 * - Supports Monochrome artistNames lists and millisecond durations.
 */
object TrackMatcher {
    private val alternateVersionTokens = listOf(
        "slowed", "sped up", "speed up", "nightcore", "8d", "remix", "bootleg",
        "acoustic", "unplugged", "live", "karaoke", "instrumental", "cover",
        "soundtrack", "ost", "remake", "tribute", "lofi", "lo-fi", "reverb",
    )

    data class CandidateTrack(
        val id: String,
        val title: String,
        val artistNames: List<String>,
        val durationMs: Long,
        val source: String = "",
    )

    fun normalizeCoreTitle(raw: String): String {
        val cleaned = MetadataCleaner.clean(raw).title.lowercase()
        return cleaned.replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun isAlternateVersionMismatch(expectedTitle: String, candidateTitle: String): Boolean {
        val expLower = expectedTitle.lowercase()
        val candLower = candidateTitle.lowercase()
        for (token in alternateVersionTokens) {
            val candHas = Regex("""\b${Regex.escape(token)}\b""").containsMatchIn(candLower)
            val expHas = Regex("""\b${Regex.escape(token)}\b""").containsMatchIn(expLower)
            if (candHas && !expHas) return true
        }
        return false
    }

    fun scoreCandidate(
        expectedTitle: String,
        expectedArtists: List<String>,
        expectedDurationMs: Long,
        candidate: CandidateTrack,
    ): Int {
        if (isAlternateVersionMismatch(expectedTitle, candidate.title)) return -1000

        val expCore = normalizeCoreTitle(expectedTitle)
        val candCore = normalizeCoreTitle(candidate.title)
        if (expCore.isBlank() || candCore.isBlank()) return -500

        val titleScore = when {
            expCore == candCore -> 100
            candCore.contains(expCore) || expCore.contains(candCore) -> 75
            else -> {
                val expTokens = expCore.split(" ").filter { it.length > 1 }.toSet()
                val candTokens = candCore.split(" ").filter { it.length > 1 }.toSet()
                val overlap = expTokens.intersect(candTokens).size
                val ratio = overlap.toFloat() / expTokens.size.coerceAtLeast(1)
                if (ratio < 0.6f) return -500 else (ratio * 70f).toInt()
            }
        }

        val expArtistNorm = expectedArtists.map { it.lowercase().trim() }.filter { it.isNotBlank() }
        val candArtistNorm = candidate.artistNames.map { it.lowercase().trim() }.filter { it.isNotBlank() }
        val artistScore = if (expArtistNorm.isEmpty()) {
            20
        } else if (expArtistNorm.any { ea -> candArtistNorm.any { ca -> ca.contains(ea) || ea.contains(ca) } }) {
            50
        } else {
            -40
        }

        val durationScore = if (expectedDurationMs > 5_000L && candidate.durationMs > 5_000L) {
            val diffSec = abs(expectedDurationMs - candidate.durationMs) / 1000L
            when {
                diffSec <= 3L -> 35
                diffSec <= 8L -> 20
                diffSec <= 15L -> 0
                else -> -80
            }
        } else {
            0
        }

        return titleScore + artistScore + durationScore
    }

    fun bestMatch(
        expectedTitle: String,
        expectedArtists: List<String>,
        expectedDurationMs: Long,
        candidates: List<CandidateTrack>,
        minScore: Int = 80,
    ): CandidateTrack? = candidates
        .map { it to scoreCandidate(expectedTitle, expectedArtists, expectedDurationMs, it) }
        .filter { it.second >= minScore }
        .maxByOrNull { it.second }
        ?.first
}

/**
 * Multi-provider lyrics resolver with per-provider stall timeouts (Echo bug fix #12).
 * Queries YouLyPlus (word-synced) and Unison alongside SpotUI's existing providers.
 */
object EchoLyricsAggregator {
    data class ResolvedLyrics(
        val text: String,
        val provider: String,
        val isWordSynced: Boolean,
    )

    suspend fun fetchWithTimeouts(
        videoId: String?,
        title: String,
        artist: String,
        album: String? = null,
        durationSeconds: Int = -1,
        perProviderTimeoutMs: Long = 5_500L,
    ): ResolvedLyrics? {
        val cleaned = MetadataCleaner.clean(title, artist)
        val cleanTitle = cleaned.title.ifBlank { title }
        val cleanArtist = cleaned.artists.firstOrNull().orEmpty().ifBlank { artist }

        // 1. Word-synced YouLyPlus
        val youLy = withTimeoutOrNull(perProviderTimeoutMs) {
            YouLyPlus.getLyrics(cleanTitle, cleanArtist, album, durationSeconds).getOrNull()
        }
        if (!youLy.isNullOrBlank()) {
            return ResolvedLyrics(
                text = youLy,
                provider = "YouLyPlus",
                isWordSynced = youLy.contains("<") && youLy.contains(">"),
            )
        }

        // 2. Unison lyrics provider
        val unison = withTimeoutOrNull(perProviderTimeoutMs) {
            Unison.getLyrics(videoId, cleanTitle, cleanArtist, durationSeconds).getOrNull()
        }
        if (!unison.isNullOrBlank()) {
            return ResolvedLyrics(
                text = unison,
                provider = "Unison",
                isWordSynced = false,
            )
        }
        return null
    }
}
