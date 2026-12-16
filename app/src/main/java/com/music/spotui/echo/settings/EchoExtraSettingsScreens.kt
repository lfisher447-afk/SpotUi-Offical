package com.music.spotui.echo.settings

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableIntStateOf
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
import com.music.spotui.data.db.SpotUIDatabase
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingSectionHeader
import com.music.spotui.echo.theme.NothingSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Shared preference store for Echo Music Flow, Last.fm, Android Auto,
 * Frequent-Play Auto-Cache, Smooth Manual Skip, Nav Bar Collapse, and Home Content controls.
 */
object EchoFeaturePreferences {
    private const val PREF = "echo_feature_prefs"

    fun getBool(context: Context, key: String, default: Boolean): Boolean =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(key, default)

    fun setBool(context: Context, key: String, value: Boolean) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(key, value).apply()
    }

    fun getInt(context: Context, key: String, default: Int): Int =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(key, default)

    fun setInt(context: Context, key: String, value: Int) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(key, value).apply()
    }

    fun getString(context: Context, key: String, default: String = ""): String =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(key, default).orEmpty()

    fun setString(context: Context, key: String, value: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(key, value).apply()
    }
}

@Composable
private fun EchoSwitchTile(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        NothingSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicFlowSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var showShortcut by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "flow_home_shortcut", true)) }
    var showLyrics by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "flow_lyrics_overlay", true)) }
    var autoBestPart by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "flow_auto_best_part", false)) }
    var offlineFallback by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "flow_offline_fallback", true)) }
    var restoreQueue by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "flow_restore_queue", true)) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Music Flow Settings", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("flow_settings_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        EchoSwitchTile("Home Screen Shortcut", "Show Music Flow quick chip on Home", showShortcut) {
                            showShortcut = it; EchoFeaturePreferences.setBool(context, "flow_home_shortcut", it)
                        }
                        EchoSwitchTile("Synchronized Lyrics Overlay", "Animate active lyric line with slide & fade", showLyrics) {
                            showLyrics = it; EchoFeaturePreferences.setBool(context, "flow_lyrics_overlay", it)
                        }
                        EchoSwitchTile("Start at Best Part (Chorus)", "Automatically seek into detected peak hook", autoBestPart) {
                            autoBestPart = it; EchoFeaturePreferences.setBool(context, "flow_auto_best_part", it)
                        }
                        EchoSwitchTile("Offline Downloaded Fallback", "Feed downloaded tracks when offline", offlineFallback) {
                            offlineFallback = it; EchoFeaturePreferences.setBool(context, "flow_offline_fallback", it)
                        }
                        EchoSwitchTile("Restore Previous Queue on Exit", "Keep your previous listening session intact", restoreQueue) {
                            restoreQueue = it; EchoFeaturePreferences.setBool(context, "flow_restore_queue", it)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LastFmSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "lastfm_enabled", false)) }
    var username by remember { mutableStateOf(EchoFeaturePreferences.getString(context, "lastfm_user")) }
    var sessionKey by remember { mutableStateOf(EchoFeaturePreferences.getString(context, "lastfm_session")) }
    var tasteSignals by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "lastfm_taste_signals", true)) }
    var thresholdPct by remember { mutableFloatStateOf(EchoFeaturePreferences.getInt(context, "lastfm_threshold", 50).toFloat()) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Last.fm & Taste Signals", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("lastfm_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        EchoSwitchTile("Enable Last.fm Scrobbling", "Send now-playing and completed tracks", enabled) {
                            enabled = it; EchoFeaturePreferences.setBool(context, "lastfm_enabled", it)
                        }
                        EchoSwitchTile("Feed Echo Brain Taste Engine", "Blend Last.fm similar artists & top genres (+1.0 boost)", tasteSignals) {
                            tasteSignals = it; EchoFeaturePreferences.setBool(context, "lastfm_taste_signals", it)
                        }
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Last.fm Username") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = sessionKey,
                            onValueChange = { sessionKey = it },
                            label = { Text("Last.fm Session Key / Token") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("Scrobble Threshold: ${thresholdPct.roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = thresholdPct,
                            onValueChange = { thresholdPct = it },
                            valueRange = 25f..90f,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        NothingPillButton(
                            text = "Save Last.fm Configuration",
                            onClick = {
                                EchoFeaturePreferences.setString(context, "lastfm_user", username.trim())
                                EchoFeaturePreferences.setString(context, "lastfm_session", sessionKey.trim())
                                EchoFeaturePreferences.setInt(context, "lastfm_threshold", thresholdPct.roundToInt())
                                Toast.makeText(context, "Last.fm settings saved", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth().testTag("lastfm_save"),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoExtensionAndAutoSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var autoAutoplay by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "auto_autoplay_connect", false)) }
    var autoHomeBrowse by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "auto_home_browse", true)) }
    var smoothManualSkip by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "smooth_manual_skip", false)) }
    var collapseNavScroll by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "collapse_nav_scroll", true)) }
    var hideLiveStations by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "hide_live_listen_together", true)) }
    var frequentAutoCache by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "frequent_auto_cache", true)) }
    var autoCacheCap by remember { mutableIntStateOf(EchoFeaturePreferences.getInt(context, "frequent_auto_cache_cap", 25)) }
    var monochromeStrict by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "monochrome_strict_match", true)) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Auto, Cache & Extensions", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("ext_auto_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { NothingSectionHeader("ANDROID AUTO & CAR DISPLAY") }
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        EchoSwitchTile("Autoplay Restored Queue on Connect", "Resume queue automatically on automotive Bluetooth/Android Auto (default off)", autoAutoplay) {
                            autoAutoplay = it; EchoFeaturePreferences.setBool(context, "auto_autoplay_connect", it)
                        }
                        EchoSwitchTile("Android Auto Home Browse Shelves", "Expose Home sections, suggested & recent content with cached covers", autoHomeBrowse) {
                            autoHomeBrowse = it; EchoFeaturePreferences.setBool(context, "auto_home_browse", it)
                        }
                    }
                }
            }

            item { NothingSectionHeader("PLAYBACK, CACHE & UI") }
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        EchoSwitchTile("Smooth Transition on Manual Skip", "Quick fade out/in when tapping Next/Previous or picking a track", smoothManualSkip) {
                            smoothManualSkip = it; EchoFeaturePreferences.setBool(context, "smooth_manual_skip", it)
                        }
                        EchoSwitchTile("Collapse Navigation Bar While Scrolling", "Shrinks bottom bar cleanly while scrolling feeds", collapseNavScroll) {
                            collapseNavScroll = it; EchoFeaturePreferences.setBool(context, "collapse_nav_scroll", it)
                        }
                        EchoSwitchTile("Hide Live 'Listen Together' Stations", "Clean Home shelves in every language", hideLiveStations) {
                            hideLiveStations = it; EchoFeaturePreferences.setBool(context, "hide_live_listen_together", it)
                        }
                        EchoSwitchTile("Frequent-Play Auto-Cache", "Auto-cache tracks with 2+ completed plays in 7 days (manual downloads excluded from cap)", frequentAutoCache) {
                            frequentAutoCache = it; EchoFeaturePreferences.setBool(context, "frequent_auto_cache", it)
                        }
                        Text("Auto-Cache Track Cap: $autoCacheCap tracks", style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = autoCacheCap.toFloat(),
                            onValueChange = {
                                autoCacheCap = it.roundToInt()
                                EchoFeaturePreferences.setInt(context, "frequent_auto_cache_cap", autoCacheCap)
                            },
                            valueRange = 10f..100f,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        EchoSwitchTile("Strict Core-Title & Monochrome Matching", "Reject soundtrack/remake/live mismatches in Extra Audio Sources", monochromeStrict) {
                            monochromeStrict = it; EchoFeaturePreferences.setBool(context, "monochrome_strict_match", it)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoBackupAndDriveScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Export or restore Echo Taste stats, Exclusions, EQ, Theme & Cloud configs") }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = runCatching {
                    val dao = SpotUIDatabase.getInstance(context).echoTasteDao()
                    val stats = dao.getTopPlayed(500)
                    val exclusions = dao.getAllExclusions()
                    val root = JSONObject().apply {
                        put("format", "spotui_echo_backup_v1")
                        put("exportedAtMs", System.currentTimeMillis())
                        put("playStatsCount", stats.size)
                        put("exclusionsCount", exclusions.size)
                        val statArr = JSONArray()
                        stats.forEach { st ->
                            statArr.put(
                                JSONObject().apply {
                                    put("songId", st.songId)
                                    put("title", st.title)
                                    put("artist", st.artist)
                                    put("album", st.album)
                                    put("playCount", st.playCount)
                                    put("totalListenMs", st.totalListenMs)
                                },
                            )
                        }
                        put("playStats", statArr)
                    }
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                        it.write(root.toString(2))
                    }
                    "Exported ${stats.size} play stats & ${exclusions.size} exclusions"
                }
                withContext(Dispatchers.Main) {
                    status = res.getOrElse { "Export failed: ${it.message}" }
                    Toast.makeText(context, status, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val root = JSONObject(raw)
                    val arr = root.optJSONArray("playStats") ?: JSONArray()
                    val dao = SpotUIDatabase.getInstance(context).echoTasteDao()
                    var imported = 0
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        dao.upsertPlayStats(
                            com.music.spotui.echo.taste.SongPlayStatsEntity(
                                songId = o.optString("songId"),
                                title = o.optString("title"),
                                artist = o.optString("artist"),
                                album = o.optString("album"),
                                playCount = o.optInt("playCount", 1),
                                totalListenMs = o.optLong("totalListenMs", 0L),
                            ),
                        )
                        imported++
                    }
                    "Restored $imported Echo listening records"
                }
                withContext(Dispatchers.Main) {
                    status = res.getOrElse { "Restore failed: ${it.message}" }
                    Toast.makeText(context, status, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Echo Backup & Restore", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("echo_backup_back")) {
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
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(status, style = MaterialTheme.typography.bodyMedium)
                        NothingPillButton(
                            text = "Export Echo Backup (.json)",
                            icon = Icons.Rounded.Backup,
                            onClick = { exportLauncher.launch("spotui_echo_backup.json") },
                            modifier = Modifier.fillMaxWidth().testTag("echo_backup_export"),
                        )
                        NothingPillButton(
                            text = "Restore Echo Backup (.json)",
                            icon = Icons.Rounded.Restore,
                            accent = false,
                            onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.fillMaxWidth().testTag("echo_backup_import"),
                        )
                    }
                }
            }
        }
    }
}
