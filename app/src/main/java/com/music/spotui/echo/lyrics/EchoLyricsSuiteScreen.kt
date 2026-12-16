package com.music.spotui.echo.lyrics

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.music.echo.lyrics.EchoLyricsOrchestrator
import com.music.echo.lyrics.LyricsFetchResult
import com.music.spotui.echo.settings.EchoFeaturePreferences
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingSectionHeader
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.echo.theme.NothingSwitch
import com.music.spotui.echo.theme.NothingTokens
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class EchoLyricsAnimationStyle(val label: String) {
    APPLE_WORD_GLOW("Apple Word Sync"),
    NOTHING_MATRIX("Nothing Dot-Line"),
    SLIDE_FADE("Smooth Slide & Fade"),
    MINIMAL_CENTER("Minimal Center"),
}

object EchoLyricsOffsetStore {
    private const val PREF = "echo_lyrics_offsets"
    fun getOffsetMs(context: Context, trackKey: String): Long =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getLong(trackKey, 0L)

    fun setOffsetMs(context: Context, trackKey: String, offsetMs: Long) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putLong(trackKey, offsetMs).apply()
    }
}

/**
 * Echo Lyrics Style & Multi-Provider Orchestrator Screen (Feature #15 + Bug Fix #12).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoLyricsSuiteScreen(
    onBack: () -> Unit,
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curTitle = playerViewModel.currentSongTitle.value.ifBlank { "Blinding Lights" }
    val curArtist = playerViewModel.currentSongSinger.value.ifBlank { "The Weeknd" }
    val trackKey = remember(curTitle, curArtist) { "${curTitle.lowercase()}|${curArtist.lowercase()}" }

    var titleInput by remember(curTitle) { mutableStateOf(curTitle) }
    var artistInput by remember(curArtist) { mutableStateOf(curArtist) }
    var selectedStyle by remember {
        mutableStateOf(
            runCatching {
                EchoLyricsAnimationStyle.valueOf(
                    EchoFeaturePreferences.getString(context, "lyrics_anim_style", EchoLyricsAnimationStyle.APPLE_WORD_GLOW.name),
                )
            }.getOrDefault(EchoLyricsAnimationStyle.APPLE_WORD_GLOW),
        )
    }
    var wordSyncEnabled by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "lyrics_word_sync", true)) }
    var autoTranslate by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "lyrics_auto_translate", false)) }
    var timeoutSec by remember { mutableFloatStateOf(EchoFeaturePreferences.getInt(context, "lyrics_timeout_sec", 6).toFloat()) }
    var offsetMs by remember(trackKey) { mutableFloatStateOf(EchoLyricsOffsetStore.getOffsetMs(context, trackKey).toFloat()) }

    var fetchResult by remember { mutableStateOf<LyricsFetchResult?>(null) }
    var translatedSample by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Lyrics Style & Orchestrator", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("echo_lyrics_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { NothingSectionHeader("LYRICS STYLE & SYNC BEHAVIOR") }
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Animation Preset", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            EchoLyricsAnimationStyle.entries.take(2).forEach { style ->
                                FilterChip(
                                    selected = selectedStyle == style,
                                    onClick = {
                                        selectedStyle = style
                                        EchoFeaturePreferences.setString(context, "lyrics_anim_style", style.name)
                                    },
                                    label = { Text(style.label) },
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            EchoLyricsAnimationStyle.entries.drop(2).forEach { style ->
                                FilterChip(
                                    selected = selectedStyle == style,
                                    onClick = {
                                        selectedStyle = style
                                        EchoFeaturePreferences.setString(context, "lyrics_anim_style", style.name)
                                    },
                                    label = { Text(style.label) },
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Word-by-Word Syllable Sync", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                Text("Use YouLyPlus syllable timings when available", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            NothingSwitch(checked = wordSyncEnabled, onCheckedChange = {
                                wordSyncEnabled = it; EchoFeaturePreferences.setBool(context, "lyrics_word_sync", it)
                            })
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Lyric Line Translation", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                Text("Show translated subtitle below non-English lines", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            NothingSwitch(checked = autoTranslate, onCheckedChange = {
                                autoTranslate = it; EchoFeaturePreferences.setBool(context, "lyrics_auto_translate", it)
                            })
                        }

                        Text("Stalled-Provider Failover Timeout: ${timeoutSec.roundToInt()}s", style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = timeoutSec,
                            onValueChange = {
                                timeoutSec = it
                                EchoFeaturePreferences.setInt(context, "lyrics_timeout_sec", it.roundToInt())
                            },
                            valueRange = 2f..12f,
                        )

                        Text(
                            "Per-Track Timing Offset (${curTitle}): ${offsetMs.roundToInt()} ms",
                            fontFamily = NothingTokens.JetBrainsMonoFont,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Slider(
                            value = offsetMs,
                            onValueChange = {
                                offsetMs = it
                                EchoLyricsOffsetStore.setOffsetMs(context, trackKey, it.roundToInt().toLong())
                            },
                            valueRange = -2500f..2500f,
                        )
                    }
                }
            }

            item { NothingSectionHeader("LIVE MULTI-PROVIDER ORCHESTRATOR TEST") }
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = titleInput,
                            onValueChange = { titleInput = it },
                            label = { Text("Track Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = artistInput,
                            onValueChange = { artistInput = it },
                            label = { Text("Artist") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        NothingPillButton(
                            text = if (loading) "Fetching Providers…" else "Run Multi-Provider Cascade",
                            icon = Icons.Rounded.Lyrics,
                            onClick = {
                                loading = true
                                translatedSample = null
                                scope.launch {
                                    val res = EchoLyricsOrchestrator.fetchWithFallback(
                                        title = titleInput,
                                        artist = artistInput,
                                        perProviderTimeoutMs = timeoutSec.roundToInt() * 1000L,
                                    )
                                    fetchResult = res
                                    loading = false
                                    if (autoTranslate && res.lines.isNotEmpty()) {
                                        translatedSample = EchoLyricsOrchestrator.translateLine(res.lines.first().text)
                                    }
                                    Toast.makeText(
                                        context,
                                        res.providerName?.let { "Loaded from $it (${res.lines.size} lines)" } ?: "No provider returned lyrics",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("echo_lyrics_fetch_btn"),
                        )
                    }
                }
            }

            fetchResult?.let { res ->
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                NothingStatusPill(label = res.providerName ?: "MISS", active = res.providerName != null)
                                if (res.isWordSynced) NothingStatusPill(label = "WORD-SYNCED", active = true)
                            }
                            res.attempts.forEach { att ->
                                Text(
                                    "• ${att.providerName}: ${if (att.succeeded) "OK (${att.lineCount} lines)" else if (att.timedOut) "TIMED OUT" else "MISS"} in ${att.elapsedMs}ms",
                                    fontFamily = NothingTokens.JetBrainsMonoFont,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            translatedSample?.let { tr ->
                                Spacer(Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Translate, contentDescription = null, tint = NothingTokens.Red)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Translation sample: $tr", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                items(res.lines.take(20)) { line ->
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(line.text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${line.timeMs / 1000}s",
                                fontFamily = NothingTokens.JetBrainsMonoFont,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
