package com.music.spotui.ui.screens.SpotifyLogin.page

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Message
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.music.spotui.data.preferences.setDeezerArl
import com.music.spotui.data.preferences.setYoutubeCookie
import com.music.spotui.ui.screens.SpotifyLogin.adblock.AdvancedAdBlocker
import com.music.spotui.ui.screens.SpotifyLogin.helper.AuthBrowserWebLibs
import com.music.spotui.ui.screens.SpotifyLogin.module.AuthWebStudioEngine
import com.music.spotui.ui.screens.SpotifyLogin.webview.LoginWebViewClient
import com.music.spotui.ui.screens.SpotifyLogin.webview.WebViewKit

/**
 * Shared configured Chromium WebView host for YouTube Music and Deezer sign-in Activities.
 * Fixes black-screen rendering by configuring hardware rendering, Chromium user agent,
 * DOM storage, third-party cookies, popup window transport, toolbar navigation, and
 * automatic session persistence.
 */
@SuppressLint("SetJavaScriptEnabled")
internal fun buildConfiguredLoginWebViewHost(
    activity: Activity,
    initialUrl: String,
    serviceTitle: String,
    onCookiesUpdated: (url: String, cookies: String) -> Boolean,
    onDoneClicked: (WebView?) -> Unit,
): View {
    val root = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.parseColor("#0B0E14"))
        fitsSystemWindows = true
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }

    val toolbar = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#141925"))
        setPadding(16, 12, 16, 12)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }

    val titleView = TextView(activity).apply {
        text = serviceTitle
        setTextColor(Color.WHITE)
        textSize = 15f
        setPadding(12, 0, 12, 0)
        maxLines = 1
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    var webViewRef: WebView? = null

    fun makeNavButton(label: String, bgHex: String = "#222A3D", fgHex: String = "#FFFFFF", onClick: () -> Unit): Button =
        Button(activity).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.parseColor(fgHex))
            setBackgroundColor(Color.parseColor(bgHex))
            minWidth = (48 * resources.displayMetrics.density).toInt()
            minHeight = (48 * resources.displayMetrics.density).toInt()
            setPadding(20, 0, 20, 0)
            setOnClickListener { onClick() }
        }

    val backBtn = makeNavButton("←") {
        webViewRef?.let { if (it.canGoBack()) it.goBack() else activity.finish() }
    }
    val reloadBtn = makeNavButton("↻") {
        webViewRef?.reload()
    }
    val doneBtn = makeNavButton("Save & Done", bgHex = "#1ED760", fgHex = "#041309") {
        onDoneClicked(webViewRef)
    }

    toolbar.addView(backBtn)
    toolbar.addView(titleView)
    toolbar.addView(reloadBtn)
    toolbar.addView(doneBtn)

    val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        isIndeterminate = false
        max = 100
        visibility = View.VISIBLE
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 8)
    }

    val cookieManager = CookieManager.getInstance().apply {
        setAcceptCookie(true)
    }

    fun createWebView(): WebView {
        AuthWebStudioEngine.initAdBlocker(activity)
        val wv = WebViewKit.createLoginWebView(context = activity).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setBackgroundColor(Color.WHITE)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressBar.progress = newProgress
                    progressBar.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    val clean = title?.trim().orEmpty()
                    if (clean.isNotBlank()) titleView.text = clean
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?,
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport
                    if (transport != null && view != null) {
                        val popupBridge = WebView(activity)
                        popupBridge.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                                val popupUrl = req?.url?.toString().orEmpty()
                                if (popupUrl.startsWith("http://") || popupUrl.startsWith("https://")) {
                                    view.loadUrl(popupUrl)
                                }
                                runCatching { popupBridge.destroy() }
                                return true
                            }
                        }
                        transport.webView = popupBridge
                        resultMsg.sendToTarget()
                        return true
                    }
                    return false
                }
            }
            webViewClient = LoginWebViewClient(
                enableTrackerBlocking = true,
                onPageStartedCallback = { _, _ ->
                    progressBar.visibility = View.VISIBLE
                },
                onPageFinishedCallback = { view, url ->
                    progressBar.visibility = View.GONE
                    WebViewKit.attachBlankRenderWatchdog(view)
                    val finalUrl = url ?: initialUrl
                    if (!AdvancedAdBlocker.isAuthSafeUrl(finalUrl)) {
                        view?.evaluateJavascript(AuthBrowserWebLibs.buildSafeRuntimeScript(), null)
                    }
                    WebViewKit.flushCookies()
                    val cookies = runCatching { cookieManager.getCookie(finalUrl) }.getOrNull().orEmpty()
                    onCookiesUpdated(finalUrl, cookies)
                },
                onErrorCallback = { msg ->
                    progressBar.visibility = View.GONE
                    Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                },
                onRenderProcessGoneCallback = { view, _ ->
                    val lastUrl = view?.url ?: initialUrl
                    root.removeView(view)
                    runCatching { view?.destroy() }
                    val replacement = createWebView()
                    webViewRef = replacement
                    root.addView(replacement)
                    replacement.loadUrl(lastUrl)
                    true
                },
            )
        }
        wv.onResume()
        wv.resumeTimers()
        return wv
    }

    val webView = createWebView()
    webViewRef = webView

    root.addView(toolbar)
    root.addView(progressBar)
    root.addView(webView)
    webView.loadUrl(initialUrl)
    return root
}

class SpotifyNativeWebActivity : Activity() {
    companion object {
        const val EXTRA_CAPTURED_SP_DC = "spotui_captured_sp_dc"
        const val EXTRA_CAPTURED_SP_KEY = "spotui_captured_sp_key"
        private const val SPOTIFY_LOGIN_URL =
            "https://accounts.spotify.com/en/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
    }

    private var captured = false
    private var rootView: View? = null

    private fun extractCookiePair(): Pair<String, String> = runCatching {
        val cm = CookieManager.getInstance()
        val domains = listOf(
            "https://open.spotify.com",
            "https://accounts.spotify.com",
            "https://spotify.com",
        )
        var dc = ""
        var key = ""
        for (domain in domains) {
            val header = cm.getCookie(domain).orEmpty()
            if (header.isBlank()) continue
            header.split(";").forEach { part ->
                val kv = part.trim().split("=", limit = 2)
                if (kv.size == 2) {
                    val k = kv[0].trim()
                    val v = kv[1].trim()
                    if (k == "sp_dc" && v.isNotBlank() && dc.isBlank()) dc = v
                    if (k == "sp_key" && v.isNotBlank() && key.isBlank()) key = v
                }
            }
        }
        dc to key
    }.getOrDefault("" to "")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.ensureInitialized(applicationContext)
        val view = buildConfiguredLoginWebViewHost(
            activity = this,
            initialUrl = SPOTIFY_LOGIN_URL,
            serviceTitle = "Spotify Native WebView",
            onCookiesUpdated = { _, _ ->
                val (dc, key) = extractCookiePair()
                if (dc.isNotBlank() && !captured) {
                    captured = true
                    setResult(
                        RESULT_OK,
                        android.content.Intent().apply {
                            putExtra(EXTRA_CAPTURED_SP_DC, dc)
                            putExtra(EXTRA_CAPTURED_SP_KEY, key)
                        },
                    )
                    Toast.makeText(this, "Spotify Native WebView session captured!", Toast.LENGTH_SHORT).show()
                    finish()
                    true
                } else {
                    false
                }
            },
            onDoneClicked = {
                val (dc, key) = extractCookiePair()
                if (dc.isNotBlank()) {
                    setResult(
                        RESULT_OK,
                        android.content.Intent().apply {
                            putExtra(EXTRA_CAPTURED_SP_DC, dc)
                            putExtra(EXTRA_CAPTURED_SP_KEY, key)
                        },
                    )
                }
                finish()
            },
        )
        rootView = view
        setContentView(view)
    }

    override fun onResume() {
        super.onResume()
        val ll = rootView as? LinearLayout ?: return
        for (i in 0 until ll.childCount) {
            (ll.getChildAt(i) as? WebView)?.apply {
                onResume()
                resumeTimers()
            }
        }
    }
}

class YouTubeMusicWebActivity : Activity() {
    private var captured = false
    private var rootView: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.ensureInitialized(applicationContext)
        val view = buildConfiguredLoginWebViewHost(
            activity = this,
            initialUrl = "https://music.youtube.com/",
            serviceTitle = "YouTube Music Native WebView",
            onCookiesUpdated = { _, _ ->
                val ytmCookies = runCatching {
                    CookieManager.getInstance().getCookie("https://music.youtube.com")
                }.getOrNull().orEmpty()
                if (ytmCookies.contains("SAPISID=") || ytmCookies.contains("__Secure-3PAPISID=") || ytmCookies.contains("SID=")) {
                    setYoutubeCookie(this, ytmCookies)
                    if (!captured) {
                        captured = true
                        Toast.makeText(this, "YouTube Music session captured!", Toast.LENGTH_SHORT).show()
                    }
                    true
                } else {
                    false
                }
            },
            onDoneClicked = {
                val ytmCookies = runCatching {
                    CookieManager.getInstance().getCookie("https://music.youtube.com")
                }.getOrNull().orEmpty()
                if (ytmCookies.isNotBlank()) {
                    setYoutubeCookie(this, ytmCookies)
                    Toast.makeText(this, "YouTube Music cookies saved", Toast.LENGTH_SHORT).show()
                }
                finish()
            },
        )
        rootView = view
        setContentView(view)
    }

    override fun onResume() {
        super.onResume()
        val ll = rootView as? LinearLayout ?: return
        for (i in 0 until ll.childCount) {
            (ll.getChildAt(i) as? WebView)?.apply {
                onResume()
                resumeTimers()
            }
        }
    }
}

class DeezerLoginActivity : Activity() {
    private var captured = false
    private var rootView: View? = null

    companion object {
        fun extractArlFromCookieHeader(cookieHeader: String?): String? {
            if (cookieHeader.isNullOrBlank()) return null
            cookieHeader.split(";").forEach { part ->
                val kv = part.trim().split("=", limit = 2)
                if (kv.size == 2 && kv[0].trim().equals("arl", ignoreCase = true)) {
                    val valTrim = kv[1].trim()
                    if (valTrim.isNotBlank()) return valTrim
                }
            }
            return null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.ensureInitialized(applicationContext)
        val view = buildConfiguredLoginWebViewHost(
            activity = this,
            initialUrl = "https://www.deezer.com/login",
            serviceTitle = "Deezer Native WebView",
            onCookiesUpdated = { _, _ ->
                val dzCookies = runCatching {
                    CookieManager.getInstance().getCookie("https://www.deezer.com")
                }.getOrNull()
                val arl = extractArlFromCookieHeader(dzCookies)
                if (!arl.isNullOrBlank()) {
                    setDeezerArl(this, arl)
                    if (!captured) {
                        captured = true
                        Toast.makeText(this, "Deezer ARL session saved!", Toast.LENGTH_SHORT).show()
                    }
                    true
                } else {
                    false
                }
            },
            onDoneClicked = {
                val dzCookies = runCatching {
                    CookieManager.getInstance().getCookie("https://www.deezer.com")
                }.getOrNull()
                val arl = extractArlFromCookieHeader(dzCookies)
                if (!arl.isNullOrBlank()) {
                    setDeezerArl(this, arl)
                    Toast.makeText(this, "Deezer ARL updated", Toast.LENGTH_SHORT).show()
                }
                finish()
            },
        )
        rootView = view
        setContentView(view)
    }

    override fun onResume() {
        super.onResume()
        val ll = rootView as? LinearLayout ?: return
        for (i in 0 until ll.childCount) {
            (ll.getChildAt(i) as? WebView)?.apply {
                onResume()
                resumeTimers()
            }
        }
    }
}
