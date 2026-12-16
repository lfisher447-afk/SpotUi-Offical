package echo.music.iad1tya.applecanvas

import echo.music.iad1tya.canvas.AppleMusicArtistBackgroundProvider
import echo.music.iad1tya.canvas.AppleMusicTokenProvider
import echo.music.iad1tya.canvas.CanvasArtwork
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap

object AppleMusicCanvasProvider {
    private val cache = ConcurrentHashMap<String, CanvasArtwork?>()
    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) { connectTimeoutMillis = 5_000; requestTimeoutMillis = 8_000 }
        }
    }

    suspend fun getBySongArtist(song: String, artist: String, storefront: String = "us"): CanvasArtwork? {
        val key = "${song.lowercase().trim()}|${artist.lowercase().trim()}|$storefront"
        if (cache.containsKey(key)) return cache[key]
        val result = runCatching {
            val token = AppleMusicTokenProvider.getToken() ?: return@runCatching null
            val resp = client.get("https://amp-api.music.apple.com/v1/catalog/$storefront/search") {
                header("Authorization", "Bearer $token")
                header("Origin", "https://music.apple.com")
                parameter("term", "$song $artist")
                parameter("types", "songs,albums")
                parameter("limit", 3)
                parameter("extend", "editorialVideo")
            }
            if (resp.status != HttpStatusCode.OK) return@runCatching null
            val root = json.parseToJsonElement(resp.bodyAsText()).jsonObject["results"]?.jsonObject ?: return@runCatching null
            val albums = root["albums"]?.jsonObject?.get("data")?.jsonArray.orEmpty()
            for (el in albums) {
                val attrs = el.jsonObject["attributes"]?.jsonObject ?: continue
                val url = AppleMusicArtistBackgroundProvider.extractEditorialVideoUrl(attrs)
                if (!url.isNullOrBlank()) {
                    return@runCatching CanvasArtwork(
                        name = attrs["name"]?.jsonPrimitive?.contentOrNull ?: song,
                        artist = attrs["artistName"]?.jsonPrimitive?.contentOrNull ?: artist,
                        animatedUrl = url,
                        source = "Apple Music Motion",
                    )
                }
            }
            null
        }.getOrNull()
        cache[key] = result
        return result
    }
}
