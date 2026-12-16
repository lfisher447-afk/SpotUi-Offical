package echo.music.iad1tya.canvas

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class CanvasArtwork(
    val name: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val staticUrl: String? = null,
    val animatedUrl: String? = null,
    val source: String = "",
) {
    val preferredAnimationUrl: String? get() = animatedUrl?.takeIf { it.isNotBlank() }
}

object AppleMusicTokenProvider {
    private val client by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 8_000
            }
        }
    }

    @Volatile private var cachedToken: String? = null
    @Volatile private var cachedAtMs: Long = 0L
    private const val TTL_MS = 30 * 60 * 1000L

    fun clearToken() {
        cachedToken = null
        cachedAtMs = 0L
    }

    suspend fun getToken(): String? {
        val now = System.currentTimeMillis()
        cachedToken?.takeIf { now - cachedAtMs < TTL_MS }?.let { return it }
        val fresh = fetchLiveToken()
        if (!fresh.isNullOrBlank()) {
            cachedToken = fresh
            cachedAtMs = now
        }
        return fresh
    }

    private suspend fun fetchLiveToken(): String? = runCatching {
        val html = client.get("https://music.apple.com/us/browse").bodyAsText()
        val jsMatch = Regex("""/assets/index~[a-zA-Z0-9._-]+\.js""").find(html)?.value ?: return null
        val bundle = client.get("https://music.apple.com$jsMatch").bodyAsText()
        Regex("""eyJhbGciOiJFUzI1NiIsInR5cCI6IkpXVCIsImtpZCI6[^"']+""").find(bundle)?.value
    }.getOrNull()
}

object AppleMusicArtistBackgroundProvider {
    private data class CacheEntry(val artwork: CanvasArtwork?, val cachedAt: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) { connectTimeoutMillis = 5_000; requestTimeoutMillis = 8_000 }
        }
    }

    suspend fun getByArtistName(artistName: String, storefront: String = "us"): CanvasArtwork? {
        val key = "${artistName.trim().lowercase()}|$storefront"
        cache[key]?.takeIf { System.currentTimeMillis() - it.cachedAt < 30 * 60_000L }?.let { return it.artwork }
        val result = searchAndFetchArtistMotion(artistName, storefront)
        cache[key] = CacheEntry(result, System.currentTimeMillis())
        return result
    }

    private suspend fun searchAndFetchArtistMotion(artistName: String, storefront: String): CanvasArtwork? = runCatching {
        val token = AppleMusicTokenProvider.getToken() ?: return null
        val resp = client.get("https://amp-api.music.apple.com/v1/catalog/$storefront/search") {
            header("Authorization", "Bearer $token")
            header("Origin", "https://music.apple.com")
            parameter("term", artistName)
            parameter("types", "artists,songs")
            parameter("limit", 3)
            parameter("extend", "editorialVideo")
        }
        if (resp.status != HttpStatusCode.OK) return null
        val root = json.parseToJsonElement(resp.bodyAsText()).jsonObject
        val results = root["results"]?.jsonObject ?: return null
        val artistData = results["artists"]?.jsonObject?.get("data")?.jsonArray?.firstOrNull()?.jsonObject
        val artistAttrs = artistData?.get("attributes")?.jsonObject
        val artistMotion = artistAttrs?.let(::extractEditorialVideoUrl)
        if (!artistMotion.isNullOrBlank()) {
            return CanvasArtwork(
                name = artistAttrs["name"]?.jsonPrimitive?.contentOrNull,
                artist = artistName,
                animatedUrl = artistMotion,
                source = "Apple Music Artist Motion",
            )
        }
        // Fallback: top song motion artwork with track name badge
        val topSong = results["songs"]?.jsonObject?.get("data")?.jsonArray?.firstOrNull()?.jsonObject
        val songAttrs = topSong?.get("attributes")?.jsonObject
        val songMotion = songAttrs?.let(::extractEditorialVideoUrl)
        if (!songMotion.isNullOrBlank()) {
            return CanvasArtwork(
                name = songAttrs["name"]?.jsonPrimitive?.contentOrNull,
                artist = songAttrs["artistName"]?.jsonPrimitive?.contentOrNull ?: artistName,
                animatedUrl = songMotion,
                source = "Apple Music Top Song Motion",
            )
        }
        null
    }.getOrNull()

    fun extractEditorialVideoUrl(attributes: JsonObject): String? {
        val ev = attributes["editorialVideo"]?.jsonObject ?: return null
        for (slot in listOf("motionDetailTall", "motionDetailSquare", "motionSquareVideo1x1", "motionArtistWide16x9")) {
            val url = ev[slot]?.jsonObject?.get("video")?.jsonPrimitive?.contentOrNull
            if (!url.isNullOrBlank()) return url
        }
        return null
    }
}

object TidalCanvasProvider {
    private data class CacheEntry(val artwork: CanvasArtwork?, val cachedAt: Long)
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) { connectTimeoutMillis = 5_000; requestTimeoutMillis = 7_500 }
        }
    }

    suspend fun getBySongArtist(song: String, artist: String): CanvasArtwork? {
        val key = "song:${song.lowercase().trim()}|${artist.lowercase().trim()}"
        cache[key]?.takeIf { System.currentTimeMillis() - it.cachedAt < 30 * 60_000L }?.let { return it.artwork }
        val artwork = searchOnTidal("$song $artist", song, artist)
        cache[key] = CacheEntry(artwork, System.currentTimeMillis())
        return artwork
    }

    suspend fun getByAlbumArtist(album: String, artist: String): CanvasArtwork? {
        val key = "album:${album.lowercase().trim()}|${artist.lowercase().trim()}"
        cache[key]?.takeIf { System.currentTimeMillis() - it.cachedAt < 30 * 60_000L }?.let { return it.artwork }
        val artwork = searchOnTidal("$album $artist", album, artist)
        cache[key] = CacheEntry(artwork, System.currentTimeMillis())
        return artwork
    }

    private suspend fun searchOnTidal(query: String, title: String, artist: String): CanvasArtwork? = runCatching {
        val resp = client.get("https://api.tidal.com/v1/search/tracks") {
            parameter("query", query)
            parameter("limit", 3)
            parameter("countryCode", "US")
        }
        if (resp.status != HttpStatusCode.OK) return null
        val root = json.parseToJsonElement(resp.bodyAsText()).jsonObject
        val items = root["items"]?.jsonArray ?: return null
        for (el in items) {
            val album = el.jsonObject["album"]?.jsonObject ?: continue
            val videoCover = album["videoCover"]?.jsonPrimitive?.contentOrNull
            if (!videoCover.isNullOrBlank()) {
                return CanvasArtwork(
                    name = title,
                    artist = artist,
                    animatedUrl = formatVideoUrl(videoCover),
                    source = "Tidal Canvas",
                )
            }
        }
        null
    }.getOrNull()

    fun formatVideoUrl(uuid: String): String {
        val path = uuid.replace('-', '/')
        return "https://resources.tidal.com/videos/$path/1280x1280.mp4"
    }
}
