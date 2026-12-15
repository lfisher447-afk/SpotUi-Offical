@file:Suppress("TooManyFunctions", "LongMethod")

package com.music.spotui.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.music.spotui.R
import com.music.spotui.data.api.SpotifyTokenProvider
import com.music.spotui.data.preferences.setDeezerArl
import com.music.spotui.data.preferences.setYoutubeCookie
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.screens.SpotifyLogin.helper.LOGIN_BACKGROUND_DARK
import com.music.spotui.ui.screens.SpotifyLogin.helper.LOGIN_SPOTIFY_GREEN
import com.music.spotui.ui.screens.SpotifyLogin.helper.LOGIN_TEXT_SECONDARY
import com.music.spotui.ui.screens.SpotifyLogin.helper.LoginSessionInspector
import com.music.spotui.ui.screens.SpotifyLogin.helper.openSpotifyInChromeCustomTab
import com.music.spotui.ui.screens.SpotifyLogin.helper.parseSpotifyCookiesFromText
import com.music.spotui.ui.screens.SpotifyLogin.module.AuthBrowserEnginePanel
import com.music.spotui.ui.screens.SpotifyLogin.module.AuthEcosystemStatusBanner
import com.music.spotui.ui.screens.SpotifyLogin.module.LocalUrlLoginCard
import com.music.spotui.ui.screens.SpotifyLogin.module.MultiPlatformTokensCard
import com.music.spotui.ui.screens.SpotifyLogin.module.NativeWebViewAuthCard
import com.music.spotui.ui.screens.SpotifyLogin.page.DeezerLoginActivity
import com.music.spotui.ui.screens.SpotifyLogin.page.LocalLoginSubmission
import com.music.spotui.ui.screens.SpotifyLogin.page.LocalLoginWebServer
import com.music.spotui.ui.screens.SpotifyLogin.page.SpotifyNativeWebActivity
import com.music.spotui.ui.screens.SpotifyLogin.page.YouTubeMusicWebActivity
import com.music.spotui.util.localizedUiText
import com.music.spotui.util.uiLocalized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.eclipse.Mrbean.jetty.JettyMrbeanRuntime
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

private enum class AuthMethodTab(
    val title: String,
    val icon: ImageVector,
    val tag: String,
) {
    WEBVIEW("WebView", Icons.Default.Public, "login_tab_webview"),
    NATIVE_WEBVIEW("Native WebView", Icons.Default.Language, "login_tab_native_webview"),
    COOKIE("Cookie Login", Icons.Default.Cookie, "login_tab_cookie"),
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SpotifyLoginScreen(navController: NavController) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val language = com.music.spotui.data.preferences.SpotidroidLanguage.current
    fun message(value: String) = localizedUiText(value, language)

    LaunchedEffect(Unit) {
        JettyMrbeanRuntime.ensureInitialized(context.applicationContext)
    }

    var active by remember { mutableStateOf(true) }
    DisposableEffect(Unit) {
        onDispose {
            active = false
            LocalLoginWebServer.stop()
        }
    }

    var selectedTab by remember { mutableStateOf(AuthMethodTab.WEBVIEW) }
    var rejectedCookie by remember { mutableStateOf<String?>(null) }
    var showLocalBridgeInCookie by remember { mutableStateOf(false) }

    var isProcessing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }
    var hasError by remember { mutableStateOf(false) }
    var authStatusRefreshTick by remember { mutableIntStateOf(0) }

    val tokenFetchStarted = remember { AtomicBoolean(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val serverState by LocalLoginWebServer.state.collectAsStateWithLifecycle()
    val jettySnap by JettyMrbeanRuntime.snapshot.collectAsStateWithLifecycle()
    val authStatus = remember(authStatusRefreshTick) { LoginSessionInspector.inspect(context) }

    val navigateToHome: () -> Unit = {
        if (com.music.spotui.di.SongPlayer.webPlayerEnabled &&
            com.music.spotui.data.preferences.isWebPlaybackEnabled(context)
        ) {
            runCatching {
                com.music.spotui.di.SpotifyWebPlayer.refreshLogin(context)
            }.onFailure { Timber.w(it, "Spotify playback session refresh deferred") }
        }
        navController.navigate(Routes.Home.route) {
            popUpTo(Routes.Login.route) { inclusive = true }
            launchSingleTop = true
        }
    }

    val submitSpotifyPayload: (String) -> Unit = submit@{ rawPayload ->
        val (spDc, spKey) = parseSpotifyCookiesFromText(rawPayload)
        if (spDc.isBlank()) {
            hasError = true
            statusMessage = "No valid sp_dc cookie found in input"
            return@submit
        }
        if (tokenFetchStarted.compareAndSet(false, true)) {
            finishLogin(
                spDc = spDc,
                spKey = spKey,
                view = webViewRef,
                context = context.applicationContext,
                scope = scope,
                setProcessing = { isProcessing = it },
                setStatus = { statusMessage = it },
                setError = { hasError = it },
                tokenFetchStarted = tokenFetchStarted,
                onSuccess = navigateToHome,
                localize = ::message,
                isActive = { active },
                onRejected = { rejectedCookie = it },
            )
        }
    }

    val nativeSpotifyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        authStatusRefreshTick++
        if (res.resultCode == Activity.RESULT_OK) {
            val spDc = res.data?.getStringExtra(SpotifyNativeWebActivity.EXTRA_CAPTURED_SP_DC).orEmpty()
            val spKey = res.data?.getStringExtra(SpotifyNativeWebActivity.EXTRA_CAPTURED_SP_KEY).orEmpty()
            if (spDc.isNotBlank()) {
                submitSpotifyPayload("sp_dc=$spDc; sp_key=$spKey")
            }
        }
    }

    val nativeExternalLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        authStatusRefreshTick++
    }

    // Listen for live cookie submissions when the Local Cookie Bridge is toggled inside Cookie Login
    LaunchedEffect(Unit) {
        LocalLoginWebServer.submissions.collectLatest { submission ->
            when (submission) {
                is LocalLoginSubmission.SpotifyCookie -> {
                    submitSpotifyPayload("sp_dc=${submission.spDc}; sp_key=${submission.spKey}")
                }
                is LocalLoginSubmission.YouTubeCookie -> {
                    setYoutubeCookie(context.applicationContext, submission.cookieHeader)
                    authStatusRefreshTick++
                    statusMessage = "YouTube Music session saved"
                    hasError = false
                }
                is LocalLoginSubmission.DeezerArl -> {
                    setDeezerArl(context.applicationContext, submission.arl)
                    authStatusRefreshTick++
                    statusMessage = "Deezer ARL saved"
                    hasError = false
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF101827), Color(LOGIN_BACKGROUND_DARK), Color(0xFF06080D)),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Branded Top Bar with App Logo + Eclipse MrBean Jetty Indicator
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                if (navController.previousBackStackEntry != null) {
                    IconButton(
                        onClick = { navController.popBackStack() },
                        modifier = Modifier.size(48.dp).testTag("login_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = uiLocalized("Back"),
                            tint = Color.White,
                        )
                    }
                }
                Image(
                    painter = painterResource(id = R.drawable.spotui_logo_main),
                    contentDescription = "SpotUI Logo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape),
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = if (isProcessing || statusMessage.isNotBlank()) statusMessage else "SpotUI Auth Studio",
                        color = if (hasError) Color(0xFFFF6B7A) else Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "WebView · Native WebView · Cookie · MrBean Jetty (${jettySnap.mbeanCount} MBeans)",
                        color = Color(LOGIN_TEXT_SECONDARY),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (isProcessing) {
                CircularProgressIndicator(
                    color = Color(LOGIN_SPOTIFY_GREEN),
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(28.dp).padding(end = 4.dp),
                )
            } else {
                IconButton(
                    onClick = {
                        runCatching {
                            CookieManager.getInstance().removeAllCookies(null)
                            CookieManager.getInstance().flush()
                        }
                        rejectedCookie = null
                        hasError = false
                        statusMessage = "Browser cookies cleared"
                    },
                    modifier = Modifier.size(48.dp).testTag("login_clear_cookies_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = "Reset WebView Cookies",
                        tint = Color(LOGIN_TEXT_SECONDARY),
                    )
                }
            }
        }

        // Pure 3-Tab Switcher: WebView | Native WebView | Cookie Login
        PrimaryTabRow(
            selectedTabIndex = selectedTab.ordinal,
            containerColor = Color.Transparent,
            contentColor = Color(LOGIN_SPOTIFY_GREEN),
            divider = {},
        ) {
            AuthMethodTab.entries.forEach { tab ->
                val selected = selectedTab == tab
                Tab(
                    selected = selected,
                    onClick = { selectedTab = tab },
                    modifier = Modifier.height(48.dp).testTag(tab.tag),
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = null,
                                tint = if (selected) Color(LOGIN_SPOTIFY_GREEN) else Color(LOGIN_TEXT_SECONDARY),
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = tab.title,
                                color = if (selected) Color.White else Color(LOGIN_TEXT_SECONDARY),
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                )
            }
        }

        // Body Content
        when (selectedTab) {
            AuthMethodTab.WEBVIEW -> {
                AuthBrowserEnginePanel(
                    context = context,
                    localPortalUrl = if (serverState.isRunning) serverState.loopbackUrl else null,
                    isProcessingAuth = isProcessing,
                    rejectedSpotifyCookie = rejectedCookie,
                    onSpotifySessionCaptured = { spDc, spKey, wv ->
                        webViewRef = wv
                        if (tokenFetchStarted.compareAndSet(false, true)) {
                            finishLogin(
                                spDc = spDc,
                                spKey = spKey,
                                view = wv,
                                context = context.applicationContext,
                                scope = scope,
                                setProcessing = { isProcessing = it },
                                setStatus = { statusMessage = it },
                                setError = { hasError = it },
                                tokenFetchStarted = tokenFetchStarted,
                                onSuccess = navigateToHome,
                                localize = ::message,
                                isActive = { active },
                                onRejected = { rejectedCookie = it },
                            )
                        }
                    },
                    onYoutubeCookieCaptured = { cookieHeader ->
                        setYoutubeCookie(context.applicationContext, cookieHeader)
                        authStatusRefreshTick++
                        statusMessage = "YouTube Music session synced from WebView"
                        hasError = false
                    },
                    onDeezerArlCaptured = { arl ->
                        setDeezerArl(context.applicationContext, arl)
                        authStatusRefreshTick++
                        statusMessage = "Deezer ARL synced from WebView"
                        hasError = false
                    },
                    onSwitchToLocalUrl = { selectedTab = AuthMethodTab.NATIVE_WEBVIEW },
                )
            }

            AuthMethodTab.NATIVE_WEBVIEW -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AuthEcosystemStatusBanner(status = authStatus)
                    NativeWebViewAuthCard(
                        status = authStatus,
                        context = context,
                        onLaunchSpotifyNativeWebView = {
                            nativeSpotifyLauncher.launch(Intent(context, SpotifyNativeWebActivity::class.java))
                        },
                        onLaunchYtmNativeWebView = {
                            nativeExternalLauncher.launch(Intent(context, YouTubeMusicWebActivity::class.java))
                        },
                        onLaunchDeezerNativeWebView = {
                            nativeExternalLauncher.launch(Intent(context, DeezerLoginActivity::class.java))
                        },
                        onPasteFromClipboard = { clip -> submitSpotifyPayload(clip) },
                    )
                }
            }

            AuthMethodTab.COOKIE -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AuthEcosystemStatusBanner(status = authStatus)
                    MultiPlatformTokensCard(
                        context = context,
                        onSubmitSpotifyCookie = { raw -> submitSpotifyPayload(raw) },
                        onSaveYoutubeCookie = { raw ->
                            setYoutubeCookie(context.applicationContext, raw.trim())
                            authStatusRefreshTick++
                            statusMessage = "YouTube Music cookie saved"
                            hasError = false
                            Toast.makeText(context, "YouTube Music cookie saved", Toast.LENGTH_SHORT).show()
                        },
                        onSaveDeezerArl = { raw ->
                            setDeezerArl(context.applicationContext, raw.trim())
                            authStatusRefreshTick++
                            statusMessage = "Deezer ARL saved"
                            hasError = false
                            Toast.makeText(context, "Deezer ARL saved", Toast.LENGTH_SHORT).show()
                        },
                    )

                    OutlinedButton(
                        onClick = {
                            showLocalBridgeInCookie = !showLocalBridgeInCookie
                            if (showLocalBridgeInCookie && !serverState.isRunning) {
                                scope.launch(Dispatchers.IO) {
                                    LocalLoginWebServer.start(allowLan = false)
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("toggle_local_cookie_bridge_button"),
                    ) {
                        Icon(Icons.Default.Http, contentDescription = null, tint = Color(LOGIN_SPOTIFY_GREEN))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (showLocalBridgeInCookie) "Hide Local URL Cookie Bridge" else "Local URL Cookie Bridge (Optional PC/Phone Transfer)",
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = if (showLocalBridgeInCookie) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = Color.White,
                        )
                    }

                    AnimatedVisibility(visible = showLocalBridgeInCookie) {
                        LocalUrlLoginCard(
                            context = context,
                            serverState = serverState,
                            onStartServer = { allowLan ->
                                scope.launch(Dispatchers.IO) {
                                    LocalLoginWebServer.start(allowLan = allowLan)
                                }
                            },
                            onStopServer = { LocalLoginWebServer.stop() },
                            onOpenLocalUrl = { url -> openSpotifyInChromeCustomTab(context, url) },
                        )
                    }
                }
            }
        }
    }
}

private fun finishLogin(
    spDc: String,
    spKey: String,
    view: WebView?,
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    setProcessing: (Boolean) -> Unit,
    setStatus: (String) -> Unit,
    setError: (Boolean) -> Unit,
    tokenFetchStarted: AtomicBoolean,
    onSuccess: () -> Unit,
    localize: (String) -> String,
    isActive: () -> Boolean,
    onRejected: (String) -> Unit,
) {
    setProcessing(true)
    setError(false)
    setStatus(localize("Connecting…"))
    scope.launch {
        var succeeded = false
        try {
            val result = kotlinx.coroutines.withTimeout(45_000) {
                withContext(Dispatchers.IO) { SpotifyTokenProvider.signIn(context, spDc.trim(), spKey) }
            }
            result.getOrThrow()
            if (!isActive()) return@launch
            runCatching { view?.stopLoading() }
            onSuccess()
            succeeded = true
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            if (isActive()) {
                setError(true)
                setStatus(localize("Spotify took too long to respond. Try again."))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Timber.w("Spotify login failed: %s", failure.javaClass.simpleName)
            if (isActive()) {
                setError(true)
                setStatus(localize("Could not sign in to Spotify. Check your connection and try again."))
            }
        } finally {
            tokenFetchStarted.set(false)
            if (isActive()) {
                setProcessing(false)
                if (!succeeded) onRejected(spDc)
            }
        }
    }
}
