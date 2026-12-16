package com.music.spotui.echo.flow

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.getListeningHistory
import com.music.spotui.data.preferences.getDownloadedSongs
import com.music.spotui.data.preferences.LocalLikedSongsStore
import com.music.spotui.data.preferences.getLikedSongIds
import com.music.spotui.di.SongPlayer
import com.music.spotui.echo.audio.BestPartDetector
import com.music.spotui.echo.audio.EchoLyricsAggregator
import com.music.spotui.echo.taste.LocalTasteEngine
import com.music.spotui.echo.theme.EchoHaptics
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.engine.LrcParser
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Echo Music Flow — Full-screen vertical swipe discovery reel with:
 * - Translucent play icon visible ONLY when paused, hidden while playing (Echo bug fix #9)
 * - Synchronized lyrics following playback + paused seeks + smooth slide/fade transitions (Echo bug fix #10)
 * - Auto-scrolling marquee for long song titles & artist names (Echo bug fix #11)
 * - Best Part chorus jump pill, Not Interested exclusion, Restore Previous Queue, and Offline fallback.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun MusicFlowScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playerViewModel: PlayerViewModel = hiltViewModel()
    val isPlaying by playerViewModel.currentSongPlayingState

    var savedPreviousQueue by remember { mutableStateOf(playerViewModel.queue.value) }
    var feed by remember { mutableStateOf<List<SongsModel>>(emptyList()) }
    var showLyricsOverlay by remember { mutableStateOf(true) }
    var likedIds by remember { mutableStateOf(getLikedSongIds(context)) }

    LaunchedEffect(Unit) {
        val tastePool = LocalTasteEngine.generateTasteMix(context, "For You", limit = 40)
        val offlineFallback = getDownloadedSongs(context)
        val historyFallback = getListeningHistory(context).map { entry ->
            SongsModel(
                id = entry.songId,
                title = entry.title,
                album = entry.album,
                singer = entry.singer,
                coverUri = entry.image,
                url = entry.url,
            )
        }
        feed = (tastePool + historyFallback + offlineFallback + playerViewModel.queue.value)
            .distinctBy { it.title.lowercase() + "|" + it.singer.lowercase() }
    }

    if (feed.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xFF06080E)).statusBarsPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Music Flow", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                Text("Play or download a few tracks to launch your endless swipe feed.", color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
                Surface(onClick = onBack, shape = CircleShape, color = Color.White.copy(alpha = 0.14f)) {
                    Text("Go Back", color = Color.White, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                }
            }
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { feed.size })

    LaunchedEffect(pagerState.currentPage, feed) {
        val song = feed.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        EchoHaptics.pulse(context, 12L)
        playerViewModel.updateQueue(feed)
        playerViewModel.updateSongState(song.coverUri, song.title, song.singer, true, song.id, pagerState.currentPage, song.album)
        SongPlayer.playSong(song.url, context, "song/${song.id}")
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().testTag("music_flow_pager"),
        ) { page ->
            val song = feed[page]
            val isCurrentPage = page == pagerState.currentPage
            val isLiked = song.id in likedIds || LocalLikedSongsStore.isSongLiked(context, song)

            var syncedLines by remember(song.id) { mutableStateOf<List<Pair<Long, String>>>(emptyList()) }
            var currentPositionMs by remember(song.id) { mutableLongStateOf(0L) }

            LaunchedEffect(song.id, isCurrentPage) {
                if (!isCurrentPage) return@LaunchedEffect
                val resolved = EchoLyricsAggregator.fetchWithTimeouts(
                    videoId = null,
                    title = song.title,
                    artist = song.singer,
                    album = song.album,
                    durationSeconds = (song.durationMs / 1000).takeIf { it > 0 } ?: -1,
                )
                if (resolved != null) {
                    val parsed = LrcParser.parseLrc(resolved.text)
                    syncedLines = parsed.map { it.timeMs to it.text }
                }
                while (isCurrentPage) {
                    currentPositionMs = SongPlayer.getCurrentPosition().coerceAtLeast(0L)
                    delay(250L)
                }
            }

            val activeLyricLine = remember(syncedLines, currentPositionMs) {
                if (syncedLines.isEmpty()) ""
                else syncedLines.lastOrNull { it.first <= currentPositionMs }?.second.orEmpty()
            }
            val bestPart = remember(song.id) {
                BestPartDetector.estimateBestPart(song.spotifyTrackId.ifBlank { song.title }, song.durationMs.toLong().coerceAtLeast(180_000L))
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable {
                        if (SongPlayer.isPlaying()) {
                            playerViewModel.setPlaying(false)
                        } else {
                            playerViewModel.setPlaying(true)
                        }
                    },
            ) {
                if (song.coverUri.isNotBlank()) {
                    GlideImage(
                        model = song.coverUri,
                        contentDescription = song.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.55f),
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Black.copy(alpha = 0.88f),
                                ),
                            ),
                        ),
                )

                // Translucent Play icon shown ONLY when paused (Echo bug fix #9)
                if (isCurrentPage && !isPlaying) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(84.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.52f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "Resume Playback",
                            tint = Color.White,
                            modifier = Modifier.size(48.dp),
                        )
                    }
                }

                // Bottom info, synced lyrics, Best Part pill, and right-side actions
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (showLyricsOverlay && activeLyricLine.isNotBlank()) {
                        AnimatedContent(
                            targetState = activeLyricLine,
                            transitionSpec = {
                                (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut())
                            },
                            label = "flow_lyrics_line",
                        ) { line ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = Color.Black.copy(alpha = 0.52f),
                            ) {
                                Text(
                                    text = line,
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                            Surface(
                                onClick = { SongPlayer.seekTo(bestPart.peakMs) },
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.16f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(14.dp))
                                    Text(bestPart.label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            // Auto-scrolling marquee for long song titles & artists (Echo bug fix #11)
                            Text(
                                text = song.title,
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().basicMarquee(),
                            )
                            Text(
                                text = song.singer,
                                color = Color.White.copy(alpha = 0.80f),
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().basicMarquee(),
                            )
                        }

                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            IconButton(
                                onClick = {
                                    if (isLiked) {
                                        LocalLikedSongsStore.removeLikedSong(context, song)
                                    } else {
                                        LocalLikedSongsStore.addLikedSong(context, song)
                                    }
                                    likedIds = getLikedSongIds(context)
                                    EchoHaptics.pulse(context)
                                },
                                modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                            ) {
                                Icon(
                                    if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Like Song",
                                    tint = if (isLiked) Color(0xFFFF3B5C) else Color.White,
                                )
                            }
                            IconButton(
                                onClick = { showLyricsOverlay = !showLyricsOverlay },
                                modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                            ) {
                                Icon(
                                    Icons.Rounded.Lyrics,
                                    contentDescription = "Toggle Lyrics",
                                    tint = if (showLyricsOverlay) Color(0xFF38BDF8) else Color.White,
                                )
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        LocalTasteEngine.excludeSong(context, song, "NOT_INTERESTED")
                                        Toast.makeText(context, "Hidden from future recommendations", Toast.LENGTH_SHORT).show()
                                        if (pagerState.currentPage + 1 < feed.size) {
                                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                        }
                                    }
                                },
                                modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                            ) {
                                Icon(Icons.Rounded.ThumbDown, contentDescription = "Not Interested", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }

        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("music_flow_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            NothingStatusPill(label = "MUSIC FLOW", active = true)
            IconButton(
                onClick = {
                    if (savedPreviousQueue.isNotEmpty()) {
                        playerViewModel.updateQueue(savedPreviousQueue)
                        Toast.makeText(context, "Restored previous queue (${savedPreviousQueue.size} songs)", Toast.LENGTH_SHORT).show()
                    }
                    onBack()
                },
                modifier = Modifier.testTag("music_flow_restore_queue"),
            ) {
                Icon(Icons.Rounded.Restore, contentDescription = "Restore Previous Queue", tint = Color.White)
            }
        }
    }
}
