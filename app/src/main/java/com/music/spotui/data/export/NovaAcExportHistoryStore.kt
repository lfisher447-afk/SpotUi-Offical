package com.music.spotui.data.export

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent NovaAc Export History ledger stored in SharedPreferences `novaac_export_history`
 * so users can review past exports, speeds, durations, failures, and SHA-256 digests.
 */
object NovaAcExportHistoryStore {

    const val PREFS_NAME = "novaac_export_history"
    private const val KEY_ENTRIES = "history_entries_json"
    private const val MAX_ENTRIES = 50

    data class ExportHistoryEntry(
        val id: String,
        val collectionName: String,
        val sourceType: String,
        val fileName: String,
        val destinationUri: String,
        val trackCount: Int,
        val includedAudioTracks: Int,
        val skippedAudioTracks: Int,
        val archiveBytes: Long,
        val durationMillis: Long,
        val avgBytesPerSecond: Long,
        val peakBytesPerSecond: Long,
        val workerCount: Int,
        val securityMode: String,
        val keyWrap: String,
        val profile: String,
        val deliveryMode: String,
        val status: String,
        val failureCode: String = "",
        val errorMessage: String = "",
        val archiveSha256: String = "",
        val volumeCount: Int = 1,
        val timestampMs: Long = System.currentTimeMillis(),
    )

    private val lock = Any()
    private val _entries = MutableStateFlow<List<ExportHistoryEntry>>(emptyList())
    val entries: StateFlow<List<ExportHistoryEntry>> = _entries.asStateFlow()

    fun load(context: Context): List<ExportHistoryEntry> {
        synchronized(lock) {
            val raw = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ENTRIES, null)
                .orEmpty()
            val parsed = parseEntries(raw)
            _entries.value = parsed
            return parsed
        }
    }

    fun record(context: Context, entry: ExportHistoryEntry) {
        synchronized(lock) {
            val appCtx = context.applicationContext
            val current = parseEntries(
                appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_ENTRIES, null)
                    .orEmpty(),
            ).filterNot { it.id == entry.id }
            val updated = (listOf(entry) + current).take(MAX_ENTRIES)
            persist(appCtx, updated)
            _entries.value = updated
        }
    }

    fun delete(context: Context, id: String) {
        synchronized(lock) {
            val appCtx = context.applicationContext
            val current = load(appCtx).filterNot { it.id == id }
            persist(appCtx, current)
            _entries.value = current
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            val appCtx = context.applicationContext
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_ENTRIES)
                .apply()
            _entries.value = emptyList()
        }
    }

    private fun persist(context: Context, list: List<ExportHistoryEntry>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("collectionName", e.collectionName)
                    put("sourceType", e.sourceType)
                    put("fileName", e.fileName)
                    put("destinationUri", e.destinationUri)
                    put("trackCount", e.trackCount)
                    put("includedAudioTracks", e.includedAudioTracks)
                    put("skippedAudioTracks", e.skippedAudioTracks)
                    put("archiveBytes", e.archiveBytes)
                    put("durationMillis", e.durationMillis)
                    put("avgBytesPerSecond", e.avgBytesPerSecond)
                    put("peakBytesPerSecond", e.peakBytesPerSecond)
                    put("workerCount", e.workerCount)
                    put("securityMode", e.securityMode)
                    put("keyWrap", e.keyWrap)
                    put("profile", e.profile)
                    put("deliveryMode", e.deliveryMode)
                    put("status", e.status)
                    put("failureCode", e.failureCode)
                    put("errorMessage", e.errorMessage)
                    put("archiveSha256", e.archiveSha256)
                    put("volumeCount", e.volumeCount)
                    put("timestampMs", e.timestampMs)
                },
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ENTRIES, arr.toString())
            .apply()
    }

    private fun parseEntries(raw: String): List<ExportHistoryEntry> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ExportHistoryEntry(
                            id = o.optString("id"),
                            collectionName = o.optString("collectionName"),
                            sourceType = o.optString("sourceType"),
                            fileName = o.optString("fileName"),
                            destinationUri = o.optString("destinationUri"),
                            trackCount = o.optInt("trackCount"),
                            includedAudioTracks = o.optInt("includedAudioTracks"),
                            skippedAudioTracks = o.optInt("skippedAudioTracks"),
                            archiveBytes = o.optLong("archiveBytes"),
                            durationMillis = o.optLong("durationMillis"),
                            avgBytesPerSecond = o.optLong("avgBytesPerSecond"),
                            peakBytesPerSecond = o.optLong("peakBytesPerSecond"),
                            workerCount = o.optInt("workerCount", 1),
                            securityMode = o.optString("securityMode"),
                            keyWrap = o.optString("keyWrap"),
                            profile = o.optString("profile"),
                            deliveryMode = o.optString("deliveryMode"),
                            status = o.optString("status"),
                            failureCode = o.optString("failureCode"),
                            errorMessage = o.optString("errorMessage"),
                            archiveSha256 = o.optString("archiveSha256"),
                            volumeCount = o.optInt("volumeCount", 1),
                            timestampMs = o.optLong("timestampMs"),
                        ),
                    )
                }
            }.sortedByDescending { it.timestampMs }
        }.getOrDefault(emptyList())
    }
}
