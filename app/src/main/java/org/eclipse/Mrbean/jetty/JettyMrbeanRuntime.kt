package org.eclipse.Mrbean.jetty

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.music.spotui.util.DevConsoleManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.eclipse.Mrbean.client.MrbeanDownloadClient
import org.eclipse.Mrbean.client.MrbeanNetworkSettings
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Runtime loader and WebView HTTP/2 bridge for all 52 configuration and JMX MBean descriptors
 * bundled from `/org/eclipse/jetty/...`.
 *
 * Supplies:
 * - MIME & Charset resolution (`http/mime.properties`, `http/encoding.properties`)
 * - User-Agent registry (`http/useragents`)
 * - Interactive JMX MBean descriptors across Jetty modules (`* /*-mbean.properties`)
 * - Optional HTTP/2 sub-resource acceleration via [MrbeanDownloadClient.webViewOkHttpClient]
 */
object JettyMrbeanRuntime {
    private const val TAG = "JettyMrbeanRuntime"
    private const val ASSET_ROOT = "org/eclipse/jetty"

    data class MBeanAttributeSpec(
        val name: String,
        val accessMode: String, // "RW" or "RO"
        val description: String,
    )

    data class MBeanDescriptor(
        val component: String,
        val assetPath: String,
        val category: String,
        val summary: String,
        val attributes: List<MBeanAttributeSpec>,
    )

    data class JettyRuntimeSnapshot(
        val initialized: Boolean = false,
        val mbeanCount: Int = 0,
        val mimeRuleCount: Int = 0,
        val encodingRuleCount: Int = 0,
        val userAgentCount: Int = 0,
        val webViewBridgeEnabled: Boolean = true,
        val http2MaxConcurrentStreams: Int = 64,
        val http3InitialMaxDataBytes: Long = 8L * 1024L * 1024L,
        val totalRequestsObserved: Int = 0,
        val h2AcceleratedSubresources: Int = 0,
        val bytesAccelerated: Long = 0L,
        val activeProtocolsSummary: String = "HTTP/2 + HTTP/1.1 + QUIC-Hint",
        val lastHostServed: String = "",
    )

    private val initialized = AtomicBoolean(false)
    private val observedRequests = AtomicInteger(0)
    private val acceleratedSubresources = AtomicInteger(0)
    private val acceleratedBytes = AtomicLong(0L)

    private val mimeMap = ConcurrentHashMap<String, String>()
    private val encodingMap = ConcurrentHashMap<String, String>()
    private val userAgents = ConcurrentHashMap<String, String>()
    private val mbeans = ConcurrentHashMap<String, MBeanDescriptor>()
    private val attributeOverrides = ConcurrentHashMap<String, String>()

    private val _snapshot = MutableStateFlow(JettyRuntimeSnapshot())
    val snapshot: StateFlow<JettyRuntimeSnapshot> = _snapshot.asStateFlow()

    @Synchronized
    fun ensureInitialized(context: Context? = null) {
        if (initialized.get() && mbeans.isNotEmpty()) {
            refreshCounters(context)
            return
        }
        mimeMap.clear()
        encodingMap.clear()
        userAgents.clear()
        mbeans.clear()

        val assetFiles = collectConfigStreams(context)
        assetFiles.forEach { (relPath, content) ->
            when {
                relPath == "http/mime.properties" -> parseMimeProperties(content)
                relPath == "http/encoding.properties" -> parseEncodingProperties(content)
                relPath == "http/useragents" -> parseUserAgents(content)
                relPath.endsWith("-mbean.properties") -> parseMBeanProperties(relPath, content)
            }
        }

        initialized.set(true)
        refreshCounters(context)
        DevConsoleManager.logMrbean(
            "Jetty runtime mounted: mbeans=${mbeans.size}, mime=${mimeMap.size}, enc=${encodingMap.size}, uas=${userAgents.size}",
        )
    }

    private fun refreshCounters(context: Context?) {
        val bridgeEnabled = context?.let { MrbeanNetworkSettings.webViewBridgeEnabled(it) } ?: _snapshot.value.webViewBridgeEnabled
        val h2Streams = attributeOverrides["HTTP2ServerConnectionFactory.maxConcurrentStreams"]?.toIntOrNull() ?: 64
        val h3MaxData = attributeOverrides["HTTP3ServerConnectionFactory.initialMaxDataBytes"]?.toLongOrNull() ?: (8L * 1024L * 1024L)
        _snapshot.value = JettyRuntimeSnapshot(
            initialized = initialized.get(),
            mbeanCount = mbeans.size,
            mimeRuleCount = mimeMap.size,
            encodingRuleCount = encodingMap.size,
            userAgentCount = userAgents.size,
            webViewBridgeEnabled = bridgeEnabled,
            http2MaxConcurrentStreams = h2Streams,
            http3InitialMaxDataBytes = h3MaxData,
            totalRequestsObserved = observedRequests.get(),
            h2AcceleratedSubresources = acceleratedSubresources.get(),
            bytesAccelerated = acceleratedBytes.get(),
            activeProtocolsSummary = if (bridgeEnabled) "HTTP/2 + HTTP/1.1 + QUIC-Hint" else "Chromium Native",
            lastHostServed = _snapshot.value.lastHostServed,
        )
    }

    private fun collectConfigStreams(context: Context?): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(64)
        if (context != null) {
            runCatching {
                val am = context.applicationContext.assets
                fun walkAssets(prefix: String) {
                    val children = am.list(prefix) ?: return
                    if (children.isEmpty()) {
                        val text = am.open(prefix).bufferedReader().use { it.readText() }
                        val rel = prefix.removePrefix("$ASSET_ROOT/")
                        out += rel to text
                    } else {
                        children.forEach { child -> walkAssets("$prefix/$child") }
                    }
                }
                walkAssets(ASSET_ROOT)
            }
        }
        if (out.isEmpty()) {
            // Fallback for unit/Robolectric tests running from project workspace
            val candidates = listOf(File("org/eclipse/jetty"), File("src/main/assets/org/eclipse/jetty"), File("app/src/main/assets/org/eclipse/jetty"))
            val root = candidates.firstOrNull { it.exists() && it.isDirectory }
            if (root != null) {
                root.walkTopDown().filter { it.isFile }.forEach { f ->
                    val rel = f.relativeTo(root).invariantSeparatorsPath
                    runCatching { f.readText() }.getOrNull()?.let { out += rel to it }
                }
            }
        }
        return out
    }

    private fun parseMimeProperties(content: String) {
        content.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val idx = line.indexOf('=')
            if (idx > 0) {
                val ext = line.substring(0, idx).trim().lowercase(Locale.US)
                val mime = line.substring(idx + 1).trim()
                if (ext.isNotEmpty() && mime.isNotEmpty()) mimeMap[ext] = mime
            }
        }
    }

    private fun parseEncodingProperties(content: String) {
        content.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val idx = line.indexOf('=')
            if (idx > 0) {
                val media = line.substring(0, idx).trim().lowercase(Locale.US)
                val charset = line.substring(idx + 1).trim()
                if (media.isNotEmpty() && charset.isNotEmpty()) {
                    encodingMap.putIfAbsent(media, charset)
                }
            }
        }
    }

    private fun parseUserAgents(content: String) {
        content.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val idx = line.indexOf('=')
            if (idx > 0) {
                val key = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) userAgents[key] = value
            }
        }
    }

    private fun parseMBeanProperties(relPath: String, content: String) {
        var category = "CORE_JMX"
        var summary = ""
        val component = relPath.substringAfterLast('/').removeSuffix("-mbean.properties")
        val attrs = ArrayList<MBeanAttributeSpec>()
        content.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("#")) {
                if (line.contains("Category:")) {
                    category = line.substringAfter("Category:").trim()
                }
                return@forEach
            }
            if (line.startsWith("$component:") && summary.isEmpty()) {
                summary = line.substringAfter(':').trim()
                return@forEach
            }
            val parts = line.split(":", limit = 3)
            if (parts.size >= 3) {
                val name = parts[0].trim()
                val mode = parts[1].trim()
                val desc = parts[2].trim()
                if (name.isNotEmpty() && !name.startsWith("subsystemMonitoringProfile_paramVal_")) {
                    attrs += MBeanAttributeSpec(name = name, accessMode = mode, description = desc)
                }
            }
        }
        mbeans[component] = MBeanDescriptor(
            component = component,
            assetPath = relPath,
            category = category,
            summary = summary.ifBlank { "$component managed bean" },
            attributes = attrs,
        )
    }

    fun getUserAgent(key: String): String? = userAgents[key]
    fun allUserAgents(): Map<String, String> = userAgents.toMap()

    fun resolveMimeType(urlOrExt: String): String? {
        val clean = urlOrExt.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        val ext = if (clean.contains('.')) clean.substringAfterLast('.') else clean
        return mimeMap[ext]
    }

    fun resolveEncoding(mimeType: String?): String {
        val key = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        return encodingMap[key] ?: "UTF-8"
    }

    fun allMBeans(): List<MBeanDescriptor> = mbeans.values.sortedBy { it.component }

    fun findMBean(query: String): List<MBeanDescriptor> {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return allMBeans()
        return allMBeans().filter {
            it.component.lowercase(Locale.US).contains(q) ||
                it.summary.lowercase(Locale.US).contains(q) ||
                it.assetPath.lowercase(Locale.US).contains(q)
        }
    }

    fun setMBeanAttribute(component: String, attrName: String, value: String): String {
        val key = "${component.trim()}.${attrName.trim()}"
        attributeOverrides[key] = value.trim()
        refreshCounters(null)
        DevConsoleManager.logMrbean("MBean updated: $key = ${value.trim()}")
        return "$key = ${value.trim()}"
    }

    fun getMBeanOverride(component: String, attrName: String): String? =
        attributeOverrides["$component.$attrName"]

    fun recordWebViewRequest(host: String) {
        observedRequests.incrementAndGet()
        val cur = _snapshot.value
        _snapshot.value = cur.copy(
            totalRequestsObserved = observedRequests.get(),
            lastHostServed = host.ifBlank { cur.lastHostServed },
        )
    }

    /**
     * Safely accelerates cacheable GET static sub-resources (scripts, CSS, fonts, images) over
     * MrBean's shared HTTP/2 connection pool while leaving HTML documents, auth POST/PUT flows,
     * and anti-bot challenge requests untouched in Chromium's native stack so SSO/cookies stay 100% native.
     */
    fun maybeAccelerateSubResource(
        context: Context?,
        request: WebResourceRequest?,
    ): WebResourceResponse? {
        if (context == null || request == null) return null
        ensureInitialized(context)
        val uri = request.url ?: return null
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        recordWebViewRequest(host)

        if (!MrbeanNetworkSettings.webViewBridgeEnabled(context)) return null
        if (request.isForMainFrame) return null
        if (!request.method.equals("GET", ignoreCase = true)) return null
        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme != "https" && scheme != "http") return null

        val path = uri.path?.lowercase(Locale.US).orEmpty()
        val ext = path.substringAfterLast('.', "")
        if (ext !in STATIC_ACCEL_EXTENSIONS) return null

        // Never intercept challenge/captcha/auth scripts directly so third-party StorageAccess/TLS fingerprints stay exact.
        if (NO_INTERCEPT_HOSTS.any { host == it || host.endsWith(".$it") }) return null

        return runCatching {
            val client = MrbeanDownloadClient.webViewOkHttpClient(context)
            val reqBuilder = okhttp3.Request.Builder().url(uri.toString())
            request.requestHeaders?.forEach { (k, v) ->
                if (!k.equals("Host", true) && !k.equals("Connection", true) && !k.equals("Content-Length", true)) {
                    reqBuilder.header(k, v)
                }
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val bytes = resp.body?.bytes() ?: return@runCatching null
                val rawCt = resp.header("Content-Type")
                val mime = rawCt?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() }
                    ?: resolveMimeType(ext)
                    ?: "application/octet-stream"
                val encoding = rawCt?.substringAfter("charset=", "")?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() }
                    ?: resolveEncoding(mime)

                acceleratedSubresources.incrementAndGet()
                acceleratedBytes.addAndGet(bytes.size.toLong())
                refreshCounters(context)

                val responseHeaders = HashMap<String, String>()
                resp.header("Cache-Control")?.let { responseHeaders["Cache-Control"] = it }
                resp.header("Access-Control-Allow-Origin")?.let { responseHeaders["Access-Control-Allow-Origin"] = it }
                responseHeaders["X-MrBean-Jetty"] = "h2-pooled"

                WebResourceResponse(
                    mime,
                    encoding,
                    resp.code,
                    resp.message.ifBlank { "OK" },
                    responseHeaders,
                    ByteArrayInputStream(bytes),
                )
            }
        }.getOrNull()
    }

    private val STATIC_ACCEL_EXTENSIONS = setOf(
        "css", "woff2", "woff", "ttf", "svg", "png", "jpg", "jpeg", "webp", "ico",
    )

    private val NO_INTERCEPT_HOSTS = setOf(
        "accounts.spotify.com",
        "challenge.spotify.com",
        "accounts.google.com",
        "appleid.apple.com",
        "arkoselabs.com",
        "funcaptcha.com",
        "challenges.cloudflare.com",
        "recaptcha.net",
        "hcaptcha.com",
        "127.0.0.1",
        "localhost",
    )
}
