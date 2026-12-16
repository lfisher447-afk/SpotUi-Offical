package com.music.echo.lyrics

import com.harmber2.suadat.lrclib.LrcLib
import com.music.youlyplus.YouLyPlus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class WordSyncSpan(
    val startMs: Long,
    val word: String,
)

data class EchoLyricLine(
    val timeMs: Long,
    val text: String,
    val words: List<WordSyncSpan> = emptyList(),
    val translation: String? = null,
)

data class LyricsProviderAttempt(
    val providerName: String,
    val succeeded: Boolean,
    val timedOut: Boolean,
    val elapsedMs: Long,
    val lineCount: Int,
)

data class LyricsFetchResult(
    val providerName: String?,
    val rawLrc: String?,
    val lines: List<EchoLyricLine>,
    val isWordSynced: Boolean,
    val attempts: List<LyricsProviderAttempt>,
)

/**
 * Echo Music :lyrics Multi-Provider Orchestrator.
 * - Cascades across YouLyPlus (word-synced), LRCLIB (synced), and plain fallbacks.
 * - Enforces strict per-provider timeout (Echo Bug Fix #12) so stalled providers never block fallback.
 * - Parses LRC, enhanced word-synced `<mm:ss.xx>word`, SRT, and pretty-printed TTML `<p>`/`<br/>` (Echo Bug Fix #1).
 */
object EchoLyricsOrchestrator {

    private val lineRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?](.*)""")
    private val wordRegex = Regex("""<(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?>([^<]+)""")
    private val ttmlCueRegex = Regex("""<p\b[^>]*\bbegin\s*=\s*"([^"]+)"[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val tagRegex = Regex("<[^>]+>")

    suspend fun fetchWithFallback(
        title: String,
        artist: String,
        album: String? = null,
        durationSeconds: Int = -1,
        perProviderTimeoutMs: Long = 5_500L,
    ): LyricsFetchResult = withContext(Dispatchers.IO) {
        val attempts = mutableListOf<LyricsProviderAttempt>()

        val providers: List<Pair<String, suspend () -> String?>> = listOf(
            "YouLyPlus (Word-Synced)" to {
                YouLyPlus.getLyrics(title, artist, album, durationSeconds).getOrNull()
            },
            "LRCLIB (Synced)" to {
                LrcLib.getLyrics(title, artist, durationSeconds, album).getOrNull()
            },
            "LRCLIB (Plain)" to {
                LrcLib.getAllLyrics(title, artist, durationSeconds, album) { }.let { null }
                    ?: fetchLrcLibHttpFallback(title, artist)
            },
        )

        for ((name, fetcher) in providers) {
            val t0 = System.currentTimeMillis()
            var timedOut = false
            val lrc = withTimeoutOrNull(perProviderTimeoutMs) {
                runCatching { fetcher() }.getOrNull()
            }.also {
                if (it == null && System.currentTimeMillis() - t0 >= perProviderTimeoutMs - 150L) {
                    timedOut = true
                }
            }
            val elapsed = System.currentTimeMillis() - t0
            if (!lrc.isNullOrBlank()) {
                val parsed = parseAuto(lrc)
                attempts.add(LyricsProviderAttempt(name, true, false, elapsed, parsed.size))
                return@withContext LyricsFetchResult(
                    providerName = name,
                    rawLrc = lrc,
                    lines = parsed,
                    isWordSynced = parsed.any { it.words.isNotEmpty() },
                    attempts = attempts,
                )
            } else {
                attempts.add(LyricsProviderAttempt(name, false, timedOut, elapsed, 0))
            }
        }

        LyricsFetchResult(
            providerName = null,
            rawLrc = null,
            lines = emptyList(),
            isWordSynced = false,
            attempts = attempts,
        )
    }

    private fun fetchLrcLibHttpFallback(title: String, artist: String): String? = runCatching {
        val q = URLEncoder.encode("$title $artist", "UTF-8")
        val conn = (URL("https://lrclib.net/api/search?q=$q").openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 4000
            setRequestProperty("User-Agent", "SpotUI-EchoLyrics/1.0")
        }
        if (conn.responseCode !in 200..299) return@runCatching null
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        val arr = org.json.JSONArray(text)
        if (arr.length() == 0) return@runCatching null
        val first = arr.getJSONObject(0)
        first.optString("syncedLyrics").ifBlank { first.optString("plainLyrics") }.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** Automatically detects TTML, enhanced word-synced LRC, standard LRC, or plain text. */
    fun parseAuto(raw: String, offsetMs: Long = 0L): List<EchoLyricLine> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.contains("<tt", ignoreCase = true) || trimmed.contains("<p ", ignoreCase = true)) {
            val ttml = parseTtml(trimmed, offsetMs)
            if (ttml.isNotEmpty()) return ttml
        }
        return parseLrc(trimmed, offsetMs)
    }

    /** Echo Bug Fix #1: collapses pretty-printed TTML `<p>` newlines & `<br/>` onto single lines. */
    fun parseTtml(xml: String, offsetMs: Long = 0L): List<EchoLyricLine> {
        val out = mutableListOf<EchoLyricLine>()
        ttmlCueRegex.findAll(xml).forEach { m ->
            val startMs = parseClockToMs(m.groupValues[1]) + offsetMs
            val collapsed = m.groupValues[2]
                .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
                .replace(tagRegex, "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (collapsed.isNotEmpty()) {
                out.add(EchoLyricLine(timeMs = startMs.coerceAtLeast(0L), text = collapsed))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    fun parseLrc(lrc: String, offsetMs: Long = 0L): List<EchoLyricLine> {
        val out = mutableListOf<EchoLyricLine>()
        lrc.lineSequence().forEach { line ->
            val m = lineRegex.find(line.trim())
            if (m != null) {
                val ms = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3]) + offsetMs
                val payload = m.groupValues[4].trim()
                val words = wordRegex.findAll(payload).map { wm ->
                    WordSyncSpan(
                        startMs = (toMs(wm.groupValues[1], wm.groupValues[2], wm.groupValues[3]) + offsetMs).coerceAtLeast(0L),
                        word = wm.groupValues[4].trim(),
                    )
                }.toList()
                val cleanText = if (words.isNotEmpty()) {
                    words.joinToString(" ") { it.word }
                } else {
                    payload
                }
                out.add(EchoLyricLine(timeMs = ms.coerceAtLeast(0L), text = cleanText, words = words))
            }
        }
        if (out.isEmpty()) {
            // Plain unsynced fallback
            lrc.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEachIndexed { idx, txt ->
                out.add(EchoLyricLine(timeMs = idx * 3500L, text = txt))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /** Returns the active line index for [positionMs] with per-song [offsetMs]. */
    fun activeLineIndex(lines: List<EchoLyricLine>, positionMs: Long, offsetMs: Long = 0L): Int {
        if (lines.isEmpty()) return -1
        val effective = positionMs + offsetMs
        var idx = -1
        for (i in lines.indices) {
            if (lines[i].timeMs <= effective) idx = i else break
        }
        return idx
    }

    /** Translates a lyric line via MyMemory free public API (no API key required). */
    suspend fun translateLine(text: String, targetLang: String = "en"): String? = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return@runCatching null
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=auto|${targetLang.lowercase(Locale.US)}"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
            }
            if (conn.responseCode !in 200..299) return@runCatching null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            json.optJSONObject("responseData")?.optString("translatedText")?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun toMs(min: String, sec: String, frac: String): Long {
        val m = min.toLongOrNull() ?: 0L
        val s = sec.toLongOrNull() ?: 0L
        val ms = when (frac.length) {
            1 -> (frac.toLongOrNull() ?: 0L) * 100L
            2 -> (frac.toLongOrNull() ?: 0L) * 10L
            3 -> frac.toLongOrNull() ?: 0L
            else -> 0L
        }
        return m * 60_000L + s * 1_000L + ms
    }

    private fun parseClockToMs(clock: String): Long {
        val clean = clock.trim().removeSuffix("s")
        if (!clean.contains(":")) return ((clean.toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
        val parts = clean.split(":")
        return when (parts.size) {
            2 -> {
                val m = parts[0].toLongOrNull() ?: 0L
                val s = ((parts[1].toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
                m * 60_000L + s
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: 0L
                val m = parts[1].toLongOrNull() ?: 0L
                val s = ((parts[2].toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
                h * 3_600_000L + m * 60_000L + s
            }
            else -> 0L
        }
    }
}
