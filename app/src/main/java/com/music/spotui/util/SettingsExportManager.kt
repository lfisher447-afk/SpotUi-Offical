package com.music.spotui.util

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import com.music.spotui.audio.EqualizerProfileStore
import com.music.spotui.data.preferences.ExperiencePreferences
import com.music.spotui.data.preferences.FLOATER_OVERLAY_PREFS_NAME
import com.music.spotui.data.preferences.ModuleLibsConfig
import com.music.spotui.data.preferences.ProAudioPreferences
import com.music.spotui.data.preferences.signalDspSettingsChanged
import com.music.spotui.data.preferences.signalFloaterSettingsChanged
import com.music.spotui.data.preferences.signalUiSettingsChanged
import com.music.spotui.translator.TranslationEnginePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.Mrbean.client.MrbeanNetworkSettings
import org.json.JSONArray
import org.json.JSONObject

/**
 * Full-app configurable Settings Export / Import Engine.
 * Serializes every user-configurable SharedPreferences store with explicit
 * runtime type metadata (`bool`, `int`, `long`, `float`, `string`, `stringSet`)
 * so round-trip restore never loses numeric or collection precision.
 */
enum class SettingsExportCategory(
    val id: String,
    val title: String,
    val description: String,
    val prefNames: List<String>,
    val isSensitive: Boolean = false,
) {
    AUDIO_DSP(
        id = "audio_dsp",
        title = "Audio, EQ & Spatial DSP",
        description = "Streaming/download quality, crossfade, 8D spatializer, harmonics, and custom EQ slots",
        prefNames = listOf(
            "settings_prefs",
            "spotui_pro_audio_prefs",
            "spotui_custom_eq_profiles",
            Constants.PREFERENCES_NAME,
        ),
    ),
    UI_THEMES(
        id = "ui_themes",
        title = "Appearance, Themes & UI",
        description = "Theme studio presets, custom colors, typography, navigation layout, sort orders, and widget state",
        prefNames = listOf(
            "spotui_theme_studio",
            "spotui_experience_prefs",
            "spotui_widget_state",
            "spotui_config_store",
            "PlaylistSorts",
        ),
    ),
    FLOATER_TRANSLATOR(
        id = "floater_translator",
        title = "Game Audio Translate & Floater",
        description = "Floater overlay geometry, voice translator engine, Vosk model selection, ZCR/AGC, and caption settings",
        prefNames = listOf(
            FLOATER_OVERLAY_PREFS_NAME,
            "spotui_translation_engine_prefs",
            "translation_prefs",
            "spotui_model_mgr",
        ),
    ),
    TURBO_NOVAAC(
        id = "turbo_novaac",
        title = "NovaAc & MrBean Turbo",
        description = "Lightning profile, worker pool count, uncapped export toggles, and parallel download transport",
        prefNames = listOf(
            "mrbean_novaac_controller",
            "mrbean_network_settings",
            "novaac_export_history",
        ),
    ),
    NETWORK_UPDATER(
        id = "network_updater",
        title = "Updater, Links & Backup Config",
        description = "GitHub release repo URL, build-number update filters, default link handlers, and auto-backup folder URI",
        prefNames = listOf(
            "update_prefs",
            "filter_updates",
            "default_link_prefs",
            "BackupPrefs",
        ),
    ),
    BROWSER_BOOKMARKS(
        id = "browser_bookmarks",
        title = "Browser Bookmarks & History",
        description = "Auth browser bookmarks, pinned shortcuts, home URL, incognito toggle, and visited history",
        prefNames = listOf(
            "spotui_auth_browser_v1",
        ),
    ),
    MODULES_ROUTING(
        id = "modules_routing",
        title = "Modules & Provider Routing",
        description = "Feature module toggles, lyrics provider order, fastlane channel, and stream routing",
        prefNames = listOf(
            "spotui_module_libs_config",
            "provider_routing",
        ),
    ),
    SESSION_SECRETS(
        id = "session_secrets",
        title = "Account Cookies & Sessions",
        description = "Optional Spotify, YouTube Music, and Last.fm session credentials (off by default for safe sharing)",
        prefNames = listOf(
            "spotify_session",
            "spotui_spotify_oauth",
            "youtube_music_sync",
        ),
        isSensitive = true,
    ),
    ;

    companion object {
        val defaultExportCategories: Set<SettingsExportCategory> =
            entries.filterNot { it.isSensitive }.toSet()

        fun fromId(id: String): SettingsExportCategory? =
            entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }
    }
}

data class SettingsExportInspection(
    val valid: Boolean,
    val formatVersion: Int = 0,
    val exportedAtMs: Long = 0L,
    val appVersionName: String = "",
    val appBuildNumber: Long = 0L,
    val categoryKeyCounts: Map<SettingsExportCategory, Int> = emptyMap(),
    val totalKeys: Int = 0,
)

data class SettingsImportResult(
    val success: Boolean,
    val categoriesImported: Int,
    val storesRestored: Int,
    val keysApplied: Int,
    val message: String,
)

object SettingsExportManager {
    private const val TAG = "SettingsExportManager"
    private const val FORMAT_ID = "spotui_settings_export"
    private const val CURRENT_VERSION = 1

    private val sensitivePrefKeys = setOf(
        "lastfm_api_key",
        "lastfm_secret",
        "lastfm_session_key",
        "libre_api_key",
    )

    fun exportSettingsJson(
        context: Context,
        categories: Set<SettingsExportCategory> = SettingsExportCategory.defaultExportCategories,
        includeSessionSecrets: Boolean = false,
        appVersionName: String = "",
        appBuildNumber: Long = 0L,
    ): String {
        val activeCategories = buildSet {
            addAll(categories)
            if (includeSessionSecrets) add(SettingsExportCategory.SESSION_SECRETS)
            else remove(SettingsExportCategory.SESSION_SECRETS)
        }
        return exportSettingsObject(
            context = context,
            categories = activeCategories,
            includeSessionSecrets = includeSessionSecrets,
            appVersionName = appVersionName,
            appBuildNumber = appBuildNumber,
        ).toString(2)
    }

    internal fun exportSettingsObject(
        context: Context,
        categories: Set<SettingsExportCategory>,
        includeSessionSecrets: Boolean,
        appVersionName: String = "",
        appBuildNumber: Long = 0L,
    ): JSONObject {
        val appCtx = context.applicationContext
        val categoriesObj = JSONObject()
        var totalKeys = 0

        categories.forEach { category ->
            val storesObj = JSONObject()
            category.prefNames.forEach { prefName ->
                val prefs = appCtx.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                val entriesObj = serializeSharedPrefs(prefs, includeSessionSecrets)
                if (entriesObj.length() > 0) {
                    storesObj.put(prefName, entriesObj)
                    totalKeys += entriesObj.length()
                }
            }
            categoriesObj.put(category.id, storesObj)
        }

        return JSONObject().apply {
            put("app", "spotui")
            put("format", FORMAT_ID)
            put("version", CURRENT_VERSION)
            put("exportedAtMs", System.currentTimeMillis())
            put("appVersionName", appVersionName)
            put("appBuildNumber", appBuildNumber)
            put("totalKeys", totalKeys)
            put("categories", categoriesObj)
        }
    }

    fun inspectSettingsJson(jsonString: String): SettingsExportInspection {
        return runCatching {
            val root = JSONObject(jsonString)
            val app = root.optString("app")
            val format = root.optString("format")
            val version = root.optInt("version", -1)
            val categoriesObj = root.optJSONObject("categories") ?: return@runCatching SettingsExportInspection(valid = false)
            if (app != "spotui" || format != FORMAT_ID || version < 1) {
                return@runCatching SettingsExportInspection(valid = false)
            }
            val counts = linkedMapOf<SettingsExportCategory, Int>()
            var total = 0
            SettingsExportCategory.entries.forEach { cat ->
                val storesObj = categoriesObj.optJSONObject(cat.id) ?: return@forEach
                var catCount = 0
                val storeNames = storesObj.keys()
                while (storeNames.hasNext()) {
                    val storeName = storeNames.next()
                    val kv = storesObj.optJSONObject(storeName) ?: continue
                    catCount += kv.length()
                }
                if (catCount > 0) {
                    counts[cat] = catCount
                    total += catCount
                }
            }
            SettingsExportInspection(
                valid = true,
                formatVersion = version,
                exportedAtMs = root.optLong("exportedAtMs", 0L),
                appVersionName = root.optString("appVersionName"),
                appBuildNumber = root.optLong("appBuildNumber", 0L),
                categoryKeyCounts = counts,
                totalKeys = total,
            )
        }.getOrElse {
            SettingsExportInspection(valid = false)
        }
    }

    fun importSettingsJson(
        context: Context,
        jsonString: String,
        selectedCategories: Set<SettingsExportCategory> = SettingsExportCategory.entries.toSet(),
        clearStoreBeforeRestore: Boolean = false,
    ): SettingsImportResult {
        val inspection = inspectSettingsJson(jsonString)
        if (!inspection.valid) {
            return SettingsImportResult(
                success = false,
                categoriesImported = 0,
                storesRestored = 0,
                keysApplied = 0,
                message = "Invalid SpotUI settings export file",
            )
        }

        val root = JSONObject(jsonString)
        return importSettingsObject(
            context = context,
            settingsObj = root,
            selectedCategories = selectedCategories,
            clearStoreBeforeRestore = clearStoreBeforeRestore,
        )
    }

    internal fun importSettingsObject(
        context: Context,
        settingsObj: JSONObject,
        selectedCategories: Set<SettingsExportCategory> = SettingsExportCategory.entries.toSet(),
        clearStoreBeforeRestore: Boolean = false,
    ): SettingsImportResult {
        val appCtx = context.applicationContext
        val categoriesObj = settingsObj.optJSONObject("categories")
            ?: return SettingsImportResult(false, 0, 0, 0, "Settings bundle missing categories section")

        var categoriesRestored = 0
        var storesRestored = 0
        var keysApplied = 0

        selectedCategories.forEach { cat ->
            val storesObj = categoriesObj.optJSONObject(cat.id) ?: return@forEach
            var catApplied = 0
            val allowedStores = cat.prefNames.toSet()
            val storeKeys = storesObj.keys()
            while (storeKeys.hasNext()) {
                val storeName = storeKeys.next()
                if (storeName !in allowedStores) continue
                val kvObj = storesObj.optJSONObject(storeName) ?: continue
                val prefs = appCtx.getSharedPreferences(storeName, Context.MODE_PRIVATE)
                val appliedInStore = applyTypedEntries(prefs, kvObj, clearStoreBeforeRestore)
                if (appliedInStore > 0) {
                    storesRestored++
                    catApplied += appliedInStore
                    keysApplied += appliedInStore
                }
            }
            if (catApplied > 0) {
                categoriesRestored++
            }
        }

        reloadAllInMemoryStores(appCtx)
        return SettingsImportResult(
            success = true,
            categoriesImported = categoriesRestored,
            storesRestored = storesRestored,
            keysApplied = keysApplied,
            message = "Imported $keysApplied setting(s) across $categoriesRestored category(ies)",
        )
    }

    suspend fun exportSettingsToUri(
        context: Context,
        uri: Uri,
        categories: Set<SettingsExportCategory> = SettingsExportCategory.defaultExportCategories,
        includeSessionSecrets: Boolean = false,
        appVersionName: String = "",
        appBuildNumber: Long = 0L,
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = exportSettingsJson(
                context = context,
                categories = categories,
                includeSessionSecrets = includeSessionSecrets,
                appVersionName = appVersionName,
                appBuildNumber = appBuildNumber,
            )
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return@withContext false to "Could not open export destination"
            val inspect = inspectSettingsJson(payload)
            true to "Exported ${inspect.totalKeys} settings across ${inspect.categoryKeyCounts.size} category(ies)"
        }.getOrElse { err ->
            Log.e(TAG, "Settings export failed", err)
            false to "Settings export failed: ${err.message ?: "I/O error"}"
        }
    }

    suspend fun importSettingsFromUri(
        context: Context,
        uri: Uri,
        selectedCategories: Set<SettingsExportCategory> = SettingsExportCategory.entries.toSet(),
        clearStoreBeforeRestore: Boolean = false,
    ): SettingsImportResult = withContext(Dispatchers.IO) {
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            }
        }.getOrNull()
        if (raw.isNullOrBlank()) {
            return@withContext SettingsImportResult(false, 0, 0, 0, "Could not read settings file")
        }
        importSettingsJson(
            context = context,
            jsonString = raw,
            selectedCategories = selectedCategories,
            clearStoreBeforeRestore = clearStoreBeforeRestore,
        )
    }

    fun reloadAllInMemoryStores(context: Context) {
        val appCtx = context.applicationContext
        runCatching { ProAudioPreferences.reloadFromPrefs(appCtx) }
        runCatching { EqualizerProfileStore.reloadFromPrefs(appCtx) }
        runCatching { TranslationEnginePreferences.reloadFromPrefs(appCtx) }
        runCatching { ExperiencePreferences.reloadFromPrefs() }
        runCatching { ModuleLibsConfig.reloadFromPrefs() }
        runCatching { MrbeanNetworkSettings.reloadFromPrefs() }
        runCatching { signalUiSettingsChanged() }
        runCatching { signalDspSettingsChanged() }
        runCatching { signalFloaterSettingsChanged() }
    }

    private fun serializeSharedPrefs(
        prefs: SharedPreferences,
        includeSessionSecrets: Boolean,
    ): JSONObject {
        val out = JSONObject()
        prefs.all.entries.sortedBy { it.key }.forEach { (key, value) ->
            if (!includeSessionSecrets && key in sensitivePrefKeys) return@forEach
            val wrapped = when (value) {
                is Boolean -> JSONObject().apply { put("t", "bool"); put("v", value) }
                is Int -> JSONObject().apply { put("t", "int"); put("v", value) }
                is Long -> JSONObject().apply { put("t", "long"); put("v", value) }
                is Float -> JSONObject().apply { put("t", "float"); put("v", value.toDouble()) }
                is String -> JSONObject().apply { put("t", "string"); put("v", value) }
                is Set<*> -> JSONObject().apply {
                    put("t", "stringSet")
                    val arr = JSONArray()
                    value.filterIsInstance<String>().forEach { arr.put(it) }
                    put("v", arr)
                }
                else -> null
            }
            if (wrapped != null) {
                out.put(key, wrapped)
            }
        }
        return out
    }

    private fun applyTypedEntries(
        prefs: SharedPreferences,
        kvObj: JSONObject,
        clearBeforeRestore: Boolean,
    ): Int {
        val editor = prefs.edit()
        if (clearBeforeRestore) {
            editor.clear()
        }
        var applied = 0
        val keys = kvObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = kvObj.optJSONObject(key) ?: continue
            when (entry.optString("t")) {
                "bool" -> {
                    editor.putBoolean(key, entry.optBoolean("v", false))
                    applied++
                }
                "int" -> {
                    editor.putInt(key, entry.optInt("v", 0))
                    applied++
                }
                "long" -> {
                    editor.putLong(key, entry.optLong("v", 0L))
                    applied++
                }
                "float" -> {
                    editor.putFloat(key, entry.optDouble("v", 0.0).toFloat())
                    applied++
                }
                "string" -> {
                    editor.putString(key, entry.optString("v", ""))
                    applied++
                }
                "stringSet" -> {
                    val arr = entry.optJSONArray("v") ?: JSONArray()
                    val set = linkedSetOf<String>()
                    for (i in 0 until arr.length()) {
                        arr.optString(i)?.let { set.add(it) }
                    }
                    editor.putStringSet(key, set)
                    applied++
                }
            }
        }
        editor.apply()
        return applied
    }
}
