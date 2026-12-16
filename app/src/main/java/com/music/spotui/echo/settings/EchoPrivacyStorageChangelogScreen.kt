package com.music.spotui.echo.settings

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import com.music.spotui.echo.playback.FrequentPlayAutoCacheEngine
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingSectionHeader
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.echo.theme.NothingSwitch
import com.music.spotui.echo.theme.NothingTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Echo Privacy, Storage Footprint & Complete Changelog Screen
 * (PrivacySettings + StorageSettings + AboutScreen + Changelog).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoPrivacyStorageChangelogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pauseListenHistory by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "privacy_pause_listen_history", false)) }
    var pauseSearchHistory by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "privacy_pause_search_history", false)) }
    var disableCrashTelemetry by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "privacy_disable_telemetry", true)) }
    var cacheSizeBytes by remember { mutableLongStateOf(0L) }
    var autoCacheCount by remember { mutableIntStateOf(0) }

    fun measureStorage() {
        scope.launch {
            val (bytes, count) = withContext(Dispatchers.IO) {
                val sz = directorySize(context.cacheDir)
                val eligible = FrequentPlayAutoCacheEngine.getEligibleAutoCacheCandidates(context).size
                sz to eligible
            }
            cacheSizeBytes = bytes
            autoCacheCount = count
        }
    }

    LaunchedEffect(Unit) { measureStorage() }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Privacy, Storage & Changelog", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("echo_privacy_back")) {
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
            item { NothingSectionHeader("PRIVACY CONTROLS") }
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        PrivacyToggleRow("Pause Listening History", "Stop recording new plays into Echo Brain & History", pauseListenHistory) {
                            pauseListenHistory = it; EchoFeaturePreferences.setBool(context, "privacy_pause_listen_history", it)
                        }
                        PrivacyToggleRow("Pause Search History", "Do not store recent search queries locally", pauseSearchHistory) {
                            pauseSearchHistory = it; EchoFeaturePreferences.setBool(context, "privacy_pause_search_history", it)
                        }
                        PrivacyToggleRow("Local-Only Taste Analytics", "Keep Echo Brain & Wrapped 100% on-device", disableCrashTelemetry) {
                            disableCrashTelemetry = it; EchoFeaturePreferences.setBool(context, "privacy_disable_telemetry", it)
                        }
                    }
                }
            }

            item { NothingSectionHeader("STORAGE & AUTO-CACHE FOOTPRINT") }
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("App Cache Footprint", fontWeight = FontWeight.Bold)
                            Text(
                                String.format("%.1f MB", cacheSizeBytes / (1024.0 * 1024.0)),
                                fontFamily = NothingTokens.JetBrainsMonoFont,
                                color = NothingTokens.Red,
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Frequent-Play Auto-Cache (7d)", fontWeight = FontWeight.Bold)
                            Text("$autoCacheCount eligible tracks", fontFamily = NothingTokens.JetBrainsMonoFont)
                        }
                        NothingPillButton(
                            text = "Clear App Cache & Auto-Cache Index",
                            icon = Icons.Rounded.DeleteOutline,
                            accent = false,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                                    FrequentPlayAutoCacheEngine.clearHistory(context)
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Cache cleared", Toast.LENGTH_SHORT).show()
                                        measureStorage()
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("echo_clear_cache_btn"),
                        )
                    }
                }
            }

            item { NothingSectionHeader("ECHO SUITE CHANGELOG (v1.4.12 INTEGRATED)") }
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NothingStatusPill(label = "ECHO v1.4.12", active = true)
                            NothingStatusPill(label = "ALL 17 FEATURES + 27 FIXES", active = false)
                        }
                        Spacer(Modifier.height(4.dp))
                        val highlights = listOf(
                            "• Nothing OS 5.0 theme, bundled DotGothic16/Inter/JetBrains Mono/Outfit/Plus Jakarta Sans & Liquid Glass",
                            "• Smart Crossmix (Mix Beta) single-clock DJ engine, StemSeparator, BlendRenderer & Camelot planner",
                            "• Audio Lab: 10-band Parametric Biquad EQ, Axion Circular EQ, Peak Limiter, Spatial Reverb & USB DAC",
                            "• Echo Brain (Local Taste Engine), Music Flow, 18-Slide Echo Wrapped & Smart Auto-Playlists",
                            "• Multi-Provider Lyrics (:lyrics + :youlyplus) with stalled-provider failover & TTML <p>/<br/> fix",
                            "• Echo Find (ShazamKit + Quick Settings Tile), Echo Connect LAN sync, Listen Together & Cloud Servers",
                            "• Android Auto Browse resilience, BT/Car MediaSession lock guard & Binder-safe Adaptive Player Widget",
                        )
                        highlights.forEach { line ->
                            Text(line, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        NothingSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun directorySize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var total = 0L
    dir.walkTopDown().forEach { f -> if (f.isFile) total += f.length() }
    return total
}
