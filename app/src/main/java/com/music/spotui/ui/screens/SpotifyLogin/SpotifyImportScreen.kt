/*
 * EchoMusic (2026)
 * © Chartreux Westia — github.com/koiverse
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */
package com.music.spotui.ui.screens.SpotifyLogin

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.music.spotui.R
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingSectionHeader
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.ui.navigation.Routes
import kotlinx.coroutines.launch

/**
 * Port of login.zip's SpotifyImportScreen:
 * Connect/Disconnect Spotify, fetch playlists & Liked Songs, add playlists by Spotify URL,
 * select sources, and import directly into SpotUI's local playlists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyImportScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var session by remember { mutableStateOf(SpotifyImportSessionInfo()) }
    var sources by remember { mutableStateOf<List<SpotifyImportSource>>(emptyList()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loadingSources by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var progressFraction by remember { mutableFloatStateOf(0f) }
    var summary by remember { mutableStateOf<SpotifyImportSummary?>(null) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var linkInput by remember { mutableStateOf("") }

    fun refreshAll() {
        loadingSources = true
        scope.launch {
            val s = SpotifyImportRepository.restoreSession(context)
            session = s
            if (s.isConnected) {
                SpotifyImportRepository.loadSources(context).onSuccess { loaded ->
                    sources = loaded
                    if (selectedIds.isEmpty()) selectedIds = loaded.map { it.id }.toSet()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "Failed to load Spotify playlists", Toast.LENGTH_SHORT).show()
                }
            } else {
                sources = emptyList()
                selectedIds = emptySet()
            }
            loadingSources = false
        }
    }

    LaunchedEffect(Unit) { refreshAll() }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Spotify Import", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(
                        onClick = { navController.navigateUp() },
                        modifier = Modifier.testTag("spotify_import_back"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { refreshAll() }, modifier = Modifier.testTag("spotify_import_refresh")) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Spotify sources")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_echo_login),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        if (session.isConnected) session.accountName ?: "Spotify Connected" else "Spotify Account",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        if (session.isConnected) "Ready to import playlists & Liked Songs" else "Sign in with Spotify to import your library",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            NothingStatusPill(
                                label = if (session.isConnected) "LINKED" else "OFF",
                                active = session.isConnected,
                            )
                        }
                        if (!session.isConnected) {
                            NothingPillButton(
                                text = "Connect Spotify Account",
                                onClick = { navController.navigate(Routes.Login.route) },
                                modifier = Modifier.fillMaxWidth().testTag("spotify_import_connect"),
                            )
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                NothingPillButton(
                                    text = "Add Playlist by Link",
                                    icon = Icons.Rounded.Link,
                                    accent = false,
                                    onClick = { showLinkDialog = true },
                                    modifier = Modifier.weight(1f).testTag("spotify_import_add_link"),
                                )
                                NothingPillButton(
                                    text = "Disconnect",
                                    accent = false,
                                    onClick = {
                                        scope.launch {
                                            SpotifyImportRepository.logout(context)
                                            refreshAll()
                                        }
                                    },
                                    modifier = Modifier.testTag("spotify_import_logout"),
                                )
                            }
                        }
                    }
                }
            }

            if (importing) {
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(progressText.ifBlank { "Importing playlists…" }, fontWeight = FontWeight.Bold)
                            LinearProgressIndicator(progress = { progressFraction }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            summary?.let { sum ->
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Imported ${sum.playlistsImported} playlists (${sum.totalTracksImported} tracks) into SpotUI Library.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            if (session.isConnected) {
                item {
                    NothingSectionHeader(
                        title = "PLAYLISTS & LIKED SONGS",
                        trailing = "${selectedIds.size}/${sources.size} SELECTED",
                    )
                }

                if (loadingSources) {
                    item {
                        NothingCard(modifier = Modifier.fillMaxWidth()) {
                            Text("Loading your Spotify playlists…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    items(sources, key = { it.id }) { src ->
                        val checked = src.id in selectedIds
                        NothingCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedIds = if (checked) selectedIds - src.id else selectedIds + src.id
                                },
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        selectedIds = if (isChecked) selectedIds + src.id else selectedIds - src.id
                                    },
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(src.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(src.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    if (sources.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(4.dp))
                            NothingPillButton(
                                text = "Import Selected (${selectedIds.size})",
                                icon = Icons.Rounded.Download,
                                onClick = {
                                    val chosen = sources.filter { it.id in selectedIds }
                                    if (chosen.isEmpty() || importing) return@NothingPillButton
                                    importing = true
                                    summary = null
                                    scope.launch {
                                        SpotifyImportRepository.importSources(
                                            context = context,
                                            sources = chosen,
                                            onProgress = { label, frac ->
                                                progressText = label
                                                progressFraction = frac
                                            },
                                        ).onSuccess { res ->
                                            summary = res
                                            Toast.makeText(context, "Imported ${res.totalTracksImported} tracks", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "Import failed", Toast.LENGTH_LONG).show()
                                        }
                                        importing = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().testTag("spotify_import_run"),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showLinkDialog) {
        AlertDialog(
            onDismissRequest = { showLinkDialog = false },
            title = { Text("Add Spotify Playlist by Link") },
            text = {
                OutlinedTextField(
                    value = linkInput,
                    onValueChange = { linkInput = it },
                    label = { Text("https://open.spotify.com/playlist/…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val url = linkInput.trim()
                        showLinkDialog = false
                        linkInput = ""
                        if (url.isNotBlank()) {
                            scope.launch {
                                SpotifyImportRepository.addPlaylistByUrl(context, url)
                                    .onSuccess { added ->
                                        sources = (listOf(added) + sources).distinctBy { it.id }
                                        selectedIds = selectedIds + added.id
                                    }
                                    .onFailure { err ->
                                        Toast.makeText(context, err.message ?: "Could not resolve playlist", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        }
                    },
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLinkDialog = false }) { Text("Cancel") }
            },
        )
    }
}
