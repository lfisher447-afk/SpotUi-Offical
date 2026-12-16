package com.music.spotui.ui.screens.SpotifyLogin

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Message
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import com.metrolist.innertube.YouTube
import com.music.spotui.data.preferences.setYoutubeCookie
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * YouTube Music / Google Account WebView Login Screen ported directly from login.zip's LoginScreen.kt.
 * Captures `music.youtube.com` cookies, `VISITOR_DATA`, and `DATASYNC_ID`, updates InnerTube and
 * SpotUI's persistent YouTube cookie store, and saves the account profile.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(navController: NavController) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var visitorData by remember { mutableStateOf(LoginPreferenceKeys.getString(context, LoginPreferenceKeys.VISITOR_DATA_KEY)) }
    var dataSyncId by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var hasCompletedLogin by remember { mutableStateOf(false) }

    fun isAllowedLoginHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "accounts.google.com" ||
            h.endsWith(".google.com") ||
            h == "google.com" ||
            h == "music.youtube.com" ||
            h.endsWith(".youtube.com") ||
            h == "youtube.com" ||
            h.endsWith(".gstatic.com") ||
            h.endsWith(".googleapis.com")
    }

    fun processSuccessfulAuth(rawCookie: String) {
        if (hasCompletedLogin) return
        hasCompletedLogin = true
        coroutineScope.launch {
            withContext(Dispatchers.IO) {
                setYoutubeCookie(context, rawCookie)
                YouTube.cookie = rawCookie
                if (visitorData.isNotBlank()) YouTube.visitorData = visitorData
                YouTube.dataSyncId = dataSyncId.ifBlank { null }
            }

            val accountInfo = withContext(Dispatchers.IO) {
                runCatching { YouTube.accountInfo().getOrNull() }.getOrNull()
            }

            val saved = SavedYtAccountData(
                name = accountInfo?.name?.takeIf { it.isNotBlank() } ?: "YouTube Music",
                email = accountInfo?.email.orEmpty(),
                channelHandle = accountInfo?.channelHandle.orEmpty(),
                cookie = rawCookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                avatarUrl = accountInfo?.thumbnailUrl.orEmpty(),
            )
            LoginPreferenceKeys.upsertYtAccount(context, saved)

            webView?.apply {
                stopLoading()
                clearHistory()
                clearCache(true)
                clearFormData()
            }
            Toast.makeText(context, "Logged in as ${saved.name}", Toast.LENGTH_SHORT).show()
            navController.navigateUp()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            webView = null
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Log in to YouTube Music") },
                navigationIcon = {
                    IconButton(
                        onClick = { navController.navigateUp() },
                        modifier = Modifier.testTag("yt_login_back"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            factory = { webViewContext ->
                WebView(webViewContext).apply {
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            val url = request.url ?: return false
                            val host = url.host?.lowercase().orEmpty()
                            val scheme = url.scheme?.lowercase().orEmpty()
                            if (scheme != "http" && scheme != "https") {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                                return true
                            }
                            if (isAllowedLoginHost(host)) return false
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                            return true
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            fun completeLoginIfReady() {
                                val musicCookie = CookieManager.getInstance().getCookie("https://music.youtube.com")
                                val currentCookie = if (!url.isNullOrEmpty()) CookieManager.getInstance().getCookie(url) else null
                                val effectiveCookie = musicCookie ?: currentCookie
                                val isYouTubeMusic = url?.startsWith("https://music.youtube.com") == true
                                val hasAuthToken = effectiveCookie?.contains("SAPISID") == true ||
                                    effectiveCookie?.contains("__Secure-3PSID") == true ||
                                    effectiveCookie?.contains("LOGIN_INFO") == true
                                if ((isYouTubeMusic || (url?.contains("youtube.com") == true && hasAuthToken)) &&
                                    !hasCompletedLogin &&
                                    effectiveCookie != null
                                ) {
                                    processSuccessfulAuth(effectiveCookie)
                                }
                            }

                            if (url?.contains("youtube.com") == true) {
                                evaluateJavascript(
                                    "(function() { return (window.yt && window.yt.config_) ? window.yt.config_.VISITOR_DATA : ''; })();",
                                ) { value ->
                                    val unquoted = value?.removeSurrounding("\"")
                                    if (!unquoted.isNullOrEmpty() && unquoted != "null") {
                                        visitorData = unquoted
                                    }
                                }
                                evaluateJavascript(
                                    "(function() { return (window.yt && window.yt.config_) ? window.yt.config_.DATASYNC_ID : ''; })();",
                                ) { value ->
                                    val unquoted = value?.removeSurrounding("\"")
                                    if (!unquoted.isNullOrEmpty() && unquoted != "null") {
                                        dataSyncId = unquoted.substringBefore("||")
                                    }
                                    completeLoginIfReady()
                                }
                            }
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: Message?,
                        ): Boolean {
                            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                            transport.webView = view
                            resultMsg.sendToTarget()
                            return true
                        }

                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                            Timber.d("Login WebView: ${consoleMessage?.message()}")
                            return super.onConsoleMessage(consoleMessage)
                        }
                    }
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        javaScriptCanOpenWindowsAutomatically = true
                        setSupportMultipleWindows(true)
                        allowFileAccess = false
                        allowContentAccess = false
                        setSupportZoom(true)
                        builtInZoomControls = true
                        displayZoomControls = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        val defaultUa = userAgentString ?: WebSettings.getDefaultUserAgent(context)
                        userAgentString = defaultUa.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
                    }
                    addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun onRetrieveVisitorData(newVisitorData: String?) {
                                if (newVisitorData != null) visitorData = newVisitorData
                            }

                            @JavascriptInterface
                            fun onRetrieveDataSyncId(newDataSyncId: String?) {
                                if (newDataSyncId != null) dataSyncId = newDataSyncId.substringBefore("||")
                            }
                        },
                        "Android",
                    )
                    webView = this
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(this, true)
                    cookieManager.removeAllCookies(null)
                    cookieManager.flush()
                    loadUrl("https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com")
                }
            },
        )
    }

    BackHandler(enabled = webView?.canGoBack() == true) {
        webView?.goBack()
    }
}
