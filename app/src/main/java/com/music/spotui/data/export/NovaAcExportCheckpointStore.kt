package com.music.spotui.data.export

import android.content.Context
import android.util.Base64
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.util.AppDiagnostics
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import java.util.UUID

/**
 * Atomic, crash-resilient checkpoint store for active `.novaac` archive exports.
 *
 * Persists collection metadata, track coverage, Keystore-wrapped ephemeral session keys
 * (never plaintext passphrases), completed verified batch segments, and staged archive
 * state so any unexpected crash, OOM, or OS background kill restores exact progress and
 * continues seamlessly on restart.
 */
object NovaAcExportCheckpointStore {

    private const val CHECKPOINT_DIR = "novaac_checkpoints"
    private const val CHECKPOINT_FILE = "active_checkpoint.json"
    private const val CHECKPOINT_TEMP_FILE = "active_checkpoint.json.tmp"
    private const val STAGING_DIRECTORY = "novaac_staging"
    const val DEFAULT_MAX_RESUME_ATTEMPTS = 3

    enum class Phase {
        IN_PROGRESS,
        STAGED_COMPLETE,
        AWAITING_DESTINATION,
        AWAITING_PASSPHRASE,
    }

    data class CompletedSegment(
        val index: Int,
        val startTrackZeroIdx: Int,
        val endTrackExclusive: Int,
        val filePath: String,
        val archiveBytes: Long,
        val sha256: String,
        val sourceBytes: Long,
        val includedAudioCount: Int,
        val skippedAudioCount: Int,
    )

    data class ActiveCheckpoint(
        val schemaVersion: Int = 1,
        val jobId: String,
        val recoveryId: String,
        val processSessionId: String,
        val collectionName: String,
        val sourceType: String,
        val fileName: String,
        val destinationUri: String,
        val mode: NovaAcExportManager.AudioPayloadMode,
        val securityMode: NovaAcExportManager.ArchiveSecurityMode,
        val createdAt: String,
        val startedAtMillis: Long,
        val updatedAtMillis: Long,
        val estimatedArchiveBytes: Long,
        val songs: List<SongsModel>,
        val coverage: List<NovaAcExportManager.LocalAudioCoverage>,
        val segmentWrappedKeyB64: String,
        val segmentWrapIvB64: String,
        val finalWrappedDekB64: String = "",
        val finalWrappedDekIvB64: String = "",
        val kdfSaltBase64: String = "",
        val kdfIterations: Int = 0,
        val phase: Phase = Phase.IN_PROGRESS,
        val completedTrackCount: Int = 0,
        val totalTrackCount: Int = songs.size,
        val currentTrackTitle: String = "",
        val sourceBytesProcessed: Long = 0L,
        val sourceBytesPlanned: Long = coverage.sumOf { it.bytes },
        val archiveBytesWritten: Long = 0L,
        val includedAudioTrackCount: Int = 0,
        val skippedAudioTrackCount: Int = 0,
        val segments: List<CompletedSegment> = emptyList(),
        val stagedArchivePath: String = "",
        val stagedArchiveBytes: Long = 0L,
        val stagedArchiveSha256: String = "",
        val crashedFlag: Boolean = false,
        val crashReason: String = "",
        val resumeAttempts: Int = 0,
        val maxResumeAttempts: Int = DEFAULT_MAX_RESUME_ATTEMPTS,
    ) {
        fun toArchivePlan(overridePassphrase: String? = null): NovaAcExportManager.FullAudioArchivePlan =
            NovaAcExportManager.FullAudioArchivePlan(
                collectionName = collectionName,
                sourceType = sourceType,
                songs = songs,
                mode = mode,
                securityMode = securityMode,
                browserPassphrase = overridePassphrase,
                coverage = coverage,
                estimatedArchiveBytes = estimatedArchiveBytes,
                fileName = fileName,
            )
    }

    val currentProcessSessionId: String = UUID.randomUUID().toString()

    private val lock = Any()

    private fun checkpointDir(context: Context): File =
        File(context.applicationContext.filesDir, CHECKPOINT_DIR).apply { mkdirs() }

    private fun checkpointFile(context: Context): File =
        File(checkpointDir(context), CHECKPOINT_FILE)

    private fun checkpointTempFile(context: Context): File =
        File(checkpointDir(context), CHECKPOINT_TEMP_FILE)

    fun segmentStagingDir(context: Context, jobId: String): File {
        val base = context.applicationContext.getExternalFilesDir(STAGING_DIRECTORY)
            ?: File(context.applicationContext.filesDir, STAGING_DIRECTORY)
        val safeId = jobId.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "default" }
        return File(base, "ckpt_$safeId").apply { mkdirs() }
    }

    fun hasActiveCheckpoint(context: Context): Boolean {
        val f = checkpointFile(context)
        return f.isFile && f.length() > 0L
    }

    fun isProtectedPath(context: Context, file: File): Boolean {
        val cp = loadActiveCheckpoint(context) ?: return false
        val path = file.absolutePath
        if (path == checkpointFile(context).absolutePath || path == checkpointTempFile(context).absolutePath) {
            return true
        }
        if (cp.stagedArchivePath.isNotBlank() && path == cp.stagedArchivePath) {
            return true
        }
        val segDir = segmentStagingDir(context, cp.jobId).absolutePath
        if (path.startsWith(segDir)) {
            return true
        }
        return false
    }

    fun createInitialCheckpoint(
        context: Context,
        jobId: String,
        recoveryId: String,
        destinationUri: String,
        plan: NovaAcExportManager.FullAudioArchivePlan,
        createdAt: String,
        startedAtMillis: Long,
        envelopeWrapper: ArchiveKeyProvider.EnvelopeWrapper = ArchiveKeyProvider.defaultEnvelopeWrapper(),
    ): ActiveCheckpoint {
        val rng = SecureRandom()
        val rawSegKey = ByteArray(32).also(rng::nextBytes)
        val (segWrapped, segIv) = try {
            envelopeWrapper.wrap(rawSegKey)
        } finally {
            Arrays.fill(rawSegKey, 0.toByte())
        }

        var finalWrappedDekB64 = ""
        var finalWrappedDekIvB64 = ""
        var kdfSaltB64 = ""
        var kdfIterations = 0

        if (plan.securityMode == NovaAcExportManager.ArchiveSecurityMode.WEB_PASSPHRASE) {
            val pass = plan.browserPassphrase.orEmpty()
            require(pass.isNotBlank()) { "Enter a passphrase for a browser-compatible archive." }
            ArchiveKeyProvider.createEncryptionKey(
                securityMode = NovaAcExportManager.ArchiveSecurityMode.WEB_PASSPHRASE,
                browserPassphrase = pass,
                legacyKeystoreDirect = false,
                envelopeWrapper = envelopeWrapper,
            ).use { webKey ->
                val mat = webKey as ArchiveKeyProvider.InMemoryArchiveKeyMaterial
                kdfSaltB64 = mat.kdfSaltBase64
                kdfIterations = mat.kdfIterations
                val rawDek = mat.exportRawKeyCopy()
                try {
                    val (w, iv) = envelopeWrapper.wrap(rawDek)
                    finalWrappedDekB64 = w
                    finalWrappedDekIvB64 = iv
                } finally {
                    Arrays.fill(rawDek, 0.toByte())
                }
            }
        }

        val initialSkipped = if (plan.mode == NovaAcExportManager.AudioPayloadMode.INCLUDE_AVAILABLE_LOCAL_AUDIO) {
            plan.missingTrackCount
        } else 0

        return ActiveCheckpoint(
            jobId = jobId,
            recoveryId = recoveryId,
            processSessionId = currentProcessSessionId,
            collectionName = plan.collectionName,
            sourceType = plan.sourceType,
            fileName = plan.fileName,
            destinationUri = destinationUri,
            mode = plan.mode,
            securityMode = plan.securityMode,
            createdAt = createdAt,
            startedAtMillis = startedAtMillis,
            updatedAtMillis = startedAtMillis,
            estimatedArchiveBytes = plan.estimatedArchiveBytes,
            songs = plan.songs,
            coverage = plan.coverage,
            segmentWrappedKeyB64 = segWrapped,
            segmentWrapIvB64 = segIv,
            finalWrappedDekB64 = finalWrappedDekB64,
            finalWrappedDekIvB64 = finalWrappedDekIvB64,
            kdfSaltBase64 = kdfSaltB64,
            kdfIterations = kdfIterations,
            phase = Phase.IN_PROGRESS,
            completedTrackCount = 0,
            totalTrackCount = plan.songs.size,
            sourceBytesProcessed = 0L,
            sourceBytesPlanned = plan.localAudioBytes,
            archiveBytesWritten = 0L,
            includedAudioTrackCount = 0,
            skippedAudioTrackCount = initialSkipped,
        ).also { saveCheckpoint(context, it) }
    }

    fun unwrapSegmentKey(
        checkpoint: ActiveCheckpoint,
        envelopeWrapper: ArchiveKeyProvider.EnvelopeWrapper = ArchiveKeyProvider.defaultEnvelopeWrapper(),
    ): ArchiveKeyProvider.InMemoryArchiveKeyMaterial {
        val raw = envelopeWrapper.unwrap(checkpoint.segmentWrappedKeyB64, checkpoint.segmentWrapIvB64)
        return ArchiveKeyProvider.InMemoryArchiveKeyMaterial(
            rawDek = raw,
            keyWrap = ArchiveKeyProvider.WRAP_KEYSTORE_ENVELOPE_V1,
            wrappedKeyBase64 = checkpoint.segmentWrappedKeyB64,
            wrapIvBase64 = checkpoint.segmentWrapIvB64,
            kdfSaltBase64 = "",
            kdfIterations = 0,
            securityMode = NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE.name,
        )
    }

    fun resolveFinalArchiveKey(
        checkpoint: ActiveCheckpoint,
        overridePassphrase: String? = null,
        legacyKeystoreDirect: Boolean = false,
        envelopeWrapper: ArchiveKeyProvider.EnvelopeWrapper = ArchiveKeyProvider.defaultEnvelopeWrapper(),
    ): ArchiveKeyProvider.KeyMaterial {
        if (checkpoint.securityMode == NovaAcExportManager.ArchiveSecurityMode.WEB_PASSPHRASE) {
            if (!overridePassphrase.isNullOrBlank()) {
                val salt = Base64.decode(checkpoint.kdfSaltBase64, Base64.DEFAULT)
                val iters = checkpoint.kdfIterations.coerceIn(100_000, 500_000)
                val dek = ArchiveKeyProvider.derivePassphraseRawKey(overridePassphrase, salt, iters)
                return ArchiveKeyProvider.InMemoryArchiveKeyMaterial(
                    rawDek = dek,
                    keyWrap = ArchiveKeyProvider.WRAP_WEB_PASSPHRASE,
                    wrappedKeyBase64 = "",
                    wrapIvBase64 = "",
                    kdfSaltBase64 = checkpoint.kdfSaltBase64,
                    kdfIterations = iters,
                    securityMode = NovaAcExportManager.ArchiveSecurityMode.WEB_PASSPHRASE.name,
                )
            }
            if (checkpoint.finalWrappedDekB64.isNotBlank() && checkpoint.finalWrappedDekIvB64.isNotBlank()) {
                val dek = envelopeWrapper.unwrap(checkpoint.finalWrappedDekB64, checkpoint.finalWrappedDekIvB64)
                return ArchiveKeyProvider.InMemoryArchiveKeyMaterial(
                    rawDek = dek,
                    keyWrap = ArchiveKeyProvider.WRAP_WEB_PASSPHRASE,
                    wrappedKeyBase64 = "",
                    wrapIvBase64 = "",
                    kdfSaltBase64 = checkpoint.kdfSaltBase64,
                    kdfIterations = checkpoint.kdfIterations,
                    securityMode = NovaAcExportManager.ArchiveSecurityMode.WEB_PASSPHRASE.name,
                )
            }
            error("WEB_PASSPHRASE resume requires either a wrapped session key or user passphrase")
        }
        return ArchiveKeyProvider.createEncryptionKey(
            securityMode = NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE,
            browserPassphrase = null,
            legacyKeystoreDirect = legacyKeystoreDirect,
            envelopeWrapper = envelopeWrapper,
        )
    }

    fun saveCheckpoint(context: Context, checkpoint: ActiveCheckpoint) {
        synchronized(lock) {
            writeJsonAtomic(context, checkpoint.copy(updatedAtMillis = System.currentTimeMillis()))
        }
    }

    fun loadActiveCheckpoint(context: Context): ActiveCheckpoint? {
        synchronized(lock) {
            val file = checkpointFile(context)
            if (!file.isFile || file.length() <= 0L) return null
            return runCatching {
                val jsonStr = FileInputStream(file).bufferedReader(Charsets.UTF_8).use { it.readText() }
                fromJson(JSONObject(jsonStr))
            }.onFailure { err ->
                AppDiagnostics.warning("NovaAcCheckpoint", "Failed loading active checkpoint: ${err.message}")
            }.getOrNull()
        }
    }

    /**
     * Validates each saved batch segment in contiguous order, pruning any trailing missing/corrupt
     * segments and returning an exact consistent checkpoint state.
     */
    fun validateAndNormalize(context: Context, checkpoint: ActiveCheckpoint): ActiveCheckpoint {
        if (checkpoint.phase == Phase.STAGED_COMPLETE || checkpoint.phase == Phase.AWAITING_DESTINATION) {
            val staged = checkpoint.stagedArchivePath.takeIf { it.isNotBlank() }?.let(::File)
            if (staged != null && staged.isFile && staged.length() == checkpoint.stagedArchiveBytes &&
                checkpoint.stagedArchiveBytes > 0L &&
                sha256File(staged).equals(checkpoint.stagedArchiveSha256, ignoreCase = true)
            ) {
                return checkpoint
            }
            // Staged archive vanished/corrupt; fall back to intact segments if present.
        }

        val validSegments = mutableListOf<CompletedSegment>()
        var completedTracks = 0
        var sourceProcessed = 0L
        var archiveWritten = 0L
        var includedAudio = 0
        var skippedAudio = if (checkpoint.mode == NovaAcExportManager.AudioPayloadMode.INCLUDE_AVAILABLE_LOCAL_AUDIO) {
            checkpoint.coverage.count { !it.available }
        } else 0

        val sorted = checkpoint.segments.sortedBy { it.index }
        for ((expectedIdx, seg) in sorted.withIndex()) {
            if (seg.index != expectedIdx || seg.startTrackZeroIdx != completedTracks) break
            val segFile = File(seg.filePath)
            if (!segFile.isFile || segFile.length() != seg.archiveBytes || seg.archiveBytes <= 0L) break
            val digest = runCatching { sha256File(segFile) }.getOrNull().orEmpty()
            if (!digest.equals(seg.sha256, ignoreCase = true)) break

            validSegments += seg
            completedTracks = seg.endTrackExclusive.coerceIn(0, checkpoint.totalTrackCount)
            sourceProcessed += seg.sourceBytes.coerceAtLeast(0L)
            archiveWritten += seg.archiveBytes.coerceAtLeast(0L)
            includedAudio += seg.includedAudioCount.coerceAtLeast(0)
            skippedAudio += seg.skippedAudioCount.coerceAtLeast(0)
        }

        // Remove any orphaned un-committed segment/temp files above validSegments
        val validPaths = validSegments.map { it.filePath }.toHashSet()
        runCatching {
            segmentStagingDir(context, checkpoint.jobId).listFiles()?.forEach { f ->
                if (f.isFile && f.absolutePath !in validPaths) {
                    f.delete()
                }
            }
        }

        val lastTitle = if (completedTracks > 0 && completedTracks <= checkpoint.songs.size) {
            checkpoint.songs[completedTracks - 1].title
        } else ""

        return checkpoint.copy(
            phase = Phase.IN_PROGRESS,
            segments = validSegments,
            completedTrackCount = completedTracks,
            currentTrackTitle = lastTitle,
            sourceBytesProcessed = sourceProcessed,
            archiveBytesWritten = archiveWritten,
            includedAudioTrackCount = includedAudio,
            skippedAudioTrackCount = skippedAudio,
            stagedArchivePath = "",
            stagedArchiveBytes = 0L,
            stagedArchiveSha256 = "",
        )
    }

    /**
     * Synchronously flags an active checkpoint as crashed from [com.music.spotui.util.CrashHandler].
     * Uses minimal I/O and never acquires unrelated locks.
     */
    fun markCrashedSync(context: Context, reason: String) {
        synchronized(lock) {
            val file = checkpointFile(context)
            if (!file.isFile || file.length() <= 0L) return
            runCatching {
                val jsonStr = FileInputStream(file).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val existing = fromJson(JSONObject(jsonStr))
                val updated = existing.copy(
                    crashedFlag = true,
                    crashReason = reason.take(240),
                    updatedAtMillis = System.currentTimeMillis(),
                )
                writeJsonAtomic(context, updated)
            }
        }
    }

    fun clearCheckpoint(context: Context, deleteSegments: Boolean = true) {
        synchronized(lock) {
            val existing = runCatching {
                val f = checkpointFile(context)
                if (f.isFile && f.length() > 0L) {
                    fromJson(JSONObject(FileInputStream(f).bufferedReader(Charsets.UTF_8).use { it.readText() }))
                } else null
            }.getOrNull()
            if (deleteSegments && existing != null) {
                runCatching { segmentStagingDir(context, existing.jobId).deleteRecursively() }
            }
            runCatching { checkpointTempFile(context).delete() }
            runCatching { checkpointFile(context).delete() }
        }
    }

    private fun writeJsonAtomic(context: Context, checkpoint: ActiveCheckpoint) {
        val json = toJson(checkpoint).toString()
        val tmp = checkpointTempFile(context)
        val target = checkpointFile(context)
        tmp.parentFile?.mkdirs()
        FileOutputStream(tmp, false).use { fos ->
            fos.write(json.toByteArray(Charsets.UTF_8))
            fos.flush()
            runCatching { fos.fd.sync() }
        }
        if (target.exists() && !target.delete()) {
            // Fall through; renameTo on POSIX still replaces in most cases.
        }
        if (!tmp.renameTo(target)) {
            FileOutputStream(target, false).use { fos ->
                fos.write(json.toByteArray(Charsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            tmp.delete()
        }
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(128 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun toJson(cp: ActiveCheckpoint): JSONObject = JSONObject().apply {
        put("schemaVersion", cp.schemaVersion)
        put("jobId", cp.jobId)
        put("recoveryId", cp.recoveryId)
        put("processSessionId", cp.processSessionId)
        put("collectionName", cp.collectionName)
        put("sourceType", cp.sourceType)
        put("fileName", cp.fileName)
        put("destinationUri", cp.destinationUri)
        put("mode", cp.mode.name)
        put("securityMode", cp.securityMode.name)
        put("createdAt", cp.createdAt)
        put("startedAtMillis", cp.startedAtMillis)
        put("updatedAtMillis", cp.updatedAtMillis)
        put("estimatedArchiveBytes", cp.estimatedArchiveBytes)
        put("segmentWrappedKeyB64", cp.segmentWrappedKeyB64)
        put("segmentWrapIvB64", cp.segmentWrapIvB64)
        put("finalWrappedDekB64", cp.finalWrappedDekB64)
        put("finalWrappedDekIvB64", cp.finalWrappedDekIvB64)
        put("kdfSaltBase64", cp.kdfSaltBase64)
        put("kdfIterations", cp.kdfIterations)
        put("phase", cp.phase.name)
        put("completedTrackCount", cp.completedTrackCount)
        put("totalTrackCount", cp.totalTrackCount)
        put("currentTrackTitle", cp.currentTrackTitle)
        put("sourceBytesProcessed", cp.sourceBytesProcessed)
        put("sourceBytesPlanned", cp.sourceBytesPlanned)
        put("archiveBytesWritten", cp.archiveBytesWritten)
        put("includedAudioTrackCount", cp.includedAudioTrackCount)
        put("skippedAudioTrackCount", cp.skippedAudioTrackCount)
        put("stagedArchivePath", cp.stagedArchivePath)
        put("stagedArchiveBytes", cp.stagedArchiveBytes)
        put("stagedArchiveSha256", cp.stagedArchiveSha256)
        put("crashedFlag", cp.crashedFlag)
        put("crashReason", cp.crashReason)
        put("resumeAttempts", cp.resumeAttempts)
        put("maxResumeAttempts", cp.maxResumeAttempts)

        put(
            "songs",
            JSONArray().apply {
                cp.songs.forEach { song ->
                    put(
                        JSONObject().apply {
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
                        },
                    )
                }
            },
        )
        put(
            "coverage",
            JSONArray().apply {
                cp.coverage.forEach { cov ->
                    put(
                        JSONObject().apply {
                            put("songId", cov.songId)
                            put("title", cov.title)
                            put("available", cov.available)
                            put("bytes", cov.bytes)
                            put("path", cov.path ?: JSONObject.NULL)
                        },
                    )
                }
            },
        )
        put(
            "segments",
            JSONArray().apply {
                cp.segments.forEach { seg ->
                    put(
                        JSONObject().apply {
                            put("index", seg.index)
                            put("startTrackZeroIdx", seg.startTrackZeroIdx)
                            put("endTrackExclusive", seg.endTrackExclusive)
                            put("filePath", seg.filePath)
                            put("archiveBytes", seg.archiveBytes)
                            put("sha256", seg.sha256)
                            put("sourceBytes", seg.sourceBytes)
                            put("includedAudioCount", seg.includedAudioCount)
                            put("skippedAudioCount", seg.skippedAudioCount)
                        },
                    )
                }
            },
        )
    }

    private fun fromJson(obj: JSONObject): ActiveCheckpoint {
        val songsJson = obj.optJSONArray("songs") ?: JSONArray()
        val songs = buildList(songsJson.length()) {
            for (i in 0 until songsJson.length()) {
                val s = songsJson.getJSONObject(i)
                add(
                    SongsModel(
                        id = s.optInt("id"),
                        title = s.optString("title"),
                        album = s.optString("album"),
                        singer = s.optString("singer"),
                        coverUri = s.optString("coverUri"),
                        url = s.optString("url"),
                        spotifyTrackId = s.optString("spotifyTrackId"),
                        explicit = s.optBoolean("explicit", false),
                        durationMs = s.optInt("durationMs", 0),
                        artistIds = s.optString("artistIds"),
                        mediaType = s.optString("mediaType", "track"),
                        isVideo = s.optBoolean("isVideo", false),
                    ),
                )
            }
        }

        val covJson = obj.optJSONArray("coverage") ?: JSONArray()
        val coverage = buildList(covJson.length()) {
            for (i in 0 until covJson.length()) {
                val c = covJson.getJSONObject(i)
                add(
                    NovaAcExportManager.LocalAudioCoverage(
                        songId = c.optInt("songId"),
                        title = c.optString("title"),
                        available = c.optBoolean("available", false),
                        bytes = c.optLong("bytes", 0L),
                        path = if (c.isNull("path")) null else c.optString("path").takeIf { it.isNotBlank() },
                    ),
                )
            }
        }

        val segJson = obj.optJSONArray("segments") ?: JSONArray()
        val segments = buildList(segJson.length()) {
            for (i in 0 until segJson.length()) {
                val g = segJson.getJSONObject(i)
                add(
                    CompletedSegment(
                        index = g.optInt("index"),
                        startTrackZeroIdx = g.optInt("startTrackZeroIdx"),
                        endTrackExclusive = g.optInt("endTrackExclusive"),
                        filePath = g.optString("filePath"),
                        archiveBytes = g.optLong("archiveBytes"),
                        sha256 = g.optString("sha256"),
                        sourceBytes = g.optLong("sourceBytes"),
                        includedAudioCount = g.optInt("includedAudioCount"),
                        skippedAudioCount = g.optInt("skippedAudioCount"),
                    ),
                )
            }
        }

        return ActiveCheckpoint(
            schemaVersion = obj.optInt("schemaVersion", 1),
            jobId = obj.optString("jobId"),
            recoveryId = obj.optString("recoveryId"),
            processSessionId = obj.optString("processSessionId"),
            collectionName = obj.optString("collectionName"),
            sourceType = obj.optString("sourceType"),
            fileName = obj.optString("fileName"),
            destinationUri = obj.optString("destinationUri"),
            mode = runCatching { NovaAcExportManager.AudioPayloadMode.valueOf(obj.optString("mode")) }
                .getOrDefault(NovaAcExportManager.AudioPayloadMode.INCLUDE_AVAILABLE_LOCAL_AUDIO),
            securityMode = runCatching { NovaAcExportManager.ArchiveSecurityMode.valueOf(obj.optString("securityMode")) }
                .getOrDefault(NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE),
            createdAt = obj.optString("createdAt"),
            startedAtMillis = obj.optLong("startedAtMillis", System.currentTimeMillis()),
            updatedAtMillis = obj.optLong("updatedAtMillis", System.currentTimeMillis()),
            estimatedArchiveBytes = obj.optLong("estimatedArchiveBytes", 0L),
            songs = songs,
            coverage = coverage,
            segmentWrappedKeyB64 = obj.optString("segmentWrappedKeyB64"),
            segmentWrapIvB64 = obj.optString("segmentWrapIvB64"),
            finalWrappedDekB64 = obj.optString("finalWrappedDekB64"),
            finalWrappedDekIvB64 = obj.optString("finalWrappedDekIvB64"),
            kdfSaltBase64 = obj.optString("kdfSaltBase64"),
            kdfIterations = obj.optInt("kdfIterations", 0),
            phase = runCatching { Phase.valueOf(obj.optString("phase")) }.getOrDefault(Phase.IN_PROGRESS),
            completedTrackCount = obj.optInt("completedTrackCount", 0),
            totalTrackCount = obj.optInt("totalTrackCount", songs.size),
            currentTrackTitle = obj.optString("currentTrackTitle"),
            sourceBytesProcessed = obj.optLong("sourceBytesProcessed", 0L),
            sourceBytesPlanned = obj.optLong("sourceBytesPlanned", 0L),
            archiveBytesWritten = obj.optLong("archiveBytesWritten", 0L),
            includedAudioTrackCount = obj.optInt("includedAudioTrackCount", 0),
            skippedAudioTrackCount = obj.optInt("skippedAudioTrackCount", 0),
            segments = segments,
            stagedArchivePath = obj.optString("stagedArchivePath"),
            stagedArchiveBytes = obj.optLong("stagedArchiveBytes", 0L),
            stagedArchiveSha256 = obj.optString("stagedArchiveSha256"),
            crashedFlag = obj.optBoolean("crashedFlag", false),
            crashReason = obj.optString("crashReason"),
            resumeAttempts = obj.optInt("resumeAttempts", 0),
            maxResumeAttempts = obj.optInt("maxResumeAttempts", DEFAULT_MAX_RESUME_ATTEMPTS),
        )
    }
}
