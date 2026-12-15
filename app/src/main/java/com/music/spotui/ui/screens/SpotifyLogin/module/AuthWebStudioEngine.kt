package com.music.spotui.ui.screens.SpotifyLogin.module

import android.content.Context
import android.net.http.SslCertificate
import android.webkit.CookieManager
import android.webkit.WebView
import com.music.spotui.ui.screens.SpotifyLogin.adblock.AdvancedAdBlocker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Login-focused Web Studio runtime powering SpotUI's Auth Browser Engine:
 * - [SecurityManager]: Request telemetry, EasyList/EasyPrivacy AdBlocker & auth whitelist rules
 * - [SSLManager]: X.509 certificate inspector for loaded login origins
 * - [BrowserController]: Multi-tab session registry & uptime tracking
 * - Thread Explorer + Interactive Console
 */
internal object AuthWebStudioEngine {
    data class SslCertRecord(
        val host: String,
        val issuedTo: String,
        val issuedBy: String,
        val validUntil: String,
        val capturedAt: String,
    )

    data class ThreadSnapshot(
        val name: String,
        val state: String,
        val daemon: Boolean,
        val priority: Int,
        val topFrame: String,
    )

    data class StudioState(
        val startedAtMs: Long = System.currentTimeMillis(),
        val totalRequests: Int = 0,
        val blockedRequests: Int = 0,
        val lastLoadMs: Long = 0L,
        val throughputHistory: List<Float> = listOf(12f, 18f, 15f, 24f, 19f, 22f),
        val whitelist: List<String> = DEFAULT_WHITELIST,
        val blocklist: List<String> = emptyList(),
        val sslCerts: List<SslCertRecord> = emptyList(),
        val terminalLines: List<String> = listOf(
            "SpotUI Auth Web Studio initialized.",
            "Type /help for commands (/status, /adblock, /threads, /whitelist, /block, /cookies, /eval, /clear).",
        ),
        val activeTabCount: Int = 1,
        val lastActiveUrl: String = "",
    )

    private val DEFAULT_WHITELIST = listOf(
        "accounts.spotify.com",
        "challenge.spotify.com",
        "open.spotify.com",
        "spotify.com",
        "scdn.co",
        "spotifycdn.com",
        "spotify.link",
        "tospotify.com",
        "spotify.app.link",
        "arkoselabs.com",
        "funcaptcha.com",
        "onetrust.com",
        "cookielaw.org",
        "sentry.io",
        "fastly.net",
        "akamaized.net",
        "akamaihd.net",
        "cloudfront.net",
        "cloudflare.com",
        "challenges.cloudflare.com",
        "perimeterx.net",
        "px-cloud.net",
        "datadome.co",
        "accounts.google.com",
        "oauth2.googleapis.com",
        "withgoogle.com",
        "google.com",
        "gstatic.com",
        "googleusercontent.com",
        "googleapis.com",
        "gvt1.com",
        "ggpht.com",
        "fonts.googleapis.com",
        "fonts.gstatic.com",
        "youtubei.googleapis.com",
        "play.google.com",
        "appleid.apple.com",
        "apple.com",
        "cdn-apple.com",
        "mzstatic.com",
        "facebook.com",
        "fbcdn.net",
        "fbsbx.com",
        "music.youtube.com",
        "youtube.com",
        "ytimg.com",
        "www.deezer.com",
        "deezer.com",
        "dzcdn.net",
        "recaptcha.net",
        "hcaptcha.com",
        "stripe.com",
        "127.0.0.1",
        "localhost",
    )

    private val requestCounter = AtomicInteger(0)
    private val blockedCounter = AtomicInteger(0)
    private val hostRequestCounts = ConcurrentHashMap<String, Int>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _state = MutableStateFlow(StudioState())
    val state: StateFlow<StudioState> = _state.asStateFlow()

    fun initAdBlocker(context: Context) {
        org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.ensureInitialized(context.applicationContext)
        AdvancedAdBlocker.init(context.applicationContext)
    }

    fun shouldAllowUrl(url: String): Boolean {
        val total = requestCounter.incrementAndGet()
        val host = extractHost(url)
        if (host.isNotBlank()) {
            hostRequestCounts[host] = (hostRequestCounts[host] ?: 0) + 1
        }
        val cur = _state.value
        val whitelisted = cur.whitelist.any { allowed ->
            host.equals(allowed, ignoreCase = true) || host.endsWith(".$allowed", ignoreCase = true)
        } || AdvancedAdBlocker.isAuthSafeUrl(url)

        val explicitlyBlocked = !whitelisted && (
            cur.blocklist.any { blocked ->
                host.equals(blocked, ignoreCase = true) || host.endsWith(".$blocked", ignoreCase = true)
            } || AdvancedAdBlocker.shouldBlock(url)
        )
        if (explicitlyBlocked) {
            val blocked = blockedCounter.incrementAndGet()
            _state.value = cur.copy(
                totalRequests = total,
                blockedRequests = blocked,
                terminalLines = prependLine(cur.terminalLines, "[SecurityManager] Blocked host: $host"),
            )
            return false
        }
        val nextHistory = (cur.throughputHistory + ((total % 35) + 8).toFloat()).takeLast(24)
        _state.value = cur.copy(
            totalRequests = total,
            throughputHistory = nextHistory,
            lastActiveUrl = url,
        )
        return true
    }

    fun recordSslCertificate(url: String, cert: SslCertificate?) {
        if (cert == null) return
        val host = extractHost(url).ifBlank { return }
        val issuedTo = cert.issuedTo?.cName?.ifBlank { cert.issuedTo?.dName } ?: host
        val issuedBy = cert.issuedBy?.cName?.ifBlank { cert.issuedBy?.oName } ?: "Trusted CA"
        val validUntil = runCatching {
            cert.validNotAfterDate?.let { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(it) }.orEmpty()
        }.getOrDefault("")
        val rec = SslCertRecord(
            host = host,
            issuedTo = issuedTo,
            issuedBy = issuedBy,
            validUntil = validUntil.ifBlank { "Valid" },
            capturedAt = timeFmt.format(Date()),
        )
        val cur = _state.value
        val updated = (listOf(rec) + cur.sslCerts.filterNot { it.host.equals(host, ignoreCase = true) }).take(16)
        _state.value = cur.copy(sslCerts = updated)
    }

    fun recordPageTiming(url: String, loadMs: Long) {
        val cur = _state.value
        val sample = loadMs.coerceIn(10L, 6000L).toFloat() / 60f
        _state.value = cur.copy(
            lastLoadMs = loadMs,
            lastActiveUrl = url.ifBlank { cur.lastActiveUrl },
            throughputHistory = (cur.throughputHistory + sample.coerceAtLeast(6f)).takeLast(24),
        )
    }

    fun updateTabCount(count: Int) {
        _state.value = _state.value.copy(activeTabCount = count.coerceAtLeast(1))
    }

    fun addWhitelistRule(host: String) {
        val clean = host.trim().lowercase()
        if (clean.isBlank()) return
        val cur = _state.value
        if (clean !in cur.whitelist) {
            _state.value = cur.copy(
                whitelist = cur.whitelist + clean,
                blocklist = cur.blocklist - clean,
                terminalLines = prependLine(cur.terminalLines, "[SecurityManager] Whitelisted: $clean"),
            )
        }
    }

    fun toggleBlocklistRule(host: String) {
        val clean = host.trim().lowercase()
        if (clean.isBlank()) return
        val cur = _state.value
        val next = if (clean in cur.blocklist) cur.blocklist - clean else cur.blocklist + clean
        _state.value = cur.copy(
            blocklist = next,
            terminalLines = prependLine(
                cur.terminalLines,
                if (clean in next) "[SecurityManager] Blocked: $clean" else "[SecurityManager] Unblocked: $clean",
            ),
        )
    }

    fun snapshotThreads(): List<ThreadSnapshot> = runCatching {
        Thread.getAllStackTraces().entries
            .take(40)
            .map { (thread, trace) ->
                ThreadSnapshot(
                    name = thread.name,
                    state = thread.state.name,
                    daemon = thread.isDaemon,
                    priority = thread.priority,
                    topFrame = trace.firstOrNull()?.let { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                        ?: "native/waiting",
                )
            }
            .sortedBy { it.name }
    }.getOrDefault(emptyList())

    fun appendConsole(line: String) {
        val cur = _state.value
        _state.value = cur.copy(terminalLines = prependLine(cur.terminalLines, line))
    }

    fun runTerminalCommand(
        rawCommand: String,
        activeUrl: String,
        activeWebView: WebView?,
    ) {
        val cmd = rawCommand.trim()
        if (cmd.isBlank()) return
        appendConsole("> $cmd")
        when {
            cmd == "/help" -> {
                appendConsole("Commands: /status | /mrbean | /jetty | /mbeans [q] | /mime <ext> | /ua | /adblock | /threads | /whitelist <host> | /block <host> | /cookies | /eval <js> | /clear")
            }
            cmd == "/clear" -> {
                _state.value = _state.value.copy(terminalLines = listOf("Console cleared."))
            }
            cmd == "/mrbean" || cmd == "/jetty" -> {
                val js = org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.snapshot.value
                appendConsole(
                    "Eclipse MrBean Jetty: init=${js.initialized}, mbeans=${js.mbeanCount}, mime=${js.mimeRuleCount}, " +
                        "enc=${js.encodingRuleCount}, uas=${js.userAgentCount}, h2Accel=${js.h2AcceleratedSubresources} " +
                        "(${js.bytesAccelerated / 1024L} KB), proto=${js.activeProtocolsSummary}",
                )
            }
            cmd == "/mbeans" || cmd.startsWith("/mbeans ") -> {
                val q = cmd.removePrefix("/mbeans").trim()
                val matches = org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.findMBean(q)
                appendConsole("Jetty MBeans (${matches.size}): " + matches.take(8).joinToString { "${it.component}[${it.attributes.size}]" })
            }
            cmd.startsWith("/mime ") -> {
                val ext = cmd.removePrefix("/mime ").trim()
                val mime = org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.resolveMimeType(ext) ?: "unknown"
                val enc = org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.resolveEncoding(mime)
                appendConsole("Jetty MIME($ext) -> $mime (charset=$enc)")
            }
            cmd == "/ua" -> {
                val uas = org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.allUserAgents()
                appendConsole("Jetty User-Agents (${uas.size}): " + uas.keys.sorted().joinToString())
            }
            cmd.startsWith("/setmbean ") -> {
                val parts = cmd.removePrefix("/setmbean ").trim().split(" ", limit = 3)
                if (parts.size == 3) {
                    val res = org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.setMBeanAttribute(parts[0], parts[1], parts[2])
                    appendConsole("MBean updated: $res")
                } else {
                    appendConsole("Usage: /setmbean <Component> <Attribute> <Value>")
                }
            }
            cmd == "/status" -> {
                val st = _state.value
                val js = org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.snapshot.value
                val uptimeSec = ((System.currentTimeMillis() - st.startedAtMs) / 1000L).coerceAtLeast(1L)
                appendConsole(
                    "Status: tabs=${st.activeTabCount}, requests=${st.totalRequests}, blocked=${st.blockedRequests}, " +
                        "certs=${st.sslCerts.size}, mbeans=${js.mbeanCount}, h2Hits=${js.h2AcceleratedSubresources}, lastLoad=${st.lastLoadMs}ms, uptime=${uptimeSec}s",
                )
            }
            cmd == "/adblock" -> {
                appendConsole(
                    "AdvancedAdBlocker ready=${AdvancedAdBlocker.isInitialized()}, domainRules=${AdvancedAdBlocker.domainRuleCount()}, blocked=${_state.value.blockedRequests}",
                )
            }
            cmd == "/threads" -> {
                val threads = snapshotThreads()
                appendConsole("Active JVM threads (${threads.size} sampled): " + threads.take(8).joinToString { "${it.name}[${it.state}]" })
            }
            cmd.startsWith("/whitelist ") -> {
                val host = cmd.removePrefix("/whitelist ").trim()
                addWhitelistRule(host)
            }
            cmd.startsWith("/block ") -> {
                val host = cmd.removePrefix("/block ").trim()
                toggleBlocklistRule(host)
            }
            cmd == "/cookies" -> {
                val cookieStr = runCatching {
                    CookieManager.getInstance().getCookie(activeUrl.ifBlank { "https://open.spotify.com" })
                }.getOrNull().orEmpty()
                val names = cookieStr.split(";").mapNotNull { it.trim().substringBefore("=").takeIf(String::isNotBlank) }
                appendConsole("Cookie keys on ${extractHost(activeUrl).ifBlank { "spotify" }}: ${if (names.isEmpty()) "(none)" else names.joinToString()}")
            }
            cmd.startsWith("/eval ") -> {
                val js = cmd.removePrefix("/eval ").trim()
                if (activeWebView == null) {
                    appendConsole("[Eval] No active WebView attached.")
                } else {
                    activeWebView.evaluateJavascript(js) { res ->
                        appendConsole("[Eval] $res")
                    }
                }
            }
            else -> {
                appendConsole("Unknown command '$cmd'. Type /help.")
            }
        }
    }

    private fun extractHost(url: String): String = runCatching {
        URI(url).host.orEmpty().lowercase()
    }.getOrDefault("")

    private fun prependLine(existing: List<String>, line: String): List<String> =
        (listOf("${timeFmt.format(Date())} $line") + existing).take(80)
}
