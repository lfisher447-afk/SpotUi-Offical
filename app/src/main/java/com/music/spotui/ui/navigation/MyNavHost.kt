package com.music.spotui.ui.navigation

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.music.spotui.data.api.SpotifySession
import com.music.spotui.ui.screens.SpotifyLoginScreen
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import androidx.navigation.navArgument
import androidx.compose.ui.window.DialogProperties
import com.music.spotui.ui.screens.AlbumScreen
import com.music.spotui.ui.screens.ArtistReleasesScreen
import com.music.spotui.ui.screens.ArtistScreen
import com.music.spotui.ui.screens.CategoryScreen
import com.music.spotui.ui.screens.DeveloperConsoleScreen
import com.music.spotui.ui.screens.UpdateRoadmapScreen
import com.music.spotui.ui.screens.DownloadsScreen
import com.music.spotui.ui.screens.HistoryScreen
import com.music.spotui.ui.screens.HomeScreen
import com.music.spotui.ui.screens.LibraryScreen
import com.music.spotui.ui.screens.LikedSongsScreen
import com.music.spotui.ui.screens.PlayerScreen
import com.music.spotui.ui.screens.PlaylistScreen
import com.music.spotui.ui.screens.ShowScreen
import com.music.spotui.ui.screens.QueueScreen
import com.music.spotui.ui.screens.SearchScreen
import com.music.spotui.ui.screens.SettingsScreen
import com.music.spotui.ui.viewmodel.PlayerViewModel

@Composable
fun MyNavHost(
    navHostController: NavHostController,
    searchFocusTrigger: Int = 0,
    modifier: Modifier = Modifier,
) {

    val playerViewModel : PlayerViewModel = hiltViewModel()
    val playerState by playerViewModel.currentSongTitle

    Log.d("player", playerState.toString())

//    val context = LocalContext.current
//    var player : ExoPlayer? = null
//    player = ExoPlayer.Builder(context).build()

    val context = LocalContext.current
    // First launch (no Spotify session) lands on the login screen.
    val startDestination = if (SpotifySession.spDc(context).isBlank()) {
        Routes.Login.route
    } else {
        Routes.Home.route
    }

    // Restore the last session: put the track back into the mini player (paused)
    // and arm the player to resume from the saved position on the first play tap.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150L)
        runCatching {
            if (playerViewModel.currentSongTitle.value.isBlank()) {
                com.music.spotui.data.preferences.loadLastPlayback(context)?.let { (song, positionMs) ->
                    val savedQueue = com.music.spotui.data.preferences.loadLastQueue(context)
                    val queue = if (savedQueue.isNotEmpty()) savedQueue else listOf(song)
                    val idx = queue.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
                    playerViewModel.updateQueue(queue)
                    playerViewModel.updateSongState(
                        song.coverUri, song.title, song.singer, false, song.id, idx, song.album)
                    com.music.spotui.di.SongPlayer.setRestorePoint(song.url, positionMs)
                    // Auto-play on startup: resume playing immediately if enabled.
                    if (com.music.spotui.data.preferences.isAutoPlayEnabled(context)) {
                        playerViewModel.updateSongState(
                            song.coverUri, song.title, song.singer, true, song.id, idx, song.album)
                        com.music.spotui.di.SongPlayer.playSong(song.url, context, "song/${song.id}")
                    }
                }
            }
        }.onFailure { err ->
            com.music.spotui.util.AppDiagnostics.warning("MyNavHost", "Last session restore failed", err)
        }
    }

    LaunchedEffect(navHostController) {
        com.music.spotui.echo.EchoDeepLinkRouter.pendingRoute.collect { route ->
            if (!route.isNullOrBlank()) {
                com.music.spotui.echo.EchoDeepLinkRouter.consume()
                runCatching { navHostController.navigate(route) }
            }
        }
    }

    NavHost(
        navController = navHostController,
        startDestination = startDestination,
        modifier = modifier,
        // Quick fade between screens instead of the default slide/scale animations.
        enterTransition = { fadeIn(animationSpec = tween(150)) },
        exitTransition = { fadeOut(animationSpec = tween(150)) },
        popEnterTransition = { fadeIn(animationSpec = tween(150)) },
        popExitTransition = { fadeOut(animationSpec = tween(150)) },
    ){
        composable(Routes.Login.route){
            SpotifyLoginScreen(navHostController)
        }
        composable(Routes.YouTubeLogin.route){
            com.music.spotui.ui.screens.SpotifyLogin.LoginScreen(navHostController)
        }
        composable(Routes.SpotifyImport.route){
            com.music.spotui.ui.screens.SpotifyLogin.SpotifyImportScreen(navHostController)
        }
        composable(Routes.Home.route){
            HomeScreen(navHostController)
        }
        composable(Routes.Search.route){
            SearchScreen(navHostController, searchFocusTrigger = searchFocusTrigger)
        }
        composable(Routes.Library.route) {
            LibraryScreen(navHostController)
        }
        dialog(
            route = Routes.Player.route,
            dialogProperties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                decorFitsSystemWindows = false
            )
        ) {
            PlayerScreen(navHostController)
        }

        composable(Routes.Queue.route){
            QueueScreen(navHostController)
        }

        composable(Routes.Liked.route){
            LikedSongsScreen(navHostController)
        }

        composable(Routes.Downloads.route){
            DownloadsScreen(navHostController)
        }

        composable(Routes.Settings.route){
            SettingsScreen(navHostController)
        }
        composable(Routes.DeveloperConsole.route){
            DeveloperConsoleScreen(navHostController)
        }
        composable(Routes.UpdateRoadmap.route){
            UpdateRoadmapScreen(navHostController)
        }

        composable(Routes.History.route){
            HistoryScreen(navHostController)
        }

        composable(
            "${Routes.Category.route}/{genre}?title={title}",
            arguments = listOf(navArgument("title") { defaultValue = "" }),
        ) { navBackStackEntry ->
            val genre = navBackStackEntry.arguments?.getString("genre").orEmpty()
            val title = navBackStackEntry.arguments?.getString("title").orEmpty()
            CategoryScreen(navHostController, genre = genre, title = title.ifBlank { genre })
        }

        composable(
            "${Routes.Album.route}/{uString}?artist={artist}",
            arguments = listOf(navArgument("artist") { defaultValue = "" }),
        ) { navBackStackEntry ->
            /* Extracting the id from the route */
            val uId = navBackStackEntry.arguments?.getString("uString")
            val artist = navBackStackEntry.arguments?.getString("artist").orEmpty()
            /* We check if it's not null */
            uId?.let { id->
                AlbumScreen(navController = navHostController, albumName = id, artist = artist)
            }
        }

        composable(
            "${Routes.Playlist.route}/{pId}?name={name}",
            arguments = listOf(navArgument("name") { defaultValue = "" }),
        ) { navBackStackEntry ->
            val pId = navBackStackEntry.arguments?.getString("pId")
            val name = navBackStackEntry.arguments?.getString("name").orEmpty()
            pId?.let { PlaylistScreen(navHostController, playlistId = it, playlistName = name) }
        }

        composable(
            "${Routes.Show.route}/{sId}?name={name}",
            arguments = listOf(navArgument("name") { defaultValue = "" }),
        ) { navBackStackEntry ->
            val sId = navBackStackEntry.arguments?.getString("sId")
            val name = navBackStackEntry.arguments?.getString("name").orEmpty()
            sId?.let { ShowScreen(navHostController, showId = it, showName = name) }
        }

        composable("${Routes.ArtistReleases.route}/{aString}") { navBackStackEntry ->
            val aId = navBackStackEntry.arguments?.getString("aString")
            aId?.let { ArtistReleasesScreen(navHostController, it) }
        }

        composable(
            "${Routes.Artist.route}/{aString}?id={artistId}",
            arguments = listOf(navArgument("artistId") { defaultValue = "" }),
        ) { navBackStackEntry ->
            /* Extracting the id from the route */
            val aId = navBackStackEntry.arguments?.getString("aString")
            val artistId = navBackStackEntry.arguments?.getString("artistId").orEmpty()
            /* We check if it's not null */
            aId?.let { aid->
                ArtistScreen(navHostController, aid, artistId)
            }
        }

        // ── Echo Music Suite Navigation Graph ───────────────────────────
        composable(Routes.EchoHub.route) {
            com.music.spotui.echo.EchoStudioHubScreen(
                onBack = { navHostController.popBackStack() },
                onNavigate = { route -> navHostController.navigate(route) },
            )
        }
        composable(Routes.EchoAppearance.route) {
            com.music.spotui.echo.theme.EchoAppearanceHubScreen(
                onBack = { navHostController.popBackStack() },
                onOpenGlass = { navHostController.navigate(Routes.EchoGlass.route) },
                onOpenFonts = { navHostController.navigate(Routes.EchoFonts.route) },
                onOpenIcons = { navHostController.navigate(Routes.EchoAppIcons.route) },
                onOpenHaptics = { navHostController.navigate(Routes.EchoHaptics.route) },
                onOpenAmbient = { navHostController.navigate(Routes.EchoAmbientSettings.route) },
            )
        }
        composable(Routes.EchoGlass.route) {
            com.music.spotui.echo.theme.GlassEffectSettingsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoFonts.route) {
            com.music.spotui.echo.theme.FontSelectionScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoAppIcons.route) {
            com.music.spotui.echo.theme.AppIconSettingsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoHaptics.route) {
            com.music.spotui.echo.theme.HapticsSettingsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoAmbientSettings.route) {
            com.music.spotui.echo.theme.AmbientSettingsScreen(
                onBack = { navHostController.popBackStack() },
                onLaunchAmbient = { navHostController.navigate(Routes.EchoAmbient.route) },
            )
        }
        composable(Routes.EchoAmbient.route) {
            com.music.spotui.echo.theme.AmbientModeScreen(
                onClose = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoAudioLab.route) {
            com.music.spotui.echo.audio.AudioLabScreen(
                onBack = { navHostController.popBackStack() },
                onOpenAxionEq = { navHostController.navigate(Routes.EchoAxionEq.route) },
                onOpenTransitions = { navHostController.navigate(Routes.EchoTransitions.route) },
            )
        }
        composable(Routes.EchoAxionEq.route) {
            com.music.spotui.echo.audio.AxionEqScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoTransitions.route) {
            com.music.spotui.echo.audio.TransitionsSettingsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoTasteGenerate.route) {
            com.music.spotui.echo.taste.EchoTasteGenerateScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoMusicFlow.route) {
            com.music.spotui.echo.flow.MusicFlowScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoCharts.route) {
            com.music.spotui.echo.discover.EchoChartsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoMoodsGenres.route) {
            com.music.spotui.echo.discover.MoodAndGenresScreen(
                onBack = { navHostController.popBackStack() },
                onOpenCategory = { genre, title ->
                    navHostController.navigate(categoryRoute(genre, title))
                },
            )
        }
        composable(Routes.EchoPodcasts.route) {
            com.music.spotui.echo.discover.PodcastsHubScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoWrapped.route) {
            com.music.spotui.echo.wrapped.EchoWrappedScreen(
                onClose = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoListeningSummary.route) {
            com.music.spotui.echo.wrapped.ListeningSummaryScreen(
                onBack = { navHostController.popBackStack() },
                onOpenWrapped = { navHostController.navigate(Routes.EchoWrapped.route) },
            )
        }
        composable(Routes.EchoFind.route) {
            com.music.spotui.echo.recognition.EchoFindScreen(
                onBack = { navHostController.popBackStack() },
                onSearchMatchedSong = { query ->
                    navHostController.navigate(categoryRoute(query, query))
                },
            )
        }
        composable(Routes.EchoConnect.route) {
            com.music.spotui.echo.connect.EchoConnectSettingsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoListenTogether.route) {
            com.music.spotui.echo.connect.ListenTogetherScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoDiscordLb.route) {
            com.music.spotui.echo.integrations.DiscordAndListenBrainzSettingsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoCloudServers.route) {
            com.music.spotui.echo.cloud.CloudServersScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoSongEditor.route) {
            com.music.spotui.echo.tools.SongEditorScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoRingtoneTrimmer.route) {
            com.music.spotui.echo.tools.RingtoneTrimmerScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoSongDna.route) {
            com.music.spotui.echo.tools.SongDnaScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoCsvM3uImport.route) {
            com.music.spotui.echo.tools.CsvM3uImportScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoBlockedContent.route) {
            com.music.spotui.echo.tools.BlockedContentScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoUptime.route) {
            com.music.spotui.echo.tools.UptimeMonitorScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoLocalMedia.route) {
            com.music.spotui.echo.discover.LocalMediaScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoCanvasStudio.route) {
            com.music.spotui.echo.discover.CanvasStudioScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoMusicFlowSettings.route) {
            com.music.spotui.echo.settings.MusicFlowSettingsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoLastFm.route) {
            com.music.spotui.echo.settings.LastFmSettingsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoAutoAndCache.route) {
            com.music.spotui.echo.settings.EchoExtensionAndAutoSettingsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoBackup.route) {
            com.music.spotui.echo.settings.EchoBackupAndDriveScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoDetailedHistory.route) {
            com.music.spotui.echo.discover.DetailedListeningHistoryScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoComments.route) {
            com.music.spotui.echo.discover.EchoCommentsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoLyricsSuite.route) {
            com.music.spotui.echo.lyrics.EchoLyricsSuiteScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoNewReleases.route) {
            com.music.spotui.echo.discover.NewReleasesScreen(
                onBack = { navHostController.popBackStack() },
                onOpenCategory = { genre, title ->
                    navHostController.navigate(categoryRoute(genre, title))
                },
            )
        }
        composable(Routes.EchoSmartAutoPlaylists.route) {
            com.music.spotui.echo.discover.SmartAutoPlaylistsScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoPlayerStyle.route) {
            com.music.spotui.echo.theme.EchoPlayerStyleScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoHomeLibraryStyle.route) {
            com.music.spotui.echo.theme.EchoHomeAndLibraryStyleScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
        composable(Routes.EchoPrivacyStorage.route) {
            com.music.spotui.echo.settings.EchoPrivacyStorageChangelogScreen(
                onBack = { navHostController.popBackStack() },
            )
        }
    }
}
