package com.music.spotui.data.api

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.SongItem
import com.metrolist.spotify.Spotify
import com.metrolist.spotify.models.SpotifyAlbum
import com.metrolist.spotify.models.SpotifyArtist
import com.metrolist.spotify.models.SpotifyTrack
import com.music.spotui.data.entity.AlbumsModel
import com.music.spotui.data.entity.PodcastModel
import com.music.spotui.data.entity.ArtistOverviewModel
import com.music.spotui.data.entity.ArtistTrackUi
import com.metrolist.spotify.models.SpotifyHomeFeedItem
import com.music.spotui.data.entity.ArtistsModel
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.SearchResults
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.LocalLikedSongsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Spotify-backed replacement for the original Firebase Firestore data source.
 * Preserves the original `Flow<Response<List<...>>>` contract so the existing
 * ViewModels / UI keep working unchanged.
 *
 * Metadata (albums, artists, songs) comes from Spotify's web API; actual audio
 * is resolved from YouTube at playback time (see SongPlayer), so [SongsModel.url]
 * carries a stable playback key with the Spotify id plus the title/artist search
 * text, rather than a direct stream URL.
 */
@Singleton
class Api @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private fun stableId(key: String): Int = key.hashCode() and 0x7fffffff

    /**
     * Process-level cache for the Home feeds. The Home ViewModel is recreated on
     * every navigation back to Home and would otherwise re-hit the network each
     * time (slow). Once loaded we emit the cached result instantly, then refresh
     * in the background so the list stays fresh without blocking the UI.
     */
    companion object HomeCache {
        /** Sentinel id for the special pinned "Liked Songs" library entry. */
        const val LIKED_SONGS_ID = "liked-songs"
        /** Sentinel id for the special pinned "Downloaded" library entry. */
        const val DOWNLOADS_ID = "downloaded-offline"

        @Volatile var albums: List<AlbumsModel>? = null
        @Volatile var artists: List<ArtistsModel>? = null
        @Volatile var home: HomeFeedModel? = null
        @Volatile var library: List<com.music.spotui.data.entity.LibraryEntry>? = null

        fun cleanId(id: String): String =
            id.removePrefix("spotify:playlist:")
              .removePrefix("spotify:album:")
              .removePrefix("playlist:")
              .removePrefix("album:")
              .trim()

        fun invalidatePlaylist(id: String) {
            library = null
        }

        /** Drop all cached feeds (e.g. on logout / account switch). */
        fun clear() {
            albums = null; artists = null; home = null; library = null
        }
    }

    private fun SpotifyTrack.toSongModel(): SongsModel {
        val singer = artists.joinToString(", ") { it.name }
        val cover = album?.images?.firstOrNull()?.url ?: ""
        isrc?.takeIf { it.isNotBlank() }?.let {
            com.music.spotui.di.SongPlayer.registerIsrc(id, it)
        }
        return SongsModel(
            id = stableId("track:$id"),
            title = name.take(128),
            album = album?.name ?: "",
            singer = singer,
            coverUri = cover,
            // Playback resolves the search text in this key against YouTube, but
            // keeps the Spotify id in the cache key so same-named tracks do not
            // reuse each other's stream.
            url = com.music.spotui.di.SongPlayer.buildSpotifyPlayQuery(id, name, singer),
            spotifyTrackId = id,
            explicit = com.music.spotui.util.ExplicitContentDetector.detectExplicit(
                apiExplicit = explicit,
                title = name,
                album = album?.name,
            ),
            durationMs = durationMs,
            artistIds = artists.joinToString(",") { it.id.orEmpty() },
        )
    }

    private fun SpotifyAlbum.toAlbumModel(): AlbumsModel = AlbumsModel(
        id = stableId("album:$id"),
        artists = artists.joinToString(", ") { it.name },
        coverUri = images.firstOrNull()?.url ?: "",
        name = name,
        time = releaseDate ?: "",
        type = albumType.orEmpty(),
    )

    private fun SpotifyArtist.toArtistModel(): ArtistsModel = ArtistsModel(
        name = name,
        coverUri = images.firstOrNull()?.url ?: "",
        id = id,
    )

    private fun isNetworkOnline(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    private fun SongItem.toYouTubeSongModel(forceVideo: Boolean): SongsModel {
        val artistLine = artists.joinToString(", ") { it.name }.ifBlank { "YouTube" }
        val isVid = forceVideo || isVideoSong
        return SongsModel(
            id = stableId("yt:$id"),
            title = title.take(128),
            album = album?.name.orEmpty(),
            singer = artistLine,
            coverUri = thumbnail,
            url = "https://music.youtube.com/watch?v=$id",
            explicit = com.music.spotui.util.ExplicitContentDetector.detectExplicit(
                apiExplicit = explicit,
                title = title,
                album = album?.name,
            ),
            durationMs = (duration ?: 0) * 1000,
            mediaType = if (isVid) "video" else "track",
            isVideo = isVid,
        )
    }

    private fun collectLocalOfflineSongs(): List<SongsModel> {
        val downloaded = com.music.spotui.data.preferences.getDownloadedSongs(context)
        val localLiked = LocalLikedSongsStore.getLocallyLikedSongs(context)
        val localPlaylists = com.music.spotui.data.preferences.LocalPlaylistPref.getLocalPlaylists(context)
            .flatMap { it.songs }
        val offlineCollections = com.music.spotui.data.preferences.OfflineCollectionsPref.getOfflineCollections(context)
            .flatMap { it.songs }
        return (downloaded + localLiked + localPlaylists + offlineCollections)
            .distinctBy { LocalLikedSongsStore.canonicalLikedKey(it) }
    }

    private fun searchLocalCatalog(query: String): SearchResults {
        val q = query.trim().lowercase()
        val localSongs = collectLocalOfflineSongs().filter { s ->
            s.title.lowercase().contains(q) ||
                s.singer.lowercase().contains(q) ||
                s.album.lowercase().contains(q)
        }
        val (videos, tracks) = localSongs.partition { it.isVideo || it.mediaType.equals("video", ignoreCase = true) }
        val albums = com.music.spotui.data.preferences.OfflineCollectionsPref.getOfflineCollections(context)
            .filter { !it.isPlaylist && (it.name.lowercase().contains(q) || it.artists.lowercase().contains(q)) }
            .map { col ->
                AlbumsModel(
                    id = stableId("offline_album:${col.id}"),
                    artists = col.artists,
                    coverUri = col.coverUri,
                    name = col.name,
                    time = "Offline",
                )
            }
        return SearchResults(songs = tracks.take(30), videos = videos.take(20), albums = albums.take(15))
    }

    private fun saveOfflineHomeCache(model: HomeFeedModel) {
        runCatching {
            val sectionsJson = org.json.JSONArray()
            model.sections.forEach { sec ->
                val itemsJson = org.json.JSONArray()
                sec.items.forEach { item ->
                    val o = org.json.JSONObject()
                    when (item) {
                        is HomeItem.Album -> {
                            o.put("kind", "album")
                            o.put("name", item.name)
                            o.put("imageUrl", item.imageUrl)
                            o.put("subtitle", item.subtitle)
                            o.put("artists", item.artists)
                        }
                        is HomeItem.Artist -> {
                            o.put("kind", "artist")
                            o.put("name", item.name)
                            o.put("imageUrl", item.imageUrl)
                            o.put("id", item.id)
                        }
                        is HomeItem.Playlist -> {
                            o.put("kind", "playlist")
                            o.put("name", item.name)
                            o.put("imageUrl", item.imageUrl)
                            o.put("subtitle", item.subtitle)
                            o.put("id", item.id)
                        }
                    }
                    itemsJson.put(o)
                }
                sectionsJson.put(
                    org.json.JSONObject().put("title", sec.title).put("items", itemsJson)
                )
            }
            val payload = org.json.JSONObject()
                .put("greeting", model.greeting)
                .put("sections", sectionsJson)
                .toString()
            context.getSharedPreferences("OfflineFeedCache", Context.MODE_PRIVATE)
                .edit().putString("home_feed", payload).apply()
        }
    }

    private fun loadOfflineHomeCache(): HomeFeedModel? = runCatching {
        val raw = context.getSharedPreferences("OfflineFeedCache", Context.MODE_PRIVATE)
            .getString("home_feed", null) ?: return null
        val root = org.json.JSONObject(raw)
        val sectionsArr = root.getJSONArray("sections")
        val sections = buildList {
            for (i in 0 until sectionsArr.length()) {
                val sec = sectionsArr.getJSONObject(i)
                val itemsArr = sec.getJSONArray("items")
                val items = buildList {
                    for (j in 0 until itemsArr.length()) {
                        val o = itemsArr.getJSONObject(j)
                        when (o.optString("kind")) {
                            "album" -> add(HomeItem.Album(o.getString("name"), o.optString("imageUrl"), o.optString("subtitle"), o.optString("artists")))
                            "artist" -> add(HomeItem.Artist(o.getString("name"), o.optString("imageUrl"), o.optString("id")))
                            "playlist" -> add(HomeItem.Playlist(o.getString("name"), o.optString("imageUrl"), o.optString("subtitle"), o.optString("id")))
                        }
                    }
                }
                if (items.isNotEmpty()) add(HomeSection(sec.optString("title"), items))
            }
        }
        if (sections.isEmpty()) null else HomeFeedModel(root.optString("greeting"), sections)
    }.getOrNull()

    suspend fun getAlbums(): Flow<Response<List<AlbumsModel>>> = flow {
        HomeCache.albums?.let { emit(Response.Success(it)) } ?: emit(Response.Loading())
        val offlineFallbackAlbums = com.music.spotui.data.preferences.OfflineCollectionsPref
            .getOfflineCollections(context)
            .filterNot { it.isPlaylist }
            .map { AlbumsModel(stableId("offline_album:${it.id}"), it.artists, it.coverUri, it.name, "Offline") }
        if (!isNetworkOnline() || !SpotifyTokenProvider.ensureToken(context)) {
            if (HomeCache.albums == null) {
                if (offlineFallbackAlbums.isNotEmpty()) {
                    HomeCache.albums = offlineFallbackAlbums
                    emit(Response.Success(offlineFallbackAlbums))
                } else {
                    emit(Response.Error("Offline — saved albums unavailable"))
                }
            }
            return@flow
        }
        Spotify.newReleases(limit = 20).fold(
            onSuccess = { resp ->
                val list = resp.albums?.items.orEmpty().map { it.toAlbumModel() }
                HomeCache.albums = list
                emit(Response.Success(list))
            },
            onFailure = {
                Log.e("Api", "getAlbums failed", it)
                if (HomeCache.albums == null) {
                    if (offlineFallbackAlbums.isNotEmpty()) emit(Response.Success(offlineFallbackAlbums))
                    else emit(Response.Error(it.message ?: "error"))
                }
            },
        )
    }

    /** Artists the user follows on Spotify (library "Artists" filter). */
    suspend fun getFollowedArtists(): List<ArtistsModel> {
        if (!isNetworkOnline() || !SpotifyTokenProvider.ensureToken(context)) return emptyList()
        return fetchAllPages { offset -> Spotify.myArtists(limit = 50, offset = offset) }
            .map { it.toArtistModel() }
            .also { if (it.isEmpty()) Log.d("Api", "getFollowedArtists: none") }
    }

    suspend fun getArtists(): Flow<Response<List<ArtistsModel>>> = flow {
        HomeCache.artists?.let { emit(Response.Success(it)) } ?: emit(Response.Loading())
        val offlineArtists = collectLocalOfflineSongs()
            .flatMap { s -> s.singer.split(',').map { it.trim() } }
            .filter { it.isNotBlank() }
            .distinct()
            .take(16)
            .map { name -> ArtistsModel(name = name, coverUri = "", id = "") }
        if (!isNetworkOnline() || !SpotifyTokenProvider.ensureToken(context)) {
            if (HomeCache.artists == null) {
                if (offlineArtists.isNotEmpty()) {
                    HomeCache.artists = offlineArtists
                    emit(Response.Success(offlineArtists))
                } else {
                    emit(Response.Error("Offline — top artists unavailable"))
                }
            }
            return@flow
        }
        Spotify.topArtists(limit = 20).fold(
            onSuccess = { paging ->
                val list = paging.items.map { it.toArtistModel() }
                HomeCache.artists = list
                emit(Response.Success(list))
            },
            onFailure = {
                Log.e("Api", "getArtists failed", it)
                if (HomeCache.artists == null) {
                    if (offlineArtists.isNotEmpty()) emit(Response.Success(offlineArtists))
                    else emit(Response.Error(it.message ?: "error"))
                }
            },
        )
    }

    suspend fun getSongs(): Flow<Response<List<SongsModel>>> = flow {
        emit(Response.Loading())
        if (!SpotifyTokenProvider.ensureToken(context)) {
            emit(Response.Error("Spotify not authenticated — set sp_dc cookie")); return@flow
        }
        Spotify.topTracks(limit = 50).fold(
            onSuccess = { paging -> emit(Response.Success(paging.items.map { it.toSongModel() })) },
            onFailure = { Log.e("Api", "getSongs failed", it); emit(Response.Error(it.message ?: "error")) },
        )
    }

    /**
     * Personalized Spotify home feed (the `home` GQL operation) — the real
     * landing page: "Your top mixes", "Jump back in", "Your favorite artists",
     * etc. Process-cached like the other home feeds for instant re-entry.
     */
    suspend fun getHomeFeed(): Flow<Response<HomeFeedModel>> = flow {
        val cached = HomeCache.home ?: loadOfflineHomeCache()?.also { HomeCache.home = it }
        cached?.let { emit(Response.Success(it)) } ?: emit(Response.Loading())
        if (!isNetworkOnline() || !SpotifyTokenProvider.ensureToken(context)) {
            if (cached == null) {
                val offlineCollections = com.music.spotui.data.preferences.OfflineCollectionsPref.getOfflineCollections(context)
                if (offlineCollections.isNotEmpty()) {
                    val items = offlineCollections.map { col ->
                        if (col.isPlaylist) HomeItem.Playlist(col.name, col.coverUri, "Available offline", col.id)
                        else HomeItem.Album(col.name, col.coverUri, col.artists.ifBlank { "Offline Album" }, col.artists)
                    }
                    val offlineHome = HomeFeedModel("Offline Library", listOf(HomeSection("Available Offline", items)))
                    HomeCache.home = offlineHome
                    emit(Response.Success(offlineHome))
                } else {
                    emit(Response.Error("Offline — connect to load Home"))
                }
            }
            return@flow
        }
        Spotify.home(sectionItemsLimit = 20).fold(
            onSuccess = { feed ->
                val sections = feed.sections.mapNotNull { section ->
                    // The GQL feed can repeat an item inside one section (and
                    // repeat whole sections, e.g. two "New releases" rows) —
                    // that showed up as duplicated album cards on Home.
                    val items = section.items
                        .distinctBy { it.uri }
                        .mapNotNull { it.toHomeItem() }
                        .distinctBy { item ->
                            when (item) {
                                is HomeItem.Playlist -> "playlist:" + (cleanId(item.id).ifBlank { item.name.trim().lowercase() })
                                is HomeItem.Album -> "album:" + item.name.trim().lowercase() + "|" + item.artists.trim().lowercase()
                                is HomeItem.Artist -> "artist:" + (cleanId(item.id).ifBlank { item.name.trim().lowercase() })
                            }
                        }
                    if (items.isEmpty()) null
                    else HomeSection(title = section.title ?: "", items = items)
                }.distinctBy { it.title.lowercase().ifBlank { it.hashCode().toString() } }
                val model = HomeFeedModel(greeting = feed.greeting ?: "", sections = sections)
                HomeCache.home = model
                saveOfflineHomeCache(model)
                emit(Response.Success(model))
            },
            onFailure = {
                Log.e("Api", "getHomeFeed failed", it)
                if (HomeCache.home == null && cached == null) emit(Response.Error(it.message ?: "error"))
            },
        )
    }

    private fun SpotifyHomeFeedItem.toHomeItem(): HomeItem? = when (this) {
        is SpotifyHomeFeedItem.Album -> HomeItem.Album(
            name = name,
            imageUrl = imageUrl ?: "",
            subtitle = artists.joinToString(", ") { it.name }.ifBlank { "Album" },
            artists = artists.joinToString(", ") { it.name },
        )
        is SpotifyHomeFeedItem.Artist -> HomeItem.Artist(
            name = name,
            imageUrl = imageUrl ?: "",
            id = id,
        )
        is SpotifyHomeFeedItem.Playlist -> HomeItem.Playlist(
            name = name,
            imageUrl = imageUrl ?: "",
            subtitle = (madeForUsername ?: ownerName)?.let { "Playlist • $it" } ?: "Playlist",
            id = id,
        )
    }

    /**
     * Live track search via Spotify's GraphQL search (not the rate-limited
     * personalized endpoints). Blank query yields an empty list.
     */
    suspend fun searchTracks(query: String): Flow<Response<List<SongsModel>>> = flow {
        emit(Response.Loading())
        if (query.isBlank()) {
            emit(Response.Success(emptyList())); return@flow
        }
        if (!SpotifyTokenProvider.ensureToken(context)) {
            emit(Response.Error("Spotify not authenticated — set sp_dc cookie")); return@flow
        }
        Spotify.search(query, types = listOf("track"), limit = 30).fold(
            onSuccess = { res -> emit(Response.Success(res.tracks?.items.orEmpty().map { it.toSongModel() })) },
            onFailure = { Log.e("Api", "searchTracks failed", it); emit(Response.Error(it.message ?: "error")) },
        )
    }

    /**
     * Combined search: tracks + albums + artists in a single GraphQL call
     * (searchDesktop, not rate-limited). Powers the Search screen so users can
     * find albums and artists, not just songs.
     */
    suspend fun searchEverything(query: String): Flow<Response<SearchResults>> = flow {
        emit(Response.Loading())
        if (query.isBlank()) {
            emit(Response.Success(SearchResults())); return@flow
        }
        val localHits = searchLocalCatalog(query)
        if (!isNetworkOnline()) {
            emit(Response.Success(localHits))
            return@flow
        }
        val hasSpotify = SpotifyTokenProvider.ensureToken(context)
        coroutineScope {
            val ytVideosDeferred = async {
                runCatching {
                    YouTube.search(query, YouTube.SearchFilter.FILTER_VIDEO)
                        .getOrNull()
                        ?.items
                        ?.filterIsInstance<SongItem>()
                        .orEmpty()
                        .take(15)
                        .map { it.toYouTubeSongModel(forceVideo = true) }
                }.getOrDefault(emptyList())
            }
            val ytSongsDeferred: kotlinx.coroutines.Deferred<List<SongsModel>>? = if (!hasSpotify) {
                async<List<SongsModel>> {
                    runCatching {
                        YouTube.search(query, YouTube.SearchFilter.FILTER_SONG)
                            .getOrNull()
                            ?.items
                            ?.filterIsInstance<SongItem>()
                            .orEmpty()
                            .take(20)
                            .map { it.toYouTubeSongModel(forceVideo = false) }
                    }.getOrDefault(emptyList())
                }
            } else null

            val spotifyRes = if (hasSpotify) {
                Spotify.search(query, types = listOf("track", "album", "artist"), limit = 20)
            } else {
                Result.failure(IllegalStateException("Spotify not authenticated"))
            }

            val videos = (ytVideosDeferred.await() + localHits.videos)
                .distinctBy { LocalLikedSongsStore.canonicalLikedKey(it) }

            spotifyRes.fold(
                onSuccess = { res ->
                    val podcasts = Spotify.searchPodcasts(query, limit = 12)
                        .onFailure { Log.w("Api", "searchPodcasts warning: ${it.message}") }
                        .getOrNull()
                    val tracks = (res.tracks?.items.orEmpty().map { it.toSongModel() } + localHits.songs)
                        .distinctBy { LocalLikedSongsStore.canonicalLikedKey(it) }
                    emit(
                        Response.Success(
                            SearchResults(
                                songs = tracks,
                                videos = videos,
                                albums = res.albums?.items.orEmpty().map { it.toAlbumModel() },
                                artists = res.artists?.items.orEmpty().map { it.toArtistModel() },
                                shows = podcasts?.shows?.items.orEmpty().map { it.toPodcastModel() },
                                episodes = podcasts?.episodes?.items.orEmpty().map { it.toEpisodeSongModel(null) },
                            )
                        )
                    )
                },
                onFailure = { err ->
                    val ytSongs = ytSongsDeferred?.await().orEmpty()
                    val fallbackSongs = (ytSongs + localHits.songs)
                        .distinctBy { LocalLikedSongsStore.canonicalLikedKey(it) }
                    if (fallbackSongs.isNotEmpty() || videos.isNotEmpty() || localHits.albums.isNotEmpty()) {
                        emit(
                            Response.Success(
                                SearchResults(
                                    songs = fallbackSongs,
                                    videos = videos,
                                    albums = localHits.albums,
                                )
                            )
                        )
                    } else {
                        Log.e("Api", "searchEverything failed", err)
                        emit(Response.Error(err.message ?: "error"))
                    }
                },
            )
        }
    }

    /** A podcast show's episodes, as playable [SongsModel] (url = "episode:<id>"). */
    suspend fun getShowEpisodes(showId: String): Flow<Response<List<SongsModel>>> = flow {
        emit(Response.Loading())
        if (!SpotifyTokenProvider.ensureToken(context)) {
            emit(Response.Error("Spotify not authenticated — set sp_dc cookie")); return@flow
        }
        val show = Spotify.show(showId).getOrNull()
        Spotify.showEpisodes(showId, limit = 50).fold(
            onSuccess = { paging ->
                emit(Response.Success(paging.items.map { it.toEpisodeSongModel(show?.name) }))
            },
            onFailure = { Log.e("Api", "getShowEpisodes failed", it); emit(Response.Error(it.message ?: "error")) },
        )
    }

    /** Show header (name/publisher/cover) for the detail screen. */
    suspend fun getShow(showId: String): PodcastModel? {
        if (!SpotifyTokenProvider.ensureToken(context)) return null
        return Spotify.show(showId).getOrNull()?.toPodcastModel()
    }

    private fun com.metrolist.spotify.models.SpotifyShow.toPodcastModel() = PodcastModel(
        id = id,
        name = name,
        publisher = publisher,
        coverUri = images.firstOrNull()?.url ?: "",
    )

    private fun com.metrolist.spotify.models.SpotifyEpisode.toEpisodeSongModel(showName: String?): SongsModel {
        val subtitle = show?.name ?: showName ?: "Podcast"
        return SongsModel(
            id = stableId("episode:$id"),
            title = name,
            album = subtitle,
            singer = subtitle,
            coverUri = images.firstOrNull()?.url ?: (show?.images?.firstOrNull()?.url ?: ""),
            url = "episode:$id",
        )
    }

    /**
     * Spotify's recommendation engine: given a few seed track ids (the tracks the
     * user is currently/recently playing), returns a list of recommended tracks to
     * extend the queue with — i.e. the "autoplay radio" that keeps music going once
     * a playlist/album ends. Up to 5 seeds are allowed by Spotify; we cap there.
     * Returns an empty list on failure so callers can simply fall back to looping.
     */
    suspend fun getRecommendations(seedTrackIds: List<String>): List<SongsModel> {
        val seeds = seedTrackIds.filter { it.isNotBlank() }.distinct()
        val offlinePool by lazy { collectLocalOfflineSongs() }
        if (seeds.isEmpty()) return offlinePool.shuffled().take(15)
        if (!isNetworkOnline() || !SpotifyTokenProvider.ensureToken(context)) {
            val seedSong = offlinePool.firstOrNull { it.spotifyTrackId == seeds.last() }
            return com.music.spotui.data.recommendation.SpotifyRecommendationEngine.rankOfflineCandidates(
                localPool = offlinePool,
                seedTitle = seedSong?.title.orEmpty(),
                seedArtist = seedSong?.singer.orEmpty(),
                seedAlbum = seedSong?.album.orEmpty(),
                limit = 25,
            )
        }
        val seedId = seeds.last()
        Spotify.trackRadio(seedId).getOrNull()
            ?.filter { it.id != seedId }
            ?.takeIf { it.isNotEmpty() }
            ?.let { radio -> return radio.map { it.toSongModel() } }
        Spotify.recommendedTracks(seedId).getOrNull()?.takeIf { it.isNotEmpty() }?.let { native ->
            return native.map { it.toSongModel() }
        }
        val seedTrack = Spotify.track(seedId).getOrNull()
            ?: return com.music.spotui.data.recommendation.SpotifyRecommendationEngine.rankOfflineCandidates(
                localPool = offlinePool,
                seedTitle = "",
                seedArtist = "",
                seedAlbum = "",
                limit = 25,
            )

        artistRadio(seedTrack).takeIf { it.isNotEmpty() }?.let { radio ->
            return radio.map { it.toSongModel() }
        }

        val heuristic = com.music.spotui.data.recommendation.SpotifyRecommendationEngine
            .getRecommendations(seedTrack, limit = 25)
            .map { it.toSongModel() }
        if (heuristic.isNotEmpty()) return heuristic

        return com.music.spotui.data.recommendation.SpotifyRecommendationEngine.rankOfflineCandidates(
            localPool = offlinePool,
            seedTitle = seedTrack.name,
            seedArtist = seedTrack.artists.joinToString(", ") { it.name },
            seedAlbum = seedTrack.album?.name.orEmpty(),
            limit = 25,
        )
    }

    /**
     * A reliable "song radio" from a seed track using only GQL endpoints (not the
     * rate-limited REST top-data ones): the seed artist's top tracks plus the top
     * tracks of related artists, deduped and shuffled. Mirrors how tapping a single
     * song on Spotify continues into similar music.
     */
    private suspend fun artistRadio(seedTrack: SpotifyTrack): List<SpotifyTrack> {
        val seedArtistId = seedTrack.artists.firstOrNull()?.id ?: return emptyList()
        val out = mutableListOf<SpotifyTrack>()
        val seen = mutableSetOf(seedTrack.id)
        fun add(tracks: List<SpotifyTrack>?, cap: Int) {
            tracks.orEmpty().asSequence()
                .filter { it.id.isNotEmpty() && seen.add(it.id) }
                .take(cap)
                .forEach { out.add(it) }
        }
        add(Spotify.artistTopTracks(seedArtistId).getOrNull()?.tracks, cap = 10)
        Spotify.artistRelatedArtists(seedArtistId).getOrNull().orEmpty().take(6).forEach { related ->
            related.id.takeIf { it.isNotEmpty() }?.let { rid ->
                add(Spotify.artistTopTracks(rid).getOrNull()?.tracks, cap = 5)
            }
        }
        return out.shuffled().take(30)
    }

    /**
     * Loads the curated playlists for a Browse category/genre. Real Spotify opens
     * a genre catalogue (a page of playlists) rather than running a keyword song
     * search — we approximate that by searching playlists for the genre name and
     * presenting them as a grid the user can open. Returns LibraryEntry rows so
     * the Category screen can reuse the existing playlist row/tile rendering.
     */
    suspend fun getCategoryPlaylists(genre: String): Flow<Response<List<com.music.spotui.data.entity.LibraryEntry>>> = flow {
        emit(Response.Loading())
        if (genre.isBlank()) {
            emit(Response.Success(emptyList())); return@flow
        }
        if (!SpotifyTokenProvider.ensureToken(context)) {
            emit(Response.Error("Spotify not authenticated — set sp_dc cookie")); return@flow
        }
        Spotify.search(genre, types = listOf("playlist"), limit = 24).fold(
            onSuccess = { res ->
                val mapped = res.playlists?.items.orEmpty().map { p ->
                    com.music.spotui.data.entity.LibraryEntry(
                        spotifyId = p.id,
                        name = p.name,
                        subtitle = "Playlist" + (p.owner?.displayName?.let { " • $it" } ?: ""),
                        coverUri = p.images.firstOrNull()?.url ?: "",
                        isPlaylist = true,
                    )
                }.distinctBy { cleanId(it.spotifyId).ifBlank { it.name.trim().lowercase() } }
                emit(Response.Success(mapped))
            },
            onFailure = { Log.e("Api", "getCategoryPlaylists failed", it); emit(Response.Error(it.message ?: "error")) },
        )
    }

    /**
     * Loads an artist's top tracks. The UI navigates by artist *name*, so we
     * resolve the artist via GraphQL search, then fetch its top tracks via the
     * GraphQL queryArtistOverview endpoint (neither is rate-limited).
     */
    suspend fun getArtistSongs(artistName: String): Flow<Response<List<SongsModel>>> = flow {
        emit(Response.Loading())
        if (artistName.isBlank()) {
            emit(Response.Success(emptyList())); return@flow
        }
        if (!SpotifyTokenProvider.ensureToken(context)) {
            emit(Response.Error("Spotify not authenticated — set sp_dc cookie")); return@flow
        }
        val artist = Spotify.search(artistName, types = listOf("artist"), limit = 1).getOrNull()
            ?.artists?.items?.firstOrNull()
        val artistId = artist?.id
        if (artistId.isNullOrBlank()) {
            emit(Response.Success(emptyList())); return@flow
        }
        val artistCover = artist.images.firstOrNull()?.url ?: ""
        Spotify.artistTopTracks(artistId).fold(
            onSuccess = { resp ->
                emit(Response.Success(resp.tracks.map { track ->
                    val song = track.toSongModel()
                    // GQL top-tracks often omit album art — fall back to the artist image.
                    if (song.coverUri.isBlank()) song.copy(coverUri = artistCover) else song
                }))
            },
            onFailure = { Log.e("Api", "getArtistSongs failed", it); emit(Response.Error(it.message ?: "error")) },
        )
    }

    /**
     * Loads the full Spotify-style artist page (header, monthly listeners, bio,
     * popular tracks with play counts, discography, related artists) in one GQL
     * round-trip. When the caller knows the exact Spotify artist id it is used
     * directly; otherwise the name is resolved via search (fuzzy — a query like
     * "RAM" may resolve to "Rammstein", so ids are strongly preferred).
     */
    suspend fun getArtistOverview(artistName: String, knownArtistId: String = ""): Flow<Response<ArtistOverviewModel>> = flow {
        emit(Response.Loading())
        if (artistName.isBlank() && knownArtistId.isBlank()) {
            emit(Response.Success(ArtistOverviewModel(name = artistName))); return@flow
        }
        if (!SpotifyTokenProvider.ensureToken(context)) {
            emit(Response.Error("Spotify not authenticated — set sp_dc cookie")); return@flow
        }
        val knownId = if (knownArtistId.isNotBlank()) knownArtistId
                      else if (artistName.matches(Regex("^[a-zA-Z0-9]{22}$"))) artistName
                      else ""
        val artist = if (knownId.isBlank()) {
            // Prefer an EXACT name match among the top hits — the first fuzzy
            // hit for a short name like "RAM" can be a different artist entirely.
            val hits = Spotify.search(artistName, types = listOf("artist"), limit = 5).getOrNull()
                ?.artists?.items.orEmpty()
            hits.firstOrNull { it.name.equals(artistName, ignoreCase = true) } ?: hits.firstOrNull()
        } else null
        val artistId = knownId.ifBlank { artist?.id.orEmpty() }
        if (artistId.isBlank()) {
            emit(Response.Error("Artist not found")); return@flow
        }
        val searchCover = artist?.images?.firstOrNull()?.url ?: ""

        val playlistName = artistName.ifBlank { artist?.name.orEmpty() }
        val featuringPlaylist = try {
            var searchRes = Spotify.search("Featuring $playlistName", types = listOf("playlist"), limit = 10).getOrNull()
            var list = searchRes?.playlists?.items.orEmpty()
            var match = list.firstOrNull {
                it.name.equals("Featuring $playlistName", ignoreCase = true) ||
                it.name.equals("This Is $playlistName", ignoreCase = true)
            } ?: list.firstOrNull {
                it.name.contains("Featuring $playlistName", ignoreCase = true) ||
                it.name.contains("This Is $playlistName", ignoreCase = true)
            }
            if (match == null) {
                searchRes = Spotify.search("This Is $playlistName", types = listOf("playlist"), limit = 10).getOrNull()
                list = searchRes?.playlists?.items.orEmpty()
                match = list.firstOrNull {
                    it.name.equals("Featuring $playlistName", ignoreCase = true) ||
                    it.name.equals("This Is $playlistName", ignoreCase = true)
                } ?: list.firstOrNull {
                    it.name.contains("Featuring $playlistName", ignoreCase = true) ||
                    it.name.contains("This Is $playlistName", ignoreCase = true)
                } ?: list.firstOrNull()
            }
            match?.let {
                com.music.spotui.data.entity.LibraryEntry(
                    spotifyId = it.id,
                    name = it.name,
                    subtitle = "Playlist" + (it.owner?.displayName?.let { owner -> " • $owner" } ?: ""),
                    coverUri = it.images.firstOrNull()?.url ?: "",
                    isPlaylist = true,
                )
            }
        } catch (e: Exception) {
            null
        }

        Spotify.artistOverview(artistId).fold(
            onSuccess = { o ->
                val avatar = o.avatarImages.firstOrNull()?.url?.ifBlank { null } ?: searchCover
                val header = o.headerImages.firstOrNull()?.url?.ifBlank { null } ?: avatar
                emit(Response.Success(ArtistOverviewModel(
                    id = o.id,
                    name = o.name.ifBlank { artistName },
                    verified = o.verified,
                    monthlyListeners = o.monthlyListeners,
                    biography = o.biography,
                    headerImage = header,
                    avatarImage = avatar,
                    topTracks = o.topTracks.map { t ->
                        val song = t.track.toSongModel()
                        ArtistTrackUi(
                            song = if (song.coverUri.isBlank()) song.copy(coverUri = avatar) else song,
                            playcount = t.playcount,
                        )
                    },
                    popularReleases = o.popularReleases.map { it.toAlbumModel() },
                    appearsOn = o.appearsOn.map { it.toAlbumModel() },
                    relatedArtists = o.relatedArtists.map { it.toArtistModel() },
                    featuringPlaylist = featuringPlaylist,
                )))
            },
            onFailure = { Log.e("Api", "getArtistOverview failed", it); emit(Response.Error(it.message ?: "error")) },
        )
    }

    /**
     * Loads the actual track list for an album. The UI navigates by album *name*
     * (the real Spotify id is lost during mapping), so we resolve the album via
     * search, then fetch its tracks. Uses GraphQL endpoints (not rate-limited).
     */
    suspend fun getAlbumSongs(albumName: String, artist: String = ""): Flow<Response<List<SongsModel>>> = flow {
        emit(Response.Loading())
        if (albumName.isBlank()) {
            emit(Response.Success(emptyList())); return@flow
        }
        val syncedYtAlbum = com.music.spotui.data.preferences.OfflineCollectionsPref
            .getOfflineCollections(context)
            .firstOrNull { col ->
                !col.isPlaylist &&
                    col.id.startsWith("youtube_api_album_") &&
                    col.name.equals(albumName, ignoreCase = true) &&
                    (artist.isBlank() ||
                        col.artists.contains(artist, ignoreCase = true) ||
                        artist.contains(col.artists, ignoreCase = true))
            }
        if (syncedYtAlbum != null && syncedYtAlbum.songs.isNotEmpty()) {
            emit(Response.Success(syncedYtAlbum.songs))
            return@flow
        }
        if (!SpotifyTokenProvider.ensureToken(context)) {
            val col = com.music.spotui.data.preferences.OfflineCollectionsPref.getCollection(context, "album:$albumName|$artist")
            if (col != null) {
                val downloadedSongs = col.songs.filter {
                    com.music.spotui.data.preferences.isDownloaded(context, it.id.toString())
                }
                emit(Response.Success(downloadedSongs))
            } else {
                emit(Response.Error("Spotify not authenticated — set sp_dc cookie"))
            }
            return@flow
        }
        // If albumName is a Spotify album ID (22-char base62), try fetching directly first.
        val directAlbum = if (albumName.matches(Regex("^[a-zA-Z0-9]{22}$"))) {
            Spotify.album(albumName).getOrNull()
        } else null

        if (directAlbum != null) {
            emit(Response.Success(directAlbum.tracks?.items.orEmpty().map { it.toSongModel() }))
            return@flow
        }

        // Two albums can share a name (different artists). Search the name and,
        // when we know the artist, pick the candidate whose artists match instead
        // of blindly taking the first (most-popular) result.
        val candidates = Spotify.search(
            if (artist.isBlank()) albumName else "$albumName $artist",
            types = listOf("album"),
            limit = 10,
        ).getOrNull()?.albums?.items.orEmpty()
        val albumId = pickAlbum(candidates, albumName, artist)?.id
        if (albumId.isNullOrBlank()) {
            emit(Response.Success(emptyList())); return@flow
        }
        Spotify.album(albumId).fold(
            onSuccess = { full -> emit(Response.Success(full.tracks?.items.orEmpty().map { it.toSongModel() })) },
            onFailure = { Log.e("Api", "getAlbumSongs failed", it); emit(Response.Error(it.message ?: "error")) },
        )
    }

    /**
     * Loads the real track list for a playlist by its Spotify id (daily mixes,
     * Discover Weekly, personalized playlists, etc). Uses the fetchPlaylist GQL
     * endpoint directly — keyed by id, so it returns the *actual* playlist
     * content rather than a best-effort name search.
     */
    suspend fun getPlaylistSongs(playlistId: String): Flow<Response<List<SongsModel>>> = flow {
        emit(Response.Loading())
        if (playlistId.isBlank()) {
            emit(Response.Success(emptyList())); return@flow
        }
        if (playlistId.startsWith("local_pl_")) {
            val local = com.music.spotui.data.preferences.LocalPlaylistPref.getLocalPlaylist(context, playlistId)
            if (local != null) {
                emit(Response.Success(local.songs))
                return@flow
            }
        }
        if (playlistId.startsWith("youtube_api_") || playlistId.startsWith("imported_")) {
            val imported = com.music.spotui.data.preferences.OfflineCollectionsPref.getCollection(context, playlistId)
            if (imported != null) {
                emit(Response.Success(imported.songs))
                return@flow
            }
        }
        if (!SpotifyTokenProvider.ensureToken(context)) {
            val col = com.music.spotui.data.preferences.OfflineCollectionsPref.getCollection(context, playlistId)
            if (col != null) {
                val downloadedSongs = col.songs.filter {
                    com.music.spotui.data.preferences.isDownloaded(context, it.id.toString())
                }
                emit(Response.Success(downloadedSongs))
            } else {
                emit(Response.Error("Spotify not authenticated — set sp_dc cookie"))
            }
            return@flow
        }
        Spotify.playlistTracks(playlistId, limit = 100).fold(
            onSuccess = { first ->
                val songs = first.items.mapNotNull { it.track?.toSongModel() }.toMutableList()
                // Show the first page right away, then keep paging until the
                // playlist's full track count is loaded.
                emit(Response.Success(songs.toList()))
                var offset = first.items.size
                while (offset < first.total && first.items.isNotEmpty()) {
                    val page = Spotify.playlistTracks(playlistId, limit = 100, offset = offset).getOrNull() ?: break
                    if (page.items.isEmpty()) break
                    songs += page.items.mapNotNull { it.track?.toSongModel() }
                    offset += page.items.size
                    emit(Response.Success(songs.toList()))
                }
            },
            onFailure = { Log.e("Api", "getPlaylistSongs failed", it); emit(Response.Error(it.message ?: "error")) },
        )
    }

    /**
     * Follows a paged endpoint until every item is fetched, so libraries with
     * more than one page (50+ playlists/albums) load completely.
     */
    private suspend fun <T> fetchAllPages(
        fetch: suspend (offset: Int) -> kotlin.Result<com.metrolist.spotify.models.SpotifyPaging<T>>,
    ): List<T> {
        val first = fetch(0).getOrNull() ?: return emptyList()
        val items = first.items.toMutableList()
        var offset = first.items.size
        while (offset < first.total && first.items.isNotEmpty()) {
            val page = fetch(offset).getOrNull() ?: break
            if (page.items.isEmpty()) break
            items += page.items
            offset += page.items.size
        }
        return items
    }


    private fun deduplicateLibraryEntries(entries: List<com.music.spotui.data.entity.LibraryEntry>): List<com.music.spotui.data.entity.LibraryEntry> {
        return entries.distinctBy { entry ->
            val cid = cleanId(entry.spotifyId)
            val typeKey = if (entry.isPlaylist) "playlist" else "album"
            if (cid == LIKED_SONGS_ID || cid == DOWNLOADS_ID) {
                cid
            } else if (cid.isNotBlank()) {
                "$typeKey:$cid"
            } else {
                "$typeKey:${entry.name.trim().lowercase()}"
            }
        }
    }

    /**
     * "Your Library" — the user's actual saved Spotify albums plus their
     * playlists (followed + created), merged into one list. Uses the libraryV3
     * GQL endpoint (not rate-limited). Process-cached for instant re-entry.
     */
    suspend fun getLibrary(): Flow<Response<List<com.music.spotui.data.entity.LibraryEntry>>> = flow {
        val localEntries = com.music.spotui.data.preferences.LocalPlaylistPref.getLocalPlaylists(context).map { pl ->
            com.music.spotui.data.entity.LibraryEntry(
                spotifyId = pl.id,
                name = pl.name,
                subtitle = "Local Playlist • ${pl.songs.size} song" + (if (pl.songs.size == 1) "" else "s"),
                coverUri = pl.coverUri,
                isPlaylist = true,
                isLocal = true,
            )
        }
        val currentCachedLib = HomeCache.library
        if (currentCachedLib != null) {
            val nonLocal = currentCachedLib.filterNot { it.isLocal }
            val likedAndDownloaded = nonLocal.filter { it.spotifyId == LIKED_SONGS_ID || it.spotifyId == DOWNLOADS_ID }
            val restNonLocal = nonLocal.filterNot { it.spotifyId == LIKED_SONGS_ID || it.spotifyId == DOWNLOADS_ID }
            val updatedLibrary = deduplicateLibraryEntries(likedAndDownloaded + localEntries + restNonLocal)
            HomeCache.library = updatedLibrary
            emit(Response.Success(updatedLibrary))
        } else {
            emit(Response.Loading())
        }
        if (!SpotifyTokenProvider.ensureToken(context)) {
            val existingLib = HomeCache.library
            if (existingLib == null) {
                val liked = com.music.spotui.data.entity.LibraryEntry(
                    spotifyId = LIKED_SONGS_ID,
                    name = "Liked Songs",
                    subtitle = "Playlist • Liked songs",
                    coverUri = "https://misc.scdn.co/liked-songs/liked-songs-640.png",
                    isPlaylist = true,
                )
                val downloaded = com.music.spotui.data.entity.LibraryEntry(
                    spotifyId = DOWNLOADS_ID,
                    name = "Downloaded",
                    subtitle = "Available offline",
                    coverUri = "",
                    isPlaylist = true,
                )
                val offlineEntries = com.music.spotui.data.preferences.OfflineCollectionsPref.getOfflineCollections(context).map { col ->
                    val trackWord = if (col.songs.size == 1) "track" else "tracks"
                    val subtitle = when {
                        col.id.startsWith("youtube_api_") && col.isPlaylist -> "YouTube Playlist · ${col.songs.size} $trackWord"
                        col.id.startsWith("youtube_api_") -> "YouTube Album · ${col.artists.ifBlank { "YouTube Music" }} · ${col.songs.size} $trackWord"
                        col.isPlaylist -> "Playlist • Available offline"
                        else -> "Album • ${col.artists} • Available offline"
                    }
                    com.music.spotui.data.entity.LibraryEntry(
                        spotifyId = col.id,
                        name = col.name,
                        subtitle = subtitle,
                        coverUri = col.coverUri,
                        isPlaylist = col.isPlaylist,
                        artists = col.artists,
                    )
                }
                val offlineLibrary = deduplicateLibraryEntries(listOf(liked, downloaded) + localEntries + offlineEntries)
                HomeCache.library = offlineLibrary
                emit(Response.Success(offlineLibrary))
            } else {
                emit(Response.Success(existingLib))
            }
            return@flow
        }
        val albums = fetchAllPages { offset -> Spotify.myAlbums(limit = 50, offset = offset) }.map { a ->
            com.music.spotui.data.entity.LibraryEntry(
                spotifyId = a.id,
                name = a.name,
                subtitle = "Album • " + a.artists.joinToString(", ") { it.name },
                coverUri = a.images.firstOrNull()?.url ?: "",
                isPlaylist = false,
                artists = a.artists.joinToString(", ") { it.name },
            )
        }
        val playlists = fetchAllPages { offset -> Spotify.myPlaylists(limit = 50, offset = offset) }.map { p ->
            com.music.spotui.data.entity.LibraryEntry(
                spotifyId = p.id,
                name = p.name,
                subtitle = "Playlist" + (p.owner?.displayName?.let { " • $it" } ?: ""),
                coverUri = p.images.firstOrNull()?.url ?: "",
                isPlaylist = true,
            )
        }
        // Pin "Liked Songs" first, exactly like the Spotify app.
        val liked = com.music.spotui.data.entity.LibraryEntry(
            spotifyId = LIKED_SONGS_ID,
            name = "Liked Songs",
            subtitle = "Playlist • Liked songs",
            coverUri = "https://misc.scdn.co/liked-songs/liked-songs-640.png",
            isPlaylist = true,
        )
        // Pin a "Downloaded" shortcut to the offline tracks, like Spotify's library.
        val downloaded = com.music.spotui.data.entity.LibraryEntry(
            spotifyId = DOWNLOADS_ID,
            name = "Downloaded",
            subtitle = "Available offline",
            coverUri = "",
            isPlaylist = true,
        )
        val merged = listOf(liked, downloaded) + localEntries + playlists + albums
        val offlineCollections = com.music.spotui.data.preferences.OfflineCollectionsPref.getOfflineCollections(context)
        val additional = offlineCollections.filter { col ->
            val cleanColId = cleanId(col.id)
            merged.none { entry ->
                val cleanEntryId = cleanId(entry.spotifyId)
                (cleanEntryId.isNotBlank() && cleanEntryId == cleanColId) ||
                (entry.isPlaylist == col.isPlaylist && entry.name.equals(col.name, ignoreCase = true) &&
                    (entry.isPlaylist || entry.artists.equals(col.artists, ignoreCase = true)))
            }
        }.map { col ->
            val trackWord = if (col.songs.size == 1) "track" else "tracks"
            val subtitle = when {
                col.id.startsWith("youtube_api_") && col.isPlaylist -> "YouTube Playlist · ${col.songs.size} $trackWord"
                col.id.startsWith("youtube_api_") -> "YouTube Album · ${col.artists.ifBlank { "YouTube Music" }} · ${col.songs.size} $trackWord"
                col.isPlaylist -> "Playlist • Available offline"
                else -> "Album • ${col.artists} • Available offline"
            }
            com.music.spotui.data.entity.LibraryEntry(
                spotifyId = col.id,
                name = col.name,
                subtitle = subtitle,
                coverUri = col.coverUri,
                isPlaylist = col.isPlaylist,
                artists = col.artists,
            )
        }
        val finalLibrary = deduplicateLibraryEntries(merged + additional)
        HomeCache.library = finalLibrary
        emit(Response.Success(finalLibrary))
    }

    /**
     * The looping Spotify Canvas video URL for a track (or null). Process-cached
     * per track id — including negative results — so the player only fetches once.
     */
    suspend fun getCanvasUrl(trackId: String): String? {
        if (trackId.isBlank()) return null
        CanvasCache.map[trackId]?.let { return it.value }
        if (!SpotifyTokenProvider.ensureToken(context)) return null
        val url = runCatching { Spotify.canvasUrl(trackId) }.getOrNull()
        CanvasCache.map[trackId] = CanvasCache.Entry(url)
        return url
    }

    private object CanvasCache {
        class Entry(val value: String?)
        val map = java.util.concurrent.ConcurrentHashMap<String, Entry>()
    }

    /** The user's Spotify "Liked Songs" + locally saved tracks & videos as playable songs. */
    suspend fun getLikedSongs(): Flow<Response<List<SongsModel>>> = flow {
        emit(Response.Loading())
        val localStored = LocalLikedSongsStore.getLocallyLikedSongs(context)
        val downloadedLiked = com.music.spotui.data.preferences.getDownloadedSongs(context)
            .filter { LocalLikedSongsStore.isSongLiked(context, it) }
        val localMerged = (localStored + downloadedLiked)
            .distinctBy { LocalLikedSongsStore.canonicalLikedKey(it) }

        if (!isNetworkOnline() || !SpotifyTokenProvider.ensureToken(context)) {
            emit(Response.Success(localMerged))
            return@flow
        }

        if (localMerged.isNotEmpty()) {
            emit(Response.Success(localMerged))
        }

        Spotify.likedSongs(limit = 50).fold(
            onSuccess = { first ->
                val remoteModels = first.items.map { it.track.toSongModel() }.toMutableList()
                remoteModels.forEach {
                    if (!LocalLikedSongsStore.isSongLiked(context, it)) {
                        com.music.spotui.data.preferences.addLikedSongId(context, it.id.toString())
                    }
                }
                fun mergeAll(remote: List<SongsModel>): List<SongsModel> {
                    val freshLocal = LocalLikedSongsStore.getLocallyLikedSongs(context)
                    return (freshLocal + remote + downloadedLiked)
                        .distinctBy { LocalLikedSongsStore.canonicalLikedKey(it) }
                }
                emit(Response.Success(mergeAll(remoteModels)))
                var offset = first.items.size
                while (offset < first.total && first.items.isNotEmpty()) {
                    val page = Spotify.likedSongs(limit = 50, offset = offset).getOrNull() ?: break
                    if (page.items.isEmpty()) break
                    val pageModels = page.items.map { it.track.toSongModel() }
                    pageModels.forEach {
                        if (!LocalLikedSongsStore.isSongLiked(context, it)) {
                            com.music.spotui.data.preferences.addLikedSongId(context, it.id.toString())
                        }
                    }
                    remoteModels += pageModels
                    offset += page.items.size
                    emit(Response.Success(mergeAll(remoteModels)))
                }
            },
            onFailure = {
                Log.w("Api", "getLikedSongs failed — serving local liked items", it)
                if (localMerged.isNotEmpty()) {
                    emit(Response.Success(localMerged))
                } else {
                    emit(Response.Error(it.message ?: "error"))
                }
            },
        )
    }

    /** The logged-in user's account (name, email, avatar, plan) for settings. */
    suspend fun getAccount(): Flow<Response<com.music.spotui.data.entity.AccountModel>> = flow {
        emit(Response.Loading())
        if (!SpotifyTokenProvider.ensureToken(context)) {
            emit(Response.Error("Spotify not authenticated")); return@flow
        }
        Spotify.me().fold(
            onSuccess = { u ->
                emit(Response.Success(com.music.spotui.data.entity.AccountModel(
                    name = u.displayName ?: u.id,
                    email = u.email ?: "",
                    imageUrl = u.images.firstOrNull()?.url ?: "",
                    plan = u.product?.replaceFirstChar { it.uppercase() } ?: "",
                )))
            },
            onFailure = { Log.e("Api", "getAccount failed", it); emit(Response.Error(it.message ?: "error")) },
        )
    }

    /** Loads playlist metadata (name, cover, owner, track count) by id. */
    suspend fun getPlaylist(playlistId: String): Flow<Response<AlbumsModel>> = flow {
        emit(Response.Loading())
        if (playlistId.isBlank()) {
            emit(Response.Error("missing playlist id")); return@flow
        }
        if (playlistId.startsWith("local_pl_")) {
            val local = com.music.spotui.data.preferences.LocalPlaylistPref.getLocalPlaylist(context, playlistId)
            if (local != null) {
                emit(Response.Success(AlbumsModel(
                    id = stableId("playlist:${local.id}"),
                    artists = "Local Playlist",
                    coverUri = local.coverUri,
                    name = local.name,
                    time = "${local.songs.size} song" + (if (local.songs.size == 1) "" else "s"),
                )))
                return@flow
            }
        }
        if (playlistId.startsWith("youtube_api_") || playlistId.startsWith("imported_")) {
            val imported = com.music.spotui.data.preferences.OfflineCollectionsPref.getCollection(context, playlistId)
            if (imported != null) {
                emit(Response.Success(AlbumsModel(
                    id = stableId("playlist:${imported.id}"),
                    artists = imported.artists.ifBlank { if (imported.id.startsWith("youtube_api_")) "YouTube Music" else "Imported collection" },
                    coverUri = imported.coverUri,
                    name = imported.name,
                    time = "${imported.songs.size} song" + if (imported.songs.size == 1) "" else "s",
                )))
                return@flow
            }
        }
        if (!SpotifyTokenProvider.ensureToken(context)) {
            val col = com.music.spotui.data.preferences.OfflineCollectionsPref.getCollection(context, playlistId)
            if (col != null) {
                emit(Response.Success(AlbumsModel(
                    id = stableId("playlist:${col.id}"),
                    artists = col.artists,
                    coverUri = col.coverUri,
                    name = col.name,
                    time = "Available offline",
                )))
            } else {
                emit(Response.Error("Spotify not authenticated — set sp_dc cookie"))
            }
            return@flow
        }
        Spotify.playlist(playlistId).fold(
            onSuccess = { p ->
                emit(Response.Success(AlbumsModel(
                    id = stableId("playlist:${p.id}"),
                    artists = p.owner?.displayName ?: "",
                    coverUri = p.images.firstOrNull()?.url ?: "",
                    name = p.name,
                    time = stripHtml(p.description),
                )))
            },
            onFailure = { Log.e("Api", "getPlaylist failed", it); emit(Response.Error(it.message ?: "error")) },
        )
    }

    /**
     * Spotify playlist descriptions come as HTML (e.g. `<a href=spotify:...>Rickey
     * F</a>, …`). Render to plain text — keep the link labels, drop the tags —
     * and decode entities so the UI doesn't show raw markup.
     */
    private fun stripHtml(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return androidx.core.text.HtmlCompat
            .fromHtml(raw, androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY)
            .toString()
            .trim()
    }

    /**
     * From a list of same/similar-named album candidates, prefer one whose name
     * matches exactly AND whose artist matches the requested one; fall back to a
     * name match, then an artist match, then the first result.
     */
    private fun pickAlbum(
        candidates: List<com.metrolist.spotify.models.SpotifyAlbum>,
        albumName: String,
        artist: String,
    ): com.metrolist.spotify.models.SpotifyAlbum? {
        if (candidates.isEmpty()) return null
        if (artist.isBlank()) {
            return candidates.firstOrNull { it.name.equals(albumName, ignoreCase = true) }
                ?: candidates.first()
        }
        val wantArtists = artist.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
        fun artistMatches(a: com.metrolist.spotify.models.SpotifyAlbum): Boolean {
            val names = a.artists.joinToString(" ") { it.name }.lowercase()
            return wantArtists.any { it.isNotBlank() && names.contains(it) }
        }
        val nameMatches = candidates.filter { it.name.equals(albumName, ignoreCase = true) }
        return nameMatches.firstOrNull { artistMatches(it) }
            ?: candidates.firstOrNull { artistMatches(it) }
            ?: nameMatches.firstOrNull()
            ?: candidates.first()
    }
}
