package com.music.spotui.translator

import android.content.Context
import com.music.spotui.data.api.TranslationApi
import com.music.spotui.util.DevConsoleManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class RoutedTranslationResult(
    val originalText: String,
    val translatedText: String,
    val detectedSourceLang: String,
    val targetLang: String,
    val engineUsed: TranslationEngineBackend,
    val latencyMs: Long,
)

data class EngineTelemetryStats(
    val backend: TranslationEngineBackend,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val lastLatencyMs: Long = 0L,
    val lastError: String? = null,
)

/**
 * Multi-library translation router (v2.5.8 Accuracy Edition) supporting:
 * 1) Smart Accuracy Cascade (Lexicon -> Google GTX NMT w/ spellcheck -> ML Kit Offline -> Lingva Mirrors -> MyMemory -> LibreTranslate)
 * 2) Google ML Kit Offline (auto-language ID + downloaded pack detection)
 * 3) Tactical Gaming Callout Lexicon (<1ms, zero-latency CODM/BR slang)
 * 4) Google GTX Fast (`dj=1` JSON + `qca` auto-typo fix + real detected `src` propagation)
 * 5) Lingva Translate (multi-mirror failover)
 * 6) MyMemory Translation Memory API
 * 7) LibreTranslate REST mirror
 */
object MultiEngineTranslationRouter {
    private val cache = ConcurrentHashMap<String, RoutedTranslationResult>()
    private val lingvaFallbackMirrors = listOf(
        "https://lingva.lunar.icu",
        "https://lingva.garudalinux.org",
        "https://lingva.thedaviddelta.com",
    )

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val _engineStats = MutableStateFlow<Map<TranslationEngineBackend, EngineTelemetryStats>>(emptyMap())
    val engineStats: StateFlow<Map<TranslationEngineBackend, EngineTelemetryStats>> = _engineStats.asStateFlow()

    suspend fun detectLanguageSmartWithConfidence(
        text: String,
        sourceHint: String,
        threshold: Float,
    ): Pair<String, Float> {
        val clean = GamingCalloutLexicon.cleanAsrTranscript(text)
        if (clean.isEmpty()) return "en" to 1.0f
        if (sourceHint != "auto" && sourceHint.isNotBlank()) {
            return sourceHint.lowercase(Locale.US) to 1.0f
        }
        GamingCalloutLexicon.lookupSmart(clean, "auto")?.let { return it.detectedLangCode to 0.98f }
        return TranslationApi.detectLanguageWithConfidence(clean, confidenceThreshold = threshold)
    }

    suspend fun detectLanguageSmart(
        text: String,
        sourceHint: String,
        threshold: Float,
    ): String = detectLanguageSmartWithConfidence(text, sourceHint, threshold).first

    suspend fun translate(
        context: Context,
        rawText: String,
        sourceHint: String = "auto",
        targetLang: String = "en",
        backendOverride: TranslationEngineBackend? = null,
    ): RoutedTranslationResult = withContext(Dispatchers.IO) {
        val config = TranslationEnginePreferences.hydrateIfNeeded(context)
        val clean = GamingCalloutLexicon.cleanAsrTranscript(rawText)
        val safeTarget = targetLang.lowercase(Locale.US).ifBlank { "en" }
        if (clean.isEmpty()) {
            return@withContext RoutedTranslationResult(
                originalText = rawText.trim(),
                translatedText = "",
                detectedSourceLang = safeTarget,
                targetLang = safeTarget,
                engineUsed = backendOverride ?: config.engineBackend,
                latencyMs = 0L,
            )
        }

        val startMs = System.currentTimeMillis()
        val selectedBackend = backendOverride ?: config.engineBackend
        val (rawDetectedSource, detectConfidence) = detectLanguageSmartWithConfidence(
            clean,
            sourceHint,
            config.autoDetectThreshold,
        )

        // Accuracy guard: when user selected "auto" and ML Kit weakly classifies a short foreign
        // or mixed gaming callout as matching targetLang (< 0.72 confidence), promote to "auto"
        // so server-side NMT (Google GTX sl=auto / Lingva) still checks & translates accurately.
        val wordCount = clean.split(Regex("\\s+")).count { it.isNotBlank() }
        val detectedSource = if (
            sourceHint == "auto" &&
            rawDetectedSource == safeTarget &&
            config.highAccuracyMode &&
            (detectConfidence < 0.72f || wordCount <= 3)
        ) {
            "auto"
        } else {
            rawDetectedSource
        }

        if (detectedSource != "auto" && detectedSource == safeTarget) {
            val masked = GamingCalloutLexicon.applyProfanityMaskIfEnabled(clean, config.profanityMaskEnabled)
            return@withContext RoutedTranslationResult(
                originalText = clean,
                translatedText = masked,
                detectedSourceLang = detectedSource,
                targetLang = safeTarget,
                engineUsed = selectedBackend,
                latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
            )
        }

        val cacheKey = "${selectedBackend.id}|${config.highAccuracyMode}|$detectedSource|$safeTarget|$clean"
        cache[cacheKey]?.let { hit ->
            val masked = GamingCalloutLexicon.applyProfanityMaskIfEnabled(hit.translatedText, config.profanityMaskEnabled)
            return@withContext hit.copy(translatedText = masked, latencyMs = 1L)
        }

        val order = resolveCascadeOrder(
            selected = selectedBackend,
            gamingLexiconEnabled = config.gamingLexiconEnabled,
            highAccuracyMode = config.highAccuracyMode,
        )
        for (engine in order) {
            val attemptStart = System.currentTimeMillis()
            val candidatePair = runCatching {
                executeSingleBackend(
                    backend = engine,
                    text = clean,
                    sourceLang = detectedSource,
                    targetLang = safeTarget,
                    config = config,
                )
            }.onFailure { err ->
                recordFailure(engine, err.message ?: err.javaClass.simpleName)
                DevConsoleManager.logTranslator(
                    "${engine.badge} fallback (${err.message ?: err.javaClass.simpleName}) for '${clean.take(40)}'",
                    DevConsoleManager.LogLevel.WARNING,
                )
            }.getOrNull()

            val candidate = candidatePair?.first
            val resolvedSource = candidatePair?.second?.ifBlank { detectedSource } ?: detectedSource

            // Echo Guard: don't silently accept an untranslated echo unless source == target or lexicon hit
            val isEcho = !candidate.isNullOrBlank() &&
                candidate.equals(clean, ignoreCase = true) &&
                engine != TranslationEngineBackend.GAMING_LEXICON &&
                resolvedSource != safeTarget

            if (!candidate.isNullOrBlank() && (!isEcho || engine == TranslationEngineBackend.GOOGLE_GTX && resolvedSource == safeTarget)) {
                val attemptLatency = (System.currentTimeMillis() - attemptStart).coerceAtLeast(1L)
                recordSuccess(engine, attemptLatency)
                val finalMasked = GamingCalloutLexicon.applyProfanityMaskIfEnabled(candidate, config.profanityMaskEnabled)
                val result = RoutedTranslationResult(
                    originalText = clean,
                    translatedText = finalMasked,
                    detectedSourceLang = if (resolvedSource == "auto") detectedSource else resolvedSource,
                    targetLang = safeTarget,
                    engineUsed = engine,
                    latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                )
                cache[cacheKey] = result
                DevConsoleManager.logTranslator(
                    "[${result.detectedSourceLang.uppercase(Locale.US)}->${result.targetLang.uppercase(Locale.US)}] ${engine.badge} (${attemptLatency}ms): '${clean.take(48)}' -> '${finalMasked.take(48)}'",
                )
                return@withContext result
            }
        }

        RoutedTranslationResult(
            originalText = clean,
            translatedText = GamingCalloutLexicon.applyProfanityMaskIfEnabled(clean, config.profanityMaskEnabled),
            detectedSourceLang = detectedSource,
            targetLang = safeTarget,
            engineUsed = selectedBackend,
            latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
        )
    }

    internal fun resolveCascadeOrder(
        selected: TranslationEngineBackend,
        gamingLexiconEnabled: Boolean,
        highAccuracyMode: Boolean = true,
    ): List<TranslationEngineBackend> {
        val tail = if (highAccuracyMode) {
            listOf(
                TranslationEngineBackend.GOOGLE_GTX,
                TranslationEngineBackend.MLKIT_OFFLINE,
                TranslationEngineBackend.LINGVA_MIRROR,
                TranslationEngineBackend.MYMEMORY_API,
                TranslationEngineBackend.LIBRE_TRANSLATE,
            )
        } else {
            listOf(
                TranslationEngineBackend.MLKIT_OFFLINE,
                TranslationEngineBackend.GOOGLE_GTX,
                TranslationEngineBackend.LINGVA_MIRROR,
                TranslationEngineBackend.MYMEMORY_API,
                TranslationEngineBackend.LIBRE_TRANSLATE,
            )
        }
        return when (selected) {
            TranslationEngineBackend.HYBRID_CASCADE -> buildList {
                if (gamingLexiconEnabled) add(TranslationEngineBackend.GAMING_LEXICON)
                addAll(tail)
            }
            TranslationEngineBackend.GAMING_LEXICON -> listOf(
                TranslationEngineBackend.GAMING_LEXICON,
                TranslationEngineBackend.GOOGLE_GTX,
                TranslationEngineBackend.MLKIT_OFFLINE,
            )
            else -> buildList {
                add(selected)
                if (gamingLexiconEnabled) add(TranslationEngineBackend.GAMING_LEXICON)
                tail.filterTo(this) { it != selected }
            }
        }
    }

    private suspend fun executeSingleBackend(
        backend: TranslationEngineBackend,
        text: String,
        sourceLang: String,
        targetLang: String,
        config: TranslationConfigState,
    ): Pair<String, String>? {
        return when (backend) {
            TranslationEngineBackend.HYBRID_CASCADE -> null
            TranslationEngineBackend.GAMING_LEXICON -> {
                if (targetLang != "en") null
                else GamingCalloutLexicon.lookupSmart(text, sourceLang)?.let { it.englishMeaning to it.detectedLangCode }
            }
            TranslationEngineBackend.MLKIT_OFFLINE -> {
                if (sourceLang == "auto") {
                    null
                } else {
                    val (_, translated) = TranslationApi.translatePhrase(text, sourceLang, targetLang)
                    translated.takeIf { it.isNotBlank() && !it.equals(text, ignoreCase = true) }?.let { it to sourceLang }
                }
            }
            TranslationEngineBackend.LINGVA_MIRROR -> {
                val mirrors = (listOf(config.lingvaMirrorUrl) + lingvaFallbackMirrors).distinct()
                var found: String? = null
                for (mirror in mirrors) {
                    found = runCatching { queryLingva(mirror, text, sourceLang, targetLang) }.getOrNull()
                    if (!found.isNullOrBlank()) break
                }
                found?.let { it to sourceLang }
            }
            TranslationEngineBackend.LIBRE_TRANSLATE -> queryLibreTranslate(
                config.libreTranslateUrl,
                config.libreApiKey,
                text,
                sourceLang,
                targetLang,
            )?.let { it to sourceLang }
            TranslationEngineBackend.MYMEMORY_API -> queryMyMemory(text, sourceLang, targetLang)?.let { it to sourceLang }
            TranslationEngineBackend.GOOGLE_GTX -> queryGoogleGtxWithSource(text, sourceLang, targetLang)
        }
    }

    internal fun decodeHtmlEntities(input: String): String {
        if ('&' !in input) return input
        var out = input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&#x27;", "'")
            .replace("&nbsp;", " ")
        out = Regex("&#(\\d+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.let { code -> Char(code).toString() } ?: m.value
        }
        out = Regex("&#x([0-9a-fA-F]+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { code -> Char(code).toString() } ?: m.value
        }
        return out
    }

    internal fun parseLingvaJson(body: String): String? = runCatching {
        val raw = JSONObject(body).optString("translation").trim()
        decodeHtmlEntities(raw).takeIf { it.isNotEmpty() }
    }.getOrNull()

    internal fun parseLibreJson(body: String): String? = runCatching {
        val raw = JSONObject(body).optString("translatedText").trim()
        decodeHtmlEntities(raw).takeIf { it.isNotEmpty() }
    }.getOrNull()

    internal fun parseMyMemoryJson(body: String): String? = runCatching {
        val root = JSONObject(body)
        if (root.optInt("responseStatus", 200) >= 400) return@runCatching null
        val respText = decodeHtmlEntities(
            root.optJSONObject("responseData")?.optString("translatedText")?.trim().orEmpty(),
        )
        val isWarning = respText.startsWith("INVALID ", ignoreCase = true) ||
            respText.startsWith("NO QUERY", ignoreCase = true) ||
            respText.startsWith("MYMEMORY WARNING", ignoreCase = true) ||
            respText.startsWith("PLEASE SELECT", ignoreCase = true)

        // Prefer high-quality match if primary responseData looks degraded or empty
        var bestMatch: String? = null
        var bestQuality = -1
        val matches = root.optJSONArray("matches")
        if (matches != null) {
            for (i in 0 until matches.length()) {
                val item = matches.optJSONObject(i) ?: continue
                val trans = decodeHtmlEntities(item.optString("translation").trim())
                val quality = item.optInt("quality", 0)
                if (trans.isNotBlank() &&
                    !trans.startsWith("MYMEMORY WARNING", ignoreCase = true) &&
                    quality > bestQuality
                ) {
                    bestQuality = quality
                    bestMatch = trans
                }
            }
        }
        when {
            !isWarning && respText.isNotEmpty() -> respText
            !bestMatch.isNullOrBlank() && bestQuality >= 60 -> bestMatch
            else -> null
        }
    }.getOrNull()

    internal fun parseGoogleGtxJson(body: String): String? = parseGoogleGtxRich(body)?.first

    private fun parseGoogleGtxRich(body: String): Pair<String, String>? {
        return runCatching {
            val trimmed = body.trim()
            if (trimmed.startsWith("{")) {
                val obj = JSONObject(trimmed)
                val sentences = obj.optJSONArray("sentences") ?: return@runCatching null
                val sb = StringBuilder()
                for (i in 0 until sentences.length()) {
                    val chunk = sentences.optJSONObject(i)?.optString("trans").orEmpty()
                    sb.append(chunk)
                }
                val trans = decodeHtmlEntities(sb.toString()).trim()
                val detected = obj.optString("src", "").trim().lowercase(Locale.US)
                if (trans.isNotEmpty()) trans to detected else null
            } else {
                val root = JSONArray(trimmed)
                val sentences = root.optJSONArray(0) ?: return@runCatching null
                val sb = StringBuilder()
                for (i in 0 until sentences.length()) {
                    val chunk = sentences.optJSONArray(i)?.optString(0).orEmpty()
                    sb.append(chunk)
                }
                val trans = decodeHtmlEntities(sb.toString()).trim()
                val detected = root.optString(2, "").trim().lowercase(Locale.US)
                if (trans.isNotEmpty()) trans to detected else null
            }
        }.getOrNull()
    }

    private fun queryLingva(
        mirrorBaseUrl: String,
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        val base = mirrorBaseUrl.trimEnd('/')
        val encoded = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        val url = "$base/api/v1/$sourceLang/$targetLang/$encoded"
        val req = Request.Builder().url(url).get().build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Lingva HTTP ${resp.code}")
            parseLingvaJson(resp.body?.string().orEmpty())
        }
    }

    private fun queryLibreTranslate(
        endpointUrl: String,
        apiKey: String,
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        val payload = JSONObject().apply {
            put("q", text)
            put("source", sourceLang)
            put("target", targetLang)
            put("format", "text")
            if (apiKey.isNotBlank()) put("api_key", apiKey)
        }
        val req = Request.Builder()
            .url(endpointUrl)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("LibreTranslate HTTP ${resp.code}")
            parseLibreJson(resp.body?.string().orEmpty())
        }
    }

    private fun queryMyMemory(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        // MyMemory rejects "auto|" langpairs; require explicit resolved source language
        if (sourceLang.isBlank() || sourceLang == "auto" || sourceLang == targetLang) return null
        val encoded = URLEncoder.encode(text, "UTF-8")
        val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=$sourceLang|$targetLang"
        val req = Request.Builder().url(url).get().build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("MyMemory HTTP ${resp.code}")
            parseMyMemoryJson(resp.body?.string().orEmpty())
        }
    }

    private fun queryGoogleGtxWithSource(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Pair<String, String>? {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val sl = sourceLang.ifBlank { "auto" }
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=$targetLang&dt=t&dt=qca&dj=1&q=$encoded"
        val req = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
            )
            .get()
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("GTX HTTP ${resp.code}")
            parseGoogleGtxRich(resp.body?.string().orEmpty())
        }
    }

    private fun recordSuccess(backend: TranslationEngineBackend, latencyMs: Long) {
        val current = _engineStats.value.toMutableMap()
        val prev = current[backend] ?: EngineTelemetryStats(backend)
        current[backend] = prev.copy(
            successCount = prev.successCount + 1,
            lastLatencyMs = latencyMs,
            lastError = null,
        )
        _engineStats.value = current
    }

    private fun recordFailure(backend: TranslationEngineBackend, error: String) {
        val current = _engineStats.value.toMutableMap()
        val prev = current[backend] ?: EngineTelemetryStats(backend)
        current[backend] = prev.copy(
            failureCount = prev.failureCount + 1,
            lastError = error,
        )
        _engineStats.value = current
    }

    fun clearCache() {
        cache.clear()
    }
}
