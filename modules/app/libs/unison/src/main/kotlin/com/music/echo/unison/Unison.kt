package com.music.echo.unison

import com.music.echo.unison.models.UnisonEntry
import com.music.echo.unison.models.UnisonResponse
import com.music.echo.unison.models.UnisonSearchResponse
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

object Unison {
    private const val BASE_URL = "https://unison.echomusic.fun/api/v1"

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

    suspend fun fetchByVideoId(videoId: String): UnisonEntry? = runCatching {
        val resp = client.get("$BASE_URL/lyrics/video/$videoId")
        if (resp.status == HttpStatusCode.OK) resp.body<UnisonResponse>().entry else null
    }.getOrNull()

    suspend fun fetchByMetadata(title: String, artist: String, durationSec: Int = -1): UnisonEntry? = runCatching {
        val resp = client.get("$BASE_URL/lyrics") {
            parameter("title", title)
            parameter("artist", artist)
            if (durationSec > 0) parameter("duration", durationSec)
        }
        if (resp.status == HttpStatusCode.OK) resp.body<UnisonResponse>().entry else null
    }.getOrNull()

    suspend fun searchEntries(query: String): List<UnisonEntry> = runCatching {
        val resp = client.get("$BASE_URL/lyrics/search") {
            parameter("q", query)
        }
        if (resp.status == HttpStatusCode.OK) resp.body<UnisonSearchResponse>().results else emptyList()
    }.getOrDefault(emptyList())

    suspend fun getLyrics(videoId: String?, title: String, artist: String, durationSec: Int = -1): Result<String> = runCatching {
        val entry = videoId?.takeIf { it.isNotBlank() }?.let { fetchByVideoId(it) }
            ?: fetchByMetadata(title, artist, durationSec)
        val text = entry?.syncedLyrics?.takeIf { it.isNotBlank() }
            ?: entry?.plainLyrics?.takeIf { it.isNotBlank() }
            ?: error("Unison lyrics not found")
        text
    }

    suspend fun getAllLyrics(title: String, artist: String, onResult: (String) -> Unit) {
        searchEntries("$title $artist").forEach { entry ->
            val lrc = entry.syncedLyrics?.takeIf { it.isNotBlank() } ?: entry.plainLyrics
            if (!lrc.isNullOrBlank()) onResult(lrc)
        }
    }
}
