package com.music.spotui.ui.screens.SpotifyLogin.webview

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import com.music.spotui.ui.screens.SpotifyLogin.adblock.AdvancedAdBlocker
import com.music.spotui.ui.screens.SpotifyLogin.helper.LoginUaProfile
import com.music.spotui.ui.screens.SpotifyLogin.helper.resolveLoginUserAgent

/**
 * Login-focused WebView Kit:
 * - Hardware/software layer rendering for smooth Chromium sign-in pages (prevents black screens)
 * - Fire TV / Amazon Chromium & active WebView provider diagnostics
 * - Third-party cookies, DOM storage, mixed-content compatibility, and multi-window OAuth SSO support
 * - User-Agent switching (System / Mobile Chrome / Desktop Chrome) and cookie/storage helpers
 */
object WebViewKit {
    private const val TAG = "WebViewKit"

    fun isFireTVDevice(context: Context): Boolean {
        val isFireTvHardware = context.packageManager.hasSystemFeature("amazon.hardware.fire_tv")
        val isFireTvModel = Build.MODEL != null && Build.MODEL.startsWith("AFT", ignoreCase = true)
        return isFireTvHardware || isFireTvModel
    }

    fun getWebViewPackageSummary(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return runCatching {
                val pkg = WebView.getCurrentWebViewPackage()
                if (pkg != null) "${pkg.packageName} (${pkg.versionName ?: "unknown"})" else "System WebView"
            }.getOrDefault("System WebView")
        }
        return "Android WebView (SDK ${Build.VERSION.SDK_INT})"
    }

    fun createLoginWebView(
        context: Context,
        isFireTV: Boolean = isFireTVDevice(context),
        uaProfile: LoginUaProfile = LoginUaProfile.SYSTEM_DEFAULT,
        incognito: Boolean = false,
        textZoomPercent: Int = 100,
    ): WebView {
        AdvancedAdBlocker.init(context.applicationContext)
        val webView = WebView(context)
        configureLoginWebView(
            webView = webView,
            context = context,
            isFireTV = isFireTV,
            uaProfile = uaProfile,
            incognito = incognito,
            textZoomPercent = textZoomPercent,
        )
        logWebViewInfo(webView)
        return webView
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun configureLoginWebView(
        webView: WebView,
        context: Context,
        isFireTV: Boolean = isFireTVDevice(context),
        uaProfile: LoginUaProfile = LoginUaProfile.SYSTEM_DEFAULT,
        incognito: Boolean = false,
        textZoomPercent: Int = 100,
    ) {
        AdvancedAdBlocker.init(context.applicationContext)
        if (webView.layoutParams == null) {
            webView.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val isHardwareAccelerated =
            (context.applicationInfo.flags and ApplicationInfo.FLAG_HARDWARE_ACCELERATED) != 0

        if (!isFireTV) {
            if (isHardwareAccelerated) {
                webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            } else {
                webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            }
        }

        runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(webView, true)
        }

        webView.isFocusable = true
        webView.isFocusableInTouchMode = true

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            allowFileAccess = true
            allowContentAccess = true
            setSupportZoom(true)
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            cacheMode = if (incognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            textZoom = textZoomPercent.coerceIn(50, 200)
            userAgentString = resolveLoginUserAgent(context, uaProfile)
        }
    }

    fun flushCookies() {
        runCatching { CookieManager.getInstance().flush() }
    }

    fun clearAllSessionData(webView: WebView? = null) {
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            webView?.clearCache(true)
            webView?.clearHistory()
        }
    }

    fun logWebViewInfo(webView: WebView) {
        try {
            Log.i(TAG, "[WebView] Implementation: ${webView.javaClass.name}, provider=${getWebViewPackageSummary()}")
        } catch (e: Exception) {
            Log.w(TAG, "[WebView] Error logging WebView details: ${e.message}")
        }
    }
}
