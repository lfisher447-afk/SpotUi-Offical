package com.music.spotui.ui.screens

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.music.spotui.ui.components.AiMusicInsightsSheet
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.R
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.SearchResults
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.LocalLikedSongsStore
import com.music.spotui.data.preferences.addLikedSongId
import com.music.spotui.data.preferences.isSongLiked
import com.music.spotui.data.preferences.removeLikedSongId
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.Loader
import com.music.spotui.ui.components.SavedInSheet
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.navigation.categoryRoute
import com.music.spotui.ui.navigation.showRoute
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.ui.viewmodel.SearchViewModel
import com.music.spotui.ui.viewmodel.PlayerViewModel
import com.music.spotui.ui.components.SwipeToPlayNextWrapper


@Composable
fun SearchScreen(navController: NavController, searchFocusTrigger: Int = 0) {
    val searchViewModel: SearchViewModel = hiltViewModel()
    val results by searchViewModel.results.collectAsStateWithLifecycle()

    // Results are live search hits (or empty); never gate the search UI on them.
    val searchResults = (results as? Response.Success)?.data ?: SearchResults()

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(AppBackground.toArgb()))
    ) {
        SumUpSearchScreen(navController = navController, searchResults, searchViewModel, searchFocusTrigger = searchFocusTrigger)
    }
}


@OptIn(ExperimentalFoundationApi::class, ExperimentalGlideComposeApi::class)
@Composable
fun SumUpSearchScreen(
    navController: NavController,
    results: SearchResults,
    searchViewModel: SearchViewModel,
    searchFocusTrigger: Int = 0,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playerViewModel: PlayerViewModel = hiltViewModel()

    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var text by remember {
        mutableStateOf("")
    }
    // Recents are the *items opened from results* (songs/artists/albums), not the
    // typed queries, and only appear once the user taps into the search bar.
    var isTextFieldFocused by remember { mutableStateOf(false) }
    var searchActive by remember { mutableStateOf(false) }

    LaunchedEffect(isTextFieldFocused) {
        if (isTextFieldFocused) {
            searchActive = true
        }
    }

    androidx.activity.compose.BackHandler(enabled = isTextFieldFocused || searchActive || text.isNotEmpty()) {
        isTextFieldFocused = false
        searchActive = false
        focusManager.clearFocus()
        if (text.isNotEmpty()) {
            text = ""
            searchViewModel.search("")
        }
    }

    var recents by remember {
        mutableStateOf(com.music.spotui.data.preferences.getRecentItems(context))
    }
    val recordRecent: (com.music.spotui.data.preferences.RecentItem) -> Unit = { item ->
        com.music.spotui.data.preferences.addRecentItem(context, item)
        recents = com.music.spotui.data.preferences.getRecentItems(context)
    }

    var selectedCategory by remember { mutableStateOf(SearchCategoryFilter.ALL) }
    var explicitOnly by remember { mutableStateOf(com.music.spotui.data.preferences.isSearchExplicitFilter(context)) }

    // Live Spotify + YouTube search results for the current query.
    val searchedList = remember(results.songs, explicitOnly) {
        if (explicitOnly) results.songs.filter { it.explicit } else results.songs
    }
    val searchedVideos = remember(results.videos, explicitOnly) {
        if (explicitOnly) results.videos.filter { it.explicit } else results.videos
    }
    // Relevance-mixed or category-filtered list.
    val mixed = remember(results, selectedCategory, explicitOnly) {
        val base = when (selectedCategory) {
            SearchCategoryFilter.ALL -> mixSearchResults(results)
            SearchCategoryFilter.SONGS -> results.songs.map { SearchRow.Song(it) }
            SearchCategoryFilter.VIDEOS -> results.videos.map { SearchRow.Video(it) }
            SearchCategoryFilter.ARTISTS -> results.artists.map { SearchRow.Artist(it) }
            SearchCategoryFilter.ALBUMS -> results.albums.map { SearchRow.Album(it) }
            SearchCategoryFilter.PODCASTS -> emptyList()
        }
        if (explicitOnly) {
            base.filter { row ->
                when (row) {
                    is SearchRow.Song -> row.song.explicit
                    is SearchRow.Video -> row.video.explicit
                    else -> true
                }
            }
        } else {
            base
        }
    }

    // Warm the stream cache for the top search hits so tapping a result plays
    // (near-)instantly instead of resolving YouTube on the tap.
    LaunchedEffect(searchedList) {
        if (searchedList.isNotEmpty()) {
            SongPlayer.prefetchList(searchedList.map { it.url }, context, count = 3)
        }
    }

    var showAiSearchSheet by remember { mutableStateOf(false) }

    if (showAiSearchSheet) {
        AiMusicInsightsSheet(
            initialTrackTitle = text,
            initialArtistName = "",
            onDismiss = { showAiSearchSheet = false }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(AppBackground.toArgb()))
            .statusBarsPadding()

    ){
        item(key = "search_top_bar") {
            SearchTopBar()
        }
        stickyHeader(key = "search_sticky_header") {
            SearchStickyBar(
                text,
                onFocusChange = { isTextFieldFocused = it },
                searchFocusTrigger = searchFocusTrigger,
            ) {
                text = it
                searchViewModel.search(it)
            }
        }

        val trimmedQuery = text.trim()
        val looksLikeSupportedUrl = trimmedQuery.startsWith("http", ignoreCase = true) ||
            trimmedQuery.startsWith("spotify:", ignoreCase = true) ||
            trimmedQuery.contains("open.spotify.com/", ignoreCase = true) ||
            trimmedQuery.contains("youtu.be/", ignoreCase = true) ||
            trimmedQuery.contains("youtube.com/", ignoreCase = true)

        if (looksLikeSupportedUrl) {
            item(key = "search_open_link_banner") {
                Surface(
                    color = Color(0xFF172722),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("search_open_link_card")
                        .clickable {
                            focusManager.clearFocus()
                            com.music.spotui.util.DeepLinkHandler.processUri(
                                uri = android.net.Uri.parse(trimmedQuery),
                                context = context,
                                navController = navController,
                                playerViewModel = playerViewModel,
                                scope = scope,
                            )
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(AppPalette.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = "Open link",
                                tint = AppPalette,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Open Spotify / YouTube Link Directly",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = trimmedQuery,
                                color = Color(0xFFA2D2B6),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = AppPalette,
                        )
                    }
                }
            }
        }

        item(key = "search_ai_grounding_card") {
            // AI Search Grounding Card
            Surface(
                color = Color(0xFF1F1F2A),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clickable { showAiSearchSheet = true }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF4285F4), Color(0xFFEA4335), Color(0xFFFBBC05), Color(0xFF34A853))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (text.isNotBlank()) "Ask Gemini AI about \"$text\"" else "Music AI • Google Search Grounded",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Real-time tour dates, song stories & music news",
                            color = Color(0xFFA5A5B2),
                            fontSize = 11.sp
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = Color(0xFF888894)
                    )
                }
            }
        }

        if (text.isBlank()) {
            item(key = "search_trending_queries") {
                val quickQueries = remember {
                    listOf("Lo-Fi Beats", "Synthwave", "Top Hits", "Acoustic", "Workout Mix", "Late Night Drive", "Indie Chill")
                }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = null,
                            tint = AppPalette,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Quick Searches",
                            color = Color(0xFFD0D4E0),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    LazyRow(
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(items = quickQueries.distinct(), key = { it }) { suggestion ->
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(Color(0xFF1E202B))
                                    .clickable {
                                        text = suggestion
                                        searchActive = true
                                        searchViewModel.search(suggestion)
                                    }
                                    .testTag("search_quick_${suggestion.lowercase().replace(' ', '_')}")
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = suggestion,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
            if ((isTextFieldFocused || searchActive) && recents.isNotEmpty()) {
                item(key = "recent_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp, 12.dp, 8.dp, 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "Recent searches",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    com.music.spotui.data.preferences.clearRecentItems(context)
                                    recents = emptyList()
                                }
                                .testTag("search_clear_recents_button")
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Clear",
                                color = Color(0xFFB3B3B3),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                items(
                    count = recents.size,
                    key = { i -> "recent_${recents[i].type}_${recents[i].key}_$i" },
                ) { i ->
                    val item = recents[i]
                    RecentItemRow(
                        item = item,
                        index = i,
                        onClick = {
                            when (item.type) {
                                "song" -> {
                                    val songUrl = item.songUrl.ifBlank {
                                        SongPlayer.buildSpotifyPlayQuery(item.spotifyTrackId, item.name, item.singer)
                                    }.let { savedUrl ->
                                        if (
                                            item.spotifyTrackId.isNotBlank() &&
                                            !savedUrl.startsWith("spotify:track:")
                                        ) {
                                            SongPlayer.buildSpotifyPlayQuery(item.spotifyTrackId, item.name, item.singer)
                                        } else {
                                            savedUrl
                                        }
                                    }
                                    val song = SongsModel(
                                        item.songId, item.name, item.songAlbum, item.singer,
                                        item.image, songUrl, item.spotifyTrackId,
                                        explicit = item.explicit,
                                        durationMs = item.durationMs,
                                    )
                                    searchViewModel.startRadioFromSong(song)
                                    SongPlayer.playSong(song.url, context)
                                    searchViewModel.updateSongState(
                                        song.coverUri, song.title, song.singer, true, song.id, 0, song.album)
                                }
                                "artist" -> navController.navigate(artistRoute(item.name, item.key.takeIf { it != item.name }.orEmpty()))
                                "album" -> navController.navigate(albumRoute(item.name, item.singer))
                                "show" -> navController.navigate(showRoute(item.key, item.name))
                            }
                        },
                        onRemove = {
                            com.music.spotui.data.preferences.removeRecentItem(context, item)
                            recents = com.music.spotui.data.preferences.getRecentItems(context)
                        },
                    )
                }
            } else {
                item(key = "browse_all_section") {
                    BrowseAllSection { genre, title ->
                        navController.navigate(categoryRoute(genre, title))
                    }
                }
            }
        } else {
            item(key = "search_filter_chips") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SearchCategoryFilter.entries.forEach { cat ->
                        val selected = selectedCategory == cat
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(if (selected) AppPalette else Color(0xFF1F2029))
                                .clickable { selectedCategory = cat }
                                .testTag("search_filter_${cat.name.lowercase()}")
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                cat.label,
                                color = if (selected) Color.Black else Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(if (explicitOnly) Color(0xFFE57373) else Color(0xFF1F2029))
                            .clickable {
                                explicitOnly = !explicitOnly
                                com.music.spotui.data.preferences.setSearchExplicitFilter(context, explicitOnly)
                            }
                            .testTag("search_filter_explicit_only")
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (explicitOnly) "Explicit Only ✓" else "Explicit Only",
                            color = if (explicitOnly) Color.Black else Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (searchedList.isNotEmpty() || searchedVideos.isNotEmpty() || results.artists.isNotEmpty() || results.albums.isNotEmpty() || results.shows.isNotEmpty()) {
                item(key = "search_result_summary") {
                    Text(
                        text = buildList {
                            add("${searchedList.size} songs")
                            if (searchedVideos.isNotEmpty()) add("${searchedVideos.size} videos")
                            add("${results.artists.size} artists")
                            add("${results.albums.size} albums")
                            if (results.shows.isNotEmpty()) add("${results.shows.size} podcasts")
                        }.joinToString(" • "),
                        color = Color(0xFF9AA1B2),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }

            if (mixed.isEmpty() && searchedVideos.isEmpty() && results.shows.isEmpty() && results.episodes.isEmpty()) {
                item(key = "search_empty_state") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Default.SearchOff,
                            contentDescription = null,
                            tint = Color(0xFF6B7080),
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (explicitOnly) "No matching explicit tracks for \"$text\"" else "Searching or no matches for \"$text\"",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Try adjusting filters above or tap Gemini AI card to ask about this query.",
                            color = Color(0xFF8C92A4),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            items(
                count = mixed.size,
                key = { i ->
                    when (val r = mixed[i]) {
                        is SearchRow.Song -> "song_${r.song.id}_${r.song.spotifyTrackId}_$i"
                        is SearchRow.Video -> "video_${r.video.id}_${r.video.url}_$i"
                        is SearchRow.Artist -> "artist_${r.artist.id}_${r.artist.name}_$i"
                        is SearchRow.Album -> "album_${r.album.name}_${r.album.artists}_$i"
                    }
                },
            ) { i ->
                when (val row = mixed[i]) {
                    is SearchRow.Song -> SearchSongRow(row.song, searchedList, searchViewModel, onPlayed = {
                        recordRecent(row.song.toRecentItem())
                    })
                    is SearchRow.Video -> SearchSongRow(row.video, searchedVideos, searchViewModel, onPlayed = {
                        recordRecent(row.video.toRecentItem())
                    })
                    is SearchRow.Artist -> SearchArtistRow(row.artist) {
                        recordRecent(com.music.spotui.data.preferences.RecentItem(
                            type = "artist",
                            key = row.artist.id.ifBlank { row.artist.name },
                            name = row.artist.name,
                            image = row.artist.coverUri,
                        ))
                        navController.navigate(artistRoute(row.artist.name, row.artist.id))
                    }
                    is SearchRow.Album -> SearchAlbumRow(row.album) {
                        recordRecent(com.music.spotui.data.preferences.RecentItem(
                            type = "album",
                            key = row.album.name,
                            name = row.album.name,
                            singer = row.album.artists,
                            image = row.album.coverUri,
                        ))
                        navController.navigate(albumRoute(row.album.name, row.album.artists))
                    }
                }
            }
            if (selectedCategory == SearchCategoryFilter.ALL && searchedVideos.isNotEmpty()) {
                item(key = "videos_header") { SearchSectionHeader("Videos") }
                items(
                    count = searchedVideos.size,
                    key = { i -> "all_video_${searchedVideos[i].id}_${searchedVideos[i].url}_$i" },
                ) { i ->
                    val vid = searchedVideos[i]
                    SearchSongRow(vid, searchedVideos, searchViewModel, onPlayed = {
                        recordRecent(vid.toRecentItem())
                    })
                }
            }
            // ── Podcasts: shows (→ detail) then individual episodes (→ play) ──
            if ((selectedCategory == SearchCategoryFilter.ALL || selectedCategory == SearchCategoryFilter.PODCASTS) && results.shows.isNotEmpty()) {
                item(key = "podcasts_header") { SearchSectionHeader("Podcasts") }
                items(
                    count = results.shows.size,
                    key = { i -> "show_${results.shows[i].id}_$i" },
                ) { i ->
                    val show = results.shows[i]
                    SearchShowRow(show) {
                        recordRecent(com.music.spotui.data.preferences.RecentItem(
                            type = "show",
                            key = show.id,
                            name = show.name,
                            singer = show.publisher,
                            image = show.coverUri,
                        ))
                        navController.navigate(showRoute(show.id, show.name))
                    }
                }
            }
            if ((selectedCategory == SearchCategoryFilter.ALL || selectedCategory == SearchCategoryFilter.PODCASTS) && results.episodes.isNotEmpty()) {
                item(key = "episodes_header") { SearchSectionHeader("Episodes") }
                items(
                    count = results.episodes.size,
                    key = { i -> "episode_${results.episodes[i].id}_${results.episodes[i].spotifyTrackId}_$i" },
                ) { i ->
                    val ep = results.episodes[i]
                    SearchSongRow(ep, results.episodes, searchViewModel, onPlayed = {
                        recordRecent(ep.toRecentItem())
                    })
                }
            }
        }

        item(key = "search_bottom_spacer") {
            Spacer(modifier = Modifier.height(160.dp))
        }

    }
}

enum class SearchCategoryFilter(val label: String) {
    ALL("All"),
    SONGS("Songs"),
    VIDEOS("Videos"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    PODCASTS("Podcasts"),
}

/** A single row in the search results: a track, video, artist, or album. */
sealed class SearchRow {
    data class Song(val song: SongsModel) : SearchRow()
    data class Video(val video: SongsModel) : SearchRow()
    data class Artist(val artist: com.music.spotui.data.entity.ArtistsModel) : SearchRow()
    data class Album(val album: com.music.spotui.data.entity.AlbumsModel) : SearchRow()
}

/**
 * Interleaves the three result types into one list, weighted toward songs
 * (2 songs per artist+album cycle) so the list reads as mixed rather than
 * grouped, while songs — the most common search intent — stay prominent.
 */
private fun mixSearchResults(results: SearchResults): List<SearchRow> {
    val songs = results.songs.iterator()
    val artists = results.artists.iterator()
    val albums = results.albums.iterator()
    val out = ArrayList<SearchRow>()
    while (songs.hasNext() || artists.hasNext() || albums.hasNext()) {
        repeat(2) { if (songs.hasNext()) out += SearchRow.Song(songs.next()) }
        if (artists.hasNext()) out += SearchRow.Artist(artists.next())
        if (albums.hasNext()) out += SearchRow.Album(albums.next())
    }
    return out
}

/** Maps a tapped search-result song to a persisted recent item. */
private fun SongsModel.toRecentItem() = com.music.spotui.data.preferences.RecentItem(
    type = "song",
    key = spotifyTrackId.ifBlank { url },
    name = title,
    singer = singer,
    image = coverUri,
    songId = id,
    songAlbum = album,
    songUrl = url,
    spotifyTrackId = spotifyTrackId,
    explicit = explicit,
    durationMs = durationMs,
)

/** A recent item row (song/artist/album/show the user opened), with remove (x). */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun RecentItemRow(
    item: com.music.spotui.data.preferences.RecentItem,
    index: Int,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onClick() }
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        GlideImage(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(if (item.type == "artist") 100.dp else 6.dp)),
            model = item.image,
            contentScale = ContentScale.Crop,
            failure = placeholder(R.drawable.placeholder),
            loading = placeholder(R.drawable.placeholder),
            contentDescription = item.name,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp, end = 8.dp),
        ) {
            Text(text = item.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            val subtitle = when (item.type) {
                "song" -> "Song • ${item.singer}"
                "artist" -> "Artist"
                "album" -> "Album • ${item.singer}"
                "show" -> "Podcast" + (if (item.singer.isNotBlank()) " • ${item.singer}" else "")
                else -> ""
            }
            Text(text = subtitle, color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        IconButton(
            onClick = onRemove,
            modifier = Modifier
                .size(48.dp)
                .testTag("recent_remove_$index"),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                tint = Color(0xFFB3B3B3),
                modifier = Modifier.size(20.dp),
                contentDescription = "Remove ${item.name}",
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalGlideComposeApi::class)
@Composable
fun SearchSongRow(
    song: SongsModel,
    songList: List<SongsModel>,
    searchViewModel: SearchViewModel,
    onPlayed: () -> Unit = {},
) {
    val context = LocalContext.current
    val likedRev by LocalLikedSongsStore.likedRevision.collectAsStateWithLifecycle()
    val likeState = searchViewModel.likeState.value
    var isLiked by remember(song.id, song.spotifyTrackId, song.url, likedRev) {
        mutableStateOf(LocalLikedSongsStore.isSongLiked(context, song))
    }
    var showSavedIn by remember(song.id, song.spotifyTrackId) { mutableStateOf(false) }
    var isInAnyLocalPlaylist by remember(song.id, song.spotifyTrackId) {
        mutableStateOf(
            com.music.spotui.data.preferences.LocalPlaylistPref.getLocalPlaylists(context).any { pl ->
                com.music.spotui.data.preferences.LocalPlaylistPref.isSongInPlaylist(context, pl.id, song.id, song.spotifyTrackId)
            }
        )
    }
    if (showSavedIn) {
        SavedInSheet(
            song = song,
            context = context,
            onDismiss = {
                showSavedIn = false
                isLiked = LocalLikedSongsStore.isSongLiked(context, song)
                isInAnyLocalPlaylist = com.music.spotui.data.preferences.LocalPlaylistPref.getLocalPlaylists(context).any { pl ->
                    com.music.spotui.data.preferences.LocalPlaylistPref.isSongInPlaylist(context, pl.id, song.id, song.spotifyTrackId)
                }
            },
            onLikedChanged = { isLiked = it },
        )
    }
    LaunchedEffect(likeState, likedRev, song.id, song.url) {
        isLiked = LocalLikedSongsStore.isSongLiked(context, song)
    }
    val playerViewModel: PlayerViewModel = hiltViewModel()
    val currentPlayingIndicatorColor =
        if (song.id == searchViewModel.currentSongId.value) Color(AppPalette.toArgb()) else Color.White

    SwipeToPlayNextWrapper(
        onPlayNext = {
            com.music.spotui.audio.UiSoundEngine.playTapChime(context)
            com.music.spotui.util.DevConsoleManager.logButtonAction("Search", "swipe_play_next", song.title)
            playerViewModel.playNext(song)
            android.widget.Toast.makeText(
                context,
                "${song.title} will play next",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(AppBackground)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    com.music.spotui.audio.UiSoundEngine.playTapChime(context)
                    com.music.spotui.util.DevConsoleManager.logButtonAction("Search", "play_song", song.title)
                    onPlayed()
                    // Start a radio from the tapped track (queue = this song + Spotify
                    // recommendations) rather than queuing the whole search list.
                    searchViewModel.startRadioFromSong(song)
                    SongPlayer.playSong(song.url, context)
                    searchViewModel.updateSongState(
                        song.coverUri,
                        song.title,
                        song.singer,
                        true,
                        song.id,
                        0,
                        song.album,
                    )
                }
                .padding(start = 16.dp, top = 8.dp, end = 6.dp, bottom = 8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                GlideImage(
                    modifier = Modifier
                        .padding(0.dp, 0.dp, 10.dp, 0.dp)
                        .size(48.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    model = song.coverUri,
                    contentScale = ContentScale.Crop,
                    failure = placeholder(R.drawable.placeholder),
                    loading = placeholder(R.drawable.placeholder),
                    contentDescription = song.title,
                )
                Column(modifier = Modifier.weight(1f)) {
                    val isVideoItem = song.isVideo || song.mediaType.equals("video", ignoreCase = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (song.explicit) {
                            com.music.spotui.ui.components.ExplicitBadge()
                            Spacer(Modifier.width(4.dp))
                        }
                        if (isVideoItem) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF2B3A4D))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = "Video",
                                    color = Color(0xFF8AB4F8),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = song.title,
                            color = currentPlayingIndicatorColor,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val durText = if (song.durationMs > 0) {
                        val totalSec = song.durationMs / 1000
                        " • %d:%02d".format(totalSec / 60, totalSec % 60)
                    } else ""
                    Text(
                        text = "${if (isVideoItem) "Video" else "Song"} • ${song.singer}$durText",
                        color = Color.Gray,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        com.music.spotui.audio.UiSoundEngine.playTapChime(context)
                        com.music.spotui.util.DevConsoleManager.logButtonAction("Search", "play_next", song.title)
                        playerViewModel.playNext(song)
                        android.widget.Toast.makeText(
                            context,
                            "${song.title} will play next",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("search_play_next_${song.id}"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = "Play Next",
                        tint = Color(0xFFB3B3B3),
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = {
                        com.music.spotui.audio.UiSoundEngine.playTapChime(context)
                        if (song.title.isBlank()) {
                            com.music.spotui.util.DevConsoleManager.reportComponentFault(
                                component = "SearchScreen",
                                action = "add_to_playlist",
                                reason = "Cannot open SavedInSheet for track id=${song.id} with blank title",
                            )
                        } else {
                            com.music.spotui.util.DevConsoleManager.logButtonAction("Search", "open_add_to_playlist", song.title)
                            showSavedIn = true
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("search_save_in_${song.id}"),
                ) {
                    Icon(
                        imageVector = if (isInAnyLocalPlaylist) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                        contentDescription = "Add to playlist",
                        tint = if (isInAnyLocalPlaylist) AppPalette else Color(0xFFB3B3B3),
                        modifier = Modifier.size(22.dp),
                    )
                }
                IconButton(
                    onClick = {
                        val nextLiked = !isLiked
                        com.music.spotui.audio.UiSoundEngine.playToggleSound(context, nextLiked)
                        if (nextLiked) {
                            LocalLikedSongsStore.addLikedSong(context, song)
                        } else {
                            LocalLikedSongsStore.removeLikedSong(context, song)
                        }
                        isLiked = nextLiked
                        if (song.spotifyTrackId.isNotBlank()) {
                            com.music.spotui.data.api.SpotifySync.setTrackSaved(
                                context,
                                song.spotifyTrackId,
                                nextLiked,
                            )
                        }
                        com.music.spotui.data.api.ModuleLibsBridge.setLastFmLoveStatus(context, song.title, song.singer, nextLiked)
                        com.music.spotui.util.DevConsoleManager.logButtonAction("Search", "toggle_like", "${song.title} -> $nextLiked")
                        android.widget.Toast.makeText(
                            context,
                            if (nextLiked) "Saved '${song.title}' to Liked Songs" else "Removed from Liked Songs",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                        searchViewModel.updateLikeState(!searchViewModel.likeState.value)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("search_like_${song.id}"),
                ) {
                    Icon(
                        painter = if (isLiked) painterResource(id = R.drawable.added) else painterResource(id = R.drawable.ic_add),
                        tint = if (isLiked) AppPalette else Color.Gray,
                        contentDescription = if (isLiked) "Remove ${song.title} from Liked Songs" else "Add ${song.title} to Liked Songs",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SearchSectionHeader(title: String) {
    Text(
        text = title,
        color = Color.White,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(16.dp, 18.dp, 16.dp, 4.dp),
    )
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun SearchShowRow(show: com.music.spotui.data.entity.PodcastModel, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp, 8.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onClick() },
    ) {
        GlideImage(
            modifier = Modifier
                .padding(0.dp, 0.dp, 10.dp, 0.dp)
                .size(48.dp)
                .clip(RoundedCornerShape(6.dp)),
            model = show.coverUri,
            contentScale = ContentScale.Crop,
            failure = placeholder(R.drawable.placeholder),
            loading = placeholder(R.drawable.placeholder),
            contentDescription = "",
        )
        Column {
            Text(text = show.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(
                text = "Podcast" + (if (show.publisher.isNotBlank()) " • ${show.publisher}" else ""),
                color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun SearchArtistRow(artist: com.music.spotui.data.entity.ArtistsModel, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp, 8.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onClick() },
    ) {
        GlideImage(
            modifier = Modifier
                .padding(0.dp, 0.dp, 10.dp, 0.dp)
                .size(48.dp)
                .clip(RoundedCornerShape(100.dp)),
            model = artist.coverUri,
            contentScale = ContentScale.Crop,
            failure = placeholder(R.drawable.placeholder),
            loading = placeholder(R.drawable.placeholder),
            contentDescription = "",
        )
        Column {
            Text(text = artist.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(text = "Artist", color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun SearchAlbumRow(album: com.music.spotui.data.entity.AlbumsModel, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp, 8.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onClick() },
    ) {
        GlideImage(
            modifier = Modifier
                .padding(0.dp, 0.dp, 10.dp, 0.dp)
                .size(48.dp)
                .clip(RoundedCornerShape(6.dp)),
            model = album.coverUri,
            contentScale = ContentScale.Crop,
            failure = placeholder(R.drawable.placeholder),
            loading = placeholder(R.drawable.placeholder),
            contentDescription = "",
        )
        Column {
            Text(text = album.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(text = "Album • ${album.artists}", color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** Spotify's "Browse all" categories: name + tile colour + the search query it runs. */
private val browseCategories: List<Triple<String, Color, String>> = listOf(
    Triple("Music", Color(0xFFDC148C), "Top hits"),
    Triple("Podcasts", Color(0xFF1E3264), "Podcast"),
    Triple("Made For You", Color(0xFF8768A8), "Discover weekly"),
    Triple("New Releases", Color(0xFFE8115B), "New releases"),
    Triple("Pop", Color(0xFF8D67AB), "Pop"),
    Triple("Hip-Hop", Color(0xFF477D95), "Hip hop"),
    Triple("Rock", Color(0xFFE61E32), "Rock"),
    Triple("Latin", Color(0xFFE1118C), "Latin"),
    Triple("Country", Color(0xFFD84000), "Country"),
    Triple("R&B", Color(0xFFBA5D07), "R&B"),
    Triple("K-Pop", Color(0xFF148A08), "K-pop"),
    Triple("Indie", Color(0xFF608108), "Indie"),
    Triple("Dance/Electronic", Color(0xFF056952), "Electronic dance"),
    Triple("Metal", Color(0xFF777777), "Metal"),
    Triple("Chill", Color(0xFF1E3264), "Chill"),
    Triple("Charts", Color(0xFF8C1932), "Top charts"),
    Triple("Workout", Color(0xFF777777), "Workout"),
    Triple("Jazz", Color(0xFF503750), "Jazz"),
)

@Composable
fun BrowseAllSection(onCategoryClick: (genre: String, title: String) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Browse all",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 8.dp),
        )
        browseCategories.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp, 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowItems.forEach { (name, color, query) ->
                    BrowseCategoryTile(name, color, query, Modifier.weight(1f)) { onCategoryClick(query, name) }
                }
                // Keep a half-width spacer if the last row has a single tile.
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun BrowseCategoryTile(
    name: String,
    color: Color,
    query: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    // Cover of the category's top playlist, shown tilted in the corner like
    // Spotify web's browse tiles. Empty until resolved (cached per session).
    val cover by androidx.compose.runtime.produceState(initialValue = "", key1 = query) {
        value = com.music.spotui.data.api.BrowseTileImages.coverFor(context, query)
    }
    Box(
        modifier = modifier
            .height(96.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(color)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onClick() },
    ) {
        if (cover.isNotBlank()) {
            GlideImage(
                model = cover,
                contentScale = ContentScale.Crop,
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(64.dp)
                    .offset(x = 16.dp, y = 10.dp)
                    .rotate(25f)
                    .clip(RoundedCornerShape(4.dp)),
            )
        }
        Text(
            text = name,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
fun SearchTopBar() {
    Row(horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        Text(text = "Search", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        //Icon(imageVector = Icons.Default.Person, contentDescription = "", tint = Color.White)
    }

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchStickyBar(
    text: String,
    onFocusChange: (Boolean) -> Unit = {},
    searchFocusTrigger: Int = 0,
    onTextChange: (String) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    var lastHandledTrigger by remember { mutableStateOf(searchFocusTrigger) }

    // When the search tab is re-tapped, focus the text field and show the keyboard.
    LaunchedEffect(searchFocusTrigger) {
        if (searchFocusTrigger > 0 && searchFocusTrigger != lastHandledTrigger) {
            lastHandledTrigger = searchFocusTrigger
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    Surface(
        color = Color(0xFFF3F5F9),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .heightIn(min = 54.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        ) {
            IconButton(
                onClick = { focusRequester.requestFocus() },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    tint = Color(0xFF14161D),
                    contentDescription = "Focus search",
                    modifier = Modifier.size(22.dp),
                )
            }

            TextField(
                enabled = true,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onFocusChange(it.isFocused) }
                    .focusRequester(focusRequester)
                    .testTag("search_query_input"),
                value = text,
                textStyle = TextStyle.Default.copy(
                    fontSize = 15.sp,
                    color = Color(0xFF14161D),
                    fontWeight = FontWeight.Medium,
                ),
                colors = TextFieldDefaults.colors(
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = Color(0xFF14161D),
                ),
                singleLine = true,
                onValueChange = onTextChange,
                placeholder = {
                    Text(
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF5D6270),
                        text = "Songs, artists, or Spotify/YT link…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )

            if (text.isNotEmpty()) {
                IconButton(
                    onClick = {
                        onTextChange("")
                        focusRequester.requestFocus()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("search_clear_text_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        tint = Color(0xFF3E424D),
                        contentDescription = "Clear query",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
