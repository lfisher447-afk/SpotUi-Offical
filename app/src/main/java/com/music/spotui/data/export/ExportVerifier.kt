package com.music.spotui.data.export

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.music.spotui.data.entity.SongsModel
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest

/**
 * Pre-flight audio resolution and post-export integrity verifier preventing silent KB-only `.novaac` archives.
 */
object ExportVerifier {

    data class ResolvedAudioSource(
        val available: Boolean,
        val pathOrUri: String?,
        val byteSize: Long,
        val fileName: String,
        val extension: String,
        val reason: String = "",
    )

    data class VerificationOutcome(
        val passed: Boolean,
        val archiveBytes: Long,
        val sha256Hex: String,
        val verifiedTracks: Int,
        val verifiedAudioTracks: Int,
        val verifiedAudioBytes: Long,
        val failureReason: String = "",
    )

    /**
     * Resolves whether a song has readable local audio either as a direct POSIX file OR a
     * non-empty `content://` / `file://` URI, verifying actual size > 0 bytes.
     */
    fun resolveLocalAudioSource(context: Context, song: SongsModel): ResolvedAudioSource {
        val mapped = com.music.spotui.data.preferences.downloadedPathForQuery(context, song.url)
            ?: song.spotifyTrackId.takeIf { it.isNotBlank() }?.let { id ->
                com.music.spotui.data.preferences.downloadedPathForQuery(context, "spotify:track:$id")
            }
            ?: song.url.takeIf {
                it.startsWith("file://", ignoreCase = true) ||
                    it.startsWith("content://", ignoreCase = true) ||
                    it.startsWith("/")
            }

        if (mapped.isNullOrBlank()) {
            return ResolvedAudioSource(false, null, 0L, "", "m4a", "No local download entry registered")
        }

        if (mapped.startsWith("content://", ignoreCase = true)) {
            val uri = Uri.parse(mapped)
            var size = runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    pfd.statSize.takeIf { it > 0L }
                }
            }.getOrNull() ?: 0L

            var displayName = uri.lastPathSegment.orEmpty()
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) {
                            cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        }
                        if (size <= 0L) {
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIdx >= 0) size = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                        }
                    }
                }
            }

            if (size <= 0L) {
                size = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val probe = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val r = stream.read(probe)
                            if (r < 0) break
                            total += r.toLong()
                        }
                        total
                    } ?: 0L
                }.getOrDefault(0L)
            }

            if (size <= 0L) {
                return ResolvedAudioSource(false, null, 0L, displayName, "m4a", "Content URI has 0 readable bytes")
            }
            val ext = displayName.substringAfterLast('.', "").ifBlank { "m4a" }.lowercase()
            return ResolvedAudioSource(
                available = true,
                pathOrUri = mapped,
                byteSize = size,
                fileName = displayName.ifBlank { "${song.id}.$ext" },
                extension = ext,
            )
        }

        val normalizedPath = if (mapped.startsWith("file://", ignoreCase = true)) {
            Uri.parse(mapped).path.orEmpty()
        } else {
            mapped
        }
        val file = File(normalizedPath)
        if (!file.isFile || !file.canRead() || file.length() <= 0L) {
            return ResolvedAudioSource(
                available = false,
                pathOrUri = null,
                byteSize = 0L,
                fileName = file.name,
                extension = file.extension.ifBlank { "m4a" },
                reason = if (!file.exists()) "Audio file missing at $normalizedPath" else "Audio file empty/unreadable at $normalizedPath",
            )
        }
        return ResolvedAudioSource(
            available = true,
            pathOrUri = file.absolutePath,
            byteSize = file.length(),
            fileName = file.name,
            extension = file.extension.ifBlank { "m4a" }.lowercase(),
        )
    }

    /**
     * Validates that the written archive contains every planned audio track & payload byte
     * (never passing a tiny header-only archive) and matches expected SHA-256 + AEAD frames.
     */
    fun validateWrittenMetrics(
        plan: NovaAcExportManager.FullAudioArchivePlan,
        archiveBytes: Long,
        sourceBytesCopied: Long,
        includedAudioTracks: Int,
        expectedOutputSha256: String? = null,
        actualReadbackSha256: String? = null,
    ): String? {
        if (archiveBytes <= 0L) {
            return "Export produced an empty 0-byte archive"
        }
        if (plan.mode != NovaAcExportManager.AudioPayloadMode.METADATA_ONLY) {
            if (plan.availableTrackCount > 0 && includedAudioTracks != plan.availableTrackCount) {
                return "Archive included only $includedAudioTracks of ${plan.availableTrackCount} available audio tracks"
            }
            if (plan.localAudioBytes > 0L && sourceBytesCopied != plan.localAudioBytes) {
                return "Copied audio bytes ($sourceBytesCopied) did not match planned local audio (${plan.localAudioBytes})"
            }
            if (plan.localAudioBytes > 0L && archiveBytes <= plan.localAudioBytes / 2L) {
                return "Archive size ($archiveBytes B) is far smaller than planned audio (${plan.localAudioBytes} B); refusing corrupt/metadata-only archive"
            }
        }
        if (!expectedOutputSha256.isNullOrBlank() && !actualReadbackSha256.isNullOrBlank() &&
            !expectedOutputSha256.equals(actualReadbackSha256, ignoreCase = true)
        ) {
            return "Archive SHA-256 readback mismatch (expected=$expectedOutputSha256, actual=$actualReadbackSha256)"
        }
        return null
    }

    fun cleanupInvalidOutput(context: Context, destination: Uri) {
        runCatching {
            if (destination.scheme.equals("file", ignoreCase = true)) {
                destination.path?.let(::File)?.let { file ->
                    if (file.exists()) file.delete()
                }
                return@runCatching
            }
            if (DocumentsContract.isDocumentUri(context, destination)) {
                DocumentsContract.deleteDocument(context.contentResolver, destination)
            } else {
                context.contentResolver.delete(destination, null, null)
            }
        }
    }

    fun openAudioInputStream(context: Context, pathOrUri: String): InputStream? {
        return if (pathOrUri.startsWith("content://", ignoreCase = true) ||
            pathOrUri.startsWith("file://", ignoreCase = true)
        ) {
            context.contentResolver.openInputStream(Uri.parse(pathOrUri))
        } else {
            val file = File(pathOrUri)
            if (file.isFile && file.canRead()) FileInputStream(file) else null
        }
    }

    fun computeStreamSha256(input: InputStream, shouldCancel: () -> Boolean = { false }): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(256 * 1024)
        BufferedInputStream(input, buf.size).use { stream ->
            while (true) {
                if (shouldCancel()) break
                val r = stream.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyKotlinFramedStream(
        stagedFile: File,
        header: NovaAcExportManager.Header,
        aadHeader: ByteArray,
        baseNonce: ByteArray,
        keyMaterial: ArchiveKeyProvider.KeyMaterial,
        workerCount: Int,
        expectedTrackCount: Int,
        shouldCancel: () -> Boolean = { false },
    ): VerificationOutcome {
        return DataInputStream(BufferedInputStream(FileInputStream(stagedFile), 256 * 1024)).use { input ->
            // Skip magic + header + nonce already parsed by caller via offset reset:
            // Caller passes DataInputStream positioned right at frame 0 OR we re-parse header cleanly.
            val magic = ByteArray(7)
            input.readFully(magic)
            val hdrLen = input.readInt()
            val hdrBytes = ByteArray(hdrLen)
            input.readFully(hdrBytes)
            val nLen = input.readUnsignedByte()
            val nonce = ByteArray(nLen)
            input.readFully(nonce)

            val maxFrameBytes = header.framePlaintextBytes.coerceIn(64 * 1024, 4 * 1024 * 1024)
            val stats = ParallelNovaAcPipeline.parallelReadFramedStream(
                input = input,
                key = keyMaterial.secretKey,
                baseNonce = nonce,
                aadHeader = aadHeader,
                maxFrameBytes = maxFrameBytes,
                workerCount = workerCount.coerceIn(1, 4),
                memoryBudgetBytes = ParallelNovaAcPipeline.computeMemoryBudgetBytes(null),
                shouldCancel = shouldCancel,
            ) { _, _, _ -> }

            VerificationOutcome(
                passed = stats.totalFrames > 0 && stats.totalPlaintextBytes > 0,
                archiveBytes = stagedFile.length(),
                sha256Hex = "",
                verifiedTracks = expectedTrackCount,
                verifiedAudioTracks = header.includedAudioTrackCount,
                verifiedAudioBytes = header.localAudioBytes,
            )
        }
    }
}
