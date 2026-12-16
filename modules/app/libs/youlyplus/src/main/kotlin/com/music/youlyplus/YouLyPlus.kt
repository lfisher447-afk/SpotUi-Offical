package com.music.youlyplus

import com.music.youlyplus.models.LyricsItem
import com.music.youlyplus.models.LyricsResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import java.util.Locale

/**
 * Word-synced / syllable-synced lyrics provider ported from Echo Music (:youlyplus).
 * Includes strict per-server timeouts so stalled mirrors fail fast and fallback providers can proceed.
 */
object YouLyPlus {
    private val servers = listOf(
        "https://lyricsplus.prjktla.workers.dev",
        "https://lyrics-plus-backend.vercel.app",
    )

    private val client by lazy {
        HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; isLenient = true })
            }
            install(HttpTimeout) {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 7_500
                socketTimeoutMillis = 6_000
            }
        }
    }

    suspend fun getLyrics(
        title: String,
        artist: String,
        album: String? = null,
        durationSeconds: Int = -1,
    ): Result<String> = runCatching {
        for (server in servers) {
            val response = runCatching { fetchFromServer(server, title, artist, album, durationSeconds) }.getOrNull()
            if (response != null && response.lyrics.isNotEmpty()) {
                val lrc = convertToLrc(response.lyrics)
                if (lrc.isNotBlank()) return@runCatching lrc
            }
        }
        error("No YouLyPlus lyrics found for $title - $artist")
    }

    suspend fun getAllLyrics(
        title: String,
        artist: String,
        album: String? = null,
        durationSeconds: Int = -1,
        onResult: (String) -> Unit,
    ) {
        for (server in servers) {
            val response = runCatching { fetchFromServer(server, title, artist, album, durationSeconds) }.getOrNull()
            if (response != null && response.lyrics.isNotEmpty()) {
                val lrc = convertToLrc(response.lyrics)
                if (lrc.isNotBlank()) onResult(lrc)
            }
        }
    }

    private suspend fun fetchFromServer(
        baseUrl: String,
        title: String,
        artist: String,
        album: String?,
        durationSeconds: Int,
    ): LyricsResponse? {
        val http = client.get("$baseUrl/v2/lyrics/get") {
            parameter("title", title)
            parameter("artist", artist)
            if (!album.isNullOrBlank()) parameter("album", album)
            if (durationSeconds > 0) parameter("duration", durationSeconds)
        }
        if (http.status != HttpStatusCode.OK) return null
        return http.body<LyricsResponse>()
    }

    fun convertToLrc(items: List<LyricsItem>): String {
        if (items.isEmpty()) return ""
        return items.joinToString("\n") { line ->
            val lineStamp = formatTime(line.time)
            val syllables = line.syllabus
            if (syllables.isNullOrEmpty()) {
                "[$lineStamp]${line.text.trim()}"
            } else {
                val sb = StringBuilder()
                sb.append("[$lineStamp]")
                val wordBuf = StringBuilder()
                var wordStart = -1L
                fun flushWord() {
                    val word = wordBuf.toString().trim()
                    if (word.isNotEmpty()) {
                        val t = if (wordStart >= 0L) wordStart else line.time
                        sb.append("<${formatTime(t)}>$word ")
                    }
                    wordBuf.clear()
                    wordStart = -1L
                }
                for (syl in syllables) {
                    if (wordStart < 0L) wordStart = syl.time
                    wordBuf.append(syl.text)
                    if (syl.text.endsWith(" ")) flushWord()
                }
                flushWord()
                sb.toString().trimEnd()
            }
        }
    }

    fun formatTime(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val minutes = clamped / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val hundredths = (clamped % 1_000L) / 10L
        return String.format(Locale.US, "%02d:%02d.%02d", minutes, seconds, hundredths)
    }
}
