package com.music.spotui.ui.screens.SpotifyLogin.webview

import android.graphics.Bitmap
import android.util.Log
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.music.spotui.ui.screens.SpotifyLogin.adblock.AdvancedAdBlocker
import com.music.spotui.ui.screens.SpotifyLogin.module.AuthWebStudioEngine
import java.io.ByteArrayInputStream

/**
 * Auth-safe WebViewClient matching KiduyuTV's working AdBlockerWebViewClient for login pages:
 * - On auth/SSO/CAPTCHA pages (Spotify, Google, Apple, YT Music, Deezer), only hard ad-network
 *   domains are blocked — EasyList/EasyPrivacy and heuristic rules never interfere with sign-in.
 * - Allows internal iframe schemes (`about:`, `blob:`, `data:`, `javascript:`) needed by
 *   reCAPTCHA, Arkose Labs, and OAuth frames.
 * - Records TLS/SSL certificate details and handles crashed renderer recovery.
 */
open class LoginWebViewClient(
    private val enableTrackerBlocking: Boolean = true,
    private val onPageStartedCallback: ((view: WebView?, url: String?) -> Unit)? = null,
    private val onPageFinishedCallback: ((view: WebView?, url: String?) -> Unit)? = null,
    private val onErrorCallback: ((message: String) -> Unit)? = null,
    private val onRenderProcessGoneCallback: ((view: WebView?, detail: RenderProcessGoneDetail?) -> Boolean)? = null,
) : WebViewClient() {

    @Volatile
    private var currentMainFrameUrl: String = ""

    private val trackerDomains = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adnxs.com", "advertising.com", "adsystem.com", "adserver.com",
        "rubiconproject.com", "openx.net", "pubmatic.com", "criteo.com",
        "moatads.com", "taboola.com", "outbrain.com", "adroll.com",
        "imrworldwide.com", "comscore.com", "quantserve.com",
        "popads.net", "popcash.net", "propellerads.com", "ad-maven.com",
        "onclickads.net", "adsterra.com", "exo-click.com", "juicyads.com",
        "trafficjunky.net", "exoclick.com", "mc.yandex.ru", "creativecdn.com",
        "serving-sys.com", "ads.yahoo.com", "contextweb.com"
    )

    private fun hostMatchesTracker(host: String?): Boolean {
        if (host.isNullOrEmpty()) return false
        return trackerDomains.any { host == it || host.endsWith(".$it") }
    }

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
        val urlStr = request?.url?.toString().orEmpty()
        val host = request?.url?.host?.lowercase()
        val isAuthPage = AdvancedAdBlocker.isAuthSafeUrl(currentMainFrameUrl)

        if (urlStr.isNotBlank() && enableTrackerBlocking && !AdvancedAdBlocker.isAuthSafeUrl(urlStr)) {
            val blocked = if (isAuthPage) {
                hostMatchesTracker(host)
            } else {
                hostMatchesTracker(host) ||
                    AdvancedAdBlocker.shouldBlock(urlStr) ||
                    !AuthWebStudioEngine.shouldAllowUrl(urlStr)
            }
            if (blocked) {
                Log.d("LoginWebViewClient", "Blocked tracker request: $urlStr")
                val path = request?.url?.path?.lowercase().orEmpty()
                return if (path.endsWith(".js")) {
                    WebResourceResponse("application/javascript", "utf-8", ByteArrayInputStream("/*blocked*/".toByteArray()))
                } else {
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
            }
        }
        val appCtx = view?.context?.applicationContext
        val accelerated = org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.maybeAccelerateSubResource(appCtx, request)
        if (accelerated != null) {
            return accelerated
        }
        return super.shouldInterceptRequest(view, request)
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val uri = request?.url ?: return super.shouldOverrideUrlLoading(view, request)
        val urlStr = uri.toString()
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()

        if (scheme in setOf("about", "blob", "data", "javascript")) {
            return false
        }

        if (scheme != null && scheme != "http" && scheme != "https") {
            Log.i("LoginWebViewClient", "Blocked non-http navigation: $scheme://")
            return true
        }

        if (request.isForMainFrame) {
            currentMainFrameUrl = urlStr
        }

        if (AdvancedAdBlocker.isAuthSafeUrl(urlStr)) {
            AuthWebStudioEngine.shouldAllowUrl(urlStr)
            return false
        }

        if (enableTrackerBlocking && (hostMatchesTracker(host) || AdvancedAdBlocker.shouldBlock(urlStr))) {
            Log.i("LoginWebViewClient", "Blocked top-level navigation to tracker domain: $host")
            return true
        }

        return !AuthWebStudioEngine.shouldAllowUrl(urlStr)
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        if (!url.isNullOrBlank()) {
            currentMainFrameUrl = url
            AuthWebStudioEngine.shouldAllowUrl(url)
        }
        onPageStartedCallback?.invoke(view, url)
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        val currentUrl = url.orEmpty()
        if (currentUrl.isNotBlank()) {
            currentMainFrameUrl = currentUrl
            AuthWebStudioEngine.recordSslCertificate(currentUrl, view?.certificate)
        }
        onPageFinishedCallback?.invoke(view, url)
    }

    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
        if (request?.isForMainFrame == true) {
            val msg = error?.description?.toString()?.ifBlank { "Connection error" } ?: "Connection error"
            Log.i("LoginWebViewClient", "Received main-frame error: $msg")
            onErrorCallback?.invoke(msg)
        }
    }

    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
        return onRenderProcessGoneCallback?.invoke(view, detail) ?: super.onRenderProcessGone(view, detail)
    }
}
