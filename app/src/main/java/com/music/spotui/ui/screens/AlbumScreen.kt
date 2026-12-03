package com.music.spotui.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.R
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.AlbumsModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.export.NovaAcExportCoordinator
import com.music.spotui.data.export.NovaAcExportManager
import com.music.spotui.data.preferences.addLikedAlbumId
import com.music.spotui.data.preferences.addLikedSongId
import com.music.spotui.data.preferences.isAlbumLiked
import com.music.spotui.data.preferences.isSongLiked
import com.music.spotui.data.preferences.removeLikedAlbumId
import com.music.spotui.data.preferences.removeLikedSongId
import com.music.spotui.di.Palette
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.LikedSongsScreen
import com.music.spotui.ui.components.Loader
import com.music.spotui.ui.components.SavedInSheet
import com.music.spotui.ui.components.Snackbar
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.ui.viewmodel.AlbumViewModel
import com.music.spotui.ui.viewmodel.PlayerViewModel
import com.music.spotui.ui.components.SwipeToPlayNextWrapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale


@Composable
fun AlbumScreen(navController: NavController, albumName: String, artist: String = "") {


    val albumViewModel : AlbumViewModel = hiltViewModel()
    val songs by albumViewModel.songs.collectAsState()
    val albums by albumViewModel.albums.collectAsState()

    // Load this album's actual tracks from Spotify (by name, disambiguated by artist).
    LaunchedEffect(albumName, artist) {
        albumViewModel.loadAlbumSongs(albumName, artist)
    }

    val context = LocalContext.current




    Log.d("check", albumName.toString())

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(AppBackground.toArgb()))
    ) {
        val albumsResponse = (albums as? Response.Success)?.data.orEmpty()
        val songsResponse = (songs as? Response.Success)?.data.orEmpty()

        when {
            albums is Response.Loading && songs is Response.Loading -> {
                Log.d("homeMain", "loading..-albums")
                Loader()
            }

            else -> {
                Log.d("homeMain", "albums ready")
                if (albumName == "Liked Songs"){
                    LikedSongsScreen(albumsResponse, songsResponse, navController, context)
                }
                else{
                    SumUpAlbumScreen(navController = navController,albumViewModel, albumsResponse, songsResponse, albumName, context, artist)
                }
            }
        }
    }

}
@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class, ExperimentalFoundationApi::class)
@Composable
fun SumUpAlbumScreen(
    navController: NavController,
    albumViewModel: AlbumViewModel,
    albums: List<AlbumsModel>,
    songs: List<SongsModel>,
    albumName: String,
    context: Context,
    artist: String = ""
) {
    val playerViewModel: PlayerViewModel = hiltViewModel()
    var selectionMode by remember(albumName, artist) { mutableStateOf(false) }
    var selectedTrackIds by remember(albumName, artist) { mutableStateOf(setOf<String>()) }
    val exportScope = rememberCoroutineScope()
    var pendingFullAudioPlan by remember { mutableStateOf<NovaAcExportManager.FullAudioArchivePlan?>(null) }
    val exportUiState by NovaAcExportCoordinator.state.collectAsStateWithLifecycle()
    var minimizedBgExportJobId by remember(albumName, artist) { mutableStateOf<String?>(null) }
    val isAlbumJob = exportUiState.sourceType == "album"
    val novaAcProgress = if (isAlbumJob) exportUiState.progress else null
    val isWritingNovaAcExport = isAlbumJob && exportUiState.isRunning
    val completedNovaAcArchive = if (isAlbumJob) exportUiState.completedArchive else null
    val failedNovaAcExport = if (isAlbumJob) exportUiState.failedProgress else null

    val novaAcExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val fullPlan = pendingFullAudioPlan
        pendingFullAudioPlan = null
        when {
            uri == null -> android.widget.Toast.makeText(context, "NovaAc export cancelled", android.widget.Toast.LENGTH_SHORT).show()
            fullPlan == null -> android.widget.Toast.makeText(context, "No NovaAc export was prepared", android.widget.Toast.LENGTH_SHORT).show()
            else -> {
                minimizedBgExportJobId = null
                val jobId = NovaAcExportCoordinator.enqueueExport(context.applicationContext, uri, fullPlan)
                val msg = if (jobId == null) {
                    "A background NovaAc export is already running. Check notification or Settings → NovaAc."
                } else {
                    "Exporting ${fullPlan.collectionName} in the background…"
                }
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    fun trackSelectionId(song: SongsModel): String = song.spotifyTrackId.ifBlank { "local:${song.id}" }
    // `songs` is already this album's track list (loaded by AlbumViewModel).
    val albumSongs: List<SongsModel> = songs

    // Warm the stream cache for the first few tracks so the first tap plays
    // (near-)instantly instead of resolving YouTube on the tap.
    LaunchedEffect(albumSongs) {
        if (albumSongs.isNotEmpty()) {
            SongPlayer.prefetchList(albumSongs.map { it.url }, context)
        }
    }

    val albumByName : Map<String, List<AlbumsModel>> = albums.groupBy { it.name }
    // The album may not be in the cached new-releases list (e.g. opened from
    // search) — fall back to a model built from the album's first track.
    val album : List<AlbumsModel> = albumByName[albumName]
        ?: listOf(
            AlbumsModel(
                id = albumName.hashCode() and 0x7fffffff,
                artists = albumSongs.firstOrNull()?.singer ?: artist,
                coverUri = albumSongs.firstOrNull()?.coverUri ?: "",
                name = albumName,
                time = "",
            )
        )

    val currentAlbum = album.firstOrNull()
    LaunchedEffect(albumSongs, currentAlbum) {
        if (albumSongs.isNotEmpty() && currentAlbum != null) {
            com.music.spotui.data.preferences.OfflineCollectionsPref.saveCollection(
                context = context,
                id = "album:$albumName|$artist",
                name = albumName,
                coverUri = currentAlbum.coverUri,
                artists = currentAlbum.artists,
                isPlaylist = false,
                songs = albumSongs
            )
        }
    }

    var dominentColor by remember {
        mutableStateOf(Color(AppBackground.toArgb()))
    }
    Palette().extractSecondColorFromCoverUrl(context = context, album[0].coverUri){ color ->
        dominentColor = color
    }

    var isAlbumLiked by remember { mutableStateOf( isAlbumLiked(context, album[0].id.toString())) }

    var snackbarMessage by remember {
        mutableStateOf("")
    }
    var snackbarVisible by remember {
        mutableStateOf(false)
    }
    var menuSong by remember { mutableStateOf<SongsModel?>(null) }
    menuSong?.let { sel ->
        com.music.spotui.ui.components.SongOptionsSheet(
            song = sel,
            navController = navController,
            context = context,
            onDismiss = { menuSong = null },
        )
    }
    if ((isWritingNovaAcExport && exportUiState.jobId != minimizedBgExportJobId) || completedNovaAcArchive != null || failedNovaAcExport != null) {
        val progress = novaAcProgress
        val completed = completedNovaAcArchive
        val failed = failedNovaAcExport
        AlertDialog(
            onDismissRequest = {
                if (isWritingNovaAcExport) {
                    minimizedBgExportJobId = exportUiState.jobId
                } else {
                    NovaAcExportCoordinator.clearTerminalState()
                }
            },
            containerColor = Color(0xFF16161C),
            title = {
                Text(
                    text = when {
                        failed != null -> "Album archive needs attention"
                        completed == null -> "Creating Album .NovaAc"
                        else -> "Album archive complete"
                    },
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (failed != null) {
                        Text(failed.message, color = Color(0xFFFFB4AB), fontSize = 13.sp)
                        Text("Failure code: ${failed.failureCode ?: "UNKNOWN"}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    } else if (completed == null) {
                        Text(progress?.message ?: "Preparing album NovaAc archive…", color = Color(0xFFCDD4E0), fontSize = 13.sp)
                        LinearProgressIndicator(
                            progress = { (progress?.fraction ?: 0f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                            color = AppPalette,
                            trackColor = Color(0xFF353540),
                        )
                        Text(
                            text = "Track ${progress?.currentTrackIndex ?: 0}/${progress?.totalTrackCount ?: 0} · ${progress?.currentTrackTitle?.ifBlank { "metadata" } ?: "metadata"}",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.1f / %.1f MiB · %.1f MiB/s",
                                (progress?.sourceBytesProcessed ?: 0L) / (1024.0 * 1024.0),
                                (progress?.sourceBytesPlanned ?: 0L) / (1024.0 * 1024.0),
                                (progress?.bytesPerSecond ?: 0L) / (1024.0 * 1024.0),
                            ),
                            color = Color(0xFFB3B3B3),
                            fontSize = 11.sp,
                        )
                        Text(
                            text = "Running in a foreground service with WakeLock — you can leave this screen or lock your device safely.",
                            color = Color(0xFF8EE9C0),
                            fontSize = 11.sp,
                        )
                    } else {
                        Text("Archive saved successfully.", color = Color(0xFFCDD4E0), fontSize = 13.sp)
                        Text(
                            text = String.format(Locale.US, "%.1f MiB · %d/%d tracks", completed.archiveBytes / (1024.0 * 1024.0), completed.includedAudioTrackCount, completed.trackCount),
                            color = AppPalette,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            },
            confirmButton = {
                if (completed != null || failed != null) {
                    TextButton(onClick = { NovaAcExportCoordinator.clearTerminalState() }) {
                        Text("Done", color = AppPalette)
                    }
                } else {
                    TextButton(onClick = { minimizedBgExportJobId = exportUiState.jobId }) {
                        Text("Run in background", color = AppPalette)
                    }
                }
            },
            dismissButton = {
                if (isWritingNovaAcExport) {
                    TextButton(
                        onClick = { NovaAcExportCoordinator.requestCancel() },
                        enabled = !exportUiState.cancelRequested,
                    ) {
                        Text(
                            if (exportUiState.cancelRequested) "Cancelling…" else "Cancel Export",
                            color = Color(0xFFFFB4AB),
                        )
                    }
                }
            },
        )
    }
    LaunchedEffect(snackbarVisible) {
        delay(1500)
        snackbarVisible = false
    }



    Log.d("color", dominentColor.toString())
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                modifier = Modifier.padding(16.dp, 0.dp),
                navigationIcon = {
                    Icon(
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            navController.navigateUp()
                        },
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "",
                        tint = Color.White)
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = Color.White,
                ),
                title = {
                    if (selectionMode) Text("${selectedTrackIds.size} selected", fontWeight = FontWeight.Bold)
                    else Text(text = "")
                },
                actions = {
                    if (albumSongs.isNotEmpty()) {
                        Text(
                            text = if (selectionMode) "Done" else "Select",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable {
                                    selectionMode = !selectionMode
                                    if (!selectionMode) selectedTrackIds = emptySet()
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                        )
                    }
                },
            )
        }
    ){


        Column(modifier = Modifier
            .fillMaxSize()
            .background(Color(AppBackground.toArgb()))
            .verticalScroll(rememberScrollState())
        ) {

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(460.dp)
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(dominentColor, Color(AppBackground.toArgb())),
                            startY = -100f,

                            ),

                        )
                ,
                verticalArrangement = Arrangement.Center,
               // horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.padding(25.dp))

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    GlideImage(
                        modifier = Modifier.size(230.dp),
                        model = album[0].coverUri,
                        failure = placeholder(R.drawable.placeholder),
                        //loading = placeholder(R.drawable.album),
                        //contentScale = ContentScale.Crop,
                        contentDescription = "",
                    )
                }
                Spacer(modifier = Modifier.padding(5.dp))
                Text(modifier = Modifier
                    .padding(20.dp, 5.dp, 0.dp, 0.dp),
                    text = albumName,
                    color = Color.White,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold)
                Text(modifier = Modifier
                    .padding(20.dp, 0.dp, 0.dp, 0.dp),
                    text = album[0].artists.ifBlank { albumSongs.firstOrNull()?.singer ?: "" },
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium)
                Text(modifier = Modifier
                    .padding(20.dp, 0.dp, 0.dp, 0.dp),
                    text = "Album : ${album[0].time}",
                    color = Color.Gray,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )

                Row(horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(20.dp, 0.dp)
                ){

                    if (snackbarVisible){
                            Snackbar(showMessage = snackbarMessage)
                        }
                    else{
                        // Let the action icons take their natural width — a fixed
                        // 75dp squeezed the add + download buttons together.
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {

                            GlideImage(
                                modifier = Modifier
                                    .height(60.dp)
                                    .width(32.dp)
                                    .padding(0.dp, 5.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                ,
                                model = album[0].coverUri,
                                failure = placeholder(R.drawable.placeholder),
                                //loading = placeholder(R.drawable.album),
                                contentScale = ContentScale.Crop,
                                contentDescription = "",
                            )
                            Icon(
                                modifier = Modifier
                                    .size(23.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (isAlbumLiked) {
                                            removeLikedAlbumId(context, album[0].id.toString())
                                            snackbarMessage = "Removed from Library"
                                        } else {
                                            addLikedAlbumId(context, album[0].id.toString())
                                            snackbarMessage = "Added to Library"
                                        }
                                        isAlbumLiked = isAlbumLiked(context, album[0].id.toString())
                                        snackbarVisible = true

                                    },
                                painter = if (isAlbumLiked){
                                    painterResource(id = R.drawable.added)
                                }
                                else{
                                    painterResource(id = R.drawable.ic_add)
                                }
                                ,
                                tint = if (isAlbumLiked){
                                    Color(AppPalette.toArgb())
                                }
                                else{
                                    Color.White
                                },
                                contentDescription = ""
                            )
                            // Download the whole album (all tracks) for offline playback.
                            var albumDownloaded by remember(albumSongs) {
                                mutableStateOf(SongPlayer.allDownloaded(albumSongs, context))
                            }
                            Icon(
                                imageVector = if (albumDownloaded)
                                    Icons.Default.CheckCircle else ImageVector.vectorResource(R.drawable.ic_download),
                                tint = if (albumDownloaded) Color(AppPalette.toArgb()) else Color.White,
                                modifier = Modifier
                                    .size(24.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        if (albumSongs.isNotEmpty()) {
                                            val currentAlbum = album.firstOrNull()
                                            com.music.spotui.data.preferences.OfflineCollectionsPref.saveCollection(
                                                context = context,
                                                id = "album:$albumName|$artist",
                                                name = albumName,
                                                coverUri = currentAlbum?.coverUri ?: albumSongs.firstOrNull()?.coverUri ?: "",
                                                artists = currentAlbum?.artists ?: albumSongs.firstOrNull()?.singer ?: artist,
                                                isPlaylist = false,
                                                songs = albumSongs
                                            )
                                            if (!albumDownloaded) {
                                                SongPlayer.downloadAll(albumSongs, context)
                                                snackbarMessage = "Downloading ${albumSongs.size} tracks…"
                                                snackbarVisible = true
                                            } else {
                                                snackbarMessage = "Album added to offline library"
                                                snackbarVisible = true
                                            }
                                        }
                                    },
                                contentDescription = "Download album",
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            if (albumSongs.isNotEmpty()) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_queue_add),
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) {
                                            playerViewModel.addAllToQueue(albumSongs)
                                            android.widget.Toast.makeText(
                                                context,
                                                "${albumSongs.size} track(s) added to queue",
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        },
                                    contentDescription = "Add to queue",
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                            }
                            // Shuffle-play: start the album in random order.
                            Icon(
                                painter = painterResource(id = R.drawable.ic_player_shuffle),
                                tint = Color.White,
                                modifier = Modifier
                                    .size(24.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        albumViewModel.startShuffled(albumSongs)?.let { first ->
                                            SongPlayer.playSong(first.url, context)
                                            albumViewModel.updateSongState(
                                                first.coverUri,
                                                first.title,
                                                first.singer,
                                                true,
                                                first.id,
                                                0,
                                                albumName,
                                            )
                                        }
                                    },
                                contentDescription = "Shuffle play",
                            )
                        }


                        // Always visible: pause when playing, resume when this
                        // album's track is paused, otherwise start from the top.
                        if (albumSongs.isNotEmpty()) {
                            val playing = albumViewModel.currentSongPlayingState.value
                            val currentInList = albumSongs.any { it.id == albumViewModel.currentSongId.value }
                            androidx.compose.foundation.layout.Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(Color.White)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        when {
                                            currentInList -> albumViewModel.setPlaying(!playing)
                                            else -> {
                                                albumViewModel.updateQueue(albumSongs)
                                                SongPlayer.playSong(albumSongs[0].url, context)
                                                albumViewModel.updateSongState(
                                                    albumSongs[0].coverUri,
                                                    albumSongs[0].title,
                                                    albumSongs[0].singer,
                                                    true,
                                                    albumSongs[0].id,
                                                    0,
                                                    albumName
                                                )
                                            }
                                        }
                                    }
                            ) {
                                Icon(
                                    modifier = Modifier
                                        .size(25.dp),
                                    tint = Color.Black,
                                    painter = painterResource(
                                        id = if (currentInList && playing) R.drawable.ic_playing else R.drawable.play_svgrepo_com,
                                    ),
                                    contentDescription = if (currentInList && playing) "Pause" else "Play")
                            }
                        }
                    }




                }

            }

//            Spacer(modifier = Modifier.padding(25.dp))

            if (selectionMode && albumSongs.isNotEmpty()) {
                val selectedSongs = albumSongs.filter { trackSelectionId(it) in selectedTrackIds }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF20252A))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("${selectedSongs.size} selected", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(
                        if (selectedSongs.size == albumSongs.size) "Clear" else "Select all",
                        color = AppPalette,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            selectedTrackIds = if (selectedSongs.size == albumSongs.size) emptySet() else albumSongs.map(::trackSelectionId).toSet()
                        },
                    )
                    Text(
                        "Export .NovaAc",
                        color = if (selectedSongs.isEmpty()) Color.Gray else AppPalette,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(enabled = selectedSongs.isNotEmpty()) {
                            exportScope.launch(Dispatchers.IO) {
                                val planResult = runCatching {
                                    NovaAcExportManager.planFullAudioArchive(
                                        context = context.applicationContext,
                                        collectionName = albumName,
                                        sourceType = "album",
                                        selectedSongs = selectedSongs,
                                        mode = NovaAcExportManager.AudioPayloadMode.INCLUDE_AVAILABLE_LOCAL_AUDIO,
                                        securityMode = NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE,
                                    )
                                }
                                withContext(Dispatchers.Main) {
                                    planResult.onSuccess { plan ->
                                        pendingFullAudioPlan = plan
                                        novaAcExportLauncher.launch(plan.fileName)
                                    }.onFailure {
                                        android.widget.Toast.makeText(context, it.message ?: "Unable to prepare NovaAc export", android.widget.Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        },
                    )
                }
            }

            if(albumSongs.isNotEmpty()){
                repeat(albumSongs.size) {song ->


                    var isLiked by remember {
                        mutableStateOf(isSongLiked(context, albumSongs[song].id.toString()))
                    }
                    var showSavedIn by remember { mutableStateOf(false) }
                    if (showSavedIn) {
                        SavedInSheet(
                            song = albumSongs[song],
                            context = context,
                            onDismiss = { showSavedIn = false },
                            onLikedChanged = { isLiked = it },
                        )
                    }
                    val likeState = albumViewModel.likeState.value
                    LaunchedEffect(likeState){
                        isLiked = isSongLiked(context, albumSongs[song].id.toString())
                    }
                    val songId = albumSongs[song].id

                    val currentPlayingIndicatorColor = if(songId == albumViewModel.currentSongId.value) Color(AppPalette.toArgb()) else Color.White

                    SwipeToPlayNextWrapper(
                        onPlayNext = {
                            playerViewModel.playNext(albumSongs[song])
                            android.widget.Toast.makeText(
                                context,
                                "${albumSongs[song].title} will play next",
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
                                .combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onLongClick = {
                                        if (selectionMode) {
                                            val id = trackSelectionId(albumSongs[song])
                                            selectedTrackIds = if (id in selectedTrackIds) selectedTrackIds - id else selectedTrackIds + id
                                        } else {
                                            menuSong = albumSongs[song]
                                        }
                                    },
                                    onClick = {
                                        if (selectionMode) {
                                            val id = trackSelectionId(albumSongs[song])
                                            selectedTrackIds = if (id in selectedTrackIds) selectedTrackIds - id else selectedTrackIds + id
                                        } else {
                                            albumViewModel.updateQueue(albumSongs)
                                            SongPlayer.playSong(albumSongs[song].url, context)
                                            albumViewModel.updateSongState(
                                                albumSongs[song].coverUri,
                                                albumSongs[song].title,
                                                albumSongs[song].singer,
                                                true,
                                                albumSongs[song].id,
                                                song,
                                                albumName
                                            )
                                        }
                                    },
                                )
                                .padding(20.dp, 8.dp)
                        ) {
                            if (selectionMode) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = if (trackSelectionId(albumSongs[song]) in selectedTrackIds) "Selected" else "Not selected",
                                    tint = if (trackSelectionId(albumSongs[song]) in selectedTrackIds) AppPalette else Color(0xFF777777),
                                    modifier = Modifier
                                        .size(24.dp)
                                        .padding(end = 8.dp),
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.Start,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.width(200.dp)
                            ) {
        //                        GlideImage(
        //                            modifier = Modifier.size(60.dp),
        //                            model = albumSongs[song].coverUri,
        //                            contentScale = ContentScale.Crop,
        //                            contentDescription = ""
        //                        )
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (albumSongs[song].explicit) {
                                            com.music.spotui.ui.components.ExplicitBadge()
                                            Spacer(Modifier.width(4.dp))
                                        }
                                        Text(
                                            text = albumSongs[song].title,
                                            color = currentPlayingIndicatorColor,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = albumSongs[song].singer,
                                        color = Color.Gray,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (!selectionMode) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Options for ${albumSongs[song].title}",
                                    tint = Color.LightGray,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(50))
                                        .clickable { menuSong = albumSongs[song] }
                                        .padding(6.dp),
                                )
                            }

                            Icon(
                                modifier = Modifier
                                    .size(20.dp)
                                    .combinedClickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {
                                            if (isLiked) {
                                                removeLikedSongId(context, songId.toString())
                                            } else {
                                                addLikedSongId(context, songId.toString())
                                            }
                                            isLiked = isSongLiked(context, songId.toString())
                                            albumViewModel.updateLikeState(!albumViewModel.likeState.value)
                                        },
                                        onLongClick = { showSavedIn = true },
                                    ),
                                painter = if (isLiked){
                                    painterResource(id = R.drawable.added)
                                }
                                else{
                                    painterResource(id = R.drawable.ic_add)
                                }
                                ,
                                tint = if (isLiked){
                                    Color.White
                                }else{
                                    Color.Gray
                                },
                                contentDescription = ""
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(160.dp))
        }

    }
}
