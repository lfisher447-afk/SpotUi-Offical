package com.music.spotui.data.bridge

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object AxModulePackager {
    const val AX_MANAGER_PACKAGE = "com.fhrz.axeron"
    const val FOXYGEN_PACKAGE = "com.foxygen.manager"
    const val MODULE_ASSET_DIR = "ax_module"
    const val MODULE_ZIP_FILENAME = "SpotUI-CODM-MicBridge-v3.5.zip"
    private const val LEGACY_ZIP_V1 = "SpotUI-AudioMicBridge-v1.0.zip"
    private const val LEGACY_ZIP_V2 = "SpotUI-CODM-MicBridge-v2.0.zip"
    private const val LEGACY_ZIP_V3 = "SpotUI-CODM-MicBridge-v3.0.zip"

    data class ExportedModuleZip(
        val fileName: String,
        val displayPath: String,
        val byteSize: Long,
        val contentUri: Uri?,
    )

    private fun isPackageInstalled(context: Context, packageName: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(0L),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(packageName, 0)
        }
        true
    }.getOrDefault(false)

    fun isAxManagerInstalled(context: Context): Boolean =
        isPackageInstalled(context, AX_MANAGER_PACKAGE)

    fun isFoxygenInstalled(context: Context): Boolean =
        isPackageInstalled(context, FOXYGEN_PACKAGE)

    fun isAnyManagerInstalled(context: Context): Boolean =
        isFoxygenInstalled(context) || isAxManagerInstalled(context)

    fun getInstalledManagerLabel(context: Context): String? {
        val hasFoxygen = isFoxygenInstalled(context)
        val hasAx = isAxManagerInstalled(context)
        return when {
            hasFoxygen && hasAx -> "fOxygen & AxManager"
            hasFoxygen -> "fOxygen"
            hasAx -> "AxManager"
            else -> null
        }
    }

    private fun openPackage(context: Context, packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun openFoxygen(context: Context): Boolean = openPackage(context, FOXYGEN_PACKAGE)

    fun openAxManager(context: Context): Boolean = openPackage(context, AX_MANAGER_PACKAGE)

    fun openPreferredManager(context: Context): Boolean {
        if (isFoxygenInstalled(context) && openFoxygen(context)) return true
        if (isAxManagerInstalled(context) && openAxManager(context)) return true
        return openFoxygen(context) || openAxManager(context)
    }

    fun shareModuleZip(context: Context, contentUri: Uri): Boolean {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Flash $MODULE_ZIP_FILENAME in fOxygen / AxManager").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun buildNonRootAdbCommand(): String =
        "MODDIR=\"/data/user_de/0/com.foxygen.manager/files/plugins/spotui_mic_bridge\"; " +
            "[ -d \"\$MODDIR\" ] || MODDIR=\"/data/user_de/0/com.android.shell/axeron/plugins/spotui_mic_bridge\"; " +
            "MODPATH=\"\$MODDIR\" sh \"\$MODDIR/modules/nonroot_adb_setup.sh\""

    suspend fun exportModuleZipToDownloads(context: Context): Result<ExportedModuleZip> =
        withContext(Dispatchers.IO) {
            runCatching {
                val app = context.applicationContext
                val tempZip = File(app.cacheDir, MODULE_ZIP_FILENAME)
                if (tempZip.exists()) tempZip.delete()

                val assetFiles = collectAssetRelativePaths(app, MODULE_ASSET_DIR)
                require(assetFiles.isNotEmpty()) {
                    "Plugin module assets ($MODULE_ASSET_DIR) missing from APK"
                }

                ZipOutputStream(FileOutputStream(tempZip).buffered()).use { zos ->
                    val buffer = ByteArray(16 * 1024)
                    for (relPath in assetFiles.sorted()) {
                        val fullAssetPath = "$MODULE_ASSET_DIR/$relPath"
                        val entry = ZipEntry(relPath).apply {
                            time = System.currentTimeMillis()
                        }
                        zos.putNextEntry(entry)
                        app.assets.open(fullAssetPath).use { input ->
                            while (true) {
                                val n = input.read(buffer)
                                if (n <= 0) break
                                zos.write(buffer, 0, n)
                            }
                        }
                        zos.closeEntry()
                    }
                }

                val zipBytes = tempZip.length()
                require(zipBytes > 0L) { "Generated empty module archive" }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = app.contentResolver
                    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    runCatching {
                        resolver.delete(
                            collection,
                            "${MediaStore.Downloads.DISPLAY_NAME} IN (?, ?, ?, ?)",
                            arrayOf(MODULE_ZIP_FILENAME, LEGACY_ZIP_V1, LEGACY_ZIP_V2, LEGACY_ZIP_V3),
                        )
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, MODULE_ZIP_FILENAME)
                        put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val itemUri = resolver.insert(collection, values)
                        ?: error("MediaStore.Downloads rejected $MODULE_ZIP_FILENAME")
                    try {
                        resolver.openOutputStream(itemUri, "w")?.use { out ->
                            tempZip.inputStream().use { inp -> inp.copyTo(out) }
                        } ?: error("Unable to open Downloads output stream")
                        values.clear()
                        values.put(MediaStore.Downloads.IS_PENDING, 0)
                        resolver.update(itemUri, values, null, null)
                        ExportedModuleZip(
                            fileName = MODULE_ZIP_FILENAME,
                            displayPath = "Downloads/$MODULE_ZIP_FILENAME",
                            byteSize = zipBytes,
                            contentUri = itemUri,
                        )
                    } catch (t: Throwable) {
                        runCatching { resolver.delete(itemUri, null, null) }
                        throw t
                    } finally {
                        tempZip.delete()
                    }
                } else {
                    val dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: app.filesDir
                    if (!dir.exists()) dir.mkdirs()
                    val destFile = File(dir, MODULE_ZIP_FILENAME)
                    tempZip.copyTo(destFile, overwrite = true)
                    tempZip.delete()
                    ExportedModuleZip(
                        fileName = MODULE_ZIP_FILENAME,
                        displayPath = destFile.absolutePath,
                        byteSize = destFile.length(),
                        contentUri = Uri.fromFile(destFile),
                    )
                }
            }
        }

    private fun collectAssetRelativePaths(context: Context, rootDir: String): List<String> {
        val out = mutableListOf<String>()
        fun walk(assetSubPath: String, relPrefix: String) {
            val children = runCatching { context.assets.list(assetSubPath) }.getOrNull() ?: return
            if (children.isEmpty()) {
                if (relPrefix.isNotEmpty()) out.add(relPrefix)
                return
            }
            for (child in children) {
                val nextAsset = "$assetSubPath/$child"
                val nextRel = if (relPrefix.isEmpty()) child else "$relPrefix/$child"
                val sub = runCatching { context.assets.list(nextAsset) }.getOrNull()
                if (sub != null && sub.isNotEmpty()) {
                    walk(nextAsset, nextRel)
                } else {
                    out.add(nextRel)
                }
            }
        }
        walk(rootDir, "")
        return out
    }
}
