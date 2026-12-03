package com.music.spotui.data.cache

import android.content.Context
import com.music.spotui.util.AppDiagnostics
import java.io.File

/**
 * Enterprise Cache Storage Manager for SpotUI.
 *
 * Provides granular storage accounting, category-specific purges, automatic cache eviction,
 * orphaned .part / 0-byte .novaac artifact purging, and NovaAc staging cleanup.
 */
object CacheStorageManager {

    enum class CacheCategory {
        ALL,
        MEDIA,
        ARTWORK,
        NOVAAC_TEMP,
        OTHER
    }

    data class Summary(
        val totalBytes: Long,
        val mediaBytes: Long,
        val artworkBytes: Long,
        val novaAcTempBytes: Long,
        val otherBytes: Long,
        val orphanedPartCount: Int = 0,
        val orphanedPartBytes: Long = 0L,
    ) {
        val displaySize: String get() = humanBytes(totalBytes)
        val detail: String
            get() = "Media ${humanBytes(mediaBytes)} • Artwork ${humanBytes(artworkBytes)} • NovaAc ${humanBytes(novaAcTempBytes)} • Orphans $orphanedPartCount (${humanBytes(orphanedPartBytes)}) • Other ${humanBytes(otherBytes)}"
    }

    fun summarize(context: Context): Summary {
        val cacheRoot = context.cacheDir
        val media = directorySize(File(cacheRoot, "media"))
        val novaAcTemp = directorySize(File(cacheRoot, "novaac_temp")) +
            directorySize(File(cacheRoot, "novaac_staging"))
        val artwork = listOf(
            File(cacheRoot, "image_manager_disk_cache"),
            File(cacheRoot, "glide"),
            File(cacheRoot, "artwork"),
        ).sumOf(::directorySize)
        val total = directorySize(cacheRoot)
        val accounted = media + artwork + novaAcTemp
        val orphanFiles = collectOrphanPartFiles(context)
        val orphans = orphanFiles.size
        val orphanBytes = orphanFiles.sumOf { it.length() }

        return Summary(
            totalBytes = total,
            mediaBytes = media,
            artworkBytes = artwork.coerceAtMost(total),
            novaAcTempBytes = novaAcTemp.coerceAtMost(total),
            otherBytes = (total - accounted).coerceAtLeast(0L),
            orphanedPartCount = orphans,
            orphanedPartBytes = orphanBytes,
        )
    }

    fun clearCache(context: Context, category: CacheCategory = CacheCategory.ALL): Result<Summary> = runCatching {
        val root = context.cacheDir
        when (category) {
            CacheCategory.ALL -> {
                root.listFiles()?.forEach { child ->
                    if (!child.deleteRecursively()) {
                        AppDiagnostics.warning("CacheStorage", "Could not fully clear ${child.name}")
                    }
                }
            }
            CacheCategory.MEDIA -> {
                File(root, "media").deleteRecursively()
            }
            CacheCategory.ARTWORK -> {
                listOf(
                    File(root, "image_manager_disk_cache"),
                    File(root, "glide"),
                    File(root, "artwork"),
                ).forEach { it.deleteRecursively() }
            }
            CacheCategory.NOVAAC_TEMP -> {
                deleteDirExceptCheckpoint(context, File(root, "novaac_temp"))
                deleteDirExceptCheckpoint(context, File(root, "novaac_staging"))
                deleteDirExceptCheckpoint(context, File(root, ".novaac_staging"))
                deleteDirExceptCheckpoint(context, File(root, "novaac_recovery"))
            }
            CacheCategory.OTHER -> {
                val knownDirs = setOf("media", "image_manager_disk_cache", "glide", "artwork", "novaac_temp", "novaac_staging")
                root.listFiles()?.forEach { child ->
                    if (child.name !in knownDirs) {
                        child.deleteRecursively()
                    }
                }
            }
        }
        val summary = summarize(context)
        AppDiagnostics.info("CacheStorage", "Cache cleared for category: $category")
        summary
    }.onFailure {
        AppDiagnostics.error("CacheStorage", "Cache cleanup failed for category $category", it)
    }

    private fun deleteDirExceptCheckpoint(context: Context, dir: File) {
        if (!dir.exists()) return
        if (!com.music.spotui.data.export.NovaAcExportCheckpointStore.hasActiveCheckpoint(context)) {
            dir.deleteRecursively()
            return
        }
        dir.walkBottomUp().forEach { entry ->
            if (!com.music.spotui.data.export.NovaAcExportCheckpointStore.isProtectedPath(context, entry)) {
                runCatching { entry.delete() }
            }
        }
    }

    fun purgeOrphanedTempFiles(context: Context, maxAgeMs: Long = 10 * 60 * 1000L): Int {
        val cutoff = if (maxAgeMs <= 0L) Long.MAX_VALUE else (System.currentTimeMillis() - maxAgeMs)
        var removed = 0
        collectOrphanPartFiles(context).forEach { file ->
            if (file.lastModified() <= cutoff || file.length() == 0L) {
                if (file.delete()) removed++
            }
        }
        if (removed > 0) {
            AppDiagnostics.info("CacheStorage", "Purged $removed orphaned .part / 0-byte .novaac file(s)")
        }
        return removed
    }

    private fun collectOrphanPartFiles(context: Context): List<File> {
        val hasCheckpoint = com.music.spotui.data.export.NovaAcExportCheckpointStore.hasActiveCheckpoint(context)
        val found = mutableListOf<File>()
        fun scan(dir: File?) {
            if (dir == null || !dir.exists() || !dir.isDirectory) return
            dir.walkTopDown().forEach { f ->
                if (f.isFile) {
                    if (hasCheckpoint && com.music.spotui.data.export.NovaAcExportCheckpointStore.isProtectedPath(context, f)) {
                        return@forEach
                    }
                    val lower = f.name.lowercase()
                    val isOrphanExt = lower.endsWith(".part") || lower.endsWith(".partial") || lower.endsWith(".tmp")
                    val isZeroByteArchive = (lower.endsWith(".novaac") || lower.endsWith(".novac")) && f.length() == 0L
                    if (isOrphanExt || isZeroByteArchive) {
                        found += f
                    }
                }
            }
        }
        scan(File(context.cacheDir, "novaac_temp"))
        scan(File(context.cacheDir, "novaac_staging"))
        scan(File(context.cacheDir, ".novaac_staging"))
        scan(File(context.cacheDir, "novaac_recovery"))
        scan(File(context.filesDir, "novaac_recovery"))
        scan(File(context.filesDir, "downloads"))
        scan(File(context.cacheDir, "updates"))
        return found
    }

    fun clearTransientCache(context: Context): Result<Summary> = clearCache(context, CacheCategory.ALL)

    fun autoEvictExcessCache(context: Context, maxBytes: Long = 512L * 1024L * 1024L): Long {
        val mediaDir = File(context.cacheDir, "media")
        if (!mediaDir.exists() || !mediaDir.isDirectory) return 0L
        var currentSize = directorySize(mediaDir)
        if (currentSize <= maxBytes) return 0L

        val files = mediaDir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return 0L
        var freedBytes = 0L
        for (file in files) {
            if (currentSize <= maxBytes) break
            val fileSize = file.length()
            if (file.delete()) {
                currentSize -= fileSize
                freedBytes += fileSize
            }
        }
        if (freedBytes > 0) {
            AppDiagnostics.info("CacheStorage", "Auto-evicted ${humanBytes(freedBytes)} of excess media cache")
        }
        return freedBytes
    }

    private fun directorySize(file: File): Long = when {
        !file.exists() -> 0L
        file.isFile -> file.length()
        else -> file.listFiles()?.sumOf(::directorySize) ?: 0L
    }

    fun humanBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    }
}
