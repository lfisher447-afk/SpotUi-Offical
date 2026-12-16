package com.music.spotui.echo.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.echo.settings.EchoFeaturePreferences

data class FloatingTabDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

/**
 * Echo Apple-Style Floating Liquid Glass Tab Bar with optional scroll-collapse behavior (Feature #9).
 */
@Composable
fun AppleStyleFloatingTabBar(
    destinations: List<FloatingTabDestination>,
    currentRoute: String?,
    collapsed: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = !collapsed,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color(0xCC12141B),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            shadowElevation = 10.dp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEach { dest ->
                    val selected = dest.route == currentRoute
                    Surface(
                        onClick = { onSelect(dest.route) },
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) NothingTokens.Red else Color.Transparent,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                dest.icon,
                                contentDescription = dest.label,
                                tint = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(20.dp),
                            )
                            if (selected) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    dest.label,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Echo Feature #15: Player Style Sub-Page with Interactive Live Player Preview.
 * Tapping any region of the preview (Artwork, Seekbar, Controls) highlights & jumps to its setting.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoPlayerStyleScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var artworkStyle by remember { mutableStateOf(EchoFeaturePreferences.getString(context, "player_artwork_style", "Nothing Frame")) }
    var seekbarStyle by remember { mutableStateOf(EchoFeaturePreferences.getString(context, "player_seekbar_style", "Dotted Matrix")) }
    var controlStyle by remember { mutableStateOf(EchoFeaturePreferences.getString(context, "player_control_style", "Circular Hardware")) }
    var focusedTarget by remember { mutableStateOf("Tap any element in the live preview above") }
    var cropThumbnails by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "player_crop_thumbnails", true)) }
    var pureBlack by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "player_pure_black", false)) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Player Style & Live Preview", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("player_style_back")) {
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
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(focusedTarget, fontFamily = NothingTokens.JetBrainsMonoFont, style = MaterialTheme.typography.labelSmall, color = NothingTokens.Red)
                        // Interactive Artwork region
                        Box(
                            modifier = Modifier
                                .size(148.dp)
                                .clip(if (artworkStyle == "Vinyl Disc") CircleShape else RoundedCornerShape(22.dp))
                                .background(Color(0xFF1E222E))
                                .clickable { focusedTarget = "Editing: Artwork Style ($artworkStyle)" },
                            contentAlignment = Alignment.Center,
                        ) {
                            NothingDotEqualizer(isPlaying = true)
                        }
                        // Interactive Seekbar region
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { focusedTarget = "Editing: Seekbar Style ($seekbarStyle)" },
                        ) {
                            NothingDottedSeekbar(progress = 0.62f, onSeek = { focusedTarget = "Editing: Seekbar Style ($seekbarStyle)" })
                        }
                        // Interactive Controls region
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { focusedTarget = "Editing: Transport Controls ($controlStyle)" },
                        ) {
                            NothingCircleTransportButton(Icons.Rounded.SkipPrevious, "Previous", onClick = { focusedTarget = "Editing: Transport Controls" }, size = 48.dp)
                            NothingCircleTransportButton(Icons.Rounded.PlayArrow, "Play", onClick = { focusedTarget = "Editing: Transport Controls" }, size = 58.dp, primary = true)
                            NothingCircleTransportButton(Icons.Rounded.SkipNext, "Next", onClick = { focusedTarget = "Editing: Transport Controls" }, size = 48.dp)
                        }
                    }
                }
            }

            item { NothingSectionHeader("ARTWORK, SEEKBAR & CONTROLS") }
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Artwork Frame", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Nothing Frame", "Full Bleed", "Vinyl Disc").forEach { opt ->
                                FilterChip(
                                    selected = artworkStyle == opt,
                                    onClick = { artworkStyle = opt; EchoFeaturePreferences.setString(context, "player_artwork_style", opt) },
                                    label = { Text(opt) },
                                )
                            }
                        }
                        Text("Seekbar Style", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Dotted Matrix", "Squiggly Wave", "Minimal Bar").forEach { opt ->
                                FilterChip(
                                    selected = seekbarStyle == opt,
                                    onClick = { seekbarStyle = opt; EchoFeaturePreferences.setString(context, "player_seekbar_style", opt) },
                                    label = { Text(opt) },
                                )
                            }
                        }
                        Text("Transport Controls", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Circular Hardware", "Pill Capsule", "Clean").forEach { opt ->
                                FilterChip(
                                    selected = controlStyle == opt,
                                    onClick = { controlStyle = opt; EchoFeaturePreferences.setString(context, "player_control_style", opt) },
                                    label = { Text(opt) },
                                )
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Crop Square Thumbnails", fontWeight = FontWeight.Bold)
                            NothingSwitch(checked = cropThumbnails, onCheckedChange = {
                                cropThumbnails = it; EchoFeaturePreferences.setBool(context, "player_crop_thumbnails", it)
                            })
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Pure Black OLED Player", fontWeight = FontWeight.Bold)
                            NothingSwitch(checked = pureBlack, onCheckedChange = {
                                pureBlack = it; EchoFeaturePreferences.setBool(context, "player_pure_black", it)
                            })
                        }
                    }
                }
            }
        }
    }
}

/**
 * Echo Features #6, #8, #15 & Bug Fix #18: Home & Library Layout Settings Sub-Page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoHomeAndLibraryStyleScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var ytmOrder by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "home_ytm_order", true)) }
    var showSpeedDial by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "home_show_speed_dial", true)) }
    var showCommunityPlaylists by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "home_community_playlists", false)) }
    var showFeaturedCarousel by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "home_featured_carousel", true)) }
    var hideShortsAndVideos by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "content_hide_shorts", true)) }
    var dualLibraryTabs by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "library_dual_source_tabs", true)) }
    var appleFloatingNav by remember { mutableStateOf(EchoFeaturePreferences.getBool(context, "nav_apple_floating_bar", false)) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Home, Library & Content", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("home_lib_style_back")) {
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
            item { NothingSectionHeader("HOME FEED & CONTENT SHELVES") }
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        StyleSwitchRow("YouTube Music-Ordered Home", "Filters & Surprise Me first, then shortcuts & personal shelves", ytmOrder) {
                            ytmOrder = it; EchoFeaturePreferences.setBool(context, "home_ytm_order", it)
                        }
                        StyleSwitchRow("Show Speed Dial", "Quick 3×3 grid of most-played covers on Home", showSpeedDial) {
                            showSpeedDial = it; EchoFeaturePreferences.setBool(context, "home_show_speed_dial", it)
                        }
                        StyleSwitchRow("Show Community Playlists", "Off by default for a cleaner Home feed", showCommunityPlaylists) {
                            showCommunityPlaylists = it; EchoFeaturePreferences.setBool(context, "home_community_playlists", it)
                        }
                        StyleSwitchRow("Show Featured Carousel", "Hero card carousel at top of Home", showFeaturedCarousel) {
                            showFeaturedCarousel = it; EchoFeaturePreferences.setBool(context, "home_featured_carousel", it)
                        }
                        StyleSwitchRow("Filter Shorts & Video Clips", "Keep audio-only discovery feeds clean", hideShortsAndVideos) {
                            hideShortsAndVideos = it; EchoFeaturePreferences.setBool(context, "content_hide_shorts", it)
                        }
                    }
                }
            }
            item { NothingSectionHeader("LIBRARY & NAVIGATION BAR") }
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        StyleSwitchRow("Dual Library Source Tabs", "Swipeable In-App Library & Spotify tabs with separate sort controls", dualLibraryTabs) {
                            dualLibraryTabs = it; EchoFeaturePreferences.setBool(context, "library_dual_source_tabs", it)
                        }
                        StyleSwitchRow("Apple-Style Floating Tab Bar", "Translucent floating pill navigation bar with shrink animation", appleFloatingNav) {
                            appleFloatingNav = it; EchoFeaturePreferences.setBool(context, "nav_apple_floating_bar", it)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleSwitchRow(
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
