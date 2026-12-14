package com.music.spotui.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.metrolist.spotify.Spotify
import com.metrolist.spotify.models.SpotifyPlaylist
import com.music.spotui.R
import com.music.spotui.audio.UiSoundEngine
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.ModuleLibsBridge
import com.music.spotui.data.api.SpotifySync
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.LocalLikedSongsStore
import com.music.spotui.data.preferences.LocalPlaylist
import com.music.spotui.data.preferences.LocalPlaylistPref
import com.music.spotui.data.preferences.addLikedSongId
import com.music.spotui.data.preferences.isSongLiked
import com.music.spotui.data.preferences.removeLikedSongId
import com.music.spotui.util.DevConsoleManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SpotifyGreen = Color(0xFF1ED760)

/**
 * Spotify-style "Saved in" sheet: Liked Songs plus local playlists and Spotify user playlists.
 * Allows toggling tracks into/out of playlists and creating new local playlists stored on device.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun SavedInSheet(
    song: SongsModel,
    context: Context,
    onDismiss: () -> Unit,
    onLikedChanged: (Boolean) -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var liked by remember(song.id, song.spotifyTrackId, song.url) {
        mutableStateOf(LocalLikedSongsStore.isSongLiked(context, song))
    }
    var localPlaylists by remember { mutableStateOf<List<LocalPlaylist>>(emptyList()) }
    var remotePlaylists by remember { mutableStateOf<List<SpotifyPlaylist>?>(null) }
    // playlistId → does it contain this track (filled lazily/locally per row).
    val membership = remember { mutableStateMapOf<String, Boolean>() }
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var playlistFilter by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var isCreatingPlaylist by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        fun cleanId(id: String): String =
            id.removePrefix("spotify:playlist:")
              .removePrefix("playlist:")
              .trim()

        val locals = LocalPlaylistPref.getLocalPlaylists(context)
            .distinctBy { cleanId(it.id).ifBlank { it.name.trim().lowercase() } }
        localPlaylists = locals

        val localIds = locals.map { cleanId(it.id) }.filter { it.isNotBlank() }.toSet()
        val localNames = locals.map { it.name.trim().lowercase() }.toSet()

        remotePlaylists = withContext(Dispatchers.IO) {
            val items = Spotify.myPlaylists().getOrNull()?.items?.filter { it.id.isNotBlank() } ?: emptyList()
            items.distinctBy { cleanId(it.id).ifBlank { it.name.trim().lowercase() } }
                .filterNot { item ->
                    val cid = cleanId(item.id)
                    (cid.isNotBlank() && localIds.contains(cid)) || localNames.contains(item.name.trim().lowercase())
                }
        }
    }

    fun createNow() {
        val name = newName.trim().ifBlank { "My Playlist" }
        if (song.title.isBlank()) {
            DevConsoleManager.reportComponentFault(
                component = "SavedInSheet",
                action = "create_playlist",
                reason = "Attempted to create playlist '$name' for a track with blank title",
                autoFixHint = "Verify search result metadata mapping before opening SavedInSheet",
            )
            android.widget.Toast.makeText(context, "Unable to save track (missing title)", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        isCreatingPlaylist = true
        newName = ""
        runCatching {
            val created = LocalPlaylistPref.createPlaylist(context, name, song)
            localPlaylists = LocalPlaylistPref.getLocalPlaylists(context)
            membership[created.id] = true
            Api.HomeCache.library = null
            UiSoundEngine.playToggleSound(context, true)
            DevConsoleManager.logButtonAction("SavedInSheet", "create_playlist", "$name (${song.title})")
            android.widget.Toast.makeText(context, "Added '${song.title}' to '$name'", android.widget.Toast.LENGTH_SHORT).show()
        }.onFailure { err ->
            DevConsoleManager.reportComponentFault(
                component = "SavedInSheet",
                action = "create_playlist",
                reason = "Failed creating local playlist '$name': ${err.message}",
                exception = err,
            )
            android.widget.Toast.makeText(context, "Couldn't create playlist '$name'", android.widget.Toast.LENGTH_SHORT).show()
        }
        creating = false
        isCreatingPlaylist = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF1A1A1A),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp, 4.dp, 20.dp, 12.dp),
            ) {
                Text("Saved in", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "New playlist",
                    color = SpotifyGreen,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(
                        enabled = !isCreatingPlaylist,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { creating = true },
                )
            }

            if (creating) {
                TextField(
                    enabled = !isCreatingPlaylist,
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = { Text("Playlist name", color = Color.Gray) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { createNow() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFF2A2A2A),
                        unfocusedContainerColor = Color(0xFF2A2A2A),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = SpotifyGreen,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp, 0.dp, 20.dp, 8.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
                Row(modifier = Modifier.padding(20.dp, 4.dp, 20.dp, 12.dp)) {
                    Text(
                        if (isCreatingPlaylist) "Creating..." else "Create",
                        color = if (isCreatingPlaylist) Color.Gray else SpotifyGreen,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(
                            enabled = !isCreatingPlaylist,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { createNow() },
                    )
                    Spacer(Modifier.width(24.dp))
                    Text(
                        "Cancel",
                        color = Color.Gray,
                        fontSize = 14.sp,
                        modifier = Modifier.clickable(
                            enabled = !isCreatingPlaylist,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { creating = false; newName = "" },
                    )
                }
            }

            if (localPlaylists.size + remotePlaylists.orEmpty().size >= 3) {
                OutlinedTextField(
                    value = playlistFilter,
                    onValueChange = { playlistFilter = it },
                    placeholder = { Text("Find a playlist…", color = Color(0xFF8E95A4), fontSize = 13.sp) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = SpotifyGreen) },
                    trailingIcon = {
                        if (playlistFilter.isNotEmpty()) {
                            IconButton(onClick = { playlistFilter = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear filter", tint = Color.White)
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SpotifyGreen,
                        unfocusedBorderColor = Color(0xFF2E323D),
                        focusedContainerColor = Color(0xFF22242A),
                        unfocusedContainerColor = Color(0xFF22242A),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .testTag("saved_in_playlist_filter_input"),
                )
            }

            val cleanFilter = playlistFilter.trim()
            val visibleLocalPlaylists = remember(localPlaylists, cleanFilter) {
                if (cleanFilter.isBlank()) localPlaylists
                else localPlaylists.filter { it.name.contains(cleanFilter, ignoreCase = true) }
            }
            val visibleRemotePlaylists = remember(remotePlaylists, cleanFilter) {
                val list = remotePlaylists.orEmpty()
                if (cleanFilter.isBlank()) list
                else list.filter { it.name.contains(cleanFilter, ignoreCase = true) }
            }

            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                // ── Liked Songs ──
                item {
                    SavedInRow(
                        name = "Liked Songs",
                        subtitle = "Liked tracks",
                        saved = liked,
                        isLocal = false,
                        cover = {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        Brush.linearGradient(listOf(Color(0xFF4A39EA), Color(0xFF868AE1)))
                                    ),
                            ) {
                                Icon(Icons.Default.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        },
                    ) {
                        liked = !liked
                        UiSoundEngine.playToggleSound(context, liked)
                        if (liked) LocalLikedSongsStore.addLikedSong(context, song)
                        else LocalLikedSongsStore.removeLikedSong(context, song)
                        if (song.spotifyTrackId.isNotBlank()) {
                            SpotifySync.setTrackSaved(context, song.spotifyTrackId, liked)
                        }
                        ModuleLibsBridge.setLastFmLoveStatus(context, song.title, song.singer, liked)
                        DevConsoleManager.logButtonAction("SavedInSheet", "toggle_liked", "${song.title} -> $liked")
                        android.widget.Toast.makeText(
                            context,
                            if (liked) "Saved '${song.title}' to Liked Songs" else "Removed from Liked Songs",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                        onLikedChanged(liked)
                    }
                }

                // ── Local Playlists ──
                items(visibleLocalPlaylists.size, key = { "local_${visibleLocalPlaylists[it].id}" }) { index ->
                    val pl = visibleLocalPlaylists[index]
                    val saved = membership[pl.id] ?: LocalPlaylistPref.isSongInPlaylist(context, pl.id, song.id, song.spotifyTrackId)
                    SavedInRow(
                        name = pl.name,
                        subtitle = "${pl.songs.size} song" + (if (pl.songs.size == 1) "" else "s"),
                        saved = saved,
                        isLocal = true,
                        cover = {
                            GlideImage(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                model = pl.coverUri,
                                contentScale = ContentScale.Crop,
                                failure = placeholder(R.drawable.placeholder),
                                loading = placeholder(R.drawable.placeholder),
                                contentDescription = "",
                            )
                        },
                    ) {
                        val isCurrentlySaved = membership[pl.id] ?: LocalPlaylistPref.isSongInPlaylist(context, pl.id, song.id, song.spotifyTrackId)
                        runCatching {
                            if (isCurrentlySaved) {
                                LocalPlaylistPref.removeSongFromPlaylist(context, pl.id, song.id, song.spotifyTrackId)
                                membership[pl.id] = false
                            } else {
                                LocalPlaylistPref.addSongToPlaylist(context, pl.id, song)
                                membership[pl.id] = true
                            }
                            UiSoundEngine.playToggleSound(context, !isCurrentlySaved)
                            localPlaylists = LocalPlaylistPref.getLocalPlaylists(context)
                            Api.HomeCache.library = null
                            DevConsoleManager.logButtonAction(
                                "SavedInSheet",
                                if (isCurrentlySaved) "remove_local_playlist" else "add_local_playlist",
                                "${pl.name} (${song.title})",
                            )
                            android.widget.Toast.makeText(
                                context,
                                if (isCurrentlySaved) "Removed '${song.title}' from '${pl.name}'" else "Added '${song.title}' to '${pl.name}'",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }.onFailure { err ->
                            DevConsoleManager.reportComponentFault(
                                component = "SavedInSheet",
                                action = "toggle_local_playlist",
                                reason = "Playlist '${pl.name}' mutation threw: ${err.message}",
                                exception = err,
                            )
                        }
                    }
                }

                // ── Remote Spotify Playlists ──
                val remoteList = visibleRemotePlaylists
                items(remoteList.size, key = { "remote_${remoteList[it].id}" }) { i ->
                    val pl = remoteList[i]
                    LaunchedEffect(pl.id, song.spotifyTrackId) {
                        if (membership[pl.id] == null && song.spotifyTrackId.isNotBlank()) {
                            membership[pl.id] = withContext(Dispatchers.IO) {
                                SpotifySync.playlistTrackIds(context, pl.id).contains(song.spotifyTrackId)
                            }
                        }
                    }
                    val saved = membership[pl.id] == true
                    SavedInRow(
                        name = pl.name,
                        subtitle = pl.tracks?.total?.let { n -> "$n song" + (if (n == 1) "" else "s") } ?: "",
                        saved = saved,
                        isLocal = false,
                        cover = {
                            GlideImage(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                model = pl.images.firstOrNull()?.url,
                                contentScale = ContentScale.Crop,
                                failure = placeholder(R.drawable.placeholder),
                                loading = placeholder(R.drawable.placeholder),
                                contentDescription = "",
                            )
                        },
                    ) {
                        if (song.spotifyTrackId.isBlank()) {
                            // Never drop the tap silently: mirror into a matching local playlist on device
                            runCatching {
                                val existingLocal = localPlaylists.firstOrNull {
                                    it.name.equals(pl.name, ignoreCase = true)
                                }
                                if (existingLocal != null) {
                                    LocalPlaylistPref.addSongToPlaylist(context, existingLocal.id, song)
                                    membership[existingLocal.id] = true
                                } else {
                                    val created = LocalPlaylistPref.createPlaylist(context, pl.name, song)
                                    membership[created.id] = true
                                }
                                localPlaylists = LocalPlaylistPref.getLocalPlaylists(context)
                                membership[pl.id] = true
                                Api.HomeCache.library = null
                                UiSoundEngine.playToggleSound(context, true)
                                DevConsoleManager.logButtonAction(
                                    "SavedInSheet",
                                    "mirror_remote_playlist_local",
                                    "${pl.name} (blank spotifyTrackId for ${song.title})",
                                )
                                android.widget.Toast.makeText(
                                    context,
                                    "Saved '${song.title}' locally in '${pl.name}'",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            }.onFailure { err ->
                                DevConsoleManager.reportComponentFault(
                                    component = "SavedInSheet",
                                    action = "mirror_remote_playlist_local",
                                    reason = "Track missing Spotify URI and local fallback failed: ${err.message}",
                                    exception = err,
                                )
                            }
                            return@SavedInRow
                        }
                        membership[pl.id] = !saved
                        UiSoundEngine.playToggleSound(context, !saved)
                        if (saved) SpotifySync.removeTrackFromPlaylist(context, pl.id, song.spotifyTrackId)
                        else SpotifySync.addTrackToPlaylist(context, pl.id, song.spotifyTrackId)
                        DevConsoleManager.logButtonAction(
                            "SavedInSheet",
                            if (saved) "remove_spotify_playlist" else "add_spotify_playlist",
                            "${pl.name} (${song.title})",
                        )
                        android.widget.Toast.makeText(
                            context,
                            if (saved) "Removed '${song.title}' from '${pl.name}'" else "Added '${song.title}' to '${pl.name}'",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
            Spacer(modifier = Modifier.padding(10.dp))
        }
    }
}

@Composable
private fun SavedInRow(
    name: String,
    subtitle: String,
    saved: Boolean,
    isLocal: Boolean = false,
    cover: @Composable () -> Unit,
    onToggle: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onToggle() }
            .padding(20.dp, 8.dp),
    ) {
        cover()
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp, end = 8.dp),
        ) {
            Text(name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isLocal) {
                    Icon(
                        imageVector = Icons.Default.PhoneAndroid,
                        contentDescription = "Local Storage",
                        tint = SpotifyGreen,
                        modifier = Modifier
                            .size(14.dp)
                            .padding(end = 3.dp)
                    )
                }
                if (subtitle.isNotBlank()) {
                    Text(subtitle, color = Color.Gray, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (saved) {
            Icon(Icons.Default.CheckCircle, contentDescription = "Saved", tint = SpotifyGreen, modifier = Modifier.size(26.dp))
        } else {
            Icon(Icons.Default.Add, contentDescription = "Add", tint = Color(0xFFB3B3B3), modifier = Modifier.size(26.dp))
        }
    }
}

/**
 * Batch "Add N songs to playlist" bottom sheet used from multi-select mode in playlists
 * and queue actions. Supports creating a new local playlist or appending with deduplication.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun BatchSavedInSheet(
    songs: List<SongsModel>,
    context: Context,
    onDismiss: () -> Unit,
) {
    if (songs.isEmpty()) {
        onDismiss()
        return
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var localPlaylists by remember { mutableStateOf(LocalPlaylistPref.getLocalPlaylists(context)) }
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }

    fun createAndAdd() {
        val name = newName.trim().ifBlank { "My Playlist (${songs.size})" }
        LocalPlaylistPref.createPlaylistWithSongs(context, name, songs)
        Api.HomeCache.library = null
        UiSoundEngine.playToggleSound(context, true)
        android.widget.Toast.makeText(
            context,
            "Created '$name' with ${songs.size} track(s)",
            android.widget.Toast.LENGTH_SHORT,
        ).show()
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF1A1A1A),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp, 4.dp, 20.dp, 8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Add ${songs.size} track${if (songs.size == 1) "" else "s"} to playlist",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Duplicate tracks already in target playlist are skipped automatically",
                        color = Color(0xFF9EA6B8),
                        fontSize = 11.sp,
                    )
                }
                Text(
                    "New playlist",
                    color = SpotifyGreen,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { creating = true }
                        .padding(8.dp),
                )
            }

            if (creating) {
                TextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = { Text("Playlist name", color = Color.Gray) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { createAndAdd() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFF2A2A2A),
                        unfocusedContainerColor = Color(0xFF2A2A2A),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = SpotifyGreen,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp, 4.dp, 20.dp, 8.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
                Row(modifier = Modifier.padding(20.dp, 4.dp, 20.dp, 12.dp)) {
                    Text(
                        "Create & Add",
                        color = SpotifyGreen,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { createAndAdd() },
                    )
                    Spacer(Modifier.width(24.dp))
                    Text(
                        "Cancel",
                        color = Color.Gray,
                        fontSize = 14.sp,
                        modifier = Modifier.clickable { creating = false; newName = "" },
                    )
                }
            }

            if (localPlaylists.size >= 3) {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    placeholder = { Text("Filter playlists…", color = Color(0xFF8E95A4), fontSize = 13.sp) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = SpotifyGreen) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SpotifyGreen,
                        unfocusedBorderColor = Color(0xFF2E323D),
                        focusedContainerColor = Color(0xFF22242A),
                        unfocusedContainerColor = Color(0xFF22242A),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }

            val visible = remember(localPlaylists, filter) {
                val f = filter.trim()
                if (f.isBlank()) localPlaylists else localPlaylists.filter { it.name.contains(f, ignoreCase = true) }
            }

            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                items(visible.size, key = { "batch_local_${visible[it].id}" }) { index ->
                    val pl = visible[index]
                    SavedInRow(
                        name = pl.name,
                        subtitle = "${pl.songs.size} song${if (pl.songs.size == 1) "" else "s"}",
                        saved = false,
                        isLocal = true,
                        cover = {
                            GlideImage(
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)),
                                model = pl.coverUri,
                                contentScale = ContentScale.Crop,
                                failure = placeholder(R.drawable.placeholder),
                                loading = placeholder(R.drawable.placeholder),
                                contentDescription = pl.name,
                            )
                        },
                    ) {
                        val res = LocalPlaylistPref.addSongsToPlaylist(context, pl.id, songs)
                        localPlaylists = LocalPlaylistPref.getLocalPlaylists(context)
                        Api.HomeCache.library = null
                        UiSoundEngine.playToggleSound(context, true)
                        val msg = buildString {
                            append("Added ${res.addedCount} track(s) to '${pl.name}'")
                            if (res.skippedDuplicates > 0) append(" (${res.skippedDuplicates} already present)")
                        }
                        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                }
            }
            Spacer(modifier = Modifier.padding(10.dp))
        }
    }
}

