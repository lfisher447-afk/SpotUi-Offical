package com.music.spotui.ui.navigation

import androidx.annotation.DrawableRes
import com.music.spotui.R

sealed class Routes(
    @param:DrawableRes val icon : Int = 0,
    val label : String,
    val route : String
) {
    object Home : Routes(icon = R.drawable.ic_home_filled, label = "Home", route = "home")
    object Search : Routes(icon = R.drawable.ic_search_big, label = "Search", route = "search")
    object Library : Routes(icon = R.drawable.ic_library_big, label = "Library", route = "library")
    object Album : Routes(0, "Album", "album")
    object Player : Routes(0, "Player", "player")
    object Artist : Routes(0, "Artist", "artist")
    object ArtistReleases : Routes(0, "ArtistReleases", "artistreleases")
    object Playlist : Routes(0, "Playlist", "playlist")
    object Show : Routes(0, "Show", "show")
    object Queue : Routes(0, "Queue", "queue")
    object Liked : Routes(0, "Liked", "liked")
    object Downloads : Routes(icon = R.drawable.ic_download, label = "Downloads", route = "downloads")
    object Category : Routes(0, "Category", "category")
    object Login : Routes(0, "Login", "login")
    object YouTubeLogin : Routes(0, "YouTube Login", "youtube_login")
    object SpotifyImport : Routes(0, "Spotify Import", "spotify_import")
    object Settings : Routes(icon = R.drawable.ic_settings, label = "Settings", route = "settings")
    object DeveloperConsole : Routes(0, "DeveloperConsole", "dev_console")
    object UpdateRoadmap : Routes(0, "UpdateRoadmap", "update_roadmap")
    object History : Routes(0, "History", "history")

    // Echo Music Suite Routes
    object EchoHub : Routes(0, "Echo Studio", "echo_hub")
    object EchoAppearance : Routes(0, "Appearance", "echo_appearance")
    object EchoGlass : Routes(0, "Liquid Glass", "echo_glass")
    object EchoFonts : Routes(0, "Fonts", "echo_fonts")
    object EchoAppIcons : Routes(0, "App Icons", "echo_app_icons")
    object EchoHaptics : Routes(0, "Haptics", "echo_haptics")
    object EchoAmbient : Routes(0, "Ambient Mode", "echo_ambient")
    object EchoAmbientSettings : Routes(0, "Ambient Settings", "echo_ambient_settings")
    object EchoAudioLab : Routes(0, "Audio Lab", "echo_audio_lab")
    object EchoAxionEq : Routes(0, "Axion EQ", "echo_axion_eq")
    object EchoTransitions : Routes(0, "Smart Crossmix", "echo_transitions")
    object EchoTasteGenerate : Routes(0, "Echo Brain", "echo_taste_generate")
    object EchoMusicFlow : Routes(0, "Music Flow", "echo_music_flow")
    object EchoCharts : Routes(0, "Charts", "echo_charts")
    object EchoMoodsGenres : Routes(0, "Moods & Genres", "echo_moods_genres")
    object EchoPodcasts : Routes(0, "Podcasts", "echo_podcasts")
    object EchoWrapped : Routes(0, "Echo Wrapped", "echo_wrapped")
    object EchoListeningSummary : Routes(0, "Listening Summary", "echo_listening_summary")
    object EchoFind : Routes(0, "Echo Find", "echo_find")
    object EchoConnect : Routes(0, "Echo Connect", "echo_connect")
    object EchoListenTogether : Routes(0, "Listen Together", "echo_listen_together")
    object EchoDiscordLb : Routes(0, "Discord & ListenBrainz", "echo_discord_lb")
    object EchoCloudServers : Routes(0, "Cloud Servers", "echo_cloud_servers")
    object EchoSongEditor : Routes(0, "Song Editor", "echo_song_editor")
    object EchoRingtoneTrimmer : Routes(0, "Ringtone Trimmer", "echo_ringtone_trimmer")
    object EchoSongDna : Routes(0, "Song DNA", "echo_song_dna")
    object EchoCsvM3uImport : Routes(0, "CSV & M3U Import", "echo_csv_m3u_import")
    object EchoBlockedContent : Routes(0, "Blocked Content", "echo_blocked_content")
    object EchoUptime : Routes(0, "Service Uptime", "echo_uptime")
    object EchoLocalMedia : Routes(0, "Local Media", "echo_local_media")
    object EchoCanvasStudio : Routes(0, "Canvas & Odesli", "echo_canvas_studio")
    object EchoMusicFlowSettings : Routes(0, "Music Flow Settings", "echo_music_flow_settings")
    object EchoLastFm : Routes(0, "Last.fm & Taste", "echo_lastfm")
    object EchoAutoAndCache : Routes(0, "Auto & Cache", "echo_auto_cache")
    object EchoBackup : Routes(0, "Echo Backup", "echo_backup")
    object EchoDetailedHistory : Routes(0, "Detailed History", "echo_detailed_history")
    object EchoComments : Routes(0, "Comment Together", "echo_comments")
    object EchoLyricsSuite : Routes(0, "Lyrics Style & Sync", "echo_lyrics_suite")
    object EchoNewReleases : Routes(0, "New Releases", "echo_new_releases")
    object EchoSmartAutoPlaylists : Routes(0, "Smart Auto-Playlists", "echo_smart_auto_playlists")
    object EchoPlayerStyle : Routes(0, "Player Style", "echo_player_style")
    object EchoHomeLibraryStyle : Routes(0, "Home & Library Style", "echo_home_library_style")
    object EchoPrivacyStorage : Routes(0, "Privacy & Storage", "echo_privacy_storage")
}

/** Builds a Browse-category route carrying the search genre and a display title. */
fun categoryRoute(genre: String, title: String): String =
    "${Routes.Category.route}/${android.net.Uri.encode(genre)}?title=${android.net.Uri.encode(title)}"

/** Builds a playlist route carrying the Spotify playlist id (and a display name). */
fun playlistRoute(id: String, name: String = ""): String =
    "${Routes.Playlist.route}/${android.net.Uri.encode(id)}?name=${android.net.Uri.encode(name)}"

/** Builds a podcast-show route carrying the Spotify show id (and a display name). */
fun showRoute(id: String, name: String = ""): String =
    "${Routes.Show.route}/${android.net.Uri.encode(id)}?name=${android.net.Uri.encode(name)}"

/**
 * Builds an artist route. When the exact Spotify artist id is known it is
 * carried along so the artist page opens the exact artist instead of
 * re-resolving the name via a fuzzy search ("RAM" must not open "Rammstein").
 */
fun artistRoute(name: String, id: String = ""): String {
    val base = "${Routes.Artist.route}/${android.net.Uri.encode(name)}"
    return if (id.isBlank()) base
    else "$base?id=${android.net.Uri.encode(id)}"
}

/**
 * Builds an album route, optionally carrying the artist so same-named albums by
 * different artists resolve to the right one. The artist value is URL-encoded.
 */
fun albumRoute(name: String, artist: String = ""): String {
    val base = "${Routes.Album.route}/$name"
    return if (artist.isBlank()) base
    else "$base?artist=${android.net.Uri.encode(artist)}"
}
