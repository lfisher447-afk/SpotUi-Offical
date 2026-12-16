package echo.music.iad1tya.echomusiccanvas

import echo.music.iad1tya.canvas.CanvasArtwork
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class EchoMusicCanvasItem(
    val title: String = "",
    val artist: String = "",
    val videoUrl: String = "",
    val staticUrl: String? = null,
)

@Serializable
data class EchoMusicCanvasManifest(
    val items: List<EchoMusicCanvasItem> = emptyList(),
)

object EchoMusicCanvasProvider {
    private const val MANIFEST_URL = "https://raw.githubusercontent.com/echo-music-app/canvas-manifest/main/manifest.json"
    private val cache = ConcurrentHashMap<String, CanvasArtwork?>()
    @Volatile private var manifestCache: EchoMusicCanvasManifest? = null
    @Volatile private var manifestFetchedAtMs: Long = 0L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) { connectTimeoutMillis = 5_000; requestTimeoutMillis = 7_000 }
        }
    }

    suspend fun fetchManifest(): EchoMusicCanvasManifest? {
        val now = System.currentTimeMillis()
        manifestCache?.takeIf { now - manifestFetchedAtMs < 60 * 60_000L }?.let { return it }
        val loaded = runCatching {
            val resp = client.get(MANIFEST_URL)
            if (resp.status == HttpStatusCode.OK) {
                json.decodeFromString<EchoMusicCanvasManifest>(resp.bodyAsText())
            } else {
                null
            }
        }.getOrNull()
        if (loaded != null) {
            manifestCache = loaded
            manifestFetchedAtMs = now
        }
        return loaded
    }

    suspend fun getBySongArtist(song: String, artist: String): CanvasArtwork? {
        val key = "${song.lowercase().trim()}|${artist.lowercase().trim()}"
        if (cache.containsKey(key)) return cache[key]
        val manifest = fetchManifest() ?: return null
        val match = manifest.items.firstOrNull {
            it.title.equals(song.trim(), ignoreCase = true) &&
                it.artist.contains(artist.trim(), ignoreCase = true)
        }
        val result = match?.takeIf { it.videoUrl.isNotBlank() }?.let {
            CanvasArtwork(
                name = it.title,
                artist = it.artist,
                staticUrl = it.staticUrl,
                animatedUrl = it.videoUrl,
                source = "Echo Canvas",
            )
        }
        cache[key] = result
        return result
    }
}
