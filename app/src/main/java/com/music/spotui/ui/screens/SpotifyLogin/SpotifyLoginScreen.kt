/*
 * EchoMusic (2026)
 * © Chartreux Westia — github.com/koiverse
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 *
 * Adapted from Vivi Music (vivimusic Project (C) 2026, GPL-3.0)
 * https://github.com/vivizzz007/vivi-music
 *
 * Ported to SpotUi: Echo-only UI helpers replaced with plain Material3 / Compose equivalents.
 */

package com.music.spotui.ui.screens.SpotifyLogin

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Spotify web login. Shows Spotify's login page in a WebView and reports the `sp_dc` / `sp_key`
 * cookies once they appear, then navigates back.
 *
 * Use [SpotifyWebLoginScreen] for the ready-made version that also saves the session.
 */
@SuppressLint("ClickableViewAccessibility")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyLoginScreen(
    navController: NavController,
    onCookiesCaptured: (spDc: String, spKey: String) -> Unit,
) {
    var activeWebView by remember { mutableStateOf<WebView?>(null) }
    val containerHolder = remember { arrayOfNulls<FrameLayout>(1) }

    DisposableEffect(Unit) {
        onDispose {
            // Destroys the login WebView and any popup WebViews, not just the active one.
            containerHolder[0]?.destroySpotifyLoginWebViews()
            containerHolder[0] = null
            activeWebView = null
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Log in to Spotify") },
            navigationIcon = {
                IconButton(onClick = { navController.navigateUp() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
        )

        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f).navigationBarsPadding().imePadding(),
            factory = { context ->
                val container = FrameLayout(context)
                containerHolder[0] = container
                val loginWebView =
                    createSpotifyLoginWebView(
                        container = container,
                        onCookiesCaptured = { spDc, spKey ->
                            onCookiesCaptured(spDc, spKey)
                            navController.navigateUp()
                        },
                        onActiveWebViewChanged = { active -> activeWebView = active },
                    )
                loginWebView.setOnTouchListener { v, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                            v.parent.requestDisallowInterceptTouchEvent(true)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            v.parent.requestDisallowInterceptTouchEvent(false)
                    }
                    false
                }
                container.addView(
                    loginWebView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                container
            },
        )
    }

    // canGoBack() changes as the user browses, so it must be checked when back is pressed.
    BackHandler {
        val webView = activeWebView
        if (webView != null && webView.canGoBack()) {
            webView.goBack()
        } else {
            navController.navigateUp()
        }
    }
}

/**
 * Self-contained Spotify web login: captures the cookies, verifies them against Spotify, and
 * saves the session. Navigate to it with `Routes.SpotifyWebLogin.route`.
 */
@Composable
fun SpotifyWebLoginScreen(navController: NavController) {
    val appContext = LocalContext.current.applicationContext
    SpotifyLoginScreen(navController) { spDc, spKey ->
        // The screen closes as soon as the cookies are captured, so saving must outlive it.
        SpotifySessionManager.launch {
            val result = SpotifyImportRepository.connectWithCookies(appContext, spDc, spKey)
            withContext(Dispatchers.Main) {
                val message =
                    result.fold(
                        onSuccess = { "Connected to Spotify as ${it.accountName ?: "your account"}" },
                        onFailure = { "Spotify login failed: ${it.message ?: "unknown error"}" },
                    )
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            }
        }
    }
}
