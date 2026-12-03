package com.music.spotui.data.api

import android.util.Log
import com.music.spotui.MyApplication
import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.Lyrics
import com.music.spotui.data.preferences.LyricsCachePref
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Synced lyrics. Primary source is Spotify's own color-lyrics endpoint (the
 * exact synced lyrics the official client shows, fetched by track id) — with
 * LRCLIB (lrclib.net, free + key-less) as the fallback for tracks Spotify has
 * no lyrics for or when the track id isn't known.
 *
 * LRCLIB asks clients to send a descriptive User-Agent; we oblige.
 */
object LyricsApi {
    private const val BASE = "https://lrclib.net/api"
    private const val UA = "SpotuiSpotifyClone (https://github.com/)"

    private val httpClient = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 16
        })
        .connectionPool(ConnectionPool(8, 3, TimeUnit.MINUTES))
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // In-memory cache keyed by "title|artist" so re-opening the lyrics view (or the
    // inline card + full-screen view, which both request the same track) is instant
    // and we never re-hit the network for a track we already resolved this session.
    // A miss is cached too, but only for MISS_RETRY_MS — a "not found" is often just
    // a timeout / flaky network, not a fact, so it becomes retryable.
    private class Miss(val at: Long = System.currentTimeMillis())
    private const val MISS_RETRY_MS = 120_000L

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Any>() // Lyrics | Miss
    private val prefetchScope =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    private fun cacheKey(title: String, artist: String) =
        "${cleanTitle(title).lowercase()}|${artist.substringBefore(",").trim().lowercase()}"

    // Strip the noise Spotify puts in titles that LRCLIB doesn't know about:
    // "Song - 2011 Remaster", "Song (feat. X)", "Song [Bonus Track]".
    private val featTag = Regex("""\s*[(\[][^)\]]*(feat\.?|ft\.?|with )[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
    private val bracketTag = Regex("""\s*[(\[][^)\]]*(remaster|remastered|live|version|edit|mono|stereo|deluxe|bonus)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
    private fun cleanTitle(title: String) =
        title.substringBefore(" - ")
            .replace(featTag, "")
            .replace(bracketTag, "")
            .trim()

    // Play-queue registry: "title|artist" → Spotify track id, seeded by
    // CurrentSongState.updateQueue so we can hit Spotify's own lyrics endpoint
    // (the exact lyrics the official client shows) before falling back to LRCLIB.
    private val trackIds = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun registerTracks(songs: List<com.music.spotui.data.entity.SongsModel>) {
        for (s in songs) {
            if (s.spotifyTrackId.isNotBlank() && s.title.isNotBlank()) {
                trackIds[cacheKey(s.title, s.singer)] = s.spotifyTrackId
            }
        }
    }

    /** Remove any cached entry (hit or miss) so the next fetch starts fresh. */
    fun removeFromCache(title: String, artist: String) {
        cache.remove(cacheKey(title, artist))
    }

    /** Evict stale/excess in-memory lyrics and track id mappings under memory pressure. */
    fun trimCache(aggressive: Boolean = false): Int {
        var removed = 0
        if (aggressive) {
            removed += cache.size + trackIds.size
            cache.clear()
            trackIds.clear()
            return removed
        }
        val iter = cache.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.value is Miss) {
                iter.remove()
                removed++
            }
        }
        if (cache.size > 60) {
            val overflow = cache.keys.take(cache.size - 60)
            for (k in overflow) {
                if (cache.remove(k) != null) removed++
            }
        }
        if (trackIds.size > 250) {
            val overflow = trackIds.keys.take(trackIds.size - 250)
            for (k in overflow) {
                if (trackIds.remove(k) != null) removed++
            }
        }
        return removed
    }

    /** Warm the cache for a track in the background (call when playback starts). */
    fun prefetch(title: String, artist: String, album: String, durationSec: Int = 0) {
        if (title.isBlank()) return
        val key = cacheKey(title, artist)
        val cached = cache[key]
        if (cached is Lyrics) return
        if (cached is Miss && System.currentTimeMillis() - cached.at < MISS_RETRY_MS) return
        // Disk cache is already warm — populate in-memory cache without network.
        val appContext = MyApplication.instanceOrNull
        if (appContext != null) {
            LyricsCachePref.get(appContext, key)?.let { disk ->
                cache[key] = disk
                return
            }
        }
        prefetchScope.launch { runCatching { fetch(title, artist, album, durationSec) } }
    }

    suspend fun fetch(title: String, artist: String, album: String, durationSec: Int): Lyrics? {
        val key = cacheKey(title, artist)
        when (val cached = cache[key]) {
            is Lyrics -> return cached
            is Miss -> if (System.currentTimeMillis() - cached.at < MISS_RETRY_MS) return null
        }

        // 2nd-level cache: disk (survives process death). No expiry — lyrics are
        // static content that never change for a given song.
        val ctx = MyApplication.instanceOrNull
        if (ctx != null) {
            LyricsCachePref.get(ctx, key)?.let { disk ->
                cache[key] = disk
                return disk
            }
        }

        val primaryArtist = artist.substringBefore(",").trim()
        val cleaned = cleanTitle(title)

        val appContext = MyApplication.instanceOrNull
        if (appContext != null) {
            ModuleLibsBridge.syncRuntimeConfiguration(appContext)
        }
        val spotifyAllowed = appContext == null || com.music.spotui.data.preferences.ModuleLibsConfig.isModuleEnabled(
            appContext,
            com.music.spotui.data.preferences.SpotuiModuleId.SPOTIFY,
        )
        val innertubeAllowed = appContext == null || com.music.spotui.data.preferences.ModuleLibsConfig.isModuleEnabled(
            appContext,
            com.music.spotui.data.preferences.SpotuiModuleId.INNERTUBE,
        )

        // 1) Spotify's own color-lyrics — the exact synced lyrics the official app
        //    shows, keyed by track id, so no title/artist matching can go wrong.
        // 2) Full `modules/app/libs` waterfall (BetterLyrics TTML, Paxsenix, LrcLib, SimpMusic, KuGou).
        // 3) Direct LRCLIB concurrent exact + fuzzy fallback & InnerTube lyrics fallback.
        val result = (if (spotifyAllowed) fromSpotify(key) else null)
            ?: ModuleLibsBridge.fetchModuleLyrics(
                context = appContext,
                title = cleaned,
                artist = primaryArtist,
                album = album,
                durationSec = durationSec,
            )
            ?: (kotlinx.coroutines.coroutineScope {
                val exact = async(kotlinx.coroutines.Dispatchers.IO) {
                    getExact(cleaned, primaryArtist, album, durationSec)
                }
                val fuzzy = async(kotlinx.coroutines.Dispatchers.IO) {
                    search(cleaned, primaryArtist, durationSec)
                }
                exact.await()
                    ?: fuzzy.await()
                    ?: searchTitleOnly(cleaned, primaryArtist, durationSec)
            } ?: (if (innertubeAllowed) fromYouTube(cleaned, primaryArtist) else null))
        cache[key] = result ?: when (cache[key]) {
            is Lyrics -> return cache[key] as Lyrics
            else -> Miss()
        }
        // Persist successful results to disk so the next launch (or an offline
        // downloaded track) can serve lyrics without a network round-trip.
        if (result != null && ctx != null) {
            LyricsCachePref.put(ctx, key, result)
        }
        return result
    }

    private suspend fun fromSpotify(key: String): Lyrics? {
        val trackId = trackIds[key] ?: return null
        // The web token expires hourly — refresh before hitting color-lyrics.
        runCatching {
            val app = com.music.spotui.MyApplication.instanceOrNull
            if (app != null) SpotifyTokenProvider.ensureToken(app)
        }
        return com.metrolist.spotify.Spotify.lyrics(trackId).fold(
            onSuccess = { sp ->
                Lyrics(
                    lines = sp.lines.map { LyricLine(it.startMs, it.words) },
                    synced = sp.synced,
                )
            },
            onFailure = {
                Log.d("LyricsApi", "spotify lyrics miss for $trackId: ${it.message}")
                null
            },
        )
    }

    private suspend fun fromYouTube(title: String, artist: String): Lyrics? = runCatching {
        val query = "$title $artist"
        val hits = com.metrolist.innertube.YouTube.search(query, com.metrolist.innertube.YouTube.SearchFilter.FILTER_SONG).getOrNull()
        val songItem = hits?.items?.filterIsInstance<com.metrolist.innertube.models.SongItem>()?.firstOrNull() ?: return@runCatching null
        val nextResult = com.metrolist.innertube.YouTube.next(com.metrolist.innertube.models.WatchEndpoint(videoId = songItem.id)).getOrNull()
        val lyricsEndpoint = nextResult?.lyricsEndpoint ?: return@runCatching null
        val rawLyrics = com.metrolist.innertube.YouTube.lyrics(lyricsEndpoint).getOrNull() ?: return@runCatching null
        val lines = rawLyrics.split("\n").filter { it.isNotBlank() }.map { LyricLine(0L, it.trim()) }
        if (lines.isNotEmpty()) Lyrics(lines = lines, synced = false) else null
    }.getOrNull()

    private fun getExact(title: String, artist: String, album: String, durationSec: Int): Lyrics? {
        val url = buildString {
            append("$BASE/get?")
            append("track_name=").append(enc(title))
            append("&artist_name=").append(enc(artist))
            if (album.isNotBlank()) append("&album_name=").append(enc(album))
            if (durationSec > 0) append("&duration=").append(durationSec)
        }
        val body = httpGet(url) ?: return null
        return runCatching { parse(JSONObject(body)) }.getOrNull()
    }

    private fun search(title: String, artist: String, durationSec: Int): Lyrics? =
        searchUrl("$BASE/search?track_name=${enc(title)}&artist_name=${enc(artist)}", null, durationSec)

    /**
     * Title-only search for when the artist is spelled differently on LRCLIB
     * (transliterations, "feat." in the artist field, …). Candidates whose artist
     * loosely matches ours are strongly preferred so we don't sync a cover.
     */
    private fun searchTitleOnly(title: String, artist: String, durationSec: Int): Lyrics? =
        searchUrl("$BASE/search?track_name=${enc(title)}", artist, durationSec)

    private fun searchUrl(url: String, preferArtist: String?, durationSec: Int): Lyrics? {
        val body = httpGet(url) ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        if (arr.length() == 0) return null
        // Prefer the candidate whose duration is closest, that has synced lyrics,
        // and (for title-only searches) whose artist loosely matches ours.
        var best: JSONObject? = null
        var bestScore = Long.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val hasSynced = !o.optString("syncedLyrics").isNullOrBlank()
            val dur = o.optInt("duration", 0)
            val diff = if (durationSec > 0 && dur > 0) kotlin.math.abs(dur - durationSec).toLong() else 0L
            val artistMismatch = if (preferArtist != null) {
                val candidate = o.optString("artistName").lowercase()
                val ours = preferArtist.lowercase()
                if (candidate.contains(ours) || ours.contains(candidate)) 0 else 500_000
            } else 0
            val score = diff + (if (hasSynced) 0 else 100_000) + artistMismatch
            if (score < bestScore) { bestScore = score; best = o }
        }
        return best?.let { runCatching { parse(it) }.getOrNull() }
    }

    private fun parse(o: JSONObject): Lyrics? {
        val synced = o.optString("syncedLyrics").takeIf { it.isNotBlank() }
        if (synced != null) {
            val lines = parseLrc(synced)
            if (lines.isNotEmpty()) return Lyrics(lines, synced = true)
        }
        val plain = o.optString("plainLyrics").takeIf { it.isNotBlank() } ?: return null
        val lines = plain.split("\n").map { LyricLine(0L, it) }
        return Lyrics(lines, synced = false)
    }

    // LRC: each line is "[mm:ss.xx] text" (a line may carry multiple timestamps).
    private val lrcTag = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private fun parseLrc(lrc: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        for (raw in lrc.split("\n")) {
            val tags = lrcTag.findAll(raw).toList()
            if (tags.isEmpty()) continue
            val text = raw.substring(tags.last().range.last + 1).trim()
            for (m in tags) {
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val ms = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                out.add(LyricLine(min * 60_000 + sec * 1_000 + ms, text))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun httpGet(spec: String): String? = runCatching {
        val req = Request.Builder()
            .url(spec)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.d("LyricsApi", "HTTP ${resp.code} for $spec")
                return null
            }
            resp.body?.string()
        }
    }.getOrElse { Log.e("LyricsApi", "request failed", it); null }
}
