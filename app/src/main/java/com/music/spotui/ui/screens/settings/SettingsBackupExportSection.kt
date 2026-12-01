package com.music.spotui.ui.screens.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.BuildConfig
import com.music.spotui.data.preferences.BackupPref
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.util.BackupHelper
import com.music.spotui.util.SettingsExportCategory
import com.music.spotui.util.SettingsExportInspection
import com.music.spotui.util.SettingsExportManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsBackupExportSection(
    backupDirUri: String?,
    folderName: String,
    isAutoBackup: Boolean,
    isBackingUp: Boolean,
    isRestoring: Boolean,
    onPickBackupFolder: () -> Unit,
    onRunManualBackup: () -> Unit,
    onPickRestoreFile: () -> Unit,
    onToggleAutoBackup: (Boolean) -> Unit,
    onSettingsOrBackupRestored: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedCategories by remember {
        mutableStateOf(SettingsExportCategory.defaultExportCategories)
    }
    var includeSessionSecrets by remember { mutableStateOf(false) }
    var includeRoomInSingleBackup by remember { mutableStateOf(true) }
    var isExportingSettings by remember { mutableStateOf(false) }
    var isExportingSingleBackup by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf("") }

    // Pending selective import preview state
    var pendingImportJson by remember { mutableStateOf<String?>(null) }
    var pendingInspection by remember { mutableStateOf<SettingsExportInspection?>(null) }
    var pendingImportCategories by remember { mutableStateOf<Set<SettingsExportCategory>>(emptySet()) }
    var clearStoreBeforeImport by remember { mutableStateOf(false) }

    val exportSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri != null) {
            isExportingSettings = true
            scope.launch {
                val (ok, msg) = SettingsExportManager.exportSettingsToUri(
                    context = context,
                    uri = uri,
                    categories = selectedCategories,
                    includeSessionSecrets = includeSessionSecrets,
                    appVersionName = BuildConfig.VERSION_NAME,
                    appBuildNumber = BuildConfig.VERSION_CODE.toLong(),
                )
                isExportingSettings = false
                statusBanner = msg
                Toast.makeText(context, msg, if (ok) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
            }
        }
    }

    val importSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val raw = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use {
                            it.bufferedReader(Charsets.UTF_8).readText()
                        }
                    }.getOrNull()
                }
                if (raw.isNullOrBlank()) {
                    Toast.makeText(context, "Could not read selected settings file", Toast.LENGTH_LONG).show()
                    return@launch
                }
                val inspected = SettingsExportManager.inspectSettingsJson(raw)
                if (!inspected.valid) {
                    Toast.makeText(context, "Invalid SpotUI settings JSON file", Toast.LENGTH_LONG).show()
                    return@launch
                }
                pendingImportJson = raw
                pendingInspection = inspected
                pendingImportCategories = inspected.categoryKeyCounts.keys.toSet()
            }
        }
    }

    val saveFullBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri != null) {
            isExportingSingleBackup = true
            scope.launch {
                val (ok, msg) = BackupHelper.exportFullBackupToUri(
                    context = context,
                    uri = uri,
                    includeSettings = true,
                    includeRoomDatabase = includeRoomInSingleBackup,
                    includeSessionSecrets = includeSessionSecrets,
                )
                isExportingSingleBackup = false
                statusBanner = msg
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Card 1: Full App Backup v2 ("Backup Everything")
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF161B26),
            border = BorderStroke(1.dp, AppPalette.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth().testTag("backup_everything_card"),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SettingsBackupRestore,
                        contentDescription = "Full Backup v2",
                        tint = AppPalette,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Full App Backup Everything (v2)",
                            color = Color.White,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = "Playlists, liked tracks & videos, PlaylistSorts, albums, followed artists, history, Room catalog, EQ profiles, bookmarks & all settings",
                            color = Color(0xFF9EA8BC),
                            fontSize = 11.5.sp,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        enabled = !isBackingUp,
                        onClick = {
                            if (backupDirUri.isNullOrBlank()) onPickBackupFolder() else onRunManualBackup()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("backup_now_button"),
                    ) {
                        if (isBackingUp) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                isBackingUp -> "Backing Up…"
                                backupDirUri.isNullOrBlank() -> "Choose Folder & Back Up"
                                else -> "Back Up to Folder"
                            },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!backupDirUri.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF212634),
                            modifier = Modifier
                                .size(48.dp)
                                .clickable(enabled = !isBackingUp) { onPickBackupFolder() }
                                .testTag("change_backup_folder_button"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Folder, contentDescription = "Change backup folder", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        enabled = !isExportingSingleBackup,
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                            saveFullBackupLauncher.launch("spotui_full_backup_v2_$stamp.json")
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AppPalette.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("backup_export_file_btn"),
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = AppPalette, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isExportingSingleBackup) "Exporting…" else "Save File…",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    OutlinedButton(
                        enabled = !isRestoring,
                        onClick = onPickRestoreFile,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF394258)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("backup_restore_file_btn"),
                    ) {
                        if (isRestoring) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = AppPalette, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isRestoring) "Restoring…" else "Restore File…",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { includeRoomInSingleBackup = !includeRoomInSingleBackup }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Include full Room catalog, lyrics & search DB", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Text("Archives every Room table + TrashBin alongside library collections", color = Color(0xFF9EA8BC), fontSize = 11.sp)
                    }
                    Switch(
                        checked = includeRoomInSingleBackup,
                        onCheckedChange = { includeRoomInSingleBackup = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = AppPalette),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onToggleAutoBackup(!isAutoBackup) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Automatic v2 backup on launch", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (backupDirUri.isNullOrBlank()) "Choose a folder to enable automatic snapshots" else "Active folder: $folderName",
                            color = if (backupDirUri.isNullOrBlank()) Color(0xFFFFB74D) else Color(0xFF81C784),
                            fontSize = 11.sp,
                        )
                    }
                    Switch(
                        checked = isAutoBackup,
                        onCheckedChange = onToggleAutoBackup,
                        modifier = Modifier.testTag("backup_auto_switch"),
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = AppPalette),
                    )
                }
            }
        }

        // Card 2: Configurable Settings Export & Selective Import
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF161923),
            border = BorderStroke(1.dp, Color(0xFF2D3344)),
            modifier = Modifier.fillMaxWidth().testTag("configurable_settings_export_card"),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Settings Export", tint = AppPalette, modifier = Modifier.size(21.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Configurable Settings Export & Import", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            text = "Export every preference across all Settings tabs with full type fidelity (${selectedCategories.size} categories selected)",
                            color = Color(0xFF9EA8BC),
                            fontSize = 11.sp,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = {
                            selectedCategories = SettingsExportCategory.defaultExportCategories
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("settings_export_select_safe_btn"),
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = AppPalette, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Safe All (${SettingsExportCategory.defaultExportCategories.size})", color = AppPalette, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    TextButton(
                        onClick = {
                            selectedCategories = if (selectedCategories.size == SettingsExportCategory.entries.size) {
                                emptySet()
                            } else {
                                SettingsExportCategory.entries.toSet()
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("settings_export_toggle_all_btn"),
                    ) {
                        Text(
                            text = if (selectedCategories.size == SettingsExportCategory.entries.size) "Clear All" else "Include Everything",
                            color = Color(0xFFB7C0D1),
                            fontSize = 12.sp,
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SettingsExportCategory.entries.forEach { cat ->
                        val isSelected = if (cat.isSensitive) includeSessionSecrets else cat in selectedCategories
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                if (cat.isSensitive) {
                                    includeSessionSecrets = !includeSessionSecrets
                                } else {
                                    selectedCategories = if (cat in selectedCategories) {
                                        selectedCategories - cat
                                    } else {
                                        selectedCategories + cat
                                    }
                                }
                            },
                            label = {
                                Text(
                                    text = if (cat.isSensitive) "${cat.title} (Opt-in)" else cat.title,
                                    fontSize = 11.sp,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppPalette.copy(alpha = 0.22f),
                                selectedLabelColor = Color.White,
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("settings_export_cat_${cat.id}"),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        enabled = !isExportingSettings && (selectedCategories.isNotEmpty() || includeSessionSecrets),
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                            exportSettingsLauncher.launch("spotui_settings_$stamp.json")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("export_selected_settings_btn"),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isExportingSettings) "Exporting…" else "Export Settings",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    OutlinedButton(
                        onClick = { importSettingsLauncher.launch(arrayOf("application/json", "*/*")) },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AppPalette.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("import_selected_settings_btn"),
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = AppPalette, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import Settings", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (statusBanner.isNotBlank()) {
                    Surface(
                        color = Color(0xFF14281C),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = statusBanner,
                            color = Color(0xFF81C784),
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }
    }

    // Selective Import Preview Dialog
    val inspect = pendingInspection
    val importRaw = pendingImportJson
    if (inspect != null && importRaw != null) {
        AlertDialog(
            onDismissRequest = {
                pendingInspection = null
                pendingImportJson = null
            },
            containerColor = Color(0xFF171B26),
            title = {
                Text(
                    text = "Selective Settings Import (${inspect.totalKeys} keys)",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (inspect.appVersionName.isNotBlank()) {
                        Text(
                            text = "Source: SpotUI v${inspect.appVersionName} (build ${inspect.appBuildNumber})",
                            color = Color(0xFF9ED4FF),
                            fontSize = 11.5.sp,
                        )
                    }
                    Text("Choose which categories to apply:", color = Color(0xFFD0D6E0), fontSize = 12.sp)
                    inspect.categoryKeyCounts.forEach { (cat, count) ->
                        val checked = cat in pendingImportCategories
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    pendingImportCategories = if (checked) {
                                        pendingImportCategories - cat
                                    } else {
                                        pendingImportCategories + cat
                                    }
                                }
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    pendingImportCategories = if (it) pendingImportCategories + cat else pendingImportCategories - cat
                                },
                                colors = CheckboxDefaults.colors(checkedColor = AppPalette, checkmarkColor = Color.Black),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(cat.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("$count stored setting(s)", color = Color(0xFF9EA8BC), fontSize = 11.sp)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { clearStoreBeforeImport = !clearStoreBeforeImport }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = clearStoreBeforeImport,
                            onCheckedChange = { clearStoreBeforeImport = it },
                            colors = CheckboxDefaults.colors(checkedColor = AppPalette, checkmarkColor = Color.Black),
                        )
                        Column(Modifier.weight(1f)) {
                            Text("Replace existing keys cleanly", color = Color(0xFFFFCA7A), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Clears unexported keys inside selected stores before applying", color = Color(0xFF9EA8BC), fontSize = 10.5.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = pendingImportCategories.isNotEmpty(),
                    onClick = {
                        val res = SettingsExportManager.importSettingsJson(
                            context = context,
                            jsonString = importRaw,
                            selectedCategories = pendingImportCategories,
                            clearStoreBeforeRestore = clearStoreBeforeImport,
                        )
                        pendingInspection = null
                        pendingImportJson = null
                        statusBanner = res.message
                        Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                        if (res.success) {
                            onSettingsOrBackupRestored()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppPalette, contentColor = Color.Black),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Apply Selected", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingInspection = null
                        pendingImportJson = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = Color(0xFFB7C0D1))
                }
            },
        )
    }
}
