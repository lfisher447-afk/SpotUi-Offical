package com.music.spotui

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.music.spotui.util.AppDiagnostics
import com.music.spotui.ui.notification.MediaSessionController
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.music.spotui.ui.theme.SpotuiTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                com.music.spotui.ui.notification.PlaybackService.refreshNotification(this)
            }
        }

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            com.music.spotui.accessibility.GameTranslatorEngine.refreshMicPermission(this)
            if (granted) {
                android.widget.Toast.makeText(
                    this,
                    "Microphone enabled for Floater game translation",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?){
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        AppDiagnostics.info("MainActivity", "onCreate")
        // Allow full adaptive portrait + landscape rotation across phones, foldables, and tablets.

        // Connect MediaSessionController via SessionToken + MediaController.Builder.buildAsync():
        // bootstraps the MediaLibraryService, system media notification, and One UI Now Bar cleanly.
        MediaSessionController.connect(this)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        WindowCompat.setDecorFitsSystemWindows(window, false)

        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightNavigationBars = false
        setContent {

            SpotuiTheme {
                // A surface container using the 'background' color from the theme
                    App()

                // New-release check (GitHub): prompts Upgrade / Dismiss / Don't show again.
                com.music.spotui.ui.components.UpdatePrompt()

                // Default link handler prompt: helps user enable open.spotify.com defaults.
                com.music.spotui.ui.components.DefaultAppPrompt()

                // Background battery optimization exemption prompt for One UI / OEM stability.
                com.music.spotui.ui.components.BatteryOptimizationPrompt()

                // Surfaces the latest crash stack trace if the previous session crashed.
                com.music.spotui.ui.components.CrashReportPrompt()
            }
        }

        // Perform throttled background auto-backup if due and a backup directory is configured.
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.music.spotui.util.BackupHelper.performAutoBackupIfDue(applicationContext, force = false) }
                .onFailure { AppDiagnostics.warning("Backup", "Automatic backup failed", it) }
        }

        // Complete an official user-authorized YouTube OAuth callback before
        // processing generic Spotify deep links.
        handleYouTubeOAuthIntent(intent)

        // Handle initial deep link intent if launched via Spotify link
        runCatching { com.music.spotui.util.DeepLinkHandler.handleIntent(intent) }
            .onFailure { AppDiagnostics.warning("DeepLink", "Initial deep-link handling failed", it) }

        handleMicPermissionExtra(intent)
        handleEchoDeepLinkIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // Re-ensure MediaController binding if the background PlaybackService stopped while backgrounded.
        MediaSessionController.connect(this)
        // Promote any resumed or active NovaAc export cleanly to Foreground Service while UI is foreground.
        runCatching {
            com.music.spotui.data.export.NovaAcExportCoordinator.ensureForegroundServiceIfRunning(this)
        }
        // Ask for notification permission (Android 13+) so the media notification shows.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
                .onFailure { AppDiagnostics.warning("Permissions", "Notification permission request failed", it) }
        }
    }

    private fun handleYouTubeOAuthIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "com.music.spotui" || uri.host != "oauth2redirect") return
        val denied = uri.getQueryParameter("error")
        val code = uri.getQueryParameter("code")
        if (!denied.isNullOrBlank()) {
            android.widget.Toast.makeText(this, "YouTube authorization was not granted: $denied", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (code.isNullOrBlank()) return
        lifecycleScope.launch {
            com.music.spotui.data.youtube.YouTubeMusicSync.completeAuthorization(applicationContext, code)
                .onSuccess { android.widget.Toast.makeText(this@MainActivity, "YouTube playlist sync connected.", android.widget.Toast.LENGTH_LONG).show() }
                .onFailure { error ->
                    AppDiagnostics.warning("YouTubeOAuth", "Authorization exchange failed", error)
                    android.widget.Toast.makeText(this@MainActivity, error.message ?: "YouTube authorization failed", android.widget.Toast.LENGTH_LONG).show()
                }
        }
    }

    private fun handleMicPermissionExtra(intent: Intent?) {
        val shouldRequest = intent?.getBooleanExtra(
            com.music.spotui.accessibility.MediaAccessibilityService.EXTRA_REQUEST_MIC_PERMISSION,
            false,
        ) == true
        if (!shouldRequest) return
        intent?.removeExtra(com.music.spotui.accessibility.MediaAccessibilityService.EXTRA_REQUEST_MIC_PERMISSION)
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            com.music.spotui.accessibility.GameTranslatorEngine.refreshMicPermission(this)
        } else {
            runCatching { micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO) }
                .onFailure { AppDiagnostics.warning("Permissions", "Microphone permission request failed", it) }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleYouTubeOAuthIntent(intent)
        runCatching { com.music.spotui.util.DeepLinkHandler.handleIntent(intent) }
            .onFailure { AppDiagnostics.warning("DeepLink", "New deep-link handling failed", it) }
        handleMicPermissionExtra(intent)
        handleEchoDeepLinkIntent(intent)
    }

    private fun handleEchoDeepLinkIntent(intent: Intent?) {
        if (intent?.action == com.music.spotui.echo.recognition.MusicRecognizerTileService.ACTION_OPEN_ECHO_FIND) {
            com.music.spotui.echo.EchoDeepLinkRouter.openRoute(com.music.spotui.ui.navigation.Routes.EchoFind.route)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations &&
            com.music.spotui.data.preferences.isBackgroundExitNotificationEnabled(this)
        ) {
            com.music.spotui.engine.MediaNotificationAdapter.showOrUpdateExitMiniNotification(applicationContext)
        }
    }

    override fun onDestroy() {
        AppDiagnostics.info("MainActivity", "onDestroy")
        // The MediaLibraryService owns the active engine, SpotifyWebPlayer WebView, and
        // notification. Only the UI-side controller connection is released here.
        MediaSessionController.disconnect()
        super.onDestroy()
    }
}



