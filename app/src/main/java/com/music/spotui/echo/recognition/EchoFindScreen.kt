package com.music.spotui.echo.recognition

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.harmber2.suadat.shazamkit.Shazam
import com.harmber2.suadat.shazamkit.ShazamSignatureGenerator
import com.harmber2.suadat.shazamkit.models.RecognitionResult
import com.music.spotui.MainActivity
import com.music.spotui.data.db.SpotUIDatabase
import com.music.spotui.echo.taste.RecognitionHistoryEntity
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.echo.theme.NothingTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

sealed class EchoFindState {
    data object Idle : EchoFindState()
    data class Listening(val elapsedSec: Int) : EchoFindState()
    data object Matching : EchoFindState()
    data class Matched(val result: RecognitionResult) : EchoFindState()
    data class Error(val message: String) : EchoFindState()
}

/**
 * Quick Settings Tile that launches SpotUI directly into Echo Find song recognition.
 */
class MusicRecognizerTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "Echo Find"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = "Identify playing song"
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_ECHO_FIND
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = android.app.PendingIntent.getActivity(
                this,
                9104,
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        const val ACTION_OPEN_ECHO_FIND = "com.music.spotui.action.OPEN_ECHO_FIND"
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun EchoFindScreen(
    onBack: () -> Unit,
    onSearchMatchedSong: (query: String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { SpotUIDatabase.getInstance(context).echoTasteDao() }
    val history by dao.observeRecognitionHistory().collectAsState(initial = emptyList())

    var state by remember { mutableStateOf<EchoFindState>(EchoFindState.Idle) }
    var audioLevel by remember { mutableFloatStateOf(0f) }
    var listenJob by remember { mutableStateOf<Job?>(null) }

    fun stopListening() {
        listenJob?.cancel()
        listenJob = null
        audioLevel = 0f
        if (state is EchoFindState.Listening || state is EchoFindState.Matching) {
            state = EchoFindState.Idle
        }
    }

    @SuppressLint("MissingPermission")
    fun startRecognitionSession() {
        listenJob?.cancel()
        listenJob = scope.launch(Dispatchers.IO) {
            var recorder: AudioRecord? = null
            try {
                val sampleRate = 16000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(sampleRate * 2)

                recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2,
                )

                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    withContext(Dispatchers.Main) {
                        state = EchoFindState.Error("Microphone unavailable on this device.")
                    }
                    return@launch
                }

                val generator = ShazamSignatureGenerator(maxTimeSeconds = 3.5, maxPeaks = 255)
                val readBuffer = ShortArray(2048)
                val startMs = System.currentTimeMillis()
                val maxListenMs = 12_000L
                var matched: RecognitionResult? = null
                var lastError: String? = null
                var nextCheckAtMs = 3_600L

                recorder.startRecording()
                withContext(Dispatchers.Main) { state = EchoFindState.Listening(0) }

                while (isActive && System.currentTimeMillis() - startMs < maxListenMs && matched == null) {
                    val read = recorder.read(readBuffer, 0, readBuffer.size)
                    if (read > 0) {
                        val chunk = if (read == readBuffer.size) readBuffer else readBuffer.copyOf(read)
                        generator.feedPcm16Mono(chunk)
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val v = readBuffer[i] / 32768.0
                            sumSq += v * v
                        }
                        val rms = sqrt(sumSq / read).toFloat().coerceIn(0f, 1f)
                        val elapsedMs = System.currentTimeMillis() - startMs
                        withContext(Dispatchers.Main) {
                            audioLevel = (rms * 3.2f).coerceIn(0f, 1f)
                            state = EchoFindState.Listening((elapsedMs / 1000L).toInt())
                        }

                        if (elapsedMs >= nextCheckAtMs) {
                            nextCheckAtMs += 3_200L
                            val sig = generator.nextSignatureOrNull()
                            if (sig != null) {
                                withContext(Dispatchers.Main) { state = EchoFindState.Matching }
                                val res = Shazam.recognize(sig.uri, sig.sampleDurationMs)
                                res.onSuccess { found ->
                                    if (found.title.isNotBlank()) {
                                        matched = found
                                    }
                                }.onFailure { err ->
                                    lastError = err.message
                                }
                            }
                        }
                    }
                }

                val finalMatch = matched
                if (finalMatch != null) {
                    dao.insertRecognition(
                        RecognitionHistoryEntity(
                            title = finalMatch.title,
                            artist = finalMatch.artist,
                            album = finalMatch.album.orEmpty(),
                            coverUrl = finalMatch.coverArtHqUrl ?: finalMatch.coverArtUrl,
                            matchedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    withContext(Dispatchers.Main) {
                        audioLevel = 0f
                        state = EchoFindState.Matched(finalMatch)
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        audioLevel = 0f
                        state = EchoFindState.Error(lastError ?: "No match found. Hold closer to the audio source and try again.")
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    audioLevel = 0f
                    state = EchoFindState.Error(t.message ?: "Recognition failed.")
                }
            } finally {
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startRecognitionSession()
        } else {
            state = EchoFindState.Error("Microphone permission is required for Echo Find.")
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            listenJob?.cancel()
            listenJob = null
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "echo_find_sonar")
    val sonarPhase by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sonar_phase",
    )

    val isActiveListening = state is EchoFindState.Listening || state is EchoFindState.Matching

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Echo Find", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { stopListening(); onBack() }, modifier = Modifier.testTag("echo_find_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    NothingStatusPill(
                        label = if (isActiveListening) "LISTENING" else "SHAZAMKIT",
                        active = isActiveListening,
                    )
                    Spacer(Modifier.width(12.dp))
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
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier.size(210.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val accent = if (isActiveListening) NothingTokens.Red else MaterialTheme.colorScheme.primary
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val maxR = size.minDimension / 2f
                                if (isActiveListening) {
                                    for (ring in 0..2) {
                                        val phase = (sonarPhase + ring * 0.33f) % 1f
                                        val radius = maxR * (0.42f + 0.56f * phase) * (0.9f + audioLevel * 0.2f)
                                        val alpha = (1f - phase) * 0.55f
                                        drawCircle(
                                            color = accent.copy(alpha = alpha),
                                            radius = radius,
                                            style = Stroke(width = 3.dp.toPx()),
                                        )
                                    }
                                } else {
                                    drawCircle(
                                        color = accent.copy(alpha = 0.2f),
                                        radius = maxR * 0.62f,
                                        style = Stroke(width = 2.dp.toPx()),
                                    )
                                }
                            }

                            Surface(
                                onClick = {
                                    if (isActiveListening) {
                                        stopListening()
                                    } else {
                                        val hasMic = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO,
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasMic) {
                                            startRecognitionSession()
                                        } else {
                                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                },
                                modifier = Modifier.size(112.dp).testTag("echo_find_trigger"),
                                shape = CircleShape,
                                color = if (isActiveListening) NothingTokens.Red else MaterialTheme.colorScheme.primary,
                                shadowElevation = 8.dp,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isActiveListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                        contentDescription = if (isActiveListening) "Stop listening" else "Tap to identify song",
                                        tint = Color.White,
                                        modifier = Modifier.size(44.dp),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        val statusTitle = when (val s = state) {
                            EchoFindState.Idle -> "Tap to identify playing music"
                            is EchoFindState.Listening -> "Listening to audio… (${s.elapsedSec}s)"
                            EchoFindState.Matching -> "Matching acoustic fingerprint…"
                            is EchoFindState.Matched -> "Track identified!"
                            is EchoFindState.Error -> "Could not identify"
                        }
                        Text(statusTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        val subtitle = when (val s = state) {
                            is EchoFindState.Error -> s.message
                            is EchoFindState.Listening -> "16 kHz FFT constellation active • Keep mic unobstructed"
                            else -> "Uses on-device DejaVu fingerprinting + Quick Settings Tile support"
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val currentMatch = (state as? EchoFindState.Matched)?.result
            if (currentMatch != null) {
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val art = currentMatch.coverArtHqUrl ?: currentMatch.coverArtUrl
                                if (!art.isNullOrBlank()) {
                                    GlideImage(
                                        model = art,
                                        contentDescription = currentMatch.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(68.dp).clip(RoundedCornerShape(14.dp)),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.size(68.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.GraphicEq, contentDescription = null)
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(currentMatch.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(currentMatch.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    currentMatch.album?.takeIf { it.isNotBlank() }?.let { alb ->
                                        Text(alb, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            NothingPillButton(
                                text = "Open in SpotUI Search",
                                onClick = { onSearchMatchedSong("${currentMatch.title} ${currentMatch.artist}") },
                                modifier = Modifier.fillMaxWidth().testTag("echo_find_open_match"),
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text("Recognition History (${history.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
            }

            if (history.isEmpty()) {
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Songs you identify with Echo Find are saved here automatically for quick replay.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(history, key = { it.id }) { item ->
                    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
                    NothingCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSearchMatchedSong("${item.title} ${item.artist}") },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!item.coverUrl.isNullOrBlank()) {
                                GlideImage(
                                    model = item.coverUrl,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                                )
                            } else {
                                Box(
                                    modifier = Modifier.size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.GraphicEq, contentDescription = null)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.artist} • ${fmt.format(Date(item.matchedAtMs))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onSearchMatchedSong("${item.title} ${item.artist}") },
                                modifier = Modifier.testTag("echo_find_search_${item.id}"),
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = "Search track")
                            }
                            IconButton(
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        dao.deleteRecognition(item.id)
                                        withContext(Dispatchers.Main) {
                                            Toast.makeText(context, "Removed from history", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("echo_find_delete_${item.id}"),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete entry")
                            }
                        }
                    }
                }
            }
        }
    }
}
