package com.music.spotui.util

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.music.spotui.BuildConfig
import com.music.spotui.data.api.Api
import com.music.spotui.data.db.AppDatabase
import com.music.spotui.data.db.SpotUIDatabase
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.entity.TrashBinEntity
import com.music.spotui.data.models.AlbumModel
import com.music.spotui.data.models.ArtistModel
import com.music.spotui.data.models.DownloadModel
import com.music.spotui.data.models.LyricsModel
import com.music.spotui.data.models.PlaylistModel
import com.music.spotui.data.models.SearchHistoryModel
import com.music.spotui.data.models.TrackModel
import com.music.spotui.data.models.UserModel
import com.music.spotui.data.preferences.BackupPref
import com.music.spotui.data.preferences.LocalPlaylist
import com.music.spotui.data.preferences.LocalPlaylistPref
import com.music.spotui.data.preferences.LosslessTimeout
import com.music.spotui.data.preferences.StreamQuality
import com.music.spotui.data.preferences.addFollowedArtist
import com.music.spotui.data.preferences.addLikedAlbumId
import com.music.spotui.data.preferences.addLikedSongId
import com.music.spotui.data.preferences.getCellularLosslessTimeout
import com.music.spotui.data.preferences.getCellularQuality
import com.music.spotui.data.preferences.getCrossfadeMs
import com.music.spotui.data.preferences.getDownloadLosslessTimeout
import com.music.spotui.data.preferences.getDownloadQuality
import com.music.spotui.data.preferences.getLikedAlbumIds
import com.music.spotui.data.preferences.getLikedSongIds
import com.music.spotui.data.preferences.getUpdateRepoUrl
import com.music.spotui.data.preferences.getWifiLosslessTimeout
import com.music.spotui.data.preferences.getWifiQuality
import com.music.spotui.data.preferences.isAutoPlayEnabled
import com.music.spotui.data.preferences.isCrossfadeDjMode
import com.music.spotui.data.preferences.isLibraryGridView
import com.music.spotui.data.preferences.isVideoFallbackEnabled
import com.music.spotui.data.preferences.setAutoPlayEnabled
import com.music.spotui.data.preferences.setCellularLosslessTimeout
import com.music.spotui.data.preferences.setCellularQuality
import com.music.spotui.data.preferences.setCrossfadeDjMode
import com.music.spotui.data.preferences.setCrossfadeMs
import com.music.spotui.data.preferences.setDownloadLosslessTimeout
import com.music.spotui.data.preferences.setDownloadQuality
import com.music.spotui.data.preferences.setLibraryGridView
import com.music.spotui.data.preferences.setUpdateRepoUrl
import com.music.spotui.data.preferences.setVideoFallbackEnabled
import com.music.spotui.data.preferences.setWifiLosslessTimeout
import com.music.spotui.data.preferences.setWifiQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupInspection(
    val valid: Boolean,
    val version: Int = 0,
    val timestampMs: Long = 0L,
    val playlistCount: Int = 0,
    val likedSongsCount: Int = 0,
    val likedAlbumsCount: Int = 0,
    val followedArtistsCount: Int = 0,
    val offlineCollectionsCount: Int = 0,
    val historyCount: Int = 0,
    val roomRecordCount: Int = 0,
    val settingsKeyCount: Int = 0,
    val localLikedRecordsCount: Int = 0,
)

object BackupHelper {
    private const val TAG = "BackupHelper"
    private const val AUTO_BACKUP_FILENAME = "spotui_autobackup.json"
    private const val CURRENT_BACKUP_VERSION = 2
    private const val AUTO_BACKUP_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private val autoBackupInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    private val roomJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun createBackupJson(
        context: Context,
        includeSessionSecrets: Boolean = false,
    ): String = runBlocking(Dispatchers.IO) {
        createFullBackupJson(
            context = context,
            includeSettings = true,
            includeRoomDatabase = true,
            includeSessionSecrets = includeSessionSecrets,
        )
    }

    suspend fun createFullBackupJson(
        context: Context,
        includeSettings: Boolean = true,
        includeRoomDatabase: Boolean = true,
        includeSessionSecrets: Boolean = false,
        settingsCategories: Set<SettingsExportCategory> = SettingsExportCategory.defaultExportCategories,
        prettyPrint: Boolean = true,
    ): String = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val root = JSONObject().apply {
            put("app", "spotui")
            put("version", CURRENT_BACKUP_VERSION)
            put("type", "spotui_backup")
            put("timestamp", System.currentTimeMillis())
            put("appVersionName", BuildConfig.VERSION_NAME)
            put("appBuildNumber", BuildConfig.VERSION_CODE.toLong())

            val data = JSONObject().apply {
                // 1. Local Playlists
                val playlistsArray = JSONArray()
                LocalPlaylistPref.getLocalPlaylists(appCtx).forEach { pl ->
                    val plObj = JSONObject().apply {
                        put("id", pl.id)
                        put("name", pl.name)
                        put("coverUri", pl.coverUri)
                        put("createdAt", pl.createdAt)
                        val songsArray = JSONArray()
                        pl.songs.forEach { song ->
                            songsArray.put(JSONObject().apply {
                                put("id", song.id)
                                put("title", song.title)
                                put("album", song.album)
                                put("singer", song.singer)
                                put("coverUri", song.coverUri)
                                put("url", song.url)
                                put("spotifyTrackId", song.spotifyTrackId)
                                put("explicit", song.explicit)
                                put("durationMs", song.durationMs)
                                put("artistIds", song.artistIds)
                                put("mediaType", song.mediaType)
                                put("isVideo", song.isVideo)
                            })
                        }
                        put("songs", songsArray)
                    }
                    playlistsArray.put(plObj)
                }
                put("localPlaylists", playlistsArray)

                // 2. Liked Songs (legacy IDs + full LocalLikedSongsStore entries incl. YouTube videos)
                val likedArray = JSONArray()
                getLikedSongIds(appCtx).forEach { likedArray.put(it) }
                put("likedSongs", likedArray)

                val localLikedObj = JSONObject()
                val localLikedPrefs = appCtx.getSharedPreferences("LocalLikedSongs", Context.MODE_PRIVATE)
                localLikedPrefs.all.forEach { (k, v) ->
                    if (v is String && v.isNotBlank()) {
                        localLikedObj.put(k, v)
                    }
                }
                put("localLikedSongs", localLikedObj)

                // 3. Liked Albums
                val likedAlbumsArr = JSONArray()
                getLikedAlbumIds(appCtx).forEach { likedAlbumsArr.put(it) }
                put("likedAlbums", likedAlbumsArr)

                // 4. Followed Artists
                val followedObj = JSONObject()
                val followedPrefs = appCtx.getSharedPreferences("FollowedArtists", Context.MODE_PRIVATE)
                followedPrefs.all.forEach { (artistId, artistName) ->
                    if (artistName is String) {
                        followedObj.put(artistId, artistName)
                    }
                }
                put("followedArtists", followedObj)

                // 5. Offline Collections metadata
                val offlineObj = JSONObject()
                val offlinePrefs = appCtx.getSharedPreferences("OfflineCollections", Context.MODE_PRIVATE)
                offlinePrefs.all.forEach { (key, value) ->
                    if (value is String && value.isNotBlank()) {
                        offlineObj.put(key, value)
                    }
                }
                put("offlineCollections", offlineObj)

                // 6. Listening History & Recent Items
                val historyRaw = appCtx.getSharedPreferences("ListeningHistory", Context.MODE_PRIVATE)
                    .getString("entries", "[]") ?: "[]"
                put("listeningHistory", runCatching { JSONArray(historyRaw) }.getOrElse { JSONArray() })

                val recentRaw = appCtx.getSharedPreferences("RecentItems", Context.MODE_PRIVATE)
                    .getString("items", "[]") ?: "[]"
                put("recentItems", runCatching { JSONArray(recentRaw) }.getOrElse { JSONArray() })

                // 7. Custom EQ Profiles & Browser Bookmarks
                val eqRaw = appCtx.getSharedPreferences("spotui_custom_eq_profiles", Context.MODE_PRIVATE)
                    .getString("custom_eq_slots_json", "[]") ?: "[]"
                put("equalizerProfiles", runCatching { JSONArray(eqRaw) }.getOrElse { JSONArray() })

                val browserRaw = appCtx.getSharedPreferences("spotui_auth_browser_v1", Context.MODE_PRIVATE)
                    .getString("bookmarks_json", "")
                if (!browserRaw.isNullOrBlank()) {
                    put("browserBookmarks", runCatching { JSONArray(browserRaw) }.getOrElse { JSONArray() })
                }

                // 7b. Playlist Sorts & Release Filter State
                val sortsObj = JSONObject()
                appCtx.getSharedPreferences("PlaylistSorts", Context.MODE_PRIVATE).all.forEach { (k, v) ->
                    if (v is String) sortsObj.put(k, v)
                }
                if (sortsObj.length() > 0) put("playlistSorts", sortsObj)

                // 8. Playback State snapshot (song, queue, repeat mode)
                val playbackPrefs = appCtx.getSharedPreferences("PlaybackState", Context.MODE_PRIVATE)
                val playbackObj = JSONObject().apply {
                    playbackPrefs.getString("song", null)?.let { put("song", it) }
                    put("positionMs", playbackPrefs.getLong("positionMs", 0L))
                    playbackPrefs.getString("queue", null)?.let { put("queue", it) }
                    playbackPrefs.getString("repeat_mode", null)?.let { put("repeat_mode", it) }
                }
                put("playbackState", playbackObj)

                // 9. Room Database (SpotUIDatabase + AppDatabase)
                if (includeRoomDatabase) {
                    val roomObj = buildRoomSnapshotJson(appCtx)
                    put("roomDatabase", roomObj)
                }

                // 10. Legacy quick settings + Full Settings Export Bundle
                val settingsObj = JSONObject().apply {
                    put("wifiQuality", getWifiQuality(appCtx).name)
                    put("cellularQuality", getCellularQuality(appCtx).name)
                    put("downloadQuality", getDownloadQuality(appCtx).name)
                    put("wifiLosslessTimeout", getWifiLosslessTimeout(appCtx).name)
                    put("cellularLosslessTimeout", getCellularLosslessTimeout(appCtx).name)
                    put("downloadLosslessTimeout", getDownloadLosslessTimeout(appCtx).name)
                    put("crossfadeMs", getCrossfadeMs(appCtx))
                    put("crossfadeDjMode", isCrossfadeDjMode(appCtx))
                    put("videoFallback", isVideoFallbackEnabled(appCtx))
                    put("autoPlay", isAutoPlayEnabled(appCtx))
                    put("libraryGridView", isLibraryGridView(appCtx))
                    put("updateRepoUrl", getUpdateRepoUrl(appCtx))
                }
                put("settings", settingsObj)

                if (includeSettings) {
                    val activeCats = buildSet {
                        addAll(settingsCategories)
                        if (includeSessionSecrets) add(SettingsExportCategory.SESSION_SECRETS)
                        else remove(SettingsExportCategory.SESSION_SECRETS)
                    }
                    put(
                        "settingsBundle",
                        SettingsExportManager.exportSettingsObject(
                            context = appCtx,
                            categories = activeCats,
                            includeSessionSecrets = includeSessionSecrets,
                            appVersionName = BuildConfig.VERSION_NAME,
                            appBuildNumber = BuildConfig.VERSION_CODE.toLong(),
                        ),
                    )
                }
            }
            put("data", data)
        }
        if (prettyPrint) root.toString(2) else root.toString()
    }

    private suspend fun buildRoomSnapshotJson(context: Context): JSONObject = withContext(Dispatchers.IO) {
        val db = runCatching { SpotUIDatabase.getInstance(context) }.getOrNull()
        val legacyDb = runCatching { AppDatabase.getInstance(context) }.getOrNull()
        JSONObject().apply {
            if (db != null) {
                runCatching {
                    val albums = db.albumDao().getAll()
                    put("albums", JSONArray(roomJson.encodeToString(ListSerializer(AlbumModel.serializer()), albums)))
                }
                runCatching {
                    val artists = db.artistDao().getAll()
                    put("artists", JSONArray(roomJson.encodeToString(ListSerializer(ArtistModel.serializer()), artists)))
                }
                runCatching {
                    val downloads = db.downloadDao().getAll()
                    put("downloads", JSONArray(roomJson.encodeToString(ListSerializer(DownloadModel.serializer()), downloads)))
                }
                runCatching {
                    val lyrics = db.lyricsDao().getAll()
                    put("lyrics", JSONArray(roomJson.encodeToString(ListSerializer(LyricsModel.serializer()), lyrics)))
                }
                runCatching {
                    val playlists = db.playlistDao().getAll()
                    put("playlists", JSONArray(roomJson.encodeToString(ListSerializer(PlaylistModel.serializer()), playlists)))
                }
                runCatching {
                    val history = db.searchHistoryDao().getAll()
                    put("searchHistory", JSONArray(roomJson.encodeToString(ListSerializer(SearchHistoryModel.serializer()), history)))
                }
                runCatching {
                    val tracks = db.trackDao().getAll()
                    put("tracks", JSONArray(roomJson.encodeToString(ListSerializer(TrackModel.serializer()), tracks)))
                }
                runCatching {
                    val users = db.userDao().getAll()
                    put("users", JSONArray(roomJson.encodeToString(ListSerializer(UserModel.serializer()), users)))
                }
                runCatching {
                    val trash = db.trashBinDao().getAll()
                    put("trashBin", encodeTrashBin(trash))
                }
            }
            if (legacyDb != null) {
                runCatching {
                    val legacyTrash = legacyDb.trashBinDao().getAll()
                    if (legacyTrash.isNotEmpty()) {
                        put("legacyTrashBin", encodeTrashBin(legacyTrash))
                    }
                }
            }
        }
    }

    private fun encodeTrashBin(items: List<TrashBinEntity>): JSONArray {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("type", item.type)
                put("addedAtMillis", item.addedAtMillis)
                put("name", item.name)
            })
        }
        return arr
    }

    private fun decodeTrashBin(arr: JSONArray): List<TrashBinEntity> = buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            val type = obj.optString("type")
            if (id.isBlank() || type.isBlank()) continue
            add(
                TrashBinEntity(
                    id = id,
                    type = type,
                    addedAtMillis = obj.optLong("addedAtMillis", System.currentTimeMillis()),
                    name = obj.optString("name", ""),
                ),
            )
        }
    }

    /**
     * Validates if [jsonString] is a genuine Spotui backup file.
     * Returns the root [JSONObject] if valid, or null if invalid.
     */
    fun validateBackupJson(jsonString: String): JSONObject? {
        return runCatching {
            val root = JSONObject(jsonString)
            val app = root.optString("app")
            val type = root.optString("type")
            val version = root.optInt("version", -1)
            if (app == "spotui" && type == "spotui_backup" && version >= 1 && root.has("data")) {
                root
            } else {
                null
            }
        }.getOrNull()
    }

    fun inspectBackupJson(jsonString: String): BackupInspection {
        val root = validateBackupJson(jsonString) ?: return BackupInspection(valid = false)
        val data = root.optJSONObject("data") ?: return BackupInspection(valid = false)
        val roomObj = data.optJSONObject("roomDatabase")
        var roomCount = 0
        if (roomObj != null) {
            val keys = roomObj.keys()
            while (keys.hasNext()) {
                val arr = roomObj.optJSONArray(keys.next())
                if (arr != null) roomCount += arr.length()
            }
        }
        val settingsBundle = data.optJSONObject("settingsBundle")
        val settingsCount = settingsBundle?.optInt("totalKeys", 0)
            ?: data.optJSONObject("settings")?.length()
            ?: 0

        val localLikedCount = data.optJSONObject("localLikedSongs")?.length() ?: 0
        val rawLikedCount = data.optJSONArray("likedSongs")?.length() ?: 0
        return BackupInspection(
            valid = true,
            version = root.optInt("version", 1),
            timestampMs = root.optLong("timestamp", 0L),
            playlistCount = data.optJSONArray("localPlaylists")?.length() ?: 0,
            likedSongsCount = maxOf(rawLikedCount, localLikedCount),
            likedAlbumsCount = data.optJSONArray("likedAlbums")?.length() ?: 0,
            followedArtistsCount = data.optJSONObject("followedArtists")?.length() ?: 0,
            offlineCollectionsCount = data.optJSONObject("offlineCollections")?.length() ?: 0,
            historyCount = data.optJSONArray("listeningHistory")?.length() ?: 0,
            roomRecordCount = roomCount,
            settingsKeyCount = settingsCount,
            localLikedRecordsCount = localLikedCount,
        )
    }

    fun writeBackupToDirectory(context: Context, filename: String, jsonString: String): Boolean {
        val dirUriStr = BackupPref.getDirectoryUri(context) ?: return false
        return runCatching {
            val treeUri = Uri.parse(dirUriStr)
            val dir = DocumentFile.fromTreeUri(context, treeUri) ?: return false
            if (!dir.canWrite()) {
                Log.w(TAG, "Cannot write to directory: $dirUriStr")
                return false
            }

            var file = dir.findFile(filename)
            if (file == null) {
                file = dir.createFile("application/json", filename)
            }
            if (file == null) return false

            context.contentResolver.openOutputStream(file.uri, "wt")?.use { os ->
                os.write(jsonString.toByteArray(Charsets.UTF_8))
                os.flush()
            }
            true
        }.getOrElse {
            Log.e(TAG, "Failed writing backup to directory", it)
            false
        }
    }

    suspend fun exportFullBackupToUri(
        context: Context,
        uri: Uri,
        includeSettings: Boolean = true,
        includeRoomDatabase: Boolean = true,
        includeSessionSecrets: Boolean = false,
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        runCatching {
            val json = createFullBackupJson(
                context = context,
                includeSettings = includeSettings,
                includeRoomDatabase = includeRoomDatabase,
                includeSessionSecrets = includeSessionSecrets,
            )
            context.contentResolver.openOutputStream(uri, "wt")?.use { os ->
                os.write(json.toByteArray(Charsets.UTF_8))
                os.flush()
            } ?: return@withContext false to "Could not open backup output stream"
            val summary = inspectBackupJson(json)
            true to "Exported v${summary.version} full backup (${summary.playlistCount} playlists, ${summary.likedSongsCount} liked tracks, ${summary.roomRecordCount} DB records, ${summary.settingsKeyCount} settings)"
        }.getOrElse { e ->
            Log.e(TAG, "Failed exporting backup to URI", e)
            false to "Failed to export backup: ${e.message ?: "I/O error"}"
        }
    }

    suspend fun performAutoBackupIfDue(
        context: Context,
        force: Boolean = false,
        minIntervalMs: Long = AUTO_BACKUP_INTERVAL_MS,
    ): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        if (!BackupPref.isAutoBackupEnabled(appCtx)) return@withContext false
        if (BackupPref.getDirectoryUri(appCtx).isNullOrBlank()) return@withContext false
        val now = System.currentTimeMillis()
        val lastMs = BackupPref.getLastAutoBackupMs(appCtx)
        if (!force && lastMs > 0L && (now - lastMs) < minIntervalMs) {
            return@withContext false
        }
        if (!autoBackupInFlight.compareAndSet(false, true)) {
            return@withContext false
        }
        try {
            val success = performAutoBackup(appCtx)
            if (success) {
                BackupPref.setLastAutoBackupMs(appCtx, System.currentTimeMillis())
            }
            success
        } finally {
            autoBackupInFlight.set(false)
        }
    }

    suspend fun performAutoBackup(context: Context): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        if (!BackupPref.isAutoBackupEnabled(appCtx)) return@withContext false
        BackupPref.getDirectoryUri(appCtx) ?: return@withContext false
        val json = createFullBackupJson(appCtx, prettyPrint = false)
        val success = writeBackupToDirectory(appCtx, AUTO_BACKUP_FILENAME, json)
        if (success) {
            BackupPref.setLastAutoBackupMs(appCtx, System.currentTimeMillis())
            Log.d(TAG, "Auto-backup v$CURRENT_BACKUP_VERSION performed successfully")
        }
        success
    }

    suspend fun performManualBackup(context: Context): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val dirUriStr = BackupPref.getDirectoryUri(context)
        if (dirUriStr.isNullOrBlank()) {
            return@withContext Pair(false, "Please select a backup folder first")
        }
        val timestampStr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val filename = "spotui_backup_$timestampStr.json"
        val json = createFullBackupJson(context)

        val successManual = writeBackupToDirectory(context, filename, json)
        performAutoBackup(context)

        if (successManual) {
            val folderName = getFolderDisplayName(context, dirUriStr)
            Pair(true, "Full v$CURRENT_BACKUP_VERSION backup saved as $filename in $folderName")
        } else {
            Pair(false, "Failed to write backup file to selected directory")
        }
    }

    suspend fun restoreFromFileUri(context: Context, fileUri: Uri): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val jsonString = runCatching {
            context.contentResolver.openInputStream(fileUri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            }
        }.getOrNull()

        if (jsonString.isNullOrBlank()) {
            return@withContext Pair(false, "Could not read selected file")
        }
        restoreFromJson(context, jsonString)
    }

    suspend fun restoreFromJson(context: Context, jsonString: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val root = validateBackupJson(jsonString)
            ?: return@withContext Pair(false, "Invalid backup file: Not a valid Spotui backup")

        runCatching {
            val data = root.getJSONObject("data")
            var restoredPlaylists = 0
            var restoredLiked = 0
            var restoredRoomRecords = 0
            var restoredSettingsKeys = 0

            // 1. Restore Local Playlists
            if (data.has("localPlaylists")) {
                val arr = data.getJSONArray("localPlaylists")
                for (i in 0 until arr.length()) {
                    val plObj = arr.getJSONObject(i)
                    val songsArr = plObj.getJSONArray("songs")
                    val songs = mutableListOf<SongsModel>()
                    for (j in 0 until songsArr.length()) {
                        val s = songsArr.getJSONObject(j)
                        val mediaType = s.optString("mediaType", "track").ifBlank { "track" }
                        val isVideo = s.optBoolean("isVideo", mediaType.equals("video", ignoreCase = true))
                        songs.add(SongsModel(
                            id = s.getInt("id"),
                            title = s.getString("title"),
                            album = s.optString("album"),
                            singer = s.getString("singer"),
                            coverUri = s.optString("coverUri"),
                            url = s.getString("url"),
                            spotifyTrackId = s.optString("spotifyTrackId"),
                            explicit = s.optBoolean("explicit", false),
                            durationMs = s.optInt("durationMs", 0),
                            artistIds = s.optString("artistIds", ""),
                            mediaType = if (isVideo) "video" else mediaType,
                            isVideo = isVideo,
                        ))
                    }
                    val pl = LocalPlaylist(
                        id = plObj.getString("id"),
                        name = plObj.getString("name"),
                        coverUri = plObj.optString("coverUri"),
                        songs = songs,
                        createdAt = plObj.optLong("createdAt", System.currentTimeMillis())
                    )
                    LocalPlaylistPref.savePlaylist(appCtx, pl)
                    restoredPlaylists++
                }
            }

            // 2. Restore Liked Songs + LocalLikedSongsStore full objects
            if (data.has("likedSongs")) {
                val arr = data.getJSONArray("likedSongs")
                for (i in 0 until arr.length()) {
                    val idStr = arr.optString(i).takeIf { it.isNotBlank() } ?: arr.optInt(i, -1).takeIf { it >= 0 }?.toString()
                    if (!idStr.isNullOrBlank()) {
                        addLikedSongId(appCtx, idStr)
                        restoredLiked++
                    }
                }
            }
            data.optJSONObject("localLikedSongs")?.let { localLikedObj ->
                val editor = appCtx.getSharedPreferences("LocalLikedSongs", Context.MODE_PRIVATE).edit()
                val legacyEditor = appCtx.getSharedPreferences("LikedSongs", Context.MODE_PRIVATE).edit()
                val keys = localLikedObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val payload = localLikedObj.optString(k)
                    if (k.isNotBlank() && payload.isNotBlank()) {
                        editor.putString(k, payload)
                        legacyEditor.putString(k, k)
                        restoredLiked++
                    }
                }
                editor.apply()
                legacyEditor.apply()
                com.music.spotui.data.preferences.LocalLikedSongsStore.bumpRevision()
            }

            // 3. Restore Liked Albums
            if (data.has("likedAlbums")) {
                val arr = data.getJSONArray("likedAlbums")
                for (i in 0 until arr.length()) {
                    val idStr = arr.optString(i).takeIf { it.isNotBlank() } ?: arr.optInt(i, -1).takeIf { it >= 0 }?.toString()
                    if (!idStr.isNullOrBlank()) {
                        addLikedAlbumId(appCtx, idStr)
                    }
                }
            }

            // 4. Restore Followed Artists
            data.optJSONObject("followedArtists")?.let { followedObj ->
                val keys = followedObj.keys()
                while (keys.hasNext()) {
                    val artistId = keys.next()
                    val artistName = followedObj.optString(artistId)
                    if (artistId.isNotBlank() && artistName.isNotBlank()) {
                        addFollowedArtist(appCtx, artistId, artistName)
                    }
                }
            }

            // 5. Restore Offline Collections
            data.optJSONObject("offlineCollections")?.let { offlineObj ->
                val editor = appCtx.getSharedPreferences("OfflineCollections", Context.MODE_PRIVATE).edit()
                val keys = offlineObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = offlineObj.optString(key)
                    if (key.isNotBlank() && value.isNotBlank()) {
                        editor.putString(key, value)
                    }
                }
                editor.apply()
            }

            // 6. Restore Listening History & Recent Items
            data.optJSONArray("listeningHistory")?.let { histArr ->
                appCtx.getSharedPreferences("ListeningHistory", Context.MODE_PRIVATE)
                    .edit().putString("entries", histArr.toString()).apply()
            }
            data.optJSONArray("recentItems")?.let { recentArr ->
                appCtx.getSharedPreferences("RecentItems", Context.MODE_PRIVATE)
                    .edit().putString("items", recentArr.toString()).apply()
            }

            // 7. Restore Custom EQ & Browser Bookmarks
            data.optJSONArray("equalizerProfiles")?.let { eqArr ->
                appCtx.getSharedPreferences("spotui_custom_eq_profiles", Context.MODE_PRIVATE)
                    .edit().putString("custom_eq_slots_json", eqArr.toString()).apply()
            }
            data.optJSONArray("browserBookmarks")?.let { bmArr ->
                appCtx.getSharedPreferences("spotui_auth_browser_v1", Context.MODE_PRIVATE)
                    .edit().putString("bookmarks_json", bmArr.toString()).apply()
            }
            data.optJSONObject("playlistSorts")?.let { sortsObj ->
                val editor = appCtx.getSharedPreferences("PlaylistSorts", Context.MODE_PRIVATE).edit()
                val keys = sortsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = sortsObj.optString(k)
                    if (k.isNotBlank() && v.isNotBlank()) editor.putString(k, v)
                }
                editor.apply()
            }

            // 8. Restore PlaybackState
            data.optJSONObject("playbackState")?.let { pb ->
                val editor = appCtx.getSharedPreferences("PlaybackState", Context.MODE_PRIVATE).edit()
                if (pb.has("song")) editor.putString("song", pb.optString("song"))
                if (pb.has("positionMs")) editor.putLong("positionMs", pb.optLong("positionMs", 0L))
                if (pb.has("queue")) editor.putString("queue", pb.optString("queue"))
                if (pb.has("repeat_mode")) editor.putString("repeat_mode", pb.optString("repeat_mode"))
                editor.apply()
            }

            // 9. Restore Room Database
            data.optJSONObject("roomDatabase")?.let { roomObj ->
                restoredRoomRecords = restoreRoomSnapshotJson(appCtx, roomObj)
            }

            // 10. Restore Legacy + Full Settings Bundle
            if (data.has("settings")) {
                val s = data.getJSONObject("settings")
                if (s.has("wifiQuality")) runCatching { setWifiQuality(appCtx, StreamQuality.valueOf(s.getString("wifiQuality"))) }
                if (s.has("cellularQuality")) runCatching { setCellularQuality(appCtx, StreamQuality.valueOf(s.getString("cellularQuality"))) }
                if (s.has("downloadQuality")) runCatching { setDownloadQuality(appCtx, StreamQuality.valueOf(s.getString("downloadQuality"))) }
                if (s.has("wifiLosslessTimeout")) runCatching { setWifiLosslessTimeout(appCtx, LosslessTimeout.valueOf(s.getString("wifiLosslessTimeout"))) }
                if (s.has("cellularLosslessTimeout")) runCatching { setCellularLosslessTimeout(appCtx, LosslessTimeout.valueOf(s.getString("cellularLosslessTimeout"))) }
                if (s.has("downloadLosslessTimeout")) runCatching { setDownloadLosslessTimeout(appCtx, LosslessTimeout.valueOf(s.getString("downloadLosslessTimeout"))) }
                if (s.has("crossfadeMs")) setCrossfadeMs(appCtx, s.getInt("crossfadeMs"))
                if (s.has("crossfadeDjMode")) setCrossfadeDjMode(appCtx, s.getBoolean("crossfadeDjMode"))
                if (s.has("videoFallback")) setVideoFallbackEnabled(appCtx, s.getBoolean("videoFallback"))
                if (s.has("autoPlay")) setAutoPlayEnabled(appCtx, s.getBoolean("autoPlay"))
                if (s.has("libraryGridView")) setLibraryGridView(appCtx, s.getBoolean("libraryGridView"))
                if (s.has("updateRepoUrl")) setUpdateRepoUrl(appCtx, s.getString("updateRepoUrl"))
            }

            data.optJSONObject("settingsBundle")?.let { bundle ->
                val result = SettingsExportManager.importSettingsObject(
                    context = appCtx,
                    settingsObj = bundle,
                    selectedCategories = SettingsExportCategory.entries.toSet(),
                    clearStoreBeforeRestore = false,
                )
                restoredSettingsKeys = result.keysApplied
            } ?: run {
                SettingsExportManager.reloadAllInMemoryStores(appCtx)
            }

            Api.HomeCache.clear()
            Pair(
                true,
                "Restored $restoredPlaylists playlist(s), $restoredLiked liked track(s), $restoredRoomRecords DB record(s), and $restoredSettingsKeys setting(s)!",
            )
        }.getOrElse { e ->
            Log.e(TAG, "Error restoring backup", e)
            Pair(false, "Failed to restore backup: ${e.message}")
        }
    }

    private suspend fun restoreRoomSnapshotJson(context: Context, roomObj: JSONObject): Int {
        var count = 0
        val db = runCatching { SpotUIDatabase.getInstance(context) }.getOrNull()
        val legacyDb = runCatching { AppDatabase.getInstance(context) }.getOrNull()
        if (db != null) {
            roomObj.optJSONArray("albums")?.let { arr ->
                runCatching {
                    val items = roomJson.decodeFromString(ListSerializer(AlbumModel.serializer()), arr.toString())
                    if (items.isNotEmpty()) {
                        db.albumDao().upsertAll(items)
                        count += items.size
                    }
                }
            }
            roomObj.optJSONArray("artists")?.let { arr ->
                runCatching {
                    val items = roomJson.decodeFromString(ListSerializer(ArtistModel.serializer()), arr.toString())
                    if (items.isNotEmpty()) {
                        db.artistDao().upsertAll(items)
                        count += items.size
                    }
                }
            }
            roomObj.optJSONArray("downloads")?.let { arr ->
                runCatching {
                    val items = roomJson.decodeFromString(ListSerializer(DownloadModel.serializer()), arr.toString())
                    if (items.isNotEmpty()) {
                        db.downloadDao().upsertAll(items)
                        count += items.size
                    }
                }
            }
            roomObj.optJSONArray("lyrics")?.let { arr ->
                runCatching {
                    val items = roomJson.decodeFromString(ListSerializer(LyricsModel.serializer()), arr.toString())
                    if (items.isNotEmpty()) {
                        db.lyricsDao().upsertAll(items)
                        count += items.size
                    }
                }
            }
            roomObj.optJSONArray("playlists")?.let { arr ->
                runCatching {
                    val items = roomJson.decodeFromString(ListSerializer(PlaylistModel.serializer()), arr.toString())
                    if (items.isNotEmpty()) {
                        db.playlistDao().upsertAll(items)
                        count += items.size
                    }
                }
            }
            roomObj.optJSONArray("searchHistory")?.let { arr ->
                runCatching {
                    val items = roomJson.decodeFromString(ListSerializer(SearchHistoryModel.serializer()), arr.toString())
                    if (items.isNotEmpty()) {
                        db.searchHistoryDao().upsertAll(items)
                        count += items.size
                    }
                }
            }
            roomObj.optJSONArray("tracks")?.let { arr ->
                runCatching {
                    val items = roomJson.decodeFromString(ListSerializer(TrackModel.serializer()), arr.toString())
                    if (items.isNotEmpty()) {
                        db.trackDao().upsertAll(items)
                        count += items.size
                    }
                }
            }
            roomObj.optJSONArray("users")?.let { arr ->
                runCatching {
                    val items = roomJson.decodeFromString(ListSerializer(UserModel.serializer()), arr.toString())
                    if (items.isNotEmpty()) {
                        db.userDao().upsertAll(items)
                        count += items.size
                    }
                }
            }
            roomObj.optJSONArray("trashBin")?.let { arr ->
                runCatching {
                    val items = decodeTrashBin(arr)
                    if (items.isNotEmpty()) {
                        db.trashBinDao().insertAll(items)
                        count += items.size
                    }
                }
            }
        }
        if (legacyDb != null) {
            roomObj.optJSONArray("legacyTrashBin")?.let { arr ->
                runCatching {
                    val items = decodeTrashBin(arr)
                    if (items.isNotEmpty()) {
                        legacyDb.trashBinDao().insertAll(items)
                        count += items.size
                    }
                }
            }
        }
        return count
    }

    fun getFolderDisplayName(context: Context, dirUriStr: String?): String {
        if (dirUriStr.isNullOrBlank()) return "Not configured"
        return runCatching {
            val uri = Uri.parse(dirUriStr)
            val doc = DocumentFile.fromTreeUri(context, uri)
            doc?.name ?: uri.lastPathSegment ?: "Selected Folder"
        }.getOrDefault("Selected Folder")
    }
}
