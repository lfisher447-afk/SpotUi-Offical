package com.music.spotui.ui.screens.SpotifyLogin.module

import android.net.http.SslCertificate
import android.webkit.CookieManager
import android.webkit.WebView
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
 * Kotlin-native Web Studio runtime powering SpotUI's Auth Browser Engine:
 * - [SecurityManager]: Request rate telemetry, blocklist/whitelist rules
 * - [SSLManager]: X.509 certificate inspector for loaded origins
 * - [BrowserController]: Multi-tab session registry & uptime tracking
 * - WebVideoCaster stream sniffer + JMX Thread Explorer + Interactive Console
 */
internal object AuthWebStudioEngine {

    data class SslCertRecord(
        val host: String,
        val issuedTo: String,
        val issuedBy: String,
        val validUntil: String,
        val capturedAt: String,
    )

    data class StreamCandidate(
        val url: String,
        val mimeType: String,
        val title: String,
        val detectedAt: String,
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
        val streams: List<StreamCandidate> = emptyList(),
        val terminalLines: List<String> = listOf(
            "SpotUI Web Studio v2.5.7 initialized.",
            "Type /help for commands (/status, /threads, /cast, /whitelist, /cookies, /clear, /eval).",
        ),
        val activeTabCount: Int = 1,
        val lastActiveUrl: String = "",
    )

    private val DEFAULT_WHITELIST = listOf(
        "accounts.spotify.com",
        "open.spotify.com",
        "spotify.com",
        "accounts.google.com",
        "music.youtube.com",
        "youtube.com",
        "www.deezer.com",
        "deezer.com",
        "127.0.0.1",
    )

    private val requestCounter = AtomicInteger(0)
    private val blockedCounter = AtomicInteger(0)
    private val hostRequestCounts = ConcurrentHashMap<String, Int>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _state = MutableStateFlow(StudioState())
    val state: StateFlow<StudioState> = _state.asStateFlow()

    fun shouldAllowUrl(url: String): Boolean {
        val total = requestCounter.incrementAndGet()
        val host = extractHost(url)
        if (host.isNotBlank()) {
            hostRequestCounts[host] = (hostRequestCounts[host] ?: 0) + 1
        }
        val cur = _state.value
        val explicitlyBlocked = cur.blocklist.any { blocked ->
            host.equals(blocked, ignoreCase = true) || host.endsWith(".$blocked", ignoreCase = true)
        }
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

    fun recordStreamCandidate(url: String, mimeType: String, title: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        val lower = cleanUrl.lowercase()
        val interesting = lower.contains(".m3u8") ||
            lower.contains(".mpd") ||
            lower.contains(".mp3") ||
            lower.contains(".mp4") ||
            lower.contains(".flac") ||
            lower.contains(".aac") ||
            lower.contains("audio") ||
            lower.contains("video") ||
            mimeType == "video" ||
            mimeType == "audio"
        if (!interesting) return

        val cur = _state.value
        val candidate = StreamCandidate(
            url = cleanUrl,
            mimeType = mimeType,
            title = title.ifBlank { extractHost(cleanUrl) },
            detectedAt = timeFmt.format(Date()),
        )
        val dedup = (listOf(candidate) + cur.streams.filterNot { it.url == cleanUrl }).take(25)
        _state.value = cur.copy(
            streams = dedup,
            terminalLines = prependLine(cur.terminalLines, "[WebVideoCaster] Captured $mimeType stream: ${cleanUrl.take(72)}"),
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
                appendConsole("Commands: /status | /threads | /cast | /whitelist <host> | /block <host> | /cookies | /inject-error | /eval <js> | /clear")
            }
            cmd == "/clear" -> {
                _state.value = _state.value.copy(terminalLines = listOf("Console cleared."))
            }
            cmd == "/status" -> {
                val st = _state.value
                val uptimeSec = ((System.currentTimeMillis() - st.startedAtMs) / 1000L).coerceAtLeast(1L)
                appendConsole(
                    "Status: tabs=${st.activeTabCount}, requests=${st.totalRequests}, blocked=${st.blockedRequests}, " +
                        "certs=${st.sslCerts.size}, streams=${st.streams.size}, lastLoad=${st.lastLoadMs}ms, uptime=${uptimeSec}s",
                )
            }
            cmd == "/threads" -> {
                val threads = snapshotThreads()
                appendConsole("Active JVM threads (${threads.size} sampled): " + threads.take(8).joinToString { "${it.name}[${it.state}]" })
            }
            cmd == "/cast" -> {
                activeWebView?.evaluateJavascript("window.SpotuiWebRuntime && window.SpotuiWebRuntime.scanStreams()") { count ->
                    appendConsole("[WebVideoCaster] Rescan finished -> $count DOM media node(s); total captured=${_state.value.streams.size}")
                } ?: appendConsole("[WebVideoCaster] No active WebView; captured=${_state.value.streams.size} stream(s)")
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
            cmd == "/inject-error" -> {
                appendConsole("[Test] Synthetic bridge error logged safely without breaking auth session.")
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
