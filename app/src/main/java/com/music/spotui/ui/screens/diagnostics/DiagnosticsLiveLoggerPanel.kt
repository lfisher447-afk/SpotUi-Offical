package com.music.spotui.ui.screens.diagnostics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.ui.screens.DiagnosticBadge
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.util.DevConsoleManager
import kotlinx.coroutines.launch

@Composable
internal fun DiagnosticsLiveLoggerPanel(
    allLogs: List<DevConsoleManager.LogEntry>,
    diagnostics: DevConsoleManager.PlaybackDiagnostics,
    bookmarkedIds: Set<Long>,
    deduplicateAdjacent: Boolean,
    isStreamPaused: Boolean,
    diskLogBytes: Long,
    onToggleStreamPause: () -> Unit,
    onToggleDeduplicate: (Boolean) -> Unit,
    onToggleBookmark: (Long) -> Unit,
    onClearBookmarks: () -> Unit,
    onOpenDiskLog: () -> Unit,
    onEmitProbeLogs: () -> Unit,
    onSelectLog: (DevConsoleManager.LogEntry) -> Unit,
) {
    var selectedLevel by remember { mutableStateOf<DevConsoleManager.LogLevel?>(null) }
    var selectedCategory by remember { mutableStateOf<DevConsoleManager.LogCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var useRegex by remember { mutableStateOf(false) }
    var bookmarkedOnly by remember { mutableStateOf(false) }
    var minTimeWindowMin by remember { mutableIntStateOf(0) } // 0 = All, 1, 5, 15 min
    var expandedStackIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    val compiledRegex = remember(searchQuery, useRegex) {
        if (useRegex && searchQuery.isNotBlank()) {
            runCatching { Regex(searchQuery, RegexOption.IGNORE_CASE) }.getOrNull()
        } else null
    }

    val displayEntries = remember(
        allLogs,
        selectedLevel,
        selectedCategory,
        searchQuery,
        useRegex,
        compiledRegex,
        bookmarkedOnly,
        bookmarkedIds,
        minTimeWindowMin,
        deduplicateAdjacent,
    ) {
        val cutoffMs = if (minTimeWindowMin > 0) System.currentTimeMillis() - minTimeWindowMin * 60_000L else 0L
        val filtered = allLogs.filter { entry ->
            val levelOk = selectedLevel == null || entry.level == selectedLevel
            val catOk = selectedCategory == null || entry.category == selectedCategory
            val bmOk = !bookmarkedOnly || entry.id in bookmarkedIds
            val timeOk = cutoffMs <= 0L || entry.timestampMs >= cutoffMs
            val textOk = if (searchQuery.isBlank()) true else if (compiledRegex != null) {
                compiledRegex.containsMatchIn(entry.tag) || compiledRegex.containsMatchIn(entry.message)
            } else {
                entry.tag.contains(searchQuery, ignoreCase = true) ||
                    entry.message.contains(searchQuery, ignoreCase = true) ||
                    entry.threadName.contains(searchQuery, ignoreCase = true)
            }
            levelOk && catOk && bmOk && timeOk && textOk
        }.reversed()

        if (deduplicateAdjacent) {
            DevConsoleManager.foldAdjacentDuplicates(filtered)
        } else {
            filtered.map { DevConsoleManager.DisplayLogEntry(it, 1) }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Stats & Quick Controls
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF171C28),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                DiagnosticBadge("Logged", "${diagnostics.totalLogsRecorded}")
                DiagnosticBadge("Visible", "${displayEntries.size}")
                DiagnosticBadge("Errors", "${diagnostics.totalErrorsRecorded}")
                DiagnosticBadge("Pinned", "${bookmarkedIds.size}")
                DiagnosticBadge("Disk", "${diskLogBytes / 1024L} KB")
            }
        }

        // Search + Regex Toggle
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AppPalette) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search", tint = Color(0xFFB3B3B3))
                        }
                    }
                },
                placeholder = { Text(if (useRegex) "Regex pattern (e.g. 429|NovaAc)…" else "Filter tag, message, thread…", fontSize = 11.5.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AppPalette,
                    unfocusedBorderColor = Color(0xFF2B3245),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                ),
                modifier = Modifier.weight(1f).testTag("logger_search_field"),
            )
            FilterChip(
                selected = useRegex,
                onClick = { useRegex = !useRegex },
                label = { Text(".*", fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("logger_regex_toggle"),
            )
        }

        // Action Bar: Pause, Fold Duplicates, Bookmarked, Time Window, Disk, Probe, Jump Top/Bottom
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = isStreamPaused,
                onClick = onToggleStreamPause,
                leadingIcon = {
                    Icon(if (isStreamPaused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = { Text(if (isStreamPaused) "Resume" else "Pause", fontSize = 11.sp) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("logger_pause_btn"),
            )
            FilterChip(
                selected = deduplicateAdjacent,
                onClick = { onToggleDeduplicate(!deduplicateAdjacent) },
                leadingIcon = { Icon(Icons.Default.Compress, contentDescription = null, modifier = Modifier.size(15.dp)) },
                label = { Text("Fold (xN)", fontSize = 11.sp) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("logger_fold_btn"),
            )
            FilterChip(
                selected = bookmarkedOnly,
                onClick = { bookmarkedOnly = !bookmarkedOnly },
                leadingIcon = { Icon(Icons.Default.Bookmark, contentDescription = null, modifier = Modifier.size(15.dp)) },
                label = { Text("Pinned (${bookmarkedIds.size})", fontSize = 11.sp) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("logger_pinned_only_btn"),
            )
            listOf(0 to "All Time", 1 to "1m", 5 to "5m", 15 to "15m").forEach { (mins, label) ->
                FilterChip(
                    selected = minTimeWindowMin == mins,
                    onClick = { minTimeWindowMin = mins },
                    label = { Text(label, fontSize = 11.sp) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
            OutlinedButton(
                onClick = {
                    val text = displayEntries.joinToString("\n") { item ->
                        val e = item.entry
                        val repeatSuffix = if (item.repeatCount > 1) " (×${item.repeatCount})" else ""
                        "${e.timestamp} [${e.category.label}/${e.level.name}] ${e.tag}: ${e.message}$repeatSuffix"
                    }.ifBlank { DevConsoleManager.buildFilteredLogText(selectedCategory) }
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("SpotUI Logs", text))
                    android.widget.Toast.makeText(
                        context,
                        "Copied ${displayEntries.size} log line(s)",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("logger_copy_visible_btn"),
            ) {
                Text("Copy Logs", color = Color(0xFF1ED760), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = onEmitProbeLogs, modifier = Modifier.heightIn(min = 48.dp).testTag("logger_emit_probe_btn")) {
                Text("Emit Probe", color = AppPalette, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = onOpenDiskLog, modifier = Modifier.heightIn(min = 48.dp).testTag("logger_disk_tail_btn")) {
                Icon(Icons.Default.Description, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Disk Tail", color = Color.White, fontSize = 11.sp)
            }
            if (bookmarkedIds.isNotEmpty()) {
                OutlinedButton(onClick = onClearBookmarks, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Unpin All", color = Color(0xFFFF8B94), fontSize = 11.sp)
                }
            }
            IconButton(
                onClick = { scope.launch { if (displayEntries.isNotEmpty()) listState.animateScrollToItem(0) } },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Jump to Top", tint = Color.White)
            }
            IconButton(
                onClick = { scope.launch { if (displayEntries.isNotEmpty()) listState.animateScrollToItem(displayEntries.lastIndex) } },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Jump to Bottom", tint = Color.White)
            }
        }

        // 8 Channels + Levels
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text("All Channels", fontSize = 10.5.sp) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
            DevConsoleManager.LogCategory.entries.forEach { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                    label = { Text(cat.label, fontSize = 10.5.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AppPalette.copy(alpha = 0.22f)),
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = selectedLevel == null,
                onClick = { selectedLevel = null },
                label = { Text("All Levels", fontSize = 10.5.sp) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
            DevConsoleManager.LogLevel.entries.forEach { lvl ->
                FilterChip(
                    selected = selectedLevel == lvl,
                    onClick = { selectedLevel = if (selectedLevel == lvl) null else lvl },
                    label = { Text(lvl.name.take(8), fontSize = 10.5.sp) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        // Virtualized Log Stream
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().background(Color(0xFF0E1119), RoundedCornerShape(10.dp)).padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(displayEntries, key = { "${it.entry.id}_${it.repeatCount}" }) { item ->
                val log = item.entry
                val isPinned = log.id in bookmarkedIds
                val isExpanded = log.id in expandedStackIds
                val levelColor = when (log.level) {
                    DevConsoleManager.LogLevel.ERROR -> Color(0xFFFF4D4D)
                    DevConsoleManager.LogLevel.COMPONENT_FAULT -> Color(0xFFFF6B9D)
                    DevConsoleManager.LogLevel.BT_DIAGNOSTIC -> Color(0xFF64B5F6)
                    DevConsoleManager.LogLevel.WARNING -> Color(0xFFFFC107)
                    DevConsoleManager.LogLevel.COLLISION -> Color(0xFFFF9800)
                    DevConsoleManager.LogLevel.SANITIZATION -> Color(0xFF00E676)
                    DevConsoleManager.LogLevel.WATCHDOG -> Color(0xFF29B6F6)
                    else -> Color(0xFFCFD6E4)
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isPinned) Color(0xFF1F273B) else Color(0xFF151924),
                    border = if (isPinned) BorderStroke(1.dp, AppPalette.copy(alpha = 0.6f)) else null,
                    modifier = Modifier.fillMaxWidth().clickable { onSelectLog(log) },
                ) {
                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(log.timestamp, color = Color(0xFF8C97AD), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                            Text(log.category.label, color = AppPalette, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                            Text(log.level.name.take(7), color = levelColor, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                            if (item.repeatCount > 1) {
                                Text("×${item.repeatCount}", color = Color(0xFFFFCA28), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Spacer(Modifier.weight(1f))
                            Text(log.threadName.take(12), color = Color(0xFF707B91), fontSize = 9.sp)
                            IconButton(
                                onClick = { onToggleBookmark(log.id) },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = if (isPinned) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                    contentDescription = "Pin Log Entry",
                                    tint = if (isPinned) AppPalette else Color(0xFF707B91),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Text("${log.tag}: ${log.message}", color = Color.White, fontSize = 11.5.sp, maxLines = if (isExpanded) 10 else 3)
                        if (!log.exceptionDetails.isNullOrBlank()) {
                            Button(
                                onClick = {
                                    expandedStackIds = if (isExpanded) expandedStackIds - log.id else expandedStackIds + log.id
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF281A20), contentColor = Color(0xFFFF8B94)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.padding(top = 4.dp).heightIn(min = 36.dp),
                            ) {
                                Text(if (isExpanded) "Hide Stacktrace" else "Expand Stacktrace", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            if (isExpanded) {
                                Text(
                                    text = log.exceptionDetails.take(1500),
                                    color = Color(0xFFFFB4B4),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
