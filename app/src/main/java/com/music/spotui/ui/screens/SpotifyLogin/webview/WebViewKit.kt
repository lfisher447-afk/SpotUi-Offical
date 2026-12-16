package com.music.spotui.ui.screens.SpotifyLogin.webview

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Color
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
 * - Safe Chromium compositor layer handling (avoids pre-attach LAYER_TYPE_HARDWARE black frames)
 * - Opaque white canvas + ForceDark/AlgorithmicDarkening suppression for OAuth/CAPTCHA pages
 * - Blank-frame paint watchdog with automatic invalidate & software-layer recovery
 * - Third-party cookies, DOM storage, mixed-content compatibility, and multi-window OAuth SSO support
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
        org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.ensureInitialized(context.applicationContext)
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
        org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.ensureInitialized(context.applicationContext)
        AdvancedAdBlocker.init(context.applicationContext)
        if (webView.layoutParams == null) {
            webView.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        // Keep opaque white canvas so OAuth/YouTube/CAPTCHA pages that omit body background
        // never render dark text against a dark surface or blank compositor texture.
        webView.setBackgroundColor(Color.WHITE)

        val isHardwareAccelerated =
            (context.applicationInfo.flags and ApplicationInfo.FLAG_HARDWARE_ACCELERATED) != 0

        // Avoid forcing LAYER_TYPE_HARDWARE prior to attach (known Chromium black-screen bug inside AndroidView).
        // Let HWUI accelerate naturally via LAYER_TYPE_NONE, or fall back to software on Fire TV / non-HW devices.
        if (isFireTV || !isHardwareAccelerated) {
            webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        } else {
            webView.setLayerType(View.LAYER_TYPE_NONE, null)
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

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching { isAlgorithmicDarkeningAllowed = false }
            }
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT in Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2) {
                runCatching { forceDark = WebSettings.FORCE_DARK_OFF }
            }
        }
    }

    /**
     * Nudges Chromium compositor after navigation finishes and falls back to software layer
     * if the WebView surface height stays unmeasured or blank on problematic GPU drivers.
     */
    fun attachBlankRenderWatchdog(webView: WebView?) {
        val target = webView ?: return
        target.invalidate()
        target.post {
            target.requestLayout()
            target.invalidate()
        }
        target.postDelayed({
            runCatching {
                if (target.isAttachedToWindow) {
                    target.evaluateJavascript(
                        "(function(){return document.body ? document.body.innerText.length + ':' + document.body.children.length : '0:0';})()",
                    ) { result ->
                        if (result == "null" || result == "\"0:0\"") {
                            Log.w(TAG, "[WebView] Blank DOM frame detected — forcing software compositor refresh")
                            target.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                            target.invalidate()
                        }
                    }
                }
            }
        }, 1200L)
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
