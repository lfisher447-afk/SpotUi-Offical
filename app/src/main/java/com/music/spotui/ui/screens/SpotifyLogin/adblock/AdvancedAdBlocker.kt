package com.music.spotui.ui.screens.SpotifyLogin.adblock

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.FileReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.CopyOnWriteArrayList

object AdvancedAdBlocker {

    private const val TAG = "AdvancedAdBlocker"
    private val domainTrie = DomainTrie()
    private val cssSelectors = CopyOnWriteArrayList<String>()
    private val regexRules = CopyOnWriteArrayList<Regex>()

    private val authSafeDomains = setOf(
        "spotify.com",
        "accounts.spotify.com",
        "challenge.spotify.com",
        "open.spotify.com",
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
        "google.com",
        "accounts.google.com",
        "oauth2.googleapis.com",
        "withgoogle.com",
        "gstatic.com",
        "googleusercontent.com",
        "googleapis.com",
        "gvt1.com",
        "ggpht.com",
        "fonts.googleapis.com",
        "fonts.gstatic.com",
        "youtubei.googleapis.com",
        "play.google.com",
        "apple.com",
        "appleid.apple.com",
        "cdn-apple.com",
        "mzstatic.com",
        "facebook.com",
        "fbcdn.net",
        "fbsbx.com",
        "youtube.com",
        "music.youtube.com",
        "ytimg.com",
        "deezer.com",
        "dzcdn.net",
        "recaptcha.net",
        "hcaptcha.com",
        "stripe.com",
        "localhost",
        "127.0.0.1"
    )

    private val suspiciousPatterns = listOf(
        Regex("""([./])(ad|ads|advert|banner|popup|sponsor|track)(s)?[./\d]""", RegexOption.IGNORE_CASE),
        Regex("""[?&](ad|adid|adunit|bannerid|campaign|sponsored|tracking)[=_]""", RegexOption.IGNORE_CASE),
        Regex("""(doubleclick|googleadservices|googlesyndication|adservice)""", RegexOption.IGNORE_CASE)
    )

    @Volatile
    private var isInitialized = false

    fun isAuthSafeUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank()) return false
        return authSafeDomains.any { safe -> host == safe || host.endsWith(".$safe") }
    }

    @Synchronized
    fun init(context: Context) {
        if (isInitialized) return
        try {
            loadFiltersFromStorage(context)
            if (!hasRulesLoaded()) {
                loadFiltersFromAssets(context)
            }
            addBuiltInRules()
            isInitialized = true
            Log.i(TAG, "Initialized: ${domainTrie.size()} domains, ${cssSelectors.size} CSS rules, ${regexRules.size} regex rules")
        } catch (e: Exception) {
            Log.e(TAG, "Initialization failed: ${e.message}", e)
        }
    }

    @Synchronized
    fun reloadFromStorage(context: Context) {
        isInitialized = false
        init(context)
    }

    private fun hasRulesLoaded(): Boolean {
        return domainTrie.size() > 0 || cssSelectors.isNotEmpty()
    }

    private fun loadFiltersFromStorage(context: Context) {
        val filterFiles = listOf("easylist.txt", "easyprivacy.txt", "custom_filters.txt")
        filterFiles.forEach { filename ->
            val file = File(context.filesDir, filename)
            if (file.exists()) {
                try {
                    val ruleCount = parseFilterFile(file)
                    Log.d(TAG, "Loaded $ruleCount rules from storage: $filename")
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to load $filename from storage: ${e.message}")
                }
            }
        }
    }

    private fun loadFiltersFromAssets(context: Context) {
        val filterFiles = listOf("easylist.txt", "easyprivacy.txt", "custom_filters.txt")
        filterFiles.forEach { filename ->
            try {
                context.assets.open(filename).use { inputStream ->
                    val ruleCount = parseFilterStream(inputStream)
                    Log.d(TAG, "Loaded $ruleCount rules from assets: $filename")
                }
            } catch (e: IOException) {
                Log.w(TAG, "Asset $filename not found: ${e.message}")
            }
        }
    }

    private fun parseFilterFile(file: File): Int {
        return BufferedReader(FileReader(file)).use { reader ->
            parseFilterLines(reader.lineSequence())
        }
    }

    private fun parseFilterStream(inputStream: InputStream): Int {
        return BufferedReader(InputStreamReader(inputStream)).use { reader ->
            parseFilterLines(reader.lineSequence())
        }
    }

    private fun parseFilterLines(lines: Sequence<String>): Int {
        var ruleCount = 0
        lines.forEach { line ->
            val rule = line.trim()
            if (rule.isEmpty() || rule.startsWith("!") || rule.startsWith("[") || rule.startsWith("@@")) {
                return@forEach
            }
            when {
                rule.startsWith("||") -> {
                    val body = rule.removePrefix("||")
                    val beforeOptions = body.substringBefore("$")
                    if (!beforeOptions.contains("/")) {
                        val domain = beforeOptions.substringBefore("^").trim().lowercase()
                        if (domain.isNotEmpty() && !domain.startsWith("*") && domain.contains(".")) {
                            domainTrie.insert(domain)
                            ruleCount++
                        }
                    }
                }
                rule.startsWith("##") -> {
                    val selector = rule.removePrefix("##").trim()
                    if (selector.isNotEmpty()) {
                        cssSelectors.add(selector)
                        ruleCount++
                    }
                }
                rule.contains("#?#") -> {
                    val selector = rule.substringAfter("#?#").trim()
                    if (selector.isNotEmpty()) {
                        cssSelectors.add(selector)
                        ruleCount++
                    }
                }
                rule.startsWith("/") && rule.endsWith("/") && rule.length > 2 -> {
                    try {
                        val pattern = rule.substring(1, rule.length - 1)
                        regexRules.add(Regex(pattern))
                        ruleCount++
                    } catch (_: Exception) {
                    }
                }
                !rule.contains("*") && !rule.contains("^") && !rule.contains(" ") && rule.contains(".") -> {
                    domainTrie.insert(rule)
                    ruleCount++
                }
            }
        }
        return ruleCount
    }

    private fun addBuiltInRules() {
        val essentialDomains = listOf(
            "doubleclick.net", "googleadservices.com", "googlesyndication.com",
            "pagead2.googlesyndication.com", "adservice.google.com",
            "amazon-adsystem.com", "criteo.com", "outbrain.com", "taboola.com"
        )
        essentialDomains.forEach { domainTrie.insert(it) }
    }

    fun shouldBlock(url: String): Boolean {
        if (url.isEmpty() || !url.startsWith("http")) return false
        if (isAuthSafeUrl(url)) return false

        if (domainTrie.matches(url)) {
            Log.d(TAG, "Blocked by domain: $url")
            return true
        }
        if (regexRules.any { it.containsMatchIn(url) }) {
            Log.d(TAG, "Blocked by regex: $url")
            return true
        }
        if (suspiciousPatterns.any { it.containsMatchIn(url) }) {
            Log.d(TAG, "Blocked by pattern: $url")
            return true
        }
        return false
    }

    fun domainRuleCount(): Int = domainTrie.size()

    fun isInitialized(): Boolean = isInitialized
}
