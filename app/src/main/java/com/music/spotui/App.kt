package com.music.spotui

import android.annotation.SuppressLint
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.music.spotui.ui.navigation.MainBottomNavigation
import com.music.spotui.ui.navigation.MainSideNavigation
import com.music.spotui.ui.navigation.MainTopNavigation
import com.music.spotui.ui.navigation.MyNavHost
import com.music.spotui.ui.navigation.Routes


@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun App() {
    val bottomBarState = rememberSaveable { (mutableStateOf(true)) }
    val bottomBarPlayerState = rememberSaveable { (mutableStateOf(true)) }
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val playerViewModel: com.music.spotui.ui.viewmodel.PlayerViewModel = hiltViewModel()
    val playerTitle by playerViewModel.currentSongTitle
    val playerState = playerTitle.orEmpty()
    var lastRoute by remember { mutableStateOf<String?>(null) }
    // Incremented each time the user re-taps the Search bottom-nav icon while
    // already on the search route, so SearchScreen can focus its text field.
    var searchFocusTrigger by remember { mutableStateOf(0) }

    LaunchedEffect(currentRoute, playerState) {
        if (currentRoute != Routes.Player.route) {
            bottomBarState.value = when (currentRoute) {
                Routes.Login.route, Routes.Queue.route -> false
                else -> true
            }
            bottomBarPlayerState.value = when (currentRoute) {
                Routes.Login.route, Routes.Queue.route -> false
                else -> playerState.isNotBlank()
            }
        }
        lastRoute = currentRoute
    }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val uiRevision by com.music.spotui.data.preferences.uiSettingsUpdates.collectAsState()
    val navigationMode = remember(uiRevision) { com.music.spotui.data.preferences.getNavigationMode(context) }
    val compactUi = remember(uiRevision) { com.music.spotui.data.preferences.isCompactUiEnabled(context) }
    val cornerRadius = remember(uiRevision) { com.music.spotui.data.preferences.getCornerRadiusDp(context).dp }

    LaunchedEffect(navController) {
        // Process any cold-start deep link, voice search, share, or local audio intent
        com.music.spotui.util.DeepLinkHandler.consumePendingAction()?.let { action ->
            com.music.spotui.util.DeepLinkHandler.processAction(
                action,
                context,
                navController,
                playerViewModel,
                scope,
            )
        }
        // Process any new incoming intent while the app is active
        com.music.spotui.util.DeepLinkHandler.incomingActionFlow.collect { action ->
            com.music.spotui.util.DeepLinkHandler.processAction(
                action,
                context,
                navController,
                playerViewModel,
                scope,
            )
        }
    }

    val useBottomNavigation = navigationMode == com.music.spotui.data.preferences.NavigationMode.BOTTOM_BAR
    val useTopNavigation = navigationMode == com.music.spotui.data.preferences.NavigationMode.TOP_BAR
    val useSideNavigation = navigationMode == com.music.spotui.data.preferences.NavigationMode.SIDE_BAR ||
        navigationMode == com.music.spotui.data.preferences.NavigationMode.NAVIGATION_RAIL

    val expRevision by com.music.spotui.data.preferences.ExperiencePreferences.experienceRevision.collectAsState()
    var showPatchNotes by remember(expRevision, currentRoute) {
        mutableStateOf(
            currentRoute != null &&
                currentRoute != Routes.Login.route &&
                com.music.spotui.data.preferences.ExperiencePreferences.shouldShowPatchNotes(
                    context,
                    BuildConfig.VERSION_NAME,
                ),
        )
    }

    if (showPatchNotes) {
        com.music.spotui.ui.components.PatchNotesDialog(
            onDismiss = {
                com.music.spotui.data.preferences.ExperiencePreferences.setLastSeenPatchNotesVersion(
                    context,
                    BuildConfig.VERSION_NAME,
                )
                showPatchNotes = false
            },
            onOpenDiagnostics = {
                com.music.spotui.data.preferences.ExperiencePreferences.setLastSeenPatchNotesVersion(
                    context,
                    BuildConfig.VERSION_NAME,
                )
                showPatchNotes = false
                navController.navigate(Routes.DeveloperConsole.route)
            },
            onOpenSettings = {
                com.music.spotui.data.preferences.ExperiencePreferences.setLastSeenPatchNotesVersion(
                    context,
                    BuildConfig.VERSION_NAME,
                )
                showPatchNotes = false
                navController.navigate(Routes.Settings.route)
            },
        )
    }

    androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wideLayout = maxWidth >= 600.dp
        val effectiveUseSideNav = useSideNavigation || (useBottomNavigation && wideLayout)
        val effectiveSideMode = if (useSideNavigation) {
            navigationMode
        } else {
            com.music.spotui.data.preferences.NavigationMode.NAVIGATION_RAIL
        }
        val effectiveUseBottomNav = useBottomNavigation && !wideLayout

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                MainTopNavigation(
                    navController = navController,
                    visible = bottomBarState.value && useTopNavigation,
                    compact = compactUi,
                    cornerRadius = cornerRadius,
                    onSearchReselected = { searchFocusTrigger++ },
                )
            },
            bottomBar = {
                if (effectiveUseBottomNav) {
                    MainBottomNavigation(
                        navController = navController,
                        bottomBarState = bottomBarState,
                        bottomBarPlayerState = bottomBarPlayerState,
                        compact = compactUi,
                        cornerRadius = cornerRadius,
                        onSearchReselected = { searchFocusTrigger++ },
                    )
                }
            },
        ) { padding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                if (effectiveUseSideNav) {
                    MainSideNavigation(
                        navController = navController,
                        mode = effectiveSideMode,
                        visible = bottomBarState.value,
                        compact = compactUi,
                        cornerRadius = cornerRadius,
                        onSearchReselected = { searchFocusTrigger++ },
                    )
                }
                MyNavHost(
                    navHostController = navController,
                    searchFocusTrigger = searchFocusTrigger,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}


