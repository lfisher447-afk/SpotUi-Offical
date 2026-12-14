package com.music.spotui.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.R
import com.music.spotui.audio.UiSoundEngine
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.LocalLikedSongsStore
import com.music.spotui.data.preferences.LocalPlaylistPref
import com.music.spotui.data.preferences.getDownloadedSongs
import com.music.spotui.data.preferences.getListeningHistory
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.ui.viewmodel.PlaylistViewModel

private enum class AddSongSourceTab(val label: String) {
    SEARCH("Search"),
    LIKED("Liked Songs"),
    DOWNLOADS("Downloads"),
    HISTORY("History"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun AddSongsToPlaylistSheet(
    playlistId: String,
    playlistName: String,
    existingSongs: List<SongsModel>,
    playlistViewModel: PlaylistViewModel,
    context: Context,
    onSongsAdded: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember { mutableStateOf(AddSongSourceTab.SEARCH) }
    var query by remember { mutableStateOf("") }
    val searchResp by playlistViewModel.candidateSongs.collectAsState()

    val selectedSongs = remember { mutableStateListOf<SongsModel>() }

    val likedSongs = remember { LocalLikedSongsStore.getLocallyLikedSongs(context) }
    val downloadedSongs = remember { getDownloadedSongs(context) }
    val historySongs = remember {
        getListeningHistory(context).map { h ->
            SongsModel(
                id = h.songId,
                title = h.title,
                album = h.album,
                singer = h.singer,
                coverUri = h.image,
                url = h.url,
            )
        }.distinctBy { it.id }
    }

    DisposableEffect(Unit) {
        onDispose {
            playlistViewModel.clearCandidateSearch()
        }
    }

    fun songKey(s: SongsModel): String =
        s.spotifyTrackId.ifBlank { s.url.ifBlank { "id:${s.id}" } }

    val existingKeys = remember(existingSongs) {
        existingSongs.map { songKey(it) }.toSet()
    }

    val displayedSongs: List<SongsModel> = remember(activeTab, query, searchResp, likedSongs, downloadedSongs, historySongs) {
        val rawList = when (activeTab) {
            AddSongSourceTab.SEARCH -> (searchResp as? Response.Success)?.data.orEmpty()
            AddSongSourceTab.LIKED -> likedSongs
            AddSongSourceTab.DOWNLOADS -> downloadedSongs
            AddSongSourceTab.HISTORY -> historySongs
        }
        val q = query.trim()
        if (activeTab == AddSongSourceTab.SEARCH || q.isBlank()) {
            rawList
        } else {
            rawList.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.singer.contains(q, ignoreCase = true) ||
                    it.album.contains(q, ignoreCase = true)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF161820),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Add songs to $playlistName",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Pick multiple tracks from search, liked, downloads, or history",
                        color = Color(0xFF9EA6B8),
                        fontSize = 12.sp,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp).testTag("add_songs_sheet_close"),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            Spacer(Modifier.height(8.dp))

            // Source tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AddSongSourceTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    Box(
                        modifier = Modifier
                            .heightIn(min = 42.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (selected) AppPalette else Color(0xFF232632))
                            .clickable { activeTab = tab }
                            .testTag("add_songs_tab_${tab.name.lowercase()}")
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tab.label,
                            color = if (selected) Color.Black else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    if (activeTab == AddSongSourceTab.SEARCH) {
                        playlistViewModel.searchCandidateTracks(it)
                    }
                },
                placeholder = {
                    Text(
                        text = if (activeTab == AddSongSourceTab.SEARCH) "Search songs, artists, albums…" else "Filter ${activeTab.label.lowercase()}…",
                        color = Color(0xFF8E95A4),
                        fontSize = 13.sp,
                    )
                },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AppPalette) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                query = ""
                                playlistViewModel.clearCandidateSearch()
                            },
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search", tint = Color.White)
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AppPalette,
                    unfocusedBorderColor = Color(0xFF2B2F3C),
                    focusedContainerColor = Color(0xFF1E212B),
                    unfocusedContainerColor = Color(0xFF1E212B),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_songs_search_input"),
            )

            Spacer(Modifier.height(8.dp))

            if (activeTab == AddSongSourceTab.SEARCH && searchResp is Response.Loading && query.isNotBlank()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = AppPalette, modifier = Modifier.size(28.dp))
                }
            } else if (displayedSongs.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            activeTab == AddSongSourceTab.SEARCH && query.isBlank() -> "Type a song or artist to search"
                            activeTab == AddSongSourceTab.SEARCH -> "No tracks matched \"$query\""
                            else -> "No songs found in ${activeTab.label}"
                        },
                        color = Color(0xFF9EA6B8),
                        fontSize = 13.sp,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 340.dp),
                ) {
                    items(displayedSongs, key = { "${songKey(it)}_${it.id}" }) { song ->
                        val key = songKey(song)
                        val alreadyInPlaylist = key in existingKeys
                        val isSelected = selectedSongs.any { songKey(it) == key }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !alreadyInPlaylist) {
                                    if (isSelected) {
                                        selectedSongs.removeAll { songKey(it) == key }
                                    } else {
                                        selectedSongs.add(song)
                                    }
                                    UiSoundEngine.playToggleSound(context, !isSelected)
                                }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                        ) {
                            GlideImage(
                                model = song.coverUri,
                                contentScale = ContentScale.Crop,
                                failure = placeholder(R.drawable.placeholder),
                                loading = placeholder(R.drawable.placeholder),
                                contentDescription = song.title,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    color = if (alreadyInPlaylist) Color(0xFF8C94A4) else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (alreadyInPlaylist) "${song.singer} · Already in playlist" else song.singer,
                                    color = Color(0xFF8C94A4),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (alreadyInPlaylist) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Already in playlist",
                                    tint = Color(0xFF545C6E),
                                    modifier = Modifier.size(22.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.Add,
                                    contentDescription = if (isSelected) "Selected" else "Select ${song.title}",
                                    tint = if (isSelected) AppPalette else Color(0xFFB3B3B3),
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Button(
                enabled = selectedSongs.isNotEmpty(),
                onClick = {
                    val result = LocalPlaylistPref.addSongsToPlaylist(context, playlistId, selectedSongs.toList())
                    Api.HomeCache.library = null
                    UiSoundEngine.playToggleSound(context, true)
                    val msg = buildString {
                        append("Added ${result.addedCount} song${if (result.addedCount == 1) "" else "s"}")
                        if (result.skippedDuplicates > 0) {
                            append(" (${result.skippedDuplicates} duplicate${if (result.skippedDuplicates == 1) "" else "s"} skipped)")
                        }
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    onSongsAdded()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppPalette,
                    contentColor = Color.Black,
                    disabledContainerColor = Color(0xFF282B36),
                    disabledContentColor = Color(0xFF757D8E),
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("add_selected_songs_confirm_button"),
            ) {
                Text(
                    text = if (selectedSongs.isEmpty()) "Select songs to add" else "Add ${selectedSongs.size} song${if (selectedSongs.size == 1) "" else "s"} to playlist",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
