package com.music.spotui.echo.wrapped

import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.echo.theme.NothingDottedDivider
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.echo.theme.NothingTokens

@Composable
fun WrappedBannerCard(onOpenWrapped: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onOpenWrapped,
        modifier = modifier.fillMaxWidth().testTag("home_wrapped_banner"),
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFFD71921), Color(0xFF7C3AED), Color(0xFF0EA5E9)),
                    ),
                )
                .padding(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("ECHO WRAPPED", fontFamily = NothingTokens.DotMatrixFont, fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
                    Text("Your Year in Sound is Ready", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = Color.White)
                    Text("18 interactive slides • Listening Age • Receipts • Trading Cards", fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
                }
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp))
            }
        }
    }
}

/**
 * Complete 18-slide vertical-swipe Echo Wrapped story experience.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun EchoWrappedScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var stats by remember { mutableStateOf<WrappedStats?>(null) }
    var guessedAge by remember { mutableFloatStateOf(25f) }
    var revealedAge by remember { mutableStateOf(false) }
    var albumFlipped by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val built = WrappedAnalytics.build(context)
        stats = built
        WrappedHistoryStore.saveCompleted(context, built.year, built.listeningAge)
    }

    val data = stats
    if (data == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = NothingTokens.Red)
        }
        return
    }

    val totalSlides = 18
    val pagerState = rememberPagerState(pageCount = { totalSlides })

    val shareWrapped: () -> Unit = {
        val summary = buildString {
            appendLine("My Echo Wrapped ${data.year}")
            appendLine("Minutes Listened: ${data.totalMinutes}")
            appendLine("Sound Status: ${data.soundStatus.title}")
            appendLine("Listening Age: ${data.listeningAge}")
            appendLine("Top Genre: ${data.topGenres.firstOrNull()?.genre ?: "Pop"}")
            appendLine("Top Artist: ${data.topArtists.firstOrNull()?.name ?: "—"}")
            appendLine("Top Song: ${data.topSongs.firstOrNull()?.title ?: "—"}")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, summary)
        }
        context.startActivity(Intent.createChooser(intent, "Share Echo Wrapped"))
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().testTag("wrapped_vertical_pager"),
        ) { slideIndex ->
            val palette = slideGradient(slideIndex)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(palette))
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 56.dp),
                contentAlignment = Alignment.Center,
            ) {
                when (slideIndex) {
                    0 -> WrappedHeroSlide(
                        kicker = "ECHO WRAPPED ${data.year}",
                        headline = "Ready to hear your year back?",
                        body = "Swipe up through 18 bespoke cards built purely from your local listening history.",
                    )
                    1 -> WrappedHeroSlide(
                        kicker = "TOTAL TIME IN SOUND",
                        headline = "${data.totalMinutes} minutes",
                        body = "Across ${data.totalTracksPlayed} plays and ${data.uniqueArtistsCount} distinct artists.",
                    )
                    2 -> WrappedHeroSlide(
                        kicker = "YOUR CIRCADIAN RHYTHM",
                        headline = data.circadianLabel,
                        body = "Your ears come alive around ${"%02d:00".format(data.peakHourOfDay)}.",
                    )
                    3 -> WrappedHeroSlide(
                        kicker = "SOUND STATUS",
                        headline = data.soundStatus.title,
                        body = data.soundStatus.description,
                        pill = data.soundStatus.badge,
                    )
                    4 -> {
                        // Interactive Guess-Your-Listening-Age slide
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            NothingStatusPill(label = "GUESS YOUR LISTENING AGE", active = true)
                            Text(
                                text = if (revealedAge) "${data.listeningAge} years old" else "${guessedAge.toInt()}?",
                                fontFamily = NothingTokens.DotMatrixFont,
                                fontSize = 54.sp,
                                color = Color.White,
                            )
                            if (!revealedAge) {
                                Slider(
                                    value = guessedAge,
                                    onValueChange = { guessedAge = it },
                                    valueRange = 16f..65f,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                NothingPillButton(
                                    text = "Lock Guess & Reveal",
                                    onClick = { revealedAge = true },
                                    modifier = Modifier.testTag("wrapped_reveal_age_btn"),
                                )
                            } else {
                                val diff = kotlin.math.abs(guessedAge.toInt() - data.listeningAge)
                                Text(
                                    text = if (diff <= 3) "Bullseye! You were within $diff years." else "You guessed ${guessedAge.toInt()} — your taste spans eras!",
                                    color = Color.White.copy(alpha = 0.85f),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    5 -> {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
                            NothingStatusPill(label = "TOP 5 GENRES", active = true)
                            data.topGenres.forEachIndexed { idx, g ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${idx + 1}. ${g.genre}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                        Text("${g.sharePercent}%", color = Color.White, fontFamily = NothingTokens.JetBrainsMonoFont)
                                    }
                                    LinearProgressIndicator(
                                        progress = { g.sharePercent / 100f },
                                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                                        color = Color.White,
                                        trackColor = Color.White.copy(alpha = 0.2f),
                                    )
                                }
                            }
                        }
                    }
                    6 -> {
                        val topSong = data.topSongs.firstOrNull()
                        WrappedHeroSlide(
                            kicker = "YOUR #1 ANTHEM",
                            headline = topSong?.title ?: "Your Top Track",
                            body = "${topSong?.artist ?: "Artist"} • Played ${topSong?.playCount ?: 1} times",
                            coverUrl = topSong?.thumbnailUrl,
                        )
                    }
                    7 -> {
                        // Top 3 Song Journeys
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            NothingStatusPill(label = "TOP 3 SONG JOURNEYS", active = true)
                            data.topSongs.take(3).forEachIndexed { idx, s ->
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = Color.White.copy(alpha = 0.14f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("#${idx + 1} ${s.title}", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(s.artist, color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp)
                                        }
                                        Text("${s.playCount}x", color = Color.White, fontFamily = NothingTokens.DotMatrixFont, fontSize = 20.sp)
                                    }
                                }
                            }
                        }
                    }
                    8 -> {
                        // Top 5 Songs Countdown
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            NothingStatusPill(label = "TOP SONGS COUNTDOWN", active = true)
                            data.topSongs.take(5).forEachIndexed { idx, s ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${idx + 1}. ${s.title} — ${s.artist}", color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("${s.playCount}", color = Color.White, fontFamily = NothingTokens.JetBrainsMonoFont)
                                }
                            }
                        }
                    }
                    9 -> {
                        // Flippable Top Album Crate
                        val rot by animateFloatAsState(if (albumFlipped) 180f else 0f, label = "album_flip")
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            NothingStatusPill(label = "TOP ALBUM CRATE • TAP TO FLIP", active = true)
                            Surface(
                                modifier = Modifier
                                    .size(250.dp)
                                    .graphicsLayer { rotationY = rot; cameraDistance = 12f * density }
                                    .clickable { albumFlipped = !albumFlipped },
                                shape = RoundedCornerShape(24.dp),
                                color = Color.Black.copy(alpha = 0.55f),
                                border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.35f)),
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    if (rot <= 90f) {
                                        if (!data.topAlbumCoverUrl.isNullOrBlank()) {
                                            GlideImage(model = data.topAlbumCoverUrl, contentDescription = data.topAlbumTitle, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        } else {
                                            Text(data.topAlbumTitle, color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(20.dp))
                                        }
                                    } else {
                                        Column(
                                            modifier = Modifier.graphicsLayer { rotationY = 180f }.padding(20.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(Icons.Rounded.Flip, contentDescription = null, tint = Color.White)
                                            Text(data.topAlbumTitle, color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                                            Text(data.topAlbumArtist, color = Color.White.copy(alpha = 0.8f))
                                            Text("Most replayed album crate of ${data.year}", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, textAlign = TextAlign.Center)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    10 -> WrappedHeroSlide(
                        kicker = "SIGNATURE PLAYLIST",
                        headline = data.topPlaylistName,
                        body = "${data.topPlaylistCount} curated tracks in heavy rotation.",
                    )
                    11 -> WrappedHeroSlide(
                        kicker = "PODCASTS & SPOKEN WORD",
                        headline = "${data.podcastMinutes} minutes",
                        body = if (data.podcastEpisodesCount > 0) "Across ${data.podcastEpisodesCount} episodes in your queue." else "Explore Echo Podcasts anytime for speed-tuned listening.",
                    )
                    12 -> {
                        val topArtist = data.topArtists.firstOrNull()
                        WrappedHeroSlide(
                            kicker = "YOUR #1 ARTIST",
                            headline = topArtist?.name ?: "Your Top Artist",
                            body = "${topArtist?.minutesListened ?: 0} minutes • Signature track: ${topArtist?.topSongTitle ?: "—"}",
                            coverUrl = topArtist?.coverUrl,
                        )
                    }
                    13 -> {
                        // Artist Trading Card
                        val topArtist = data.topArtists.firstOrNull()
                        Surface(
                            shape = RoundedCornerShape(26.dp),
                            color = Color(0xFF0E1118),
                            border = BorderStroke(2.dp, Color(0xFFF59E0B)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("TRADING CARD • FOIL EDITION", fontFamily = NothingTokens.JetBrainsMonoFont, fontSize = 11.sp, color = Color(0xFFF59E0B))
                                    Text("SSR", fontFamily = NothingTokens.DotMatrixFont, fontSize = 16.sp, color = Color(0xFFF59E0B))
                                }
                                Text(topArtist?.name ?: "Headliner", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                                NothingDottedDivider(color = Color.White.copy(alpha = 0.25f))
                                Text("PLAYS: ${topArtist?.playCount ?: 0}  •  MINUTES: ${topArtist?.minutesListened ?: 0}", fontFamily = NothingTokens.JetBrainsMonoFont, color = Color.White)
                                Text("TOP TRACK: ${topArtist?.topSongTitle ?: "—"}", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                            }
                        }
                    }
                    14 -> WrappedHeroSlide(
                        kicker = "YOUR SOUND CITY",
                        headline = data.listeningPlace,
                        body = "Where your sonic aura feels most at home.",
                    )
                    15 -> WrappedHeroSlide(
                        kicker = "YOUR YEAR AS A BOOK",
                        headline = data.yearBookTitle,
                        body = data.yearBookChapter,
                    )
                    16 -> {
                        // Thermal-paper Listening Receipt
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFF7F5EF),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "ECHO MUSIC RECEIPT • ${data.year}",
                                    fontFamily = NothingTokens.JetBrainsMonoFont,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                NothingDottedDivider(color = Color.Black.copy(alpha = 0.35f))
                                data.receipts.forEach { r ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(r.label, fontFamily = NothingTokens.JetBrainsMonoFont, fontSize = 12.sp, color = Color.Black)
                                        Text(r.metric, fontFamily = NothingTokens.JetBrainsMonoFont, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                                    }
                                }
                                NothingDottedDivider(color = Color.Black.copy(alpha = 0.35f))
                                Text(
                                    "THANK YOU FOR LISTENING IN HI-RES",
                                    fontFamily = NothingTokens.JetBrainsMonoFont,
                                    fontSize = 11.sp,
                                    color = Color.DarkGray,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    else -> {
                        // Slide 18: Thank You & Share
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            NothingStatusPill(label = "THANK YOU • ${data.year}", active = true)
                            Text("Keep the music moving.", fontFamily = NothingTokens.DotMatrixFont, fontSize = 36.sp, color = Color.White, textAlign = TextAlign.Center)
                            Text("Share your Echo Wrapped card with friends.", color = Color.White.copy(alpha = 0.85f), textAlign = TextAlign.Center)
                            NothingPillButton(
                                text = "Share Wrapped Summary",
                                icon = Icons.Rounded.Share,
                                onClick = shareWrapped,
                                modifier = Modifier.testTag("wrapped_share_btn"),
                            )
                        }
                    }
                }
            }
        }

        // Slide progress bar + close button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            LinearProgressIndicator(
                progress = { (pagerState.currentPage + 1).toFloat() / totalSlides },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.25f),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${pagerState.currentPage + 1} / $totalSlides",
                    fontFamily = NothingTokens.JetBrainsMonoFont,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.85f),
                )
                IconButton(onClick = onClose, modifier = Modifier.testTag("wrapped_close_btn")) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Wrapped", tint = Color.White)
                }
            }
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun WrappedHeroSlide(
    kicker: String,
    headline: String,
    body: String,
    pill: String? = null,
    coverUrl: String? = null,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        NothingStatusPill(label = pill ?: kicker, active = true)
        if (!coverUrl.isNullOrBlank()) {
            GlideImage(
                model = coverUrl,
                contentDescription = headline,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(188.dp).clip(RoundedCornerShape(24.dp)),
            )
        }
        Text(
            text = headline,
            fontFamily = NothingTokens.DotMatrixFont,
            fontSize = 36.sp,
            lineHeight = 42.sp,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Text(
            text = body,
            fontSize = 16.sp,
            color = Color.White.copy(alpha = 0.86f),
            textAlign = TextAlign.Center,
        )
    }
}

private fun slideGradient(index: Int): List<Color> = when (index % 6) {
    0 -> listOf(Color(0xFF0F172A), Color(0xFFD71921))
    1 -> listOf(Color(0xFF1E1B4B), Color(0xFF7C3AED))
    2 -> listOf(Color(0xFF064E3B), Color(0xFF0EA5E9))
    3 -> listOf(Color(0xFF450A0A), Color(0xFFF59E0B))
    4 -> listOf(Color(0xFF1F2937), Color(0xFFEC4899))
    else -> listOf(Color(0xFF000000), Color(0xFF1D4ED8))
}
