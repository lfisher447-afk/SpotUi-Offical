package com.music.spotui.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.R
import com.music.spotui.audio.UiSoundEngine
import com.music.spotui.data.api.ModuleLibsBridge
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.ExperiencePreferences
import com.music.spotui.data.preferences.PlayerUiStyle
import com.music.spotui.data.preferences.addLikedSongId
import com.music.spotui.data.preferences.alternativeStreamKey
import com.music.spotui.data.preferences.clearAlternativeStream
import com.music.spotui.data.preferences.getAlternativeStream
import com.music.spotui.data.preferences.isSongLiked
import com.music.spotui.data.preferences.removeLikedSongId
import com.music.spotui.data.preferences.setLocalAlternativeStream
import com.music.spotui.data.preferences.setYouTubeAlternativeStream
import com.music.spotui.di.Palette
import com.music.spotui.di.RepeatMode
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.Snackbar
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.screens.player.NewPlayerLayout
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.ui.viewmodel.PlayerViewModel
import com.music.spotui.util.DevConsoleManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private val artistImageCache = java.util.concurrent.ConcurrentHashMap<String, String>()

@OptIn(
    ExperimentalGlideComposeApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)
@Composable
fun PlayerScreen(navController: NavController) {
    val density = LocalDensity.current
    val screenHeight = with(density) {
        val dpHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
        if (dpHeight.value > 0f) dpHeight.toPx() else 2000f
    }
    val coroutineScope = rememberCoroutineScope()

    // offsetY represents the current translation offset of the player screen.
    // It starts at screenHeight (so the screen initially renders fully off-screen)
    // and animates up to 0f.
    var offsetY by remember { mutableFloatStateOf(screenHeight) }
    val animatable = remember { Animatable(screenHeight) }

    var animationJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    // Track whether the entrance animation has completed so the auto-dismiss
    // safety-net doesn't fire on the initial off-screen state.
    var hasAppeared by remember { mutableStateOf(false) }

    suspend fun slideTo(targetValue: Float, velocity: Float = 0f) {
        try {
            animatable.snapTo(offsetY)
            animatable.animateTo(
                targetValue = targetValue,
                initialVelocity = velocity,
                animationSpec = if (targetValue == 0f || targetValue == screenHeight)
                    tween(300) else spring()
            ) {
                offsetY = this.value
            }
        } catch (_: kotlinx.coroutines.CancellationException) {
            // Animation was cancelled — offsetY is wherever the Animatable stopped.
        }
    }

    fun cancelRunningAnimation() {
        animationJob?.cancel()
        animationJob = null
    }

    fun launchAnimation(targetValue: Float, velocity: Float = 0f) {
        cancelRunningAnimation()
        animationJob = coroutineScope.launch {
            slideTo(targetValue, velocity)
        }
    }

    // ── Safety net: if offsetY ever reaches the bottom after the player has
    //    opened, dismiss regardless of how it got there. ──
    LaunchedEffect(offsetY, screenHeight) {
        if (hasAppeared && screenHeight > 0f && offsetY >= screenHeight - 1f) {
            navController.navigateUp()
        }
    }

    // ── Configure dialog window for edge-to-edge ──
    // `decorFitsSystemWindows = false` in DialogProperties does NOT actually
    // make a Compose Navigation dialog draw behind system bars. Apply the
    // Activity window's edge-to-edge attributes once and only resize when the
    // decorView has valid (> 0) dimensions and the size actually changed,
    // avoiding SideEffect layout thrashing and 0x0 collapse on resume.
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        fun syncDialogWindow() {
            var dialogWindow: android.view.Window? = null
            var v: android.view.View? = view
            while (v != null) {
                if (v is androidx.compose.ui.window.DialogWindowProvider) {
                    dialogWindow = v.window
                    break
                }
                val parent = v.parent
                if (parent is android.view.View) {
                    v = parent
                } else {
                    if (parent is androidx.compose.ui.window.DialogWindowProvider) {
                        dialogWindow = parent.window
                    }
                    break
                }
            }
            val activityWindow = generateSequence<android.content.Context>(view.context) { ctx ->
                (ctx as? android.content.ContextWrapper)?.baseContext
            }.filterIsInstance<android.app.Activity>().firstOrNull()?.window ?: return
            val dw = dialogWindow ?: return

            val attrs = android.view.WindowManager.LayoutParams().apply {
                copyFrom(activityWindow.attributes)
                type = dw.attributes.type
            }
            if (dw.attributes.flags != attrs.flags ||
                dw.attributes.layoutInDisplayCutoutMode != attrs.layoutInDisplayCutoutMode
            ) {
                dw.attributes = attrs
            }
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                dw.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                dw.navigationBarColor = android.graphics.Color.TRANSPARENT
            }

            val w = activityWindow.decorView.width
            val h = activityWindow.decorView.height
            val parentView = view.parent as? android.view.View
            if (parentView != null && w > 0 && h > 0) {
                val cur = parentView.layoutParams
                if (cur == null || cur.width != w || cur.height != h) {
                    parentView.layoutParams = android.widget.FrameLayout.LayoutParams(w, h)
                }
            }
        }

        syncDialogWindow()
        val activityDecor = generateSequence<android.content.Context>(view.context) { ctx ->
            (ctx as? android.content.ContextWrapper)?.baseContext
        }.filterIsInstance<android.app.Activity>().firstOrNull()?.window?.decorView
        val layoutListener = android.view.View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val newW = right - left
            val newH = bottom - top
            val oldW = oldRight - oldLeft
            val oldH = oldBottom - oldTop
            if (newW > 0 && newH > 0 && (newW != oldW || newH != oldH)) {
                syncDialogWindow()
            }
        }
        activityDecor?.addOnLayoutChangeListener(layoutListener)
        onDispose {
            activityDecor?.removeOnLayoutChangeListener(layoutListener)
        }
    }

    // Animate the player sliding up when first opened
    LaunchedEffect(Unit) {
        // Start closer to final position for a snappier entrance feel
        offsetY = screenHeight * 0.85f
        slideTo(0f)
        hasAppeared = true
    }

    // Function to handle sliding down the player and popping the backstack
    val dismissPlayer: () -> Unit = {
        launchAnimation(screenHeight)
    }

    // Intercept hardware system back press to slide player down smoothly
    BackHandler {
        dismissPlayer()
    }

    // Create nested scroll connection to handle drag gestures
    val nestedScrollConnection = remember(screenHeight) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = available.y
                // Only cancel ongoing slide animations when the USER is physically
                // dragging.  Fling-driven scroll events must not interfere.
                if (source == NestedScrollSource.Drag) {
                    cancelRunningAnimation()
                }
                // If the player is currently offset (offsetY > 0) and the user
                // drags up (delta < 0), consume the drag to slide the player back
                // up towards 0.
                if (offsetY > 0f && delta < 0f) {
                    val newOffset = (offsetY + delta).coerceIn(0f, screenHeight)
                    offsetY = newOffset
                    return Offset(0f, delta)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                val delta = available.y
                if (source == NestedScrollSource.Drag) {
                    cancelRunningAnimation()
                }
                // Unconsumed downward scroll (delta > 0) — translate the sheet
                // down ONLY when the user is physically dragging OR the sheet is
                // already partially offset.  During a fling, if the list just
                // reached its top, the leftover velocity must NOT start dragging
                // the sheet — it should stop here.
                if (delta > 0f && (source == NestedScrollSource.Drag || offsetY > 0f)) {
                    offsetY = (offsetY + delta).coerceIn(0f, screenHeight)
                    return Offset(0f, delta)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                // When the drag is released, if the player is offset, animate it
                // to either 0f (open) or screenHeight (dismiss).
                if (offsetY > 0f) {
                    val targetValue = when {
                        available.y < -500f -> 0f
                        available.y > 500f -> screenHeight
                        else -> if (offsetY > screenHeight * 0.25f) screenHeight else 0f
                    }
                    val job = coroutineScope.launch {
                        slideTo(targetValue, available.y)
                    }
                    animationJob = job
                    try {
                        job.join()
                    } catch (_: Exception) {
                    }
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                // After the fling fully completes, if the sheet ended up partially
                // offset (e.g. a drag-then-fling that didn't trigger onPreFling's
                // snap logic), settle it now.
                if (offsetY > 0f) {
                    val targetValue = if (offsetY > screenHeight * 0.25f) screenHeight else 0f
                    val job = coroutineScope.launch {
                        slideTo(targetValue, available.y)
                    }
                    animationJob = job
                    try {
                        job.join()
                    } catch (_: Exception) {
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val playerViewModel: PlayerViewModel = hiltViewModel()
    val songTitle by playerViewModel.currentSongTitle
    val songSinger by playerViewModel.currentSongSinger
    val songCoverUri by playerViewModel.currentSongCoverUri
    val songPlayingState by playerViewModel.currentSongPlayingState
    val songId by playerViewModel.currentSongId

    // Reconcile play/pause state immediately when opening the full screen player, ensuring
    // the play/pause button always accurately reflects whether audio is playing in SongPlayer.
    LaunchedEffect(Unit) {
        playerViewModel.syncWithPlayer()
    }
    val context = LocalContext.current
    val experienceRev by ExperiencePreferences.experienceRevision.collectAsState()
    val playerUiStyle = remember(experienceRev) { ExperiencePreferences.getPlayerUiStyle(context) }
    val likedRev by com.music.spotui.data.preferences.LocalLikedSongsStore.likedRevision.collectAsState()
    val currentQueueSong = playerViewModel.queue.value.firstOrNull { it.id == songId }
    val isLiked = remember(songId, likedRev, currentQueueSong?.url) {
        mutableStateOf(
            if (currentQueueSong != null) {
                com.music.spotui.data.preferences.LocalLikedSongsStore.isSongLiked(context, currentQueueSong)
            } else {
                isSongLiked(context, songId.toString())
            }
        )
    }
    var showMenu by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showSavedIn by remember { mutableStateOf(false) }
    var showArtistSheet by remember { mutableStateOf(false) }
    var showAudioQuickSheet by remember { mutableStateOf(false) }

    if (showMenu) {
        PlayerOptionsSheet(
            navController = navController,
            playerViewModel = playerViewModel,
            context = context,
            isLiked = isLiked,
            onOpenAudioQuickSheet = { showAudioQuickSheet = true },
            onDismiss = { showMenu = false }
        )
    }

    if (showAudioQuickSheet) {
        PlayerAudioQuickSheet(
            navController = navController,
            context = context,
            onDismiss = { showAudioQuickSheet = false },
        )
    }

    if (showSavedIn) {
        playerViewModel.queue.value.firstOrNull { it.id == songId }?.let { track ->
            com.music.spotui.ui.components.SavedInSheet(
                song = track,
                context = context,
                onDismiss = { showSavedIn = false },
                onLikedChanged = { isLiked.value = it },
            )
        } ?: run { showSavedIn = false }
    }

    if (showArtistSheet) {
        ArtistsSheet(
            artistNames = songSinger.split(",").map { it.trim() }.filter { it.isNotBlank() },
            artistIds = playerViewModel.currentArtistIds.value.split(",").map { it.trim() },
            context = context,
            onDismiss = { showArtistSheet = false },
            navController = navController,
        )
    }


    var songProgress by remember {
        mutableStateOf(
            maxOf(
                0f,
                SongPlayer.getCurrentPosition().toFloat()
            )
        )
    }
    var songDurationText by remember { mutableStateOf("0") }
    var songProgressText by remember { mutableStateOf("") }

    songDurationText = if (SongPlayer.getDuration() < 0) {
        "0:00"
    } else {
        playerViewModel.formatDuration(SongPlayer.getDuration())
    }
    songProgressText = if (SongPlayer.getCurrentPosition() < 0) {
        "0:00"
    } else {
        playerViewModel.formatDuration(SongPlayer.getCurrentPosition())
    }

    Log.d("checkplayer", songTitle)

    //playerViewModel.updateSongState(songCoverUri, songTitle, songSinger, songPlayingState)


    var dominentColor by remember {
        mutableStateOf(Color(AppBackground.toArgb()))
    }
    Palette().extractSecondColorFromCoverUrl(context = context, songCoverUri) { color ->
        dominentColor = color
    }

    val songsResponse by playerViewModel.songs.collectAsState()
    val shuffle by playerViewModel.shuffleState
    val repeat by playerViewModel.repeatState

    val songs = if (songsResponse is Response.Success) {
        (songsResponse as Response.Success).data
    } else {
        emptyList<SongsModel>()
    }

    // The queue is whatever list the user actually started playing (album tracks,
    // search results, liked songs) — stored when the song was tapped. Falling back
    // to the global top-tracks feed used to crash / be empty (it's rate-limited).
    val queueSongs by playerViewModel.queue

    // ── Now-playing swipe pager ──
    // Index of the playing track in the queue (fallback to 0 so the pager is valid
    // even before the queue/current id line up).
    val currentIndex = queueSongs.indexOfFirst { it.id == songId }
        .let { if (it >= 0) it else 0 }
    val artworkPagerState = rememberPagerState(
        initialPage = currentIndex,
        pageCount = { queueSongs.size.coerceAtLeast(1) },
    )
    // External track changes (auto-advance, prev/next buttons, queue edits) → snap the
    // pager to the new track. Guard on settled state so we don't fight an in-progress swipe.
    LaunchedEffect(currentIndex, queueSongs.size) {
        if (currentIndex in 0 until queueSongs.size &&
            artworkPagerState.currentPage != currentIndex &&
            !artworkPagerState.isScrollInProgress
        ) {
            artworkPagerState.scrollToPage(currentIndex)
        }
    }
    // User settled the pager on a different page → play that track. Compare against the
    // live current id to avoid a replay feedback loop.
    LaunchedEffect(artworkPagerState) {
        snapshotFlow { artworkPagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val currentQueue = playerViewModel.queue.value
                val currentId = playerViewModel.currentSongId.value
                currentQueue.getOrNull(page)?.let { target ->
                    if (target.id != currentId && artworkPagerState.isScrollInProgress) {
                        playerViewModel.playSongAt(currentQueue, page, context)
                        isLiked.value = isSongLiked(context, target.id.toString())
                    }
                }
            }
    }

    // Warm the stream cache for the adjacent tracks so next/previous start instantly.
    LaunchedEffect(songId, queueSongs) {
        val idx = queueSongs.indexOfFirst { it.id == songId }
        if (idx >= 0) {
            queueSongs.getOrNull(idx + 1)?.let { SongPlayer.prefetch(it.url, context) }
            queueSongs.getOrNull(idx - 1)?.let { SongPlayer.prefetch(it.url, context) }
        }
    }

    // Load the current track's Spotify Canvas (full-screen looping video background).
    LaunchedEffect(songId, queueSongs) {
        val track = queueSongs.firstOrNull { it.id == songId }
        // Downloaded tracks are meant for offline use — skip the Canvas video
        // (which needs network to stream) and always show the squared artwork.
        val downloaded = track != null &&
            com.music.spotui.data.preferences.isDownloaded(context, track.id.toString())
        playerViewModel.loadCanvas(if (downloaded) "" else track?.spotifyTrackId.orEmpty())
    }




    LaunchedEffect(songId, songTitle, songSinger) {
        if (songTitle.isNotBlank() && songSinger.isNotBlank()) {
            val durSec = (SongPlayer.getDuration() / 1000L).toInt().takeIf { it > 0 }
            ModuleLibsBridge.notifyTrackPlaying(
                context = context,
                title = songTitle,
                artist = songSinger,
                album = playerViewModel.currentSongAlbum.value,
                durationSec = durSec,
            )
        }
    }

    LaunchedEffect(songId, songPlayingState) {
        while (true) {
            // Keep playing state continuously reconciled with physical audio engine state
            playerViewModel.syncWithPlayer()

            val dur = SongPlayer.getDuration()
            songDurationText = if (dur < 0) "0:00" else playerViewModel.formatDuration(dur)

            val pos = SongPlayer.getCurrentPosition()
            songProgress = pos.toFloat()
            songProgressText = if (pos < 0) "0:00" else playerViewModel.formatDuration(pos)

            if (songPlayingState && dur > 0L && pos > 0L) {
                ModuleLibsBridge.maybeScrobbleTrack(
                    context = context,
                    trackKey = "${songId}_${songTitle}",
                    title = songTitle,
                    artist = songSinger,
                    album = playerViewModel.currentSongAlbum.value,
                    positionMs = pos,
                    durationMs = dur,
                )
            }

            if (songPlayingState) {
                delay(300L)
            } else {
                if (dur > 0) {
                    delay(2000L)
                } else {
                    delay(300L)
                }
            }
        }
    }


    val canvasUrl = playerViewModel.canvasUrl.value
    Box(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(nestedScrollConnection)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val anyPressed = event.changes.any { it.pressed }
                        if (anyPressed) {
                            if (animationJob != null) {
                                cancelRunningAnimation()
                            }
                        }
                    }
                }
            }
            .graphicsLayer {
                translationY = offsetY
                alpha = (1f - (offsetY / screenHeight)).coerceIn(0f, 1f)
            }
            .background(
                Brush.verticalGradient(
                    colors = listOf(dominentColor, Color.Black),
                    startY = 100f
                )
            )
    ) {
        if (canvasUrl != null) {
            // Spotify Canvas: the looping video fills the whole now-playing screen
            // edge-to-edge behind the controls (the "immersive" treatment), with a
            // scrim on top so the title, slider and buttons stay readable.
            CanvasVideo(
                url = canvasUrl,
                modifier = Modifier.fillMaxSize(),
                onError = { playerViewModel.clearCanvas() },
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.50f),
                                Color.Black.copy(alpha = 0.10f),
                                Color.Black.copy(alpha = 0.35f),
                                Color.Black.copy(alpha = 0.80f),
                            )
                        )
                    )
            )
        }
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier
                .fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                if (playerUiStyle == PlayerUiStyle.NEW_EXPRESSIVE) {
                    NewPlayerLayout(
                        navController = navController,
                        playerViewModel = playerViewModel,
                        context = context,
                        dominantColor = dominentColor,
                        canvasUrl = canvasUrl,
                        songTitle = songTitle,
                        songSinger = songSinger,
                        songCoverUri = songCoverUri,
                        songPlayingState = songPlayingState,
                        songId = songId,
                        currentTrack = queueSongs.firstOrNull { it.id == songId },
                        queueSongs = queueSongs,
                        artworkPagerState = artworkPagerState,
                        isLiked = isLiked,
                        shuffle = shuffle,
                        repeat = repeat,
                        songProgressText = songProgressText,
                        songDurationText = songDurationText,
                        onBackClick = { dismissPlayer() },
                        onMenuClick = { showMenu = true },
                        onOpenAudioQuickSheet = { showAudioQuickSheet = true },
                        onShowSavedIn = { showSavedIn = true },
                        onArtistClick = {
                            val artists = songSinger.split(",").map { it.trim() }.filter { it.isNotBlank() }
                            val ids = playerViewModel.currentArtistIds.value.split(",").map { it.trim() }
                            if (artists.size == 1) {
                                navController.navigate(
                                    com.music.spotui.ui.navigation.artistRoute(artists[0], ids.getOrElse(0) { "" })
                                )
                            } else {
                                showArtistSheet = true
                            }
                        },
                        onMessageToast = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() },
                        modifier = Modifier.fillParentMaxHeight(),
                    )
                } else {
                Column(
                    verticalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillParentMaxHeight()
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.statusBarsPadding())
                    PlayerTopBar(
                        navController = navController,
                        onMenuClick = { showMenu = true },
                        contextName = playerViewModel.currentSongAlbum.value,
                        onBackClick = { dismissPlayer() }
                    )
                    //Spacer(modifier = Modifier.padding(16.dp))
                    // Swipe the artwork left/right to skip to the next/previous track. Using a
                    // HorizontalPager makes the artwork follow the finger and snap, syncing the
                    // change with the track (Spotify's now-playing gesture) instead of an abrupt
                    // swipe-then-switch. When the queue is empty fall back to a static image.
                    // When a Canvas is playing it fills the screen behind this column, so the
                    // artwork is hidden (alpha 0) rather than removed — the pager stays in
                    // the layout so the swipe-to-skip gesture keeps working over the video.
                    // The artwork is the FLEXIBLE part of the screen (weight), capped at its
                    // old 385dp size. On short/scaled displays the fixed-size version pushed
                    // the slider and playback buttons off the bottom of the screen; now the
                    // artwork shrinks instead and the controls always fit.
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        if (queueSongs.isEmpty()) {
                            GlideImage(
                                modifier = Modifier
                                    .sizeIn(maxWidth = 385.dp, maxHeight = 385.dp)
                                    .aspectRatio(1f)
                                    .padding(20.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .alpha(if (canvasUrl != null) 0f else 1f),
                                model = songCoverUri,
                                contentScale = ContentScale.Crop,
                                contentDescription = ""
                            )
                        } else {
                            HorizontalPager(
                                state = artworkPagerState,
                                modifier = Modifier
                                    .sizeIn(maxWidth = 385.dp, maxHeight = 385.dp)
                                    .aspectRatio(1f),
                            ) { page ->
                                GlideImage(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(20.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .alpha(if (canvasUrl != null) 0f else 1f),
                                    model = queueSongs.getOrNull(page)?.coverUri ?: songCoverUri,
                                    contentScale = ContentScale.Crop,
                                    contentDescription = ""
                                )
                            }
                        }
                    }
                    //Spacer(modifier = Modifier.padding(30.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        // Reads each 300ms tick (songProgress recomposition) so it reflects
                        // the current engine — Spotify vs Lossless (SpotiFLAC) vs YouTube.
                        PlayerInfo(
                            songTitle, songSinger, songId, context, isLiked,
                            source = SongPlayer.currentSource,
                            quality = SongPlayer.currentQuality,
                            isResolving = playerViewModel.isResolving.value,
                            resolveStatus = playerViewModel.resolveStatus.value,
                            resolveError = playerViewModel.resolveError.value,
                            resolveDetailNote = playerViewModel.resolveDetailNote.value,
                            onArtistClick = {
                                val artists = songSinger.split(",").map { it.trim() }
                                    .filter { it.isNotBlank() }
                                val ids = playerViewModel.currentArtistIds.value.split(",")
                                    .map { it.trim() }
                                if (artists.size == 1) {
                                    val aId = ids.getOrElse(0) { "" }
                                    navController.navigate(
                                        com.music.spotui.ui.navigation.artistRoute(
                                            artists[0],
                                            aId
                                        )
                                    )
                                } else {
                                    showArtistSheet = true
                                }
                            },
                            spotifyTrackId = queueSongs.firstOrNull { it.id == songId }?.spotifyTrackId.orEmpty(),
                            onShowSavedIn = { showSavedIn = true },
                            isExplicit = com.music.spotui.util.ExplicitContentDetector.detectExplicit(
                                apiExplicit = queueSongs.firstOrNull { it.id == songId }?.explicit == true,
                                title = songTitle,
                                album = playerViewModel.currentSongAlbum.value,
                            ),
                        )

                        // Smooth scrubbing: while dragging, the thumb follows the finger
                        // locally (no seek per delta — that fired a web seek on every pixel
                        // and fought the polled position, making it jerky). We seek ONCE on
                        // release.
                        var isDragging by remember { mutableStateOf(false) }
                        var dragValue by remember { mutableStateOf(0f) }
                        val liveFraction = SongPlayer.getDuration().toFloat().let { dur ->
                            if (dur > 0f) (SongPlayer.getCurrentPosition()
                                .toFloat() / dur).coerceIn(0f, 1f) else 0f
                        }
                        CustomSlider(
                            value = if (isDragging) dragValue else liveFraction,
                            onValueChange = { newValue ->
                                isDragging = true
                                dragValue = newValue
                                UiSoundEngine.playSliderTick(context, newValue)
                            },
                            onValueChangeFinished = {
                                val dur = SongPlayer.getDuration()
                                if (dur > 0) SongPlayer.seekTo((dragValue * dur).toLong())
                                isDragging = false
                                if (!songPlayingState) {
                                    SongPlayer.play()
                                    playerViewModel.updateSongState(
                                        playerViewModel.currentSongCoverUri.value,
                                        playerViewModel.currentSongTitle.value,
                                        playerViewModel.currentSongSinger.value,
                                        true,
                                        playerViewModel.currentSongId.value,
                                        playerViewModel.currentSongIndex.value,
                                        playerViewModel.currentSongAlbum.value
                                    )
                                }
                            },
                            valueRange = 0f..1f,
                            steps = 0,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp, 12.dp, 16.dp, 0.dp),
                            colors = null
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(25.dp, 0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                // While scrubbing, show the dragged time so the label tracks the finger.
                                text = if (isDragging) {
                                    val dur = SongPlayer.getDuration()
                                    if (dur > 0) playerViewModel.formatDuration((dragValue * dur).toLong()) else "0:00"
                                } else songProgressText,
                                color = Color.Gray,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = songDurationText,
                                color = Color.Gray,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }


                        Spacer(modifier = Modifier.height(12.dp))
                        PlayerFull(
                            songPlayingState,
                            playerViewModel,
                            context,
                            isLiked,
                            shuffle,
                            repeat,
                            queueSongs
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Spotify-style bottom row: current audio device (Connect) on the left,
                    // share + queue on the right.
                    PlayerConnectRow(
                        navController = navController,
                        context = context,
                        currentTrack = queueSongs.firstOrNull { it.id == playerViewModel.currentSongId.value },
                        onOpenAudioSheet = { showAudioQuickSheet = true },
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    //PlayerEndInfo()
                }
                }
            }
            item {
                InlineLyrics(
                    title = songTitle,
                    artist = songSinger,
                    album = playerViewModel.currentSongAlbum.value,
                    accentColor = dominentColor,
                    onExpand = { showLyrics = true },
                )
            }
        }

        if (showLyrics) {
            LyricsScreen(
                title = songTitle,
                artist = songSinger,
                album = playerViewModel.currentSongAlbum.value,
                accentColor = dominentColor,
                onClose = { showLyrics = false }
            )
        }
    }
}


@Composable
fun PlayerTopBar(
    navController: NavController,
    onMenuClick: () -> Unit,
    contextName: String = "",
    onBackClick: () -> Unit,
) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        IconButton(
            onClick = {
                UiSoundEngine.playTapChime(context)
                onBackClick()
            },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_down),
                tint = Color.White,
                contentDescription = "Minimize player",
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "PLAYING FROM",
                color = Color(0xFFB3B3B3),
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = contextName.ifBlank { "Now Playing" },
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp),
            )
        }
        IconButton(
            onClick = {
                UiSoundEngine.playTapChime(context)
                onMenuClick()
            },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                tint = Color.White,
                modifier = Modifier.size(23.dp),
                contentDescription = "Track options",
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PlayerInfo(
    songTitle: String,
    songSinger: String,
    songId: Int,
    context: Context,
    isLiked: MutableState<Boolean>,
    source: String = "",
    quality: String = "",
    isResolving: Boolean = false,
    resolveStatus: String = "",
    resolveError: String? = null,
    resolveDetailNote: String? = null,
    onArtistClick: (() -> Unit)? = null,
    spotifyTrackId: String = "",
    onShowSavedIn: (() -> Unit)? = null,
    isExplicit: Boolean = false,
) {

    var snackbarMessage by remember {
        mutableStateOf("")
    }
    var snackbarVisible by remember {
        mutableStateOf(false)
    }
    var showStreamDetailDialog by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(snackbarVisible) {
        delay(1500)
        snackbarVisible = false
    }

    if (showStreamDetailDialog) {
        AlertDialog(
            onDismissRequest = { showStreamDetailDialog = false },
            title = {
                Text("Stream Resolution Info", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column {
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text("Engine / Source:", color = Color(0xFFB3B3B3), fontSize = 13.sp, modifier = Modifier.width(115.dp))
                        Text(if (source.isBlank()) "Standard" else source, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (quality.isNotBlank()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text("Audio Quality:", color = Color(0xFFB3B3B3), fontSize = 13.sp, modifier = Modifier.width(115.dp))
                            Text(quality, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (!resolveDetailNote.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Resolution Process:", color = Color(0xFFB3B3B3), fontSize = 12.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            resolveDetailNote,
                            color = Color(0xFFFFB74D),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0x22FFB74D))
                                .padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStreamDetailDialog = false }) {
                    Text("Close", color = AppPalette)
                }
            },
            containerColor = Color(0xFF141418),
            titleContentColor = Color.White,
            textContentColor = Color.White,
        )
    }

    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(25.dp, 10.dp)
    ) {

        if (snackbarVisible) {
            Snackbar(showMessage = snackbarMessage)
        } else {
            Row(
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .width(270.dp)
            ) {
//                        GlideImage(
//                            modifier = Modifier.size(60.dp),
//                            model = albumSongs[song].coverUri,
//                            contentScale = ContentScale.Crop,
//                            contentDescription = ""
//                        )
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isExplicit) {
                            com.music.spotui.ui.components.ExplicitBadge(size = 11.sp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                            text = songTitle,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Text(
                        text = songSinger,
                        color = Color.Gray,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = if (onArtistClick != null) Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onArtistClick() } else Modifier,
                    )
                    val isResolvingState = isResolving && resolveStatus.isNotBlank()
                    val hasError = !resolveError.isNullOrBlank()
                    val displaySource =
                        if (isResolvingState) "Resolving" else if (hasError) "Error" else source
                    if (displaySource.isNotBlank()) {
                        // Source badge: green = real Spotify; other colors = not Spotify
                        // (Lossless via SpotiFLAC's Tidal/Qobuz/Amazon/Deezer mirrors, or YouTube).
                        val badgeColor = when {
                            hasError -> Color(0xFFFF6B6B)
                            isResolvingState -> Color(0xFF3DABFF)
                            source == "Spotify" -> Color(0xFF1ED760)
                            source.startsWith("Lossless") -> Color(0xFFFFC862)
                            source == "Downloaded" -> Color(0xFF9C9C9C)
                            else -> Color(0xFFFF6B6B)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 3.dp)
                                .clickable { showStreamDetailDialog = true },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor)
                            )
                            Text(
                                text = when {
                                    hasError -> resolveError ?: "Stream unavailable"
                                    isResolvingState -> resolveStatus
                                    else -> {
                                        source + (if (quality.isNotBlank()) " • $quality" else "")
                                    }
                                },
                                color = badgeColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 5.dp),
                            )
                        }
                    }
                }
            }

            Icon(
                modifier = Modifier
                    .size(26.dp)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            if (isLiked.value && onShowSavedIn != null) {
                                // Already saved — second tap opens the Spotify-style
                                // "Saved in" sheet (Liked Songs + playlists) instead of
                                // silently unliking.
                                onShowSavedIn()
                                return@combinedClickable
                            }
                            if (isLiked.value) {
                                val currentQueueTrack = SongPlayer.getNowPlayingSnapshot(context).queue
                                    .firstOrNull { it.id == songId }
                                if (currentQueueTrack != null) {
                                    com.music.spotui.data.preferences.LocalLikedSongsStore.removeLikedSong(context, currentQueueTrack)
                                } else {
                                    removeLikedSongId(context, songId.toString())
                                }
                                snackbarMessage = "Removed from Liked Songs"
                            } else {
                                val currentQueueTrack = SongPlayer.getNowPlayingSnapshot(context).queue
                                    .firstOrNull { it.id == songId }
                                    ?: com.music.spotui.data.entity.SongsModel(
                                        id = songId,
                                        title = songTitle,
                                        album = "",
                                        singer = songSinger,
                                        coverUri = "",
                                        url = SongPlayer.buildSpotifyPlayQuery(spotifyTrackId, songTitle, songSinger),
                                        spotifyTrackId = spotifyTrackId,
                                    )
                                com.music.spotui.data.preferences.LocalLikedSongsStore.addLikedSong(context, currentQueueTrack)
                                snackbarMessage = "Added to Liked Songs"
                            }
                            snackbarVisible = true
                            isLiked.value = !isLiked.value
                            UiSoundEngine.playToggleSound(context, isLiked.value)
                            DevConsoleManager.logButtonAction("LegacyPlayer", "toggle_like", "$songTitle -> ${isLiked.value}")
                            ModuleLibsBridge.setLastFmLoveStatus(context, songTitle, songSinger, isLiked.value)
                            // Mirror the like to the real Spotify account.
                            if (spotifyTrackId.isNotBlank()) {
                                com.music.spotui.data.api.SpotifySync.setTrackSaved(
                                    context,
                                    spotifyTrackId,
                                    isLiked.value
                                )
                            }
                        },
                        onLongClick = { onShowSavedIn?.invoke() },
                    ),
                painter = if (isLiked.value) {
                    painterResource(id = R.drawable.added)
                } else {
                    painterResource(id = R.drawable.ic_add)
                },
                tint = if (isLiked.value) {
                    Color(AppPalette.toArgb())
                } else {
                    Color.White
                },
                contentDescription = ""
            )
        }
    }


}

@Composable
fun CustomSlider(
    modifier: Modifier = Modifier,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    colors: Any? = null, // kept for API compat; unused
) {
    var isDragging by remember { mutableStateOf(false) }

    // Track height grows slightly while dragging (Spotify micro-animation)
    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 5.dp else 3.dp,
        animationSpec = tween(durationMillis = 150),
        label = "trackHeight"
    )
    // Thumb alpha: invisible at rest, pops in when dragging
    val thumbAlpha by animateFloatAsState(
        targetValue = if (isDragging) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "thumbAlpha"
    )

    val fraction = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start))
        .coerceIn(0f, 1f)

    val density = LocalDensity.current

    Box(
        modifier = modifier
            .height(36.dp) // generous vertical touch target
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val newFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    val mapped =
                        valueRange.start + newFraction * (valueRange.endInclusive - valueRange.start)
                    onValueChange(mapped)
                    onValueChangeFinished?.invoke()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { isDragging = true },
                    onDragEnd = {
                        isDragging = false
                        onValueChangeFinished?.invoke()
                    },
                    onDragCancel = {
                        isDragging = false
                        onValueChangeFinished?.invoke()
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val newFraction =
                            (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val mapped =
                            valueRange.start + newFraction * (valueRange.endInclusive - valueRange.start)
                        onValueChange(mapped)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        val trackHeightPx = with(density) { trackHeight.toPx() }
        val thumbRadiusPx = with(density) { 6.dp.toPx() }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
        ) {
            val trackY = size.height / 2f
            val thumbX = fraction * size.width

            // Inactive (background) track
            drawLine(
                color = Color(0xFF535353),
                start = Offset(0f, trackY),
                end = Offset(size.width, trackY),
                strokeWidth = trackHeightPx,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
            // Active (played) track
            drawLine(
                color = Color.White,
                start = Offset(0f, trackY),
                end = Offset(thumbX, trackY),
                strokeWidth = trackHeightPx,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
            // Thumb dot — only visible while dragging
            if (thumbAlpha > 0f) {
                drawCircle(
                    color = Color.White.copy(alpha = thumbAlpha),
                    radius = thumbRadiusPx,
                    center = Offset(thumbX, trackY)
                )
            }
        }
    }
}

@Composable
fun PlayerEndInfo() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp)
    ) {
        Icon(
            modifier = Modifier
                .size(22.dp),
            painter = painterResource(id = R.drawable.ic_devices),
            tint = Color.White,
            contentDescription = ""
        )
        Icon(
            modifier = Modifier
                .size(16.dp),
            painter = painterResource(id = R.drawable.ic_share),
            tint = Color.White,
            contentDescription = ""
        )
    }
}

@Composable
fun PlayerFull(
    songPlayingState: Boolean,
    playerViewModel: PlayerViewModel,
    context: Context,
    isLiked: MutableState<Boolean>,
    shuffle: Boolean,
    repeat: RepeatMode,
    queueSongs: List<SongsModel>
) {


    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp)
    ) {
        IconButton(
            onClick = {
                val nextShuffle = !shuffle
                UiSoundEngine.playToggleSound(context, nextShuffle)
                DevConsoleManager.logButtonAction("LegacyPlayer", "shuffle", nextShuffle.toString())
                playerViewModel.updateShuffleState(nextShuffle)
            },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                modifier = Modifier.size(24.dp),
                tint = if (shuffle) AppPalette else Color.White,
                painter = painterResource(id = R.drawable.ic_player_shuffle),
                contentDescription = "Shuffle",
            )
        }
        IconButton(
            onClick = {
                UiSoundEngine.playTapChime(context)
                DevConsoleManager.logButtonAction("LegacyPlayer", "previous", "queue=${queueSongs.size}")
                playerViewModel.playPreviousSong(queueSongs, context)
                isLiked.value =
                    isSongLiked(context, playerViewModel.currentSongId.value.toString())
            },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                modifier = Modifier.size(34.dp),
                tint = Color.White,
                painter = painterResource(id = R.drawable.ic_player_back),
                contentDescription = "Previous track",
            )
        }
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                // requiredSize forces an exact 64×64 square even if the parent Column
                // constrains height — .size() alone let it get squished into an ellipse.
                .requiredSize(64.dp)
                .clip(CircleShape)
                .background(Color.White)
                .clickable {
                    UiSoundEngine.playTapChime(context)
                    if (songPlayingState) {
                        SongPlayer.pause()
                        DevConsoleManager.logButtonAction("LegacyPlayer", "pause", playerViewModel.currentSongTitle.value)
                        playerViewModel.updateSongState(
                            playerViewModel.currentSongCoverUri.value,
                            playerViewModel.currentSongTitle.value,
                            playerViewModel.currentSongSinger.value,
                            false,
                            playerViewModel.currentSongId.value,
                            playerViewModel.currentSongIndex.value,
                            playerViewModel.currentSongAlbum.value
                        )
                    } else {
                        SongPlayer.play()
                        DevConsoleManager.logButtonAction("LegacyPlayer", "play", playerViewModel.currentSongTitle.value)
                        playerViewModel.updateSongState(
                            playerViewModel.currentSongCoverUri.value,
                            playerViewModel.currentSongTitle.value,
                            playerViewModel.currentSongSinger.value,
                            true,
                            playerViewModel.currentSongId.value,
                            playerViewModel.currentSongIndex.value,
                            playerViewModel.currentSongAlbum.value
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val isLocatingOrBuffering =
                playerViewModel.isResolving.value || playerViewModel.isBuffering.value
            if (isLocatingOrBuffering) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(30.dp),
                    color = Color.Black,
                    strokeWidth = 3.dp
                )
            } else {
                Icon(
                    modifier = Modifier
                        .size(30.dp),
                    tint = Color.Black,
                    painter = if (songPlayingState)
                        painterResource(id = R.drawable.ic_playing)
                    else
                        painterResource(id = R.drawable.play_svgrepo_com),
                    contentDescription = ""
                )
            }
        }

        IconButton(
            onClick = {
                UiSoundEngine.playTapChime(context)
                DevConsoleManager.logButtonAction("LegacyPlayer", "next", "queue=${queueSongs.size}")
                playerViewModel.playNextSongs(queueSongs, context)
                isLiked.value =
                    isSongLiked(context, playerViewModel.currentSongId.value.toString())
            },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                modifier = Modifier.size(34.dp),
                tint = Color.White,
                painter = painterResource(id = R.drawable.ic_player_skip),
                contentDescription = "Next track",
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .size(48.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    val nextRepeat = when (repeat) {
                        RepeatMode.OFF -> RepeatMode.ALL
                        RepeatMode.ALL -> RepeatMode.ONE
                        RepeatMode.ONE -> RepeatMode.OFF
                    }
                    UiSoundEngine.playToggleSound(context, nextRepeat != RepeatMode.OFF)
                    DevConsoleManager.logButtonAction("LegacyPlayer", "repeat", nextRepeat.name)
                    playerViewModel.updateRepeatState(nextRepeat)
                }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    modifier = Modifier.size(20.dp),
                    tint = if (repeat != RepeatMode.OFF) AppPalette else Color.White,
                    painter = painterResource(id = R.drawable.ic_repeat),
                    contentDescription = "Repeat"
                )
                if (repeat == RepeatMode.ONE) {
                    Text(
                        text = "1",
                        color = AppPalette,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.offset(y = (-1).dp)
                    )
                }
            }
            if (repeat != RepeatMode.OFF) {
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .background(AppPalette, shape = CircleShape)
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

/** The current audio output route name for the Connect indicator (BT name if
 *  connected, else Headphones / This device). Uses AudioDeviceInfo.productName
 *  which needs no Bluetooth permission. */
private fun currentAudioRoute(context: Context): String {
    return try {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val outs = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
        val bt = outs.firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET ||
                it.type == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER
        } ?: outs.firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
        if (bt != null) return bt.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth"
        val wired = outs.firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
        }
        if (wired != null) "Headphones" else "This device"
    } catch (e: Exception) {
        "This device"
    }
}

@Composable
fun PlayerConnectRow(
    navController: NavController,
    context: Context,
    currentTrack: SongsModel?,
    onOpenAudioSheet: () -> Unit = {},
) {
    val routeName = remember(currentTrack?.id) { currentAudioRoute(context) }
    val appVol by SongPlayer.appVolumePercentFlow.collectAsState()
    val spatialOn = remember(currentTrack?.id, appVol) {
        com.music.spotui.data.preferences.isEqSpatialEnabled(context)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 25.dp, vertical = 4.dp),
    ) {
        // Device / Spotify Connect indicator (green, like the official app).
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(id = R.drawable.ic_devices),
                tint = Color(0xFF1ED760),
                modifier = Modifier.size(18.dp),
                contentDescription = "Device",
            )
            Text(
                text = routeName,
                color = Color(0xFF1ED760),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .widthIn(max = 140.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .clickable { onOpenAudioSheet() }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = if (appVol == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    tint = if (spatialOn) Color(0xFF1ED760) else Color.White,
                    modifier = Modifier.size(16.dp),
                    contentDescription = "In-App Volume and 3D Spatial",
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (spatialOn) "$appVol% · 3D" else "$appVol%",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Icon(
                painter = painterResource(id = R.drawable.ic_share),
                tint = Color.White,
                modifier = Modifier
                    .size(20.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        val link = currentTrack?.spotifyTrackId
                            ?.takeIf { it.isNotBlank() }
                            ?.let { "https://open.spotify.com/track/$it" }
                            ?: "${currentTrack?.title ?: ""} ${currentTrack?.singer ?: ""}".trim()
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, link)
                        }
                        context.startActivity(Intent.createChooser(send, "Share"))
                    },
                contentDescription = "Share",
            )
            Spacer(modifier = Modifier.width(20.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.List,
                tint = Color.White,
                modifier = Modifier
                    .size(23.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { navController.navigate(Routes.Queue.route) },
                contentDescription = "Queue",
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun ArtistsSheet(
    artistNames: List<String>,
    artistIds: List<String>,
    context: Context,
    onDismiss: () -> Unit,
    navController: NavController,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val artistImages = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }

    LaunchedEffect(artistIds) {
        artistIds.filter { it.isNotBlank() }.forEach { id ->
            val cachedUrl = artistImageCache[id]
            android.util.Log.d(
                "ArtistsSheetCache",
                "Checking in-memory cache for $id -> $cachedUrl"
            )
            if (!cachedUrl.isNullOrBlank()) {
                artistImages[id] = cachedUrl
            } else {
                android.util.Log.d(
                    "ArtistsSheetCache",
                    "Cache miss for $id, fetching from Spotify..."
                )
                if (com.music.spotui.data.api.SpotifyTokenProvider.ensureToken(context)) {
                    com.metrolist.spotify.Spotify.artist(id).getOrNull()?.let { artist ->
                        val url = artist.images.firstOrNull()?.url.orEmpty()
                        android.util.Log.d("ArtistsSheetCache", "Fetched $id image: $url")
                        artistImageCache[id] = url
                        artistImages[id] = url
                    } ?: run {
                        android.util.Log.e(
                            "ArtistsSheetCache",
                            "Failed to fetch artist details for $id"
                        )
                    }
                } else {
                    android.util.Log.e(
                        "ArtistsSheetCache",
                        "Failed to ensure Spotify token for $id"
                    )
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF1A1A1A),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
        ) {
            Text(
                text = "Artists",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
            artistNames.forEachIndexed { index, name ->
                val aId = artistIds.getOrElse(index) { "" }
                val imageUrl = aId.let { artistImages[it].orEmpty() }
                var following by remember(aId) {
                    mutableStateOf(
                        aId.isNotBlank() && com.music.spotui.data.preferences.isArtistFollowed(
                            context,
                            aId
                        )
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    if (imageUrl.isNotBlank()) {
                        GlideImage(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape),
                            model = imageUrl,
                            contentScale = ContentScale.Crop,
                            contentDescription = name,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF333333)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                tint = Color.Gray,
                                modifier = Modifier.size(24.dp),
                                contentDescription = name,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = name,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                onDismiss()
                                navController.navigate(
                                    com.music.spotui.ui.navigation.artistRoute(name, aId)
                                )
                            },
                    )
                    if (aId.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .border(
                                    1.dp,
                                    if (following) Color.Transparent else Color.Gray,
                                    RoundedCornerShape(20.dp),
                                )
                                .background(
                                    if (following) Color(0xFF1DB954) else Color.Transparent,
                                    RoundedCornerShape(20.dp),
                                )
                                .clickable {
                                    following = !following
                                    if (following) {
                                        com.music.spotui.data.preferences.addFollowedArtist(
                                            context,
                                            aId,
                                            name
                                        )
                                    } else {
                                        com.music.spotui.data.preferences.removeFollowedArtist(
                                            context,
                                            aId
                                        )
                                    }
                                    com.music.spotui.data.api.SpotifySync.setArtistFollowed(
                                        context,
                                        aId,
                                        following
                                    )
                                }
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = if (following) "Following" else "Follow",
                                color = if (following) Color(0xFF191414) else Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun PlayerOptionsSheet(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    context: Context,
    isLiked: MutableState<Boolean>,
    onOpenAudioQuickSheet: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showSleep by remember { mutableStateOf(false) }
    var showPlaybackTuning by remember { mutableStateOf(false) }
    var showSavedIn by remember { mutableStateOf(false) }
    var showAlternativeStream by remember { mutableStateOf(false) }
    var showYouTubeSearch by remember { mutableStateOf(false) }
    var tuningSpeed by remember { mutableStateOf(com.music.spotui.data.preferences.getPlaybackSpeedPref(context)) }
    var tuningPitch by remember { mutableStateOf(com.music.spotui.data.preferences.getPlaybackPitchPref(context)) }
    var tuningSkipSilence by remember { mutableStateOf(com.music.spotui.data.preferences.isSkipSilenceEnabled(context)) }
    val altSearchViewModel: com.music.spotui.ui.viewmodel.AlternativeSearchViewModel =
        hiltViewModel()

    var currentTime by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            currentTime = System.currentTimeMillis()
            kotlinx.coroutines.delay(250L)
        }
    }
    val sleepTimerEnd = SongPlayer.sleepTimerEndAt
    val remainingMillis = (sleepTimerEnd - currentTime).coerceAtLeast(0L)
    val remainingSeconds = remainingMillis / 1000L
    val minutesLeft = (remainingSeconds + 59) / 60

    val title by playerViewModel.currentSongTitle
    val singer by playerViewModel.currentSongSinger
    val cover by playerViewModel.currentSongCoverUri
    val album by playerViewModel.currentSongAlbum
    val songId by playerViewModel.currentSongId
    val currentQueue by playerViewModel.queue
    // The full track model (spotify id, real album, stream url) — the state above
    // only carries display strings, and `album` is the *context* name (playlist…).
    val currentSong = currentQueue.firstOrNull { it.id == songId }
    var downloaded by remember(songId) {
        mutableStateOf(
            com.music.spotui.data.preferences.isDownloaded(
                context,
                songId.toString()
            )
        )
    }
    var downloadingNow by remember(songId) {
        mutableStateOf(
            currentSong != null && SongPlayer.isDownloading(
                currentSong.url
            )
        )
    }
    val alternativeKey = currentSong?.let { alternativeStreamKey(it) }.orEmpty()
    var currentAlternative by remember(songId, alternativeKey) {
        mutableStateOf(alternativeKey.takeIf { it.isNotBlank() }
            ?.let { getAlternativeStream(context, it) })
    }
    val localFileLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val song = currentSong ?: return@rememberLauncherForActivityResult
            val picked = uri ?: return@rememberLauncherForActivityResult
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    picked,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            setLocalAlternativeStream(
                context,
                alternativeKey,
                picked,
                picked.lastPathSegment.orEmpty()
            )
            SongPlayer.applyAlternativeStreamAndReload(context, song, alternativeKey)
            currentAlternative = getAlternativeStream(context, alternativeKey)
            Toast.makeText(context, "Playing local audio file", Toast.LENGTH_SHORT)
                .show()
        }

    if (showSavedIn && currentSong != null) {
        com.music.spotui.ui.components.SavedInSheet(
            song = currentSong,
            context = context,
            onDismiss = { showSavedIn = false; onDismiss() },
            onLikedChanged = { isLiked.value = it },
        )
        return
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF1A1A1A),
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
        ) {
            if (showYouTubeSearch) {
                YouTubeSearchView(
                    viewModel = altSearchViewModel,
                    songTitle = title,
                    songArtist = singer,
                    enabled = currentSong != null,
                    onBack = { showYouTubeSearch = false },
                    onUseVideoId = { videoId ->
                        val song = currentSong ?: return@YouTubeSearchView
                        setYouTubeAlternativeStream(context, alternativeKey, videoId)
                        SongPlayer.applyAlternativeStreamAndReload(context, song, alternativeKey)
                        currentAlternative = getAlternativeStream(context, alternativeKey)
                        showYouTubeSearch = false
                        showAlternativeStream = false
                        Toast.makeText(
                            context,
                            "Playing selected YouTube video ($videoId)",
                            Toast.LENGTH_SHORT
                        ).show()
                        onDismiss()
                    },
                )
            } else if (showAlternativeStream) {
                AlternativeStreamEditor(
                    currentAlternative = currentAlternative,
                    enabled = currentSong != null,
                    onBack = { showAlternativeStream = false },
                    onUseYouTube = { text ->
                        val song = currentSong ?: return@AlternativeStreamEditor
                        val videoId = SongPlayer.videoIdFromYouTubeLink(text)
                        if (videoId == null) {
                            Toast.makeText(
                                context,
                                "Paste a valid YouTube / YT Music link or 11-char video ID",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            setYouTubeAlternativeStream(context, alternativeKey, videoId)
                            SongPlayer.applyAlternativeStreamAndReload(context, song, alternativeKey)
                            currentAlternative = getAlternativeStream(context, alternativeKey)
                            showAlternativeStream = false
                            Toast.makeText(
                                context,
                                "Playing YouTube video ($videoId)",
                                Toast.LENGTH_SHORT
                            ).show()
                            onDismiss()
                        }
                    },
                    onPickLocal = {
                        localFileLauncher.launch(arrayOf("audio/*"))
                    },
                    onClear = {
                        val song = currentSong ?: return@AlternativeStreamEditor
                        clearAlternativeStream(context, alternativeKey)
                        SongPlayer.applyAlternativeStreamAndReload(context, song, alternativeKey)
                        currentAlternative = null
                        Toast.makeText(context, "Alternative stream cleared", Toast.LENGTH_SHORT)
                            .show()
                    },
                    onOpenYouTubeSearch = { showYouTubeSearch = true },
                )
            } else if (!showSleep && !showPlaybackTuning) {
                // ── Now-playing header ──
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    GlideImage(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        model = cover,
                        contentScale = ContentScale.Crop,
                        contentDescription = ""
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            title,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Text(
                            singer,
                            color = Color.Gray,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }
                androidx.compose.material3.HorizontalDivider(color = Color(0xFF2A2A2A))

                var showAiInsightsSheet by remember { mutableStateOf(false) }
                if (showAiInsightsSheet) {
                    com.music.spotui.ui.components.AiMusicInsightsSheet(
                        initialTrackTitle = title,
                        initialArtistName = singer,
                        onDismiss = { showAiInsightsSheet = false }
                    )
                }

                PlayerMenuRow(
                    icon = Icons.Default.AutoAwesome,
                    iconTint = Color(0xFF4285F4),
                    label = "Behind the Song (AI Insights)"
                ) {
                    showAiInsightsSheet = true
                }

                PlayerMenuRow(
                    icon = Icons.Default.Share,
                    label = "Share"
                ) {
                    // Share the real Spotify track link when we know the id.
                    val shareText = currentSong?.spotifyTrackId?.takeIf { it.isNotBlank() }
                        ?.let { "https://open.spotify.com/track/$it" }
                        ?: "Listening to $title by $singer"
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(send, "Share"))
                    onDismiss()
                }
                PlayerMenuRow(
                    icon = if (downloaded) Icons.Default.CheckCircle else ImageVector.vectorResource(
                        R.drawable.ic_download
                    ),
                    iconTint = if (downloaded) Color(AppPalette.toArgb()) else Color.White,
                    label = when {
                        downloaded -> "Remove download"
                        downloadingNow -> "Downloading…"
                        else -> "Download"
                    },
                    enabled = currentSong != null && !downloadingNow,
                ) {
                    val song = currentSong ?: return@PlayerMenuRow
                    if (downloaded) {
                        com.music.spotui.data.preferences.removeDownload(
                            context,
                            song.id.toString()
                        )
                        downloaded = false
                    } else {
                        downloadingNow = true
                        SongPlayer.downloadSong(song, context) { ok ->
                            downloadingNow = false
                            downloaded = ok
                        }
                    }
                }
                PlayerMenuRow(
                    icon = Icons.Default.PlayArrow,
                    iconTint = if (currentAlternative != null) Color(AppPalette.toArgb()) else Color.White,
                    label = if (currentAlternative == null) "Alternative stream" else "Alternative stream set",
                    enabled = currentSong != null,
                    trailingArrow = true,
                ) {
                    showAlternativeStream = true
                }
                PlayerMenuRow(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    iconTint = AppPalette,
                    label = "In-App Volume & 3D Spatial",
                    subtitle = "App gain ${SongPlayer.getAppVolumePercent(context)}% (non-OS) & live soundstage",
                    trailingArrow = true,
                ) {
                    onDismiss()
                    onOpenAudioQuickSheet()
                }
                PlayerMenuRow(
                    icon = Icons.Default.Tune,
                    label = "Audio & equalizer",
                    subtitle = "Configure active playback effects",
                    trailingArrow = true,
                ) {
                    SongPlayer.refreshAudioEffects(context)
                    onDismiss()
                    navController.navigate(Routes.Settings.route)
                }
                PlayerMenuRow(
                    icon = if (isLiked.value) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    iconTint = if (isLiked.value) Color(AppPalette.toArgb()) else Color.White,
                    label = if (isLiked.value) "Remove from Liked Songs" else "Add to Liked Songs"
                ) {
                    val nextLiked = !isLiked.value
                    if (currentSong != null) {
                        if (nextLiked) com.music.spotui.data.preferences.LocalLikedSongsStore.addLikedSong(context, currentSong)
                        else com.music.spotui.data.preferences.LocalLikedSongsStore.removeLikedSong(context, currentSong)
                    } else {
                        if (nextLiked) addLikedSongId(context, songId.toString())
                        else removeLikedSongId(context, songId.toString())
                    }
                    isLiked.value = nextLiked
                    if (currentSong?.spotifyTrackId?.isNotBlank() == true) {
                        com.music.spotui.data.api.SpotifySync.setTrackSaved(
                            context, currentSong.spotifyTrackId, nextLiked
                        )
                    }
                    Toast.makeText(
                        context,
                        if (nextLiked) "Saved to Liked Songs" else "Removed from Liked Songs",
                        Toast.LENGTH_SHORT,
                    ).show()
                    onDismiss()
                }
                PlayerMenuRow(
                    icon = Icons.Default.Add,
                    label = "Add to playlist",
                    enabled = currentSong != null,
                    trailingArrow = true,
                ) {
                    showSavedIn = true
                }
                PlayerMenuRow(
                    icon = Icons.AutoMirrored.Filled.List,
                    label = "View queue"
                ) {
                    onDismiss()
                    navController.navigate(Routes.Queue.route)
                }
                // Use the track's REAL album (currentSongAlbum is the playing
                // context — a playlist name would resolve to garbage).
                val realAlbum = currentSong?.album?.ifBlank { null } ?: album
                PlayerMenuRow(
                    icon = Icons.Default.PlayArrow,
                    label = "Go to album",
                    enabled = realAlbum.isNotBlank()
                ) {
                    onDismiss()
                    navController.navigate(albumRoute(realAlbum, singer))
                }
                PlayerMenuRow(
                    icon = Icons.Default.Person,
                    label = "Go to artist",
                    enabled = singer.isNotBlank()
                ) {
                    onDismiss()
                    playerViewModel.goToArtist(
                        currentSong?.spotifyTrackId.orEmpty(),
                        singer
                    ) { route ->
                        navController.navigate(route)
                    }
                }
                PlayerMenuRow(
                    icon = Icons.Default.Tune,
                    label = "Speed, pitch & silence",
                    subtitle = "${String.format("%.2f", tuningSpeed)}x speed · ${String.format("%.2f", tuningPitch)}x pitch",
                    trailingArrow = true,
                ) { showPlaybackTuning = true }
                PlayerMenuRow(
                    icon = Icons.Default.Notifications,
                    label = "Sleep timer",
                    subtitle = if (minutesLeft > 0) "$minutesLeft min left" else null,
                    trailingArrow = true
                ) { showSleep = true }
            } else if (showPlaybackTuning) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        tint = Color.White,
                        modifier = Modifier
                            .size(24.dp)
                            .clickable { showPlaybackTuning = false },
                        contentDescription = "Back",
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        "Speed, pitch & silence",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        tuningSpeed = 1.0f
                        tuningPitch = 1.0f
                        tuningSkipSilence = false
                        com.music.spotui.data.preferences.setPlaybackSpeedPref(context, 1.0f)
                        com.music.spotui.data.preferences.setPlaybackPitchPref(context, 1.0f)
                        com.music.spotui.data.preferences.setSkipSilenceEnabled(context, false)
                        SongPlayer.refreshPlaybackTuning(context)
                    }) {
                        Text("Reset", color = Color(AppPalette.toArgb()), fontWeight = FontWeight.Bold)
                    }
                }
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Speed", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("${String.format("%.2f", tuningSpeed)}x", color = Color(AppPalette.toArgb()), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = tuningSpeed,
                        onValueChange = { tuningSpeed = (it * 20f).toInt() / 20f },
                        onValueChangeFinished = {
                            com.music.spotui.data.preferences.setPlaybackSpeedPref(context, tuningSpeed)
                            SongPlayer.refreshPlaybackTuning(context)
                        },
                        valueRange = 0.5f..2.0f,
                        colors = SliderDefaults.colors(activeTrackColor = Color(AppPalette.toArgb()), thumbColor = Color(AppPalette.toArgb())),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Pitch", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("${String.format("%.2f", tuningPitch)}x", color = Color(AppPalette.toArgb()), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = tuningPitch,
                        onValueChange = { tuningPitch = (it * 20f).toInt() / 20f },
                        onValueChangeFinished = {
                            com.music.spotui.data.preferences.setPlaybackPitchPref(context, tuningPitch)
                            SongPlayer.refreshPlaybackTuning(context)
                        },
                        valueRange = 0.75f..1.25f,
                        colors = SliderDefaults.colors(activeTrackColor = Color(AppPalette.toArgb()), thumbColor = Color(AppPalette.toArgb())),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Skip silence", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Switch(
                            checked = tuningSkipSilence,
                            onCheckedChange = { enabled ->
                                tuningSkipSilence = enabled
                                com.music.spotui.data.preferences.setSkipSilenceEnabled(context, enabled)
                                SongPlayer.refreshPlaybackTuning(context)
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(AppPalette.toArgb())),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        tint = Color.White,
                        modifier = Modifier
                            .size(24.dp)
                            .clickable { showSleep = false },
                        contentDescription = "Back",
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        "Sleep timer",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (remainingSeconds > 0) {
                        val minutes = remainingSeconds / 60
                        val seconds = remainingSeconds % 60
                        Text(
                            text = String.format("%02d:%02d", minutes, seconds),
                            color = Color(AppPalette.toArgb()),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 16.dp)
                        )
                    }
                }
                androidx.compose.material3.HorizontalDivider(color = Color(0xFF2A2A2A))
                val options = listOf(
                    "Off" to 0L,
                    "5 minutes" to 5L,
                    "15 minutes" to 15L,
                    "30 minutes" to 30L,
                    "45 minutes" to 45L,
                    "1 hour" to 60L
                )
                options.forEach { (label, minutesOption) ->
                    PlayerMenuRow(icon = Icons.Default.Notifications, label = label) {
                        SongPlayer.setSleepTimer(minutesOption * 60_000L)
                        onDismiss()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerAudioQuickSheet(
    navController: NavController,
    context: Context,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val appVolumePercent by SongPlayer.appVolumePercentFlow.collectAsState()
    var lastNonZeroVol by remember { mutableIntStateOf(if (appVolumePercent > 0) appVolumePercent else 80) }
    var spatialEnabled by remember { mutableStateOf(com.music.spotui.data.preferences.isEqSpatialEnabled(context)) }
    var spatialProfile by remember { mutableStateOf(com.music.spotui.data.preferences.getSpatialProfile(context)) }
    var spatialStrength by remember { mutableFloatStateOf(com.music.spotui.data.preferences.getSpatialStrength(context).toFloat()) }
    var elevationDepth by remember { mutableFloatStateOf(com.music.spotui.data.preferences.getSpatialElevationDepth(context)) }
    var advanced8dEnabled by remember { mutableStateOf(com.music.spotui.data.preferences.isSpatial8dEnabled(context)) }
    var advanced8dDepth by remember { mutableFloatStateOf(com.music.spotui.data.preferences.getSpatial8dIntensity(context)) }
    var crossfeedEnabled by remember { mutableStateOf(com.music.spotui.data.preferences.isHeadphoneCrossfeedEnabled(context)) }
    var telemetry by remember { mutableStateOf(SongPlayer.dspTelemetrySummary()) }

    LaunchedEffect(spatialEnabled, spatialProfile, advanced8dEnabled, advanced8dDepth, crossfeedEnabled) {
        while (true) {
            telemetry = SongPlayer.dspTelemetrySummary()
            delay(1000L)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF17171E),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("In-App Volume & 3D Spatial", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "SpotUI internal audio engine — never alters Android OS media volume",
                        color = Color(0xFFB3B8C4),
                        fontSize = 11.sp,
                    )
                }
                Text(
                    "$appVolumePercent%",
                    color = AppPalette,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(
                    onClick = {
                        if (appVolumePercent > 0) {
                            lastNonZeroVol = appVolumePercent
                            SongPlayer.setAppVolumePercent(context, 0)
                        } else {
                            SongPlayer.setAppVolumePercent(context, lastNonZeroVol.coerceIn(10, 100))
                        }
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (appVolumePercent == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (appVolumePercent == 0) "Unmute in-app audio" else "Mute in-app audio",
                        tint = if (appVolumePercent == 0) Color(0xFFFF8B94) else AppPalette,
                    )
                }
                TextButton(
                    onClick = {
                        val next = (appVolumePercent - 5).coerceIn(0, 100)
                        if (next > 0) lastNonZeroVol = next
                        SongPlayer.setAppVolumePercent(context, next)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("-5%", color = Color.White, fontWeight = FontWeight.Bold) }
                Slider(
                    value = appVolumePercent.toFloat(),
                    onValueChange = {
                        val pct = it.roundToInt().coerceIn(0, 100)
                        if (pct > 0) lastNonZeroVol = pct
                        SongPlayer.setAppVolumePercent(context, pct)
                        UiSoundEngine.playSliderTick(context, pct / 100f)
                    },
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(activeTrackColor = AppPalette, thumbColor = AppPalette),
                )
                TextButton(
                    onClick = {
                        val next = (appVolumePercent + 5).coerceIn(0, 100)
                        if (next > 0) lastNonZeroVol = next
                        SongPlayer.setAppVolumePercent(context, next)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("+5%", color = Color.White, fontWeight = FontWeight.Bold) }
            }

            HorizontalDivider(color = Color(0xFF282834))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("3D Spatial Soundstage", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Binaural HRTF + room acoustics over Bluetooth & wired headphones", color = Color.Gray, fontSize = 11.sp)
                }
                Switch(
                    checked = spatialEnabled,
                    onCheckedChange = {
                        spatialEnabled = it
                        UiSoundEngine.playToggleSound(context, it)
                        com.music.spotui.data.preferences.setEqSpatialEnabled(context, it)
                        SongPlayer.refreshAudioEffects(context)
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AppPalette),
                )
            }

            if (spatialEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    com.music.spotui.data.preferences.SpatialProfile.entries.forEach { profile ->
                        val selected = spatialProfile == profile
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (selected) AppPalette else Color.White.copy(alpha = 0.08f))
                                .clickable {
                                    spatialProfile = profile
                                    com.music.spotui.data.preferences.setSpatialProfile(context, profile)
                                    SongPlayer.refreshAudioEffects(context)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(profile.label, color = if (selected) Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Spatial Width", color = Color.White, fontSize = 13.sp)
                    Text("${(spatialStrength / 10f).roundToInt()}%", color = AppPalette, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = spatialStrength,
                    onValueChange = {
                        spatialStrength = it
                        com.music.spotui.data.preferences.setSpatialStrength(context, it.roundToInt())
                        SongPlayer.refreshAudioEffects(context)
                        UiSoundEngine.playSliderTick(context, it / 1000f)
                    },
                    valueRange = 0f..1000f,
                    modifier = Modifier.testTag("player_spatial_width_slider"),
                    colors = SliderDefaults.colors(activeTrackColor = AppPalette, thumbColor = AppPalette),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Pinna Elevation / All-Pass Depth", color = Color.White, fontSize = 13.sp)
                    Text("${(elevationDepth * 100f).roundToInt()}%", color = AppPalette, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = elevationDepth,
                    onValueChange = {
                        elevationDepth = it
                        com.music.spotui.data.preferences.setSpatialElevationDepth(context, it)
                        SongPlayer.refreshAudioEffects(context)
                        UiSoundEngine.playSliderTick(context, it)
                    },
                    valueRange = 0f..1f,
                    modifier = Modifier.testTag("player_spatial_elevation_slider"),
                    colors = SliderDefaults.colors(activeTrackColor = AppPalette, thumbColor = AppPalette),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Advanced 8D Holographic Audio", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Stationary multi-band out-of-head immersion — zero orbit rotation", color = Color.Gray, fontSize = 11.sp)
                    }
                    Switch(
                        checked = advanced8dEnabled,
                        onCheckedChange = {
                            advanced8dEnabled = it
                            UiSoundEngine.playToggleSound(context, it)
                            com.music.spotui.data.preferences.setSpatial8dEnabled(context, it)
                            SongPlayer.refreshAudioEffects(context)
                        },
                        modifier = Modifier.testTag("player_spatial_8d_switch"),
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AppPalette),
                    )
                }
                if (advanced8dEnabled) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("8D Immersion Depth", color = Color.White, fontSize = 13.sp)
                        Text("${(advanced8dDepth * 100f).roundToInt()}%", color = AppPalette, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = advanced8dDepth,
                        onValueChange = {
                            advanced8dDepth = it
                            com.music.spotui.data.preferences.setSpatial8dIntensity(context, it)
                            SongPlayer.refreshAudioEffects(context)
                            UiSoundEngine.playSliderTick(context, ((it - 0.25f) / 1.25f).coerceIn(0f, 1f))
                        },
                        valueRange = 0.25f..1.50f,
                        modifier = Modifier.testTag("player_spatial_8d_depth_slider"),
                        colors = SliderDefaults.colors(activeTrackColor = AppPalette, thumbColor = AppPalette),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Headphone HRTF Crossfeed", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Reduces in-head listening fatigue with subtle interaural blend", color = Color.Gray, fontSize = 11.sp)
                }
                Switch(
                    checked = crossfeedEnabled,
                    onCheckedChange = {
                        crossfeedEnabled = it
                        UiSoundEngine.playToggleSound(context, it)
                        com.music.spotui.data.preferences.setHeadphoneCrossfeedEnabled(context, it)
                        SongPlayer.refreshAudioEffects(context)
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AppPalette),
                )
            }

            Text(
                text = telemetry,
                color = Color(0xFF9FB0C7),
                fontSize = 10.sp,
            )

            Button(
                onClick = {
                    onDismiss()
                    navController.navigate(Routes.Settings.route)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF252632), contentColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open Full 7-Band EQ & Studio DSP", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun AlternativeStreamEditor(
    currentAlternative: com.music.spotui.data.preferences.AlternativeStream?,
    enabled: Boolean,
    onBack: () -> Unit,
    onUseYouTube: (String) -> Unit,
    onPickLocal: () -> Unit,
    onClear: () -> Unit,
    onOpenYouTubeSearch: () -> Unit,
) {
    val context = LocalContext.current
    var youtubeText by remember { mutableStateOf("") }
    val videoPreviewEnabled = com.music.spotui.data.preferences.isPlayerVideoPreviewEnabled(context)
    val currentSearchMode = remember(currentAlternative) {
        com.music.spotui.data.preferences.getAltStreamSearchMode(context)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("alt_stream_back_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    tint = Color.White,
                    contentDescription = "Back",
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                "Alternative stream",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(10.dp))
        if (currentAlternative != null && currentAlternative.isYouTube && videoPreviewEnabled) {
            val videoId = currentAlternative.value
            val thumbnailUrl = "https://img.youtube.com/vi/$videoId/mqdefault.jpg"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF282828))
                    .clickable {
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://www.youtube.com/watch?v=$videoId")
                        )
                        context.startActivity(intent)
                    }
                    .padding(10.dp),
            ) {
                GlideImage(
                    model = thumbnailUrl,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    contentScale = ContentScale.Crop,
                    contentDescription = "YouTube thumbnail",
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "YouTube alternative",
                        color = Color(AppPalette.toArgb()),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = videoId,
                        color = Color(0xFFB3B3B3),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    tint = Color(0xFFB3B3B3),
                    modifier = Modifier.size(18.dp),
                    contentDescription = "Open on YouTube",
                )
            }
        } else if (currentAlternative != null && currentAlternative.isYouTube) {
            Text(
                text = "Video preview is off. Enable Player video preview in Settings to show the YouTube thumbnail and quick-open action.",
                color = Color(0xFFB3B3B3),
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else if (currentAlternative != null && currentAlternative.isLocal) {
            Text(
                text = "Current: local file ${currentAlternative.label.ifBlank { currentAlternative.value }}",
                color = Color(AppPalette.toArgb()),
                fontSize = 13.sp,
                maxLines = 2,
            )
        } else {
            Text(
                text = "No alternative stream set",
                color = Color(0xFFB3B3B3),
                fontSize = 13.sp,
            )
        }
        Spacer(Modifier.height(16.dp))
        val detectedVideoId = remember(youtubeText) { SongPlayer.videoIdFromYouTubeLink(youtubeText) }
        val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        OutlinedTextField(
            value = youtubeText,
            onValueChange = { youtubeText = it },
            enabled = enabled,
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp),
            label = { Text("YouTube / YT Music link or video ID", color = Color(0xFFB3B3B3)) },
            placeholder = { Text("https://youtu.be/... or music.youtube.com/watch?v=...", color = Color(0xFF6B7280)) },
            trailingIcon = {
                TextButton(
                    enabled = enabled,
                    onClick = {
                        UiSoundEngine.playTapChime(context)
                        val clip = clipboardManager?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
                        if (clip.isNotBlank()) youtubeText = clip
                    },
                    modifier = Modifier.testTag("alt_stream_paste_button"),
                ) {
                    Text("Paste", color = AppPalette, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("alt_stream_youtube_input"),
        )
        if (youtubeText.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (detectedVideoId != null) {
                    "Exact video locked: $detectedVideoId · Will play directly"
                } else {
                    "Paste a full YouTube / YT Music URL or 11-character video ID"
                },
                color = if (detectedVideoId != null) Color(0xFF4ADE80) else Color(0xFFF59E0B),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                enabled = enabled && detectedVideoId != null,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("alt_stream_use_youtube_button"),
                onClick = {
                    UiSoundEngine.playTapChime(context)
                    onUseYouTube(youtubeText)
                }) {
                Text(
                    "Use YouTube",
                    color = if (enabled && detectedVideoId != null) AppPalette else Color.Gray,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        PlayerMenuRow(
            icon = Icons.Default.Search,
            label = "Search YouTube",
            subtitle = "Mode: ${currentSearchMode.shortLabel} · Choose Auto, Music, Video, or Both",
            enabled = enabled,
            trailingArrow = true,
        ) {
            onOpenYouTubeSearch()
        }
        PlayerMenuRow(
            icon = Icons.Default.Add,
            label = "Use local audio file",
            enabled = enabled,
        ) {
            onPickLocal()
        }
        PlayerMenuRow(
            icon = Icons.Default.CheckCircle,
            label = "Clear alternative stream",
            enabled = enabled && currentAlternative != null,
            iconTint = Color(0xFFE57373),
        ) {
            onClear()
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun YouTubeSearchView(
    viewModel: com.music.spotui.ui.viewmodel.AlternativeSearchViewModel,
    songTitle: String,
    songArtist: String,
    enabled: Boolean,
    onBack: () -> Unit,
    onUseVideoId: (String) -> Unit,
) {
    LaunchedEffect(songTitle, songArtist) {
        viewModel.initQuery(songTitle, songArtist)
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.stopPreview() }
    }

    BackHandler { viewModel.stopPreview(); onBack() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(
                onClick = { viewModel.stopPreview(); onBack() },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("alt_search_back_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    tint = Color.White,
                    contentDescription = "Back",
                )
            }
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Search YouTube",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = viewModel.statusNote ?: viewModel.searchMode.description,
                    color = Color(0xFFB3B3B3),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.music.spotui.data.preferences.AltStreamSearchMode.entries.forEach { mode ->
                val selected = viewModel.searchMode == mode
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.setMode(mode) },
                    enabled = enabled,
                    label = {
                        Text(
                            text = mode.shortLabel,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AppPalette.copy(alpha = 0.22f),
                        selectedLabelColor = AppPalette,
                        containerColor = Color(0xFF1E2028),
                        labelColor = Color(0xFFD0D5E0),
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = enabled,
                        selected = selected,
                        borderColor = Color(0xFF333642),
                        selectedBorderColor = AppPalette,
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("alt_search_mode_${mode.name.lowercase()}"),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = viewModel.searchQuery,
            onValueChange = { viewModel.updateQuery(it) },
            enabled = enabled,
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp),
            label = { Text("Search query", color = Color(0xFFB3B3B3)) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("alt_search_query_input"),
        )
        Spacer(Modifier.height(12.dp))

        when {
            viewModel.isSearching -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        color = AppPalette,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }

            viewModel.error != null -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = viewModel.error.orEmpty(),
                        color = Color(0xFFE57373),
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { viewModel.retrySearch() },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("alt_search_retry_button"),
                    ) {
                        Text("Retry", color = AppPalette, fontWeight = FontWeight.Bold)
                    }
                }
            }

            viewModel.searchResults.isEmpty() && viewModel.searchQuery.isNotBlank() -> {
                Text(
                    text = "No results found in ${viewModel.searchMode.shortLabel} mode",
                    color = Color(0xFFB3B3B3),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            else -> {
                androidx.compose.foundation.lazy.LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                ) {
                    items(
                        count = viewModel.searchResults.size,
                        key = { viewModel.searchResults[it].id },
                    ) { index ->
                        val song = viewModel.searchResults[index]
                        YouTubeSearchResultRow(
                            song = song,
                            isPreviewing = viewModel.previewingVideoId == song.id,
                            isResolving = viewModel.previewingVideoId == song.id && viewModel.isResolvingPreview,
                            enabled = enabled,
                            onPreview = { viewModel.preview(song) },
                            onSelect = {
                                viewModel.stopPreview()
                                onUseVideoId(song.id)
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun YouTubeSearchResultRow(
    song: com.metrolist.innertube.models.SongItem,
    isPreviewing: Boolean,
    isResolving: Boolean = false,
    enabled: Boolean,
    onPreview: () -> Unit,
    onSelect: () -> Unit,
) {
    val durationText = song.duration?.let { dur ->
        val min = dur / 60
        val sec = dur % 60
        "%d:%02d".format(min, sec)
    }.orEmpty()
    val isExplicit = com.music.spotui.util.ExplicitContentDetector.detectExplicit(
        apiExplicit = song.explicit,
        title = song.title,
        album = song.album?.name,
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        GlideImage(
            model = song.thumbnail,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(6.dp)),
            contentScale = ContentScale.Crop,
            contentDescription = song.title,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isExplicit) {
                    com.music.spotui.ui.components.ExplicitBadge(size = 9.sp)
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = song.title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val badgeBg = if (song.isVideoSong) Color(0xFF2B3A4D) else Color(0xFF1F3829)
                val badgeFg = if (song.isVideoSong) Color(0xFF8AB4F8) else Color(0xFF1ED760)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(badgeBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = if (song.isVideoSong) "Video" else "Music",
                        color = badgeFg,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = song.artists.joinToString(", ") { it.name },
                    color = Color(0xFFB3B3B3),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (durationText.isNotBlank()) {
                    Text(
                        text = "· $durationText",
                        color = Color(0xFFB3B3B3),
                        fontSize = 12.sp,
                    )
                }
            }
        }
        Spacer(Modifier.width(2.dp))
        val ytContext = LocalContext.current
        val ytLikedRev by com.music.spotui.data.preferences.LocalLikedSongsStore.likedRevision.collectAsState()
        val ytSongModel = remember(song.id) {
            val isVid = song.isVideoSong
            com.music.spotui.data.entity.SongsModel(
                id = ("yt:" + song.id).hashCode() and 0x7fffffff,
                title = song.title.take(128),
                album = song.album?.name.orEmpty(),
                singer = song.artists.joinToString(", ") { it.name }.ifBlank { "YouTube" },
                coverUri = song.thumbnail,
                url = "https://music.youtube.com/watch?v=${song.id}",
                explicit = isExplicit,
                durationMs = (song.duration ?: 0) * 1000,
                mediaType = if (isVid) "video" else "track",
                isVideo = isVid,
            )
        }
        var ytLiked by remember(song.id, ytLikedRev) {
            mutableStateOf(com.music.spotui.data.preferences.LocalLikedSongsStore.isSongLiked(ytContext, ytSongModel))
        }
        IconButton(
            onClick = {
                val next = !ytLiked
                UiSoundEngine.playToggleSound(ytContext, next)
                if (next) com.music.spotui.data.preferences.LocalLikedSongsStore.addLikedSong(ytContext, ytSongModel)
                else com.music.spotui.data.preferences.LocalLikedSongsStore.removeLikedSong(ytContext, ytSongModel)
                ytLiked = next
                Toast.makeText(
                    ytContext,
                    if (next) "Saved '${song.title}' to Liked Songs" else "Removed from Liked Songs",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            modifier = Modifier
                .size(48.dp)
                .testTag("alt_search_like_${song.id}"),
        ) {
            Icon(
                imageVector = if (ytLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                tint = if (ytLiked) AppPalette else Color(0xFFB3B3B3),
                contentDescription = if (ytLiked) "Remove ${song.title} from Liked Songs" else "Save ${song.title} to Liked Songs",
            )
        }
        if (isResolving) {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.CircularProgressIndicator(
                    color = AppPalette,
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                )
            }
        } else {
            IconButton(
                onClick = onPreview,
                enabled = enabled,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("alt_search_preview_${song.id}"),
            ) {
                Icon(
                    imageVector = if (isPreviewing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    tint = if (isPreviewing) AppPalette else Color(0xFFB3B3B3),
                    contentDescription = if (isPreviewing) "Pause preview" else "Preview stream",
                )
            }
        }
        IconButton(
            onClick = onSelect,
            enabled = enabled,
            modifier = Modifier
                .size(48.dp)
                .testTag("alt_search_select_${song.id}"),
        ) {
            Icon(
                imageVector = Icons.Default.Check,
                tint = Color(0xFFD0D5E0),
                contentDescription = "Use this stream",
            )
        }
    }
}

@Composable
fun PlayerMenuRow(
    icon: ImageVector,
    label: String,
    subtitle: String? = null,
    iconTint: Color = Color.White,
    enabled: Boolean = true,
    trailingArrow: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Icon(
            imageVector = icon,
            tint = if (enabled) iconTint else Color.Gray,
            modifier = Modifier.size(22.dp),
            contentDescription = null
        )
        Spacer(modifier = Modifier.width(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = if (enabled) Color.White else Color.Gray,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = Color.Gray,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
        if (trailingArrow) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                tint = Color.Gray,
                modifier = Modifier.size(20.dp),
                contentDescription = null
            )
        }
    }
}

/**
 * Plays a Spotify Canvas clip: a short, muted, looping video filling the
 * now-playing background. Uses a dedicated ExoPlayer (separate from the audio
 * engine) released when the composable leaves. Falls back to nothing if the URL fails.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun CanvasVideo(url: String, modifier: Modifier = Modifier, onError: (() -> Unit)? = null) {
    val context = LocalContext.current
    val exo = remember(url) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(url))
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
            volume = 0f
            playWhenReady = true
            prepare()
        }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(url, lifecycleOwner) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                onError?.invoke()
            }
        }
        val lifecycleObserver = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE,
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    exo.playWhenReady = false
                    exo.pause()
                }
                androidx.lifecycle.Lifecycle.Event.ON_START,
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    exo.playWhenReady = true
                    exo.play()
                }
                else -> Unit
            }
        }
        exo.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            exo.removeListener(listener)
            exo.release()
        }
    }
    androidx.compose.ui.viewinterop.AndroidView(
        modifier = modifier,
        factory = { ctx ->
            androidx.media3.ui.PlayerView(ctx).apply {
                player = exo
                // Strip ALL chrome: no controller, no buffering spinner, and no
                // artwork/placeholder icon (that "play icon" overlay) — just video.
                useController = false
                controllerAutoShow = false
                setShowBuffering(androidx.media3.ui.PlayerView.SHOW_BUFFERING_NEVER)
                setArtworkDisplayMode(androidx.media3.ui.PlayerView.ARTWORK_DISPLAY_MODE_OFF)
                setDefaultArtwork(null)
                hideController()
                resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        },
    )
}
