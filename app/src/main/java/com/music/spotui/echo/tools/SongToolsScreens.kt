package com.music.spotui.echo.tools

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Biotech
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.db.SpotUIDatabase
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.LocalPlaylistPref
import com.music.spotui.echo.audio.BeatAnalyzer
import com.music.spotui.echo.taste.RecommendationExclusionEntity
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.echo.theme.NothingTokens
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

// ──────────────────────────────────────────────────────────────────────────────
// 1. Lyrics File Reader (Echo Bug Fix #1: TTML <p>/<br/> collapse + SRT-to-LRC)
// ──────────────────────────────────────────────────────────────────────────────

object LyricsFileReader {
    private val ttmlParagraphRegex = Regex(
        pattern = """<p\b[^>]*begin\s*=\s*"([^"]+)"[^>]*>(.*?)</p>""",
        options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val srtBlockRegex = Regex(
        pattern = """(\d{2}:\d{2}:\d{2}[,.]\d{3})\s*-->\s*(\d{2}:\d{2}:\d{2}[,.]\d{3})\s*\n(.*?)(?=\n\n|\z)""",
        options = setOf(RegexOption.DOT_MATCHES_ALL),
    )

    fun parseToLrc(rawContent: String, fileName: String = ""): String {
        val trimmed = rawContent.trim()
        if (trimmed.isEmpty()) return ""
        return when {
            fileName.endsWith(".ttml", ignoreCase = true) || trimmed.contains("<tt", ignoreCase = true) ->
                parseTtmlToLrc(trimmed)
            fileName.endsWith(".srt", ignoreCase = true) || trimmed.contains("-->") ->
                parseSrtToLrc(trimmed)
            else -> trimmed
        }
    }

    /**
     * Echo Bug Fix #1:
     * Collapses nested <span> elements and <br/> line breaks inside each TTML <p> element
     * into a single clean LRC line so syllable-split TTML files never drop words after the first span.
     */
    fun parseTtmlToLrc(ttml: String): String {
        val out = StringBuilder()
        for (match in ttmlParagraphRegex.findAll(ttml)) {
            val beginRaw = match.groupValues[1]
            val bodyRaw = match.groupValues[2]
            val timeMs = parseTtmlTimestampMs(beginRaw)
            val cleanedText = bodyRaw
                .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""<[^>]+>"""), "")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (cleanedText.isNotEmpty()) {
                out.append(formatLrcTimestamp(timeMs)).append(cleanedText).append('\n')
            }
        }
        return out.toString().trim()
    }

    fun parseSrtToLrc(srt: String): String {
        val normalized = srt.replace("\r\n", "\n")
        val out = StringBuilder()
        for (match in srtBlockRegex.findAll(normalized)) {
            val startRaw = match.groupValues[1].replace(',', '.')
            val text = match.groupValues[3]
                .replace(Regex("""<[^>]+>"""), "")
                .replace("\n", " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (text.isNotEmpty()) {
                val ms = parseTtmlTimestampMs(startRaw)
                out.append(formatLrcTimestamp(ms)).append(text).append('\n')
            }
        }
        return out.toString().trim()
    }

    private fun parseTtmlTimestampMs(ts: String): Long {
        val clean = ts.trim().removeSuffix("s")
        val parts = clean.split(":")
        return when (parts.size) {
            3 -> {
                val h = parts[0].toLongOrNull() ?: 0L
                val m = parts[1].toLongOrNull() ?: 0L
                val s = parts[2].toDoubleOrNull() ?: 0.0
                ((h * 3600 + m * 60) * 1000L) + (s * 1000.0).toLong()
            }
            2 -> {
                val m = parts[0].toLongOrNull() ?: 0L
                val s = parts[1].toDoubleOrNull() ?: 0.0
                (m * 60 * 1000L) + (s * 1000.0).toLong()
            }
            else -> ((clean.toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
        }
    }

    private fun formatLrcTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val minutes = safe / 60_000L
        val seconds = (safe % 60_000L) / 1000L
        val centis = (safe % 1000L) / 10L
        return "[%02d:%02d.%02d]".format(minutes, seconds, centis)
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 2. Song Editor Screen (Metadata, Lyrics .lrc/.srt/.ttml, Photo Picker Cover)
// ──────────────────────────────────────────────────────────────────────────────

data class SongMetadataOverride(
    val songKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val coverUri: String,
    val customLyrics: String,
    val lyricsOffsetMs: Int,
)

object EchoSongMetadataStore {
    private const val PREF = "echo_song_overrides"

    fun save(context: Context, override: SongMetadataOverride) {
        val json = JSONObject().apply {
            put("title", override.title)
            put("artist", override.artist)
            put("album", override.album)
            put("coverUri", override.coverUri)
            put("customLyrics", override.customLyrics)
            put("lyricsOffsetMs", override.lyricsOffsetMs)
        }.toString()
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(override.songKey, json)
            .apply()
    }

    fun load(context: Context, songKey: String): SongMetadataOverride? {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(songKey, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            SongMetadataOverride(
                songKey = songKey,
                title = o.optString("title"),
                artist = o.optString("artist"),
                album = o.optString("album"),
                coverUri = o.optString("coverUri"),
                customLyrics = o.optString("customLyrics"),
                lyricsOffsetMs = o.optInt("lyricsOffsetMs", 0),
            )
        }.getOrNull()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun SongEditorScreen(
    onBack: () -> Unit,
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val curTitle = playerViewModel.currentSongTitle.value
    val curArtist = playerViewModel.currentSongSinger.value
    val curAlbum = playerViewModel.currentSongAlbum.value
    val curCover = playerViewModel.currentSongCoverUri.value
    val songKey = remember(curTitle, curArtist) {
        "${curTitle.ifBlank { "default" }}|${curArtist.ifBlank { "unknown" }}"
    }

    val existing = remember(songKey) { EchoSongMetadataStore.load(context, songKey) }

    var title by remember(songKey) { mutableStateOf(existing?.title?.ifBlank { curTitle } ?: curTitle) }
    var artist by remember(songKey) { mutableStateOf(existing?.artist?.ifBlank { curArtist } ?: curArtist) }
    var album by remember(songKey) { mutableStateOf(existing?.album?.ifBlank { curAlbum } ?: curAlbum) }
    var coverUri by remember(songKey) { mutableStateOf(existing?.coverUri?.ifBlank { curCover } ?: curCover) }
    var lyrics by remember(songKey) { mutableStateOf(existing?.customLyrics.orEmpty()) }
    var offsetMs by remember(songKey) { mutableIntStateOf(existing?.lyricsOffsetMs ?: 0) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            coverUri = uri.toString()
        }
    }

    val lyricsPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val name = uri.lastPathSegment.orEmpty()
                lyrics = LyricsFileReader.parseToLrc(raw, name)
                Toast.makeText(context, "Imported lyrics (${lyrics.lines().size} lines)", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Could not read lyrics file: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Song Editor", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("song_editor_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (coverUri.isNotBlank()) {
                            GlideImage(
                                model = coverUri,
                                contentDescription = "Cover preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)),
                            )
                        } else {
                            Box(
                                modifier = Modifier.size(72.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = null)
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Custom Artwork", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Zero-permission Android Photo Picker", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            NothingPillButton(
                                text = "Choose Cover",
                                onClick = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier.testTag("song_editor_pick_cover"),
                            )
                        }
                    }
                }
            }

            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text("Track Metadata", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("song_editor_title"),
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = artist,
                            onValueChange = { artist = it },
                            label = { Text("Artist") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("song_editor_artist"),
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = album,
                            onValueChange = { album = it },
                            label = { Text("Album") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("song_editor_album"),
                        )
                    }
                }
            }

            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Custom Lyrics & Sync", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("Supports .lrc, .srt & syllable-collapsed .ttml", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            NothingPillButton(
                                text = "Import File",
                                onClick = { lyricsPicker.launch(arrayOf("*/*")) },
                                modifier = Modifier.testTag("song_editor_import_lyrics"),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("Lyrics Offset: ${if (offsetMs >= 0) "+$offsetMs" else "$offsetMs"} ms", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = offsetMs.toFloat(),
                            onValueChange = { offsetMs = (it / 50f).roundToInt() * 50 },
                            valueRange = -3000f..3000f,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = lyrics,
                            onValueChange = { lyrics = it },
                            label = { Text("LRC / Plain Lyrics") },
                            minLines = 5,
                            maxLines = 10,
                            modifier = Modifier.fillMaxWidth().testTag("song_editor_lyrics"),
                        )
                    }
                }
            }

            item {
                NothingPillButton(
                    text = "Save Track Override",
                    onClick = {
                        EchoSongMetadataStore.save(
                            context,
                            SongMetadataOverride(
                                songKey = songKey,
                                title = title.trim(),
                                artist = artist.trim(),
                                album = album.trim(),
                                coverUri = coverUri.trim(),
                                customLyrics = lyrics,
                                lyricsOffsetMs = offsetMs,
                            ),
                        )
                        if (title.isNotBlank()) {
                            playerViewModel.updateSongState(
                                coverUri.ifBlank { curCover },
                                title.trim(),
                                artist.trim().ifBlank { curArtist },
                                playerViewModel.currentSongPlayingState.value,
                                playerViewModel.currentSongId.value,
                                playerViewModel.currentSongIndex.value,
                                album.trim(),
                            )
                        }
                        Toast.makeText(context, "Saved track metadata & lyrics", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth().testTag("song_editor_save"),
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 3. Ringtone Trimmer (Waveform Range Selector + MediaExtractor/MediaMuxer)
// ──────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RingtoneTrimmerScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedName by remember { mutableStateOf("No audio file selected") }
    var durationMs by remember { mutableStateOf(30_000L) }
    var trimRange by remember { mutableStateOf(0f..1f) }
    var isExporting by remember { mutableStateOf(false) }
    var exportStatus by remember { mutableStateOf("") }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            selectedUri = uri
            selectedName = uri.lastPathSegment?.substringAfterLast('/') ?: "Selected Audio"
            scope.launch(Dispatchers.IO) {
                val extractor = MediaExtractor()
                runCatching {
                    extractor.setDataSource(context, uri, null)
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("audio/") && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                            val durUs = fmt.getLong(MediaFormat.KEY_DURATION)
                            withContext(Dispatchers.Main) {
                                durationMs = (durUs / 1000L).coerceAtLeast(1000L)
                                trimRange = 0f..minOf(1f, 30_000f / durationMs.toFloat())
                            }
                            break
                        }
                    }
                }
                extractor.release()
            }
        }
    }

    val startMs = (trimRange.start * durationMs).toLong()
    val endMs = (trimRange.endInclusive * durationMs).toLong()
    val clipMs = (endMs - startMs).coerceAtLeast(500L)

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Ringtone Trimmer", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("trimmer_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(selectedName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Lossless container trim via Android MediaExtractor + MediaMuxer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        NothingPillButton(
                            text = "Pick Audio Track (.m4a / .mp4 / .aac)",
                            onClick = { audioPicker.launch(arrayOf("audio/*")) },
                            modifier = Modifier.fillMaxWidth().testTag("trimmer_pick_audio"),
                        )
                    }
                }
            }

            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Start: ${formatSecMs(startMs)}", style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                            Text("Clip: ${formatSecMs(clipMs)}", style = MaterialTheme.typography.labelLarge, color = NothingTokens.Red, fontFamily = FontFamily.Monospace)
                            Text("End: ${formatSecMs(endMs)}", style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                        }
                        Spacer(Modifier.height(12.dp))
                        val primary = MaterialTheme.colorScheme.primary
                        val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(92.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                        ) {
                            val bars = 64
                            val spacing = size.width / bars
                            val midY = size.height / 2f
                            for (i in 0 until bars) {
                                val frac = i.toFloat() / bars
                                val amp = (0.2f + 0.72f * abs(sin(i * 0.43f + 0.8f))).coerceIn(0.15f, 0.95f)
                                val halfH = (size.height * 0.42f) * amp
                                val inSelection = frac in trimRange.start..trimRange.endInclusive
                                drawLine(
                                    color = if (inSelection) primary else muted,
                                    start = Offset(i * spacing + spacing / 2f, midY - halfH),
                                    end = Offset(i * spacing + spacing / 2f, midY + halfH),
                                    strokeWidth = (spacing * 0.55f).coerceAtLeast(2f),
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        RangeSlider(
                            value = trimRange,
                            onValueChange = { range ->
                                if (range.endInclusive - range.start >= 0.03f) {
                                    trimRange = range
                                }
                            },
                            valueRange = 0f..1f,
                            modifier = Modifier.fillMaxWidth().testTag("trimmer_range_slider"),
                        )
                        Spacer(Modifier.height(10.dp))
                        NothingPillButton(
                            text = if (isExporting) "Trimming…" else "Export & Share Trimmed Clip",
                            onClick = {
                                val uri = selectedUri
                                if (uri == null) {
                                    Toast.makeText(context, "Select an audio file first", Toast.LENGTH_SHORT).show()
                                    return@NothingPillButton
                                }
                                isExporting = true
                                exportStatus = ""
                                scope.launch(Dispatchers.IO) {
                                    val result = trimAudioSegment(context, uri, startMs * 1000L, endMs * 1000L)
                                    withContext(Dispatchers.Main) {
                                        isExporting = false
                                        result.onSuccess { outFile ->
                                            exportStatus = "Exported: ${outFile.name} (${outFile.length() / 1024} KB)"
                                            runCatching {
                                                val shareUri = FileProvider.getUriForFile(
                                                    context,
                                                    "${context.packageName}.fileprovider",
                                                    outFile,
                                                )
                                                val share = Intent(Intent.ACTION_SEND).apply {
                                                    type = "audio/mp4"
                                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(share, "Share Trimmed Ringtone"))
                                            }
                                        }.onFailure { err ->
                                            exportStatus = "Trim failed (use AAC/M4A/MP4 audio): ${err.message}"
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("trimmer_export"),
                        )
                        if (exportStatus.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(exportStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private fun trimAudioSegment(context: Context, sourceUri: Uri, startUs: Long, endUs: Long): Result<File> = runCatching {
    val outDir = File(context.cacheDir, "ringtones").apply { mkdirs() }
    val outFile = File(outDir, "echo_ringtone_${System.currentTimeMillis()}.m4a")
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    try {
        extractor.setDataSource(context, sourceUri, null)
        var audioTrackIndex = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                audioTrackIndex = i
                audioFormat = fmt
                break
            }
        }
        require(audioTrackIndex >= 0 && audioFormat != null) { "No audio track found" }
        extractor.selectTrack(audioTrackIndex)
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val muxTrack = muxer.addTrack(audioFormat)
        muxer.start()

        val maxBuf = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024)
        } else {
            256 * 1024
        }
        val buf = ByteBuffer.allocate(maxBuf)
        val info = MediaCodec.BufferInfo()

        while (true) {
            info.offset = 0
            info.size = extractor.readSampleData(buf, 0)
            if (info.size < 0) break
            val sampleTimeUs = extractor.sampleTime
            if (sampleTimeUs > endUs) break
            info.presentationTimeUs = (sampleTimeUs - startUs).coerceAtLeast(0L)
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(muxTrack, buf, info)
            extractor.advance()
        }
        outFile
    } finally {
        runCatching { muxer?.stop() }
        runCatching { muxer?.release() }
        runCatching { extractor.release() }
    }
}

private fun formatSecMs(ms: Long): String {
    val totalSec = ms / 1000L
    val m = totalSec / 60L
    val s = totalSec % 60L
    return "%d:%02d".format(m, s)
}

// ──────────────────────────────────────────────────────────────────────────────
// 4. Song DNA Screen (Real Wikipedia REST API + BeatAnalyzer Harmonic Telemetry)
// ──────────────────────────────────────────────────────────────────────────────

data class WikiSummary(
    val title: String,
    val description: String,
    val extract: String,
    val thumbnailUrl: String?,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun SongDnaScreen(
    onBack: () -> Unit,
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val currentTitle = playerViewModel.currentSongTitle.value.ifBlank { "Now Playing" }
    val currentArtist = playerViewModel.currentSongSinger.value.ifBlank { "Music" }
    val currentAlbum = playerViewModel.currentSongAlbum.value

    var wikiSummary by remember { mutableStateOf<WikiSummary?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    val analysis = remember(currentTitle, currentArtist) {
        BeatAnalyzer.analyzeTrack(
            SongsModel(
                id = (currentTitle + currentArtist).hashCode(),
                title = currentTitle,
                album = currentAlbum,
                singer = currentArtist,
                coverUri = "",
                url = "",
                durationMs = 210_000,
            ),
        )
    }

    LaunchedEffect(currentArtist, currentTitle) {
        isLoading = true
        wikiSummary = withContext(Dispatchers.IO) {
            fetchWikipediaSummary(currentArtist) ?: fetchWikipediaSummary(currentTitle)
        }
        isLoading = false
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Song DNA", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("song_dna_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Biotech, contentDescription = null, tint = NothingTokens.Red)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(currentTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    buildString {
                                        append(currentArtist)
                                        if (currentAlbum.isNotBlank()) append(" • ").append(currentAlbum)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            DnaMetricTile("TEMPO", "${analysis.bpm.roundToInt()} BPM")
                            DnaMetricTile("CAMELOT", analysis.camelotKey)
                            DnaMetricTile("ENERGY", "${(analysis.energy * 100).roundToInt()}%")
                        }
                    }
                }
            }

            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text("Artist & Track Lore (Wikipedia)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        when {
                            isLoading -> Text("Fetching Wikipedia knowledge card…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            wikiSummary != null -> {
                                val w = wikiSummary!!
                                if (!w.thumbnailUrl.isNullOrBlank()) {
                                    GlideImage(
                                        model = w.thumbnailUrl,
                                        contentDescription = w.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp)),
                                    )
                                    Spacer(Modifier.height(10.dp))
                                }
                                Text(w.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                if (w.description.isNotBlank()) {
                                    Text(w.description, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(w.extract, style = MaterialTheme.typography.bodyMedium)
                            }
                            else -> Text("No Wikipedia summary found for \"$currentArtist\". Play a song to inspect its harmonic & artist DNA.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DnaMetricTile(label: String, value: String) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}

private fun fetchWikipediaSummary(query: String): WikiSummary? = runCatching {
    val clean = query.substringBefore(",").substringBefore("feat.").trim()
    if (clean.isBlank()) return null
    val encoded = URLEncoder.encode(clean.replace(' ', '_'), "UTF-8")
    val conn = (URL("https://en.wikipedia.org/api/rest_v1/page/summary/$encoded").openConnection() as HttpURLConnection).apply {
        connectTimeout = 5000
        readTimeout = 5000
        setRequestProperty("User-Agent", "SpotUI-EchoDNA/1.0")
    }
    if (conn.responseCode !in 200..299) return null
    val body = conn.inputStream.bufferedReader().use { it.readText() }
    val json = JSONObject(body)
    val extract = json.optString("extract")
    if (extract.isBlank()) return null
    WikiSummary(
        title = json.optString("title", clean),
        description = json.optString("description"),
        extract = extract,
        thumbnailUrl = json.optJSONObject("thumbnail")?.optString("source"),
    )
}.getOrNull()

// ──────────────────────────────────────────────────────────────────────────────
// 5. CSV & M3U / M3U8 Playlist Importer (with Column Mapping -> LocalPlaylistPref)
// ──────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CsvM3uImportScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var playlistName by remember { mutableStateOf("Imported Echo Playlist") }
    var rawText by remember { mutableStateOf("") }
    var fileType by remember { mutableStateOf("CSV") }
    var titleColIndex by remember { mutableIntStateOf(0) }
    var artistColIndex by remember { mutableIntStateOf(1) }
    var albumColIndex by remember { mutableIntStateOf(2) }
    var previewSongs by remember { mutableStateOf<List<SongsModel>>(emptyList()) }

    fun rebuildPreview() {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) {
            previewSongs = emptyList()
            return
        }
        previewSongs = if (fileType == "M3U" || lines.first().startsWith("#EXTM3U", ignoreCase = true)) {
            parseM3uSongs(lines)
        } else {
            parseCsvSongs(lines, titleColIndex, artistColIndex, albumColIndex)
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val name = uri.lastPathSegment?.substringAfterLast('/') ?: "playlist"
                playlistName = name.substringBeforeLast('.').ifBlank { "Imported Playlist" }
                fileType = if (name.endsWith(".m3u", true) || name.endsWith(".m3u8", true)) "M3U" else "CSV"
                rawText = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                rebuildPreview()
            }.onFailure {
                Toast.makeText(context, "Could not open file: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("CSV & M3U Importer", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("csv_import_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Import Playlist File", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("Supports Spotify/Exportify .csv and .m3u/.m3u8 playlists", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        NothingPillButton(
                            text = "Choose .CSV or .M3U8 File",
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth().testTag("csv_import_pick"),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = playlistName,
                            onValueChange = { playlistName = it },
                            label = { Text("Destination Playlist Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (fileType == "CSV") {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = titleColIndex.toString(),
                                    onValueChange = { titleColIndex = it.toIntOrNull()?.coerceIn(0, 20) ?: 0; rebuildPreview() },
                                    label = { Text("Title Col") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = artistColIndex.toString(),
                                    onValueChange = { artistColIndex = it.toIntOrNull()?.coerceIn(0, 20) ?: 1; rebuildPreview() },
                                    label = { Text("Artist Col") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = albumColIndex.toString(),
                                    onValueChange = { albumColIndex = it.toIntOrNull()?.coerceIn(0, 20) ?: 2; rebuildPreview() },
                                    label = { Text("Album Col") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            if (previewSongs.isNotEmpty()) {
                item {
                    NothingPillButton(
                        text = "Import ${previewSongs.size} Tracks into SpotUI Library",
                        onClick = {
                            LocalPlaylistPref.createPlaylistWithSongs(
                                context,
                                playlistName.trim().ifBlank { "Imported Playlist" },
                                previewSongs,
                            )
                            Toast.makeText(context, "Created playlist with ${previewSongs.size} tracks", Toast.LENGTH_SHORT).show()
                            onBack()
                        },
                        modifier = Modifier.fillMaxWidth().testTag("csv_import_commit"),
                    )
                }
                items(previewSongs.take(40)) { song ->
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(song.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${song.singer} • ${song.album}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

private fun parseCsvSongs(lines: List<String>, titleCol: Int, artistCol: Int, albumCol: Int): List<SongsModel> {
    val startIdx = if (lines.first().contains("track", true) || lines.first().contains("title", true)) 1 else 0
    return lines.drop(startIdx).mapIndexedNotNull { idx, line ->
        val cols = splitCsvLine(line)
        val title = cols.getOrNull(titleCol)?.trim().orEmpty()
        if (title.isBlank()) return@mapIndexedNotNull null
        val artist = cols.getOrNull(artistCol)?.trim().orEmpty().ifBlank { "Unknown Artist" }
        val album = cols.getOrNull(albumCol)?.trim().orEmpty()
        SongsModel(
            id = (title + artist).hashCode(),
            title = title,
            album = album,
            singer = artist,
            coverUri = "",
            url = "search://${URLEncoder.encode("$title $artist", "UTF-8")}",
            spotifyTrackId = "",
        )
    }
}

private fun splitCsvLine(line: String): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var inQuotes = false
    for (ch in line) {
        when {
            ch == '"' -> inQuotes = !inQuotes
            ch == ',' && !inQuotes -> {
                out.add(cur.toString())
                cur.clear()
            }
            else -> cur.append(ch)
        }
    }
    out.add(cur.toString())
    return out
}

private fun parseM3uSongs(lines: List<String>): List<SongsModel> {
    val out = mutableListOf<SongsModel>()
    var pendingTitle: String? = null
    var pendingArtist: String? = null
    for (line in lines) {
        if (line.startsWith("#EXTINF:", ignoreCase = true)) {
            val info = line.substringAfter(",", "")
            if (info.contains(" - ")) {
                pendingArtist = info.substringBefore(" - ").trim()
                pendingTitle = info.substringAfter(" - ").trim()
            } else {
                pendingTitle = info.trim()
                pendingArtist = "Unknown Artist"
            }
        } else if (!line.startsWith("#")) {
            val title = pendingTitle?.ifBlank { null } ?: line.substringAfterLast('/').substringBeforeLast('.')
            val artist = pendingArtist?.ifBlank { null } ?: "Local Track"
            out.add(
                SongsModel(
                    id = (title + line).hashCode(),
                    title = title,
                    album = "M3U Import",
                    singer = artist,
                    coverUri = "",
                    url = line,
                ),
            )
            pendingTitle = null
            pendingArtist = null
        }
    }
    return out
}

// ──────────────────────────────────────────────────────────────────────────────
// 6. Blocked Artists & Disliked Songs Manager
// ──────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedContentScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { SpotUIDatabase.getInstance(context).echoTasteDao() }
    var exclusions by remember { mutableStateOf<List<RecommendationExclusionEntity>>(emptyList()) }
    var newArtistInput by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        exclusions = withContext(Dispatchers.IO) { dao.getAllExclusions() }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Blocked Content", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("blocked_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text("Block Artist from Recommendations & Flow", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = newArtistInput,
                            onValueChange = { newArtistInput = it },
                            label = { Text("Artist name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("blocked_artist_input"),
                        )
                        Spacer(Modifier.height(8.dp))
                        NothingPillButton(
                            text = "Add to Blocklist",
                            onClick = {
                                val clean = newArtistInput.trim()
                                if (clean.isNotEmpty()) {
                                    scope.launch(Dispatchers.IO) {
                                        dao.upsertExclusion(
                                            RecommendationExclusionEntity(
                                                targetId = "artist:${clean.lowercase()}",
                                                kind = "ARTIST",
                                                label = clean,
                                                reason = "BLOCKED",
                                            ),
                                        )
                                        val refreshed = dao.getAllExclusions()
                                        withContext(Dispatchers.Main) {
                                            exclusions = refreshed
                                            newArtistInput = ""
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("blocked_artist_add"),
                        )
                    }
                }
            }

            if (exclusions.isEmpty()) {
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "No blocked artists or excluded tracks yet. Use \"Not Interested\" in Music Flow or add an artist above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(exclusions, key = { it.targetId }) { item ->
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Block, contentDescription = null, tint = NothingTokens.Red)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                Text("${item.kind} • ${item.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        dao.removeExclusion(item.targetId)
                                        val refreshed = dao.getAllExclusions()
                                        withContext(Dispatchers.Main) { exclusions = refreshed }
                                    }
                                },
                                modifier = Modifier.testTag("blocked_remove_${item.targetId}"),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Unblock")
                            }
                        }
                    }
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 7. Live Service Uptime & Latency Monitor
// ──────────────────────────────────────────────────────────────────────────────

data class ServiceHealthCheck(
    val name: String,
    val url: String,
    val reachable: Boolean = false,
    val httpCode: Int = 0,
    val latencyMs: Long = -1L,
    val checked: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UptimeMonitorScreen(
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val defaultServices = remember {
        listOf(
            ServiceHealthCheck("YouTube Music", "https://music.youtube.com/"),
            ServiceHealthCheck("LRCLIB Lyrics", "https://lrclib.net/api/get?track_name=test&artist_name=test"),
            ServiceHealthCheck("YouLyPlus Lyrics", "https://lyricsplus.prjktla.workers.dev/"),
            ServiceHealthCheck("Unison Lyrics", "https://api.unison.fm/"),
            ServiceHealthCheck("SponsorBlock API", "https://sponsor.ajay.app/api/status"),
            ServiceHealthCheck("ListenBrainz API", "https://api.listenbrainz.org/1/stats/sitewide/artists"),
            ServiceHealthCheck("Wikipedia Song DNA", "https://en.wikipedia.org/api/rest_v1/page/summary/Music"),
        )
    }

    var checks by remember { mutableStateOf(defaultServices) }
    var isScanning by remember { mutableStateOf(false) }

    fun runChecks() {
        isScanning = true
        scope.launch(Dispatchers.IO) {
            val updated = defaultServices.map { svc ->
                async {
                    val start = System.currentTimeMillis()
                    val code = runCatching {
                        val conn = (URL(svc.url).openConnection() as HttpURLConnection).apply {
                            requestMethod = "HEAD"
                            connectTimeout = 4500
                            readTimeout = 4500
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "SpotUI-Uptime/1.0")
                        }
                        conn.responseCode
                    }.getOrDefault(-1)
                    val elapsed = System.currentTimeMillis() - start
                    svc.copy(
                        reachable = code in 100..499,
                        httpCode = code,
                        latencyMs = elapsed,
                        checked = true,
                    )
                }
            }.awaitAll()
            withContext(Dispatchers.Main) {
                checks = updated
                isScanning = false
            }
        }
    }

    LaunchedEffect(Unit) { runChecks() }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Service Uptime", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("uptime_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { if (!isScanning) runChecks() }, modifier = Modifier.testTag("uptime_refresh")) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh status")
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
            items(checks) { svc ->
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.NetworkCheck,
                            contentDescription = null,
                            tint = when {
                                !svc.checked -> MaterialTheme.colorScheme.onSurfaceVariant
                                svc.reachable -> Color(0xFF1DB954)
                                else -> NothingTokens.Red
                            },
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(svc.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                if (!svc.checked) "Pinging…" else if (svc.reachable) "HTTP ${svc.httpCode} • ${svc.latencyMs} ms" else "Unreachable (${svc.latencyMs} ms)",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        NothingStatusPill(
                            label = when {
                                !svc.checked -> "WAIT"
                                svc.reachable -> "ONLINE"
                                else -> "DOWN"
                            },
                            active = svc.checked && svc.reachable,
                        )
                    }
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 8. Binder-Safe Widget Bitmap Helper (Echo Bug Fix #25)
// ──────────────────────────────────────────────────────────────────────────────

object EchoWidgetBitmapHelper {
    private const val MAX_WIDGET_ART_PX = 256

    /**
     * Downscales widget cover art safely under 256px so RemoteViews / Glance Binder IPC
     * never throws TransactionTooLargeException or blanks out adaptive widgets.
     */
    fun decodeBinderSafeBitmap(bytes: ByteArray): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (maxDim / sample > MAX_WIDGET_ART_PX * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        if (decoded.width <= MAX_WIDGET_ART_PX && decoded.height <= MAX_WIDGET_ART_PX) {
            decoded
        } else {
            val scale = MAX_WIDGET_ART_PX.toFloat() / maxOf(decoded.width, decoded.height)
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).roundToInt().coerceAtLeast(1),
                (decoded.height * scale).roundToInt().coerceAtLeast(1),
                true,
            )
        }
    }.getOrNull()
}
