package com.music.spotui.echo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Biotech
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingSectionHeader
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.ui.navigation.Routes

private data class EchoHubEntry(
    val category: String,
    val title: String,
    val subtitle: String,
    val keywords: String,
    val icon: ImageVector,
    val route: String,
    val badge: String? = null,
)

/**
 * Searchable Echo Music Control Center & Settings Index.
 * Cleanly indexed without stale deleted lyrics options (Echo Bug Fix #16).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoStudioHubScreen(
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }

    val entries = remember {
        listOf(
            // Discovery & Echo Brain
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Music Flow",
                subtitle = "TikTok-style vertical pager, Best Part jump & synced lyrics",
                keywords = "flow vertical pager reels shorts lyrics best part",
                icon = Icons.Rounded.GraphicEq,
                route = Routes.EchoMusicFlow.route,
                badge = "LIVE",
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Echo Wrapped & Stories",
                subtitle = "18 interactive slides, Listening Age guess, Trading Card & Receipt",
                keywords = "wrapped recap stats stories receipt age card",
                icon = Icons.Rounded.AutoAwesome,
                route = Routes.EchoWrapped.route,
                badge = "18 SLIDES",
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Listening Summary & Charts",
                subtitle = "Expressive listening bars, top artists & sound status breakdown",
                keywords = "summary stats analytics history bar chart",
                icon = Icons.Rounded.Insights,
                route = Routes.EchoListeningSummary.route,
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Local Taste Engine (Echo Brain)",
                subtitle = "On-device mood & taste playlist generator with zero cloud tracking",
                keywords = "taste brain local ai mix playlist generator",
                icon = Icons.Rounded.Hub,
                route = Routes.EchoTasteGenerate.route,
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Global & Country Charts",
                subtitle = "Top songs across Worldwide & 20+ regional charts",
                keywords = "charts global top hits countries billboard",
                icon = Icons.Rounded.Public,
                route = Routes.EchoCharts.route,
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Moods & Genres",
                subtitle = "Browse curated mood & genre discovery cards",
                keywords = "moods genres browse explore vibe",
                icon = Icons.Rounded.Explore,
                route = Routes.EchoMoodsGenres.route,
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Podcasts Hub",
                subtitle = "Continue listening episodes, resume progress & shows",
                keywords = "podcasts episodes shows resume",
                icon = Icons.Rounded.Podcasts,
                route = Routes.EchoPodcasts.route,
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Detailed Listening History",
                subtitle = "Day-by-day searchable listening timeline with instant replay",
                keywords = "history activity timeline played recent log",
                icon = Icons.Rounded.History,
                route = Routes.EchoDetailedHistory.route,
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Local Media Scanner",
                subtitle = "Scan & play on-device MP3, FLAC & M4A audio via MediaStore",
                keywords = "local media files offline mp3 flac storage device",
                icon = Icons.Rounded.Folder,
                route = Routes.EchoLocalMedia.route,
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Canvas, Motion & Odesli",
                subtitle = "Apple/Echo animated canvas, Artist hero videos & universal song.link share",
                keywords = "canvas motion artwork video artist odesli song.link share",
                icon = Icons.Rounded.Movie,
                route = Routes.EchoCanvasStudio.route,
                badge = "MOTION",
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "New Releases & Drops",
                subtitle = "Regional top new album drops across 10+ global storefronts",
                keywords = "new releases fresh albums drops region apple",
                icon = Icons.Rounded.NewReleases,
                route = Routes.EchoNewReleases.route,
            ),
            EchoHubEntry(
                category = "DISCOVERY & ECHO BRAIN",
                title = "Smart Auto-Playlists",
                subtitle = "Quick Picks, Forgotten Favorites, Top Played, 7-day Auto-Cache & Least Played",
                keywords = "auto playlist quick picks forgotten favorites top bottom cache",
                icon = Icons.Rounded.QueueMusic,
                route = Routes.EchoSmartAutoPlaylists.route,
            ),
            // Audio DSP & Smart Crossmix
            EchoHubEntry(
                category = "AUDIO DSP & SMART CROSSMIX",
                title = "Audio Lab & USB DAC",
                subtitle = "Bit-perfect USB DAC, spatial reverb, stereo widener & Peak Limiter",
                keywords = "audio lab usb dac bit perfect spatial reverb stereo widener dsp",
                icon = Icons.Rounded.Tune,
                route = Routes.EchoAudioLab.route,
                badge = "DSP",
            ),
            EchoHubEntry(
                category = "AUDIO DSP & SMART CROSSMIX",
                title = "Axion & Parametric EQ",
                subtitle = "Circular touch EQ, 10-band parametric biquad curve & AutoEQ import",
                keywords = "equalizer eq axion parametric autoeq biquad harman bass",
                icon = Icons.Rounded.Equalizer,
                route = Routes.EchoAxionEq.route,
            ),
            EchoHubEntry(
                category = "AUDIO DSP & SMART CROSSMIX",
                title = "Smart Crossmix (Mix Beta)",
                subtitle = "Camelot harmonic matching, BPM beat crossfade & SponsorBlock",
                keywords = "crossmix crossfade automix dj transitions sponsorblock sleep timer",
                icon = Icons.Rounded.BarChart,
                route = Routes.EchoTransitions.route,
                badge = "BETA",
            ),
            // Appearance & Nothing OS 5
            EchoHubEntry(
                category = "APPEARANCE & NOTHING OS 5.0",
                title = "Appearance & Nothing OS 5 Studio",
                subtitle = "Nothing OS 5 dot-matrix theme, live player preview & visual suite",
                keywords = "appearance theme nothing os 5 dot matrix style",
                icon = Icons.Rounded.Palette,
                route = Routes.EchoAppearance.route,
                badge = "OS 5.0",
            ),
            EchoHubEntry(
                category = "APPEARANCE & NOTHING OS 5.0",
                title = "Liquid Glass Engine",
                subtitle = "Real-time specular translucency, blur radius & glass presets",
                keywords = "liquid glass blur translucent frosted acrylic",
                icon = Icons.Rounded.BlurOn,
                route = Routes.EchoGlass.route,
            ),
            EchoHubEntry(
                category = "APPEARANCE & NOTHING OS 5.0",
                title = "Custom Fonts Studio",
                subtitle = "DotGothic16, Plus Jakarta Sans, Outfit, Inter & JetBrains Mono",
                keywords = "font typography dotgothic inter outfit jakarta mono",
                icon = Icons.Rounded.FontDownload,
                route = Routes.EchoFonts.route,
            ),
            EchoHubEntry(
                category = "APPEARANCE & NOTHING OS 5.0",
                title = "App Icon Studio",
                subtitle = "Nothing OS 5, Vice City VI, OLED & custom color icon designer",
                keywords = "app icon launcher custom vice city nothing",
                icon = Icons.Rounded.Palette,
                route = Routes.EchoAppIcons.route,
            ),
            EchoHubEntry(
                category = "APPEARANCE & NOTHING OS 5.0",
                title = "Haptics Studio",
                subtitle = "Fine-tune transport, seekbar & gesture tactile feedback",
                keywords = "haptics vibration feedback tactile",
                icon = Icons.Rounded.Vibration,
                route = Routes.EchoHaptics.route,
            ),
            EchoHubEntry(
                category = "APPEARANCE & NOTHING OS 5.0",
                title = "Ambient Mode",
                subtitle = "Full-screen always-on glowing now-playing canvas & clock",
                keywords = "ambient screensaver always on oled glow",
                icon = Icons.Rounded.WbTwilight,
                route = Routes.EchoAmbient.route,
            ),
            EchoHubEntry(
                category = "APPEARANCE & NOTHING OS 5.0",
                title = "Player Style & Live Preview",
                subtitle = "Interactive tap-to-jump player preview, artwork frame & dotted seekbar",
                keywords = "player style live preview artwork seekbar controls oled",
                icon = Icons.Rounded.Style,
                route = Routes.EchoPlayerStyle.route,
            ),
            EchoHubEntry(
                category = "APPEARANCE & NOTHING OS 5.0",
                title = "Lyrics Style & Orchestrator",
                subtitle = "YouLyPlus/LRCLIB multi-provider timeout failover, timing offsets & translation",
                keywords = "lyrics style sync word syllable offset translate youlyplus lrclib",
                icon = Icons.Rounded.Lyrics,
                route = Routes.EchoLyricsSuite.route,
                badge = "SYNC",
            ),
            EchoHubEntry(
                category = "APPEARANCE & NOTHING OS 5.0",
                title = "Home, Library & Content Layout",
                subtitle = "YouTube-ordered Home, Speed Dial, Dual Library tabs & Apple floating nav",
                keywords = "home library layout tabs speed dial shorts floating nav bar",
                icon = Icons.Rounded.ViewCarousel,
                route = Routes.EchoHomeLibraryStyle.route,
            ),
            // Cloud, Sync & Social
            EchoHubEntry(
                category = "CLOUD, SYNC & SOCIAL",
                title = "Echo Connect (LAN Sync)",
                subtitle = "Wi-Fi peer-to-peer queue sync & remote control across devices",
                keywords = "connect lan wifi sync remote cast",
                icon = Icons.Rounded.Wifi,
                route = Routes.EchoConnect.route,
            ),
            EchoHubEntry(
                category = "CLOUD, SYNC & SOCIAL",
                title = "Listen Together",
                subtitle = "Real-time shared listening room with synchronized playback",
                keywords = "listen together room jam party friends",
                icon = Icons.Rounded.Group,
                route = Routes.EchoListenTogether.route,
            ),
            EchoHubEntry(
                category = "CLOUD, SYNC & SOCIAL",
                title = "Discord RPC & ListenBrainz",
                subtitle = "Rich Presence activity status & automatic ListenBrainz scrobbling",
                keywords = "discord rpc rich presence listenbrainz scrobble",
                icon = Icons.Rounded.Hub,
                route = Routes.EchoDiscordLb.route,
            ),
            EchoHubEntry(
                category = "CLOUD, SYNC & SOCIAL",
                title = "Navidrome & Jellyfin Cloud",
                subtitle = "Connect self-hosted Subsonic / Navidrome & Jellyfin music servers",
                keywords = "navidrome subsonic jellyfin self hosted server cloud",
                icon = Icons.Rounded.CloudQueue,
                route = Routes.EchoCloudServers.route,
            ),
            EchoHubEntry(
                category = "CLOUD, SYNC & SOCIAL",
                title = "Last.fm & Taste Signals",
                subtitle = "Scrobbling threshold & Echo Brain Last.fm taste integration",
                keywords = "lastfm last.fm scrobble taste signals history",
                icon = Icons.Rounded.Radio,
                route = Routes.EchoLastFm.route,
            ),
            EchoHubEntry(
                category = "CLOUD, SYNC & SOCIAL",
                title = "Comment Together",
                subtitle = "Drop timestamped reactions and lyric notes on the playing track",
                keywords = "comments notes reactions timestamp social",
                icon = Icons.Rounded.ChatBubbleOutline,
                route = Routes.EchoComments.route,
            ),
            // Recognition & Song Tools
            EchoHubEntry(
                category = "RECOGNITION & SONG TOOLS",
                title = "Echo Find (Song Recognition)",
                subtitle = "ShazamKit acoustic fingerprinting + Quick Settings Tile",
                keywords = "find shazam recognize identify mic song",
                icon = Icons.Rounded.Mic,
                route = Routes.EchoFind.route,
            ),
            EchoHubEntry(
                category = "RECOGNITION & SONG TOOLS",
                title = "Song Editor & Lyrics Importer",
                subtitle = "Edit metadata, custom Photo Picker cover & .lrc/.srt/.ttml lyrics",
                keywords = "editor tags metadata cover lyrics lrc srt ttml",
                icon = Icons.Rounded.Edit,
                route = Routes.EchoSongEditor.route,
            ),
            EchoHubEntry(
                category = "RECOGNITION & SONG TOOLS",
                title = "Ringtone Trimmer",
                subtitle = "Waveform range trimmer with lossless MediaMuxer export",
                keywords = "ringtone trim cut clip audio export",
                icon = Icons.Rounded.ContentCut,
                route = Routes.EchoRingtoneTrimmer.route,
            ),
            EchoHubEntry(
                category = "RECOGNITION & SONG TOOLS",
                title = "Song DNA & Artist Lore",
                subtitle = "Harmonic BPM/Camelot telemetry + live Wikipedia knowledge card",
                keywords = "dna wikipedia info bpm key camelot lore",
                icon = Icons.Rounded.Biotech,
                route = Routes.EchoSongDna.route,
            ),
            EchoHubEntry(
                category = "RECOGNITION & SONG TOOLS",
                title = "Spotify Playlist & Liked Import",
                subtitle = "Import Spotify playlists, Liked Songs & links directly into SpotUI",
                keywords = "spotify import playlists liked songs link connect login",
                icon = Icons.Rounded.UploadFile,
                route = Routes.SpotifyImport.route,
                badge = "SPOTIFY",
            ),
            EchoHubEntry(
                category = "RECOGNITION & SONG TOOLS",
                title = "YouTube Music Account Login",
                subtitle = "Sign in to YouTube Music WebView to capture session cookies & sync",
                keywords = "youtube music login google account sign in cookie sync",
                icon = Icons.Rounded.Public,
                route = Routes.YouTubeLogin.route,
            ),
            EchoHubEntry(
                category = "RECOGNITION & SONG TOOLS",
                title = "CSV & M3U Playlist Importer",
                subtitle = "Import Exportify CSV or M3U/M3U8 playlists with column mapping",
                keywords = "csv m3u m3u8 import playlist exportify",
                icon = Icons.Rounded.UploadFile,
                route = Routes.EchoCsvM3uImport.route,
            ),
            EchoHubEntry(
                category = "RECOGNITION & SONG TOOLS",
                title = "Blocked Artists & Disliked Songs",
                subtitle = "Manage Echo Brain & Music Flow exclusions",
                keywords = "blocked artists disliked not interested exclusions",
                icon = Icons.Rounded.Block,
                route = Routes.EchoBlockedContent.route,
            ),
            EchoHubEntry(
                category = "RECOGNITION & SONG TOOLS",
                title = "Service Uptime Monitor",
                subtitle = "Live latency & status check for Lyrics, Charts & Scrobble APIs",
                keywords = "uptime status ping latency monitor network",
                icon = Icons.Rounded.NetworkCheck,
                route = Routes.EchoUptime.route,
            ),
            EchoHubEntry(
                category = "SYSTEM, AUTO & BACKUP",
                title = "Music Flow Settings",
                subtitle = "Home shortcut, synced lyrics overlay, Best Part jump & offline fallback",
                keywords = "music flow settings reels lyrics chorus best part",
                icon = Icons.Rounded.SettingsApplications,
                route = Routes.EchoMusicFlowSettings.route,
            ),
            EchoHubEntry(
                category = "SYSTEM, AUTO & BACKUP",
                title = "Android Auto, Cache & Extensions",
                subtitle = "Car autoplay, frequent-play auto-cache cap, smooth skip & Monochrome",
                keywords = "android auto car cache monochrome smooth skip nav bar",
                icon = Icons.Rounded.DirectionsCar,
                route = Routes.EchoAutoAndCache.route,
            ),
            EchoHubEntry(
                category = "SYSTEM, AUTO & BACKUP",
                title = "Echo Backup & Restore",
                subtitle = "Export & restore Echo Taste stats, exclusions & settings to JSON",
                keywords = "backup restore export import json cloud drive",
                icon = Icons.Rounded.Backup,
                route = Routes.EchoBackup.route,
            ),
            EchoHubEntry(
                category = "SYSTEM, AUTO & BACKUP",
                title = "Privacy, Storage & Changelog",
                subtitle = "Pause history, cache footprint, 7-day auto-cache index & v1.4.12 changelog",
                keywords = "privacy storage cache clear changelog about version credits",
                icon = Icons.Rounded.Security,
                route = Routes.EchoPrivacyStorage.route,
            ),
        )
    }

    val filtered = remember(query, entries) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) entries else entries.filter {
            it.title.lowercase().contains(q) ||
                it.subtitle.lowercase().contains(q) ||
                it.keywords.lowercase().contains(q) ||
                it.category.lowercase().contains(q)
        }
    }

    val grouped = remember(filtered) { filtered.groupBy { it.category } }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Echo Studio Suite", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("echo_hub_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    NothingStatusPill(label = "${entries.size} MODULES", active = true)
                    Spacer(Modifier.width(12.dp))
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    placeholder = { Text("Search Echo features, DSP, themes, tools…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("echo_hub_search"),
                )
            }

            grouped.forEach { (category, itemsInGroup) ->
                item(key = "header_$category") {
                    Spacer(Modifier.height(6.dp))
                    NothingSectionHeader(title = category)
                }
                items(itemsInGroup, key = { it.route }) { entry ->
                    NothingCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("echo_hub_item_${entry.route}")
                            .clickable { onNavigate(entry.route) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = entry.icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        entry.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (entry.badge != null) {
                                        Spacer(Modifier.width(8.dp))
                                        NothingStatusPill(label = entry.badge, active = true)
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    entry.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
