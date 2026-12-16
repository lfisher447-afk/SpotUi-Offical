package com.music.spotui.echo.wrapped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingTokens

@Composable
fun ExpressiveBarChart(
    values: List<Int>,
    modifier: Modifier = Modifier,
) {
    val barColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier = modifier.fillMaxWidth().height(132.dp)) {
        if (values.isEmpty()) return@Canvas
        val maxVal = (values.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (values.size - 1)) / values.size).coerceAtLeast(2f)
        values.forEachIndexed { idx, v ->
            val x = idx * (barWidth + gap)
            val h = (v / maxVal) * size.height * 0.9f
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(x, 0f),
                size = Size(barWidth, size.height),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
            if (h > 1f) {
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(x, size.height - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListeningSummaryScreen(
    onBack: () -> Unit,
    onOpenWrapped: () -> Unit,
) {
    val context = LocalContext.current
    var stats by remember { mutableStateOf<WrappedStats?>(null) }

    LaunchedEffect(Unit) {
        stats = WrappedAnalytics.build(context)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Listening Stats & Insights") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("listening_summary_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        val data = stats
        if (data == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item { WrappedBannerCard(onOpenWrapped = onOpenWrapped) }

                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Minutes", "${data.totalMinutes}", Modifier.weight(1f))
                        StatTile("Plays", "${data.totalTracksPlayed}", Modifier.weight(1f))
                        StatTile("Artists", "${data.uniqueArtistsCount}", Modifier.weight(1f))
                    }
                }

                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("24-HOUR LISTENING ACTIVITY", fontFamily = NothingTokens.DotMatrixFont, fontSize = 13.sp)
                            Text(data.circadianLabel, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            ExpressiveBarChart(values = data.hourlyDistribution)
                        }
                    }
                }

                item {
                    Text("Top Tracks (Null-Safe Stats)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }

                itemsIndexed(data.topSongs) { idx, song ->
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("#${idx + 1}  ${song.title}", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.artist, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                            Text("${song.playCount} plays", fontFamily = NothingTokens.JetBrainsMonoFont, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                item {
                    Spacer(Modifier.height(8.dp))
                    NothingPillButton(
                        text = "Launch 18-Slide Echo Wrapped",
                        onClick = onOpenWrapped,
                        modifier = Modifier.fillMaxWidth().testTag("summary_launch_wrapped_btn"),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    NothingCard(modifier = modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(value, fontFamily = NothingTokens.DotMatrixFont, fontSize = 24.sp, color = MaterialTheme.colorScheme.primary)
            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
