package com.music.spotui.echo.theme

import android.app.Activity
import android.content.Context
import android.view.WindowManager
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object AmbientModePreferences {
    private const val PREF = "echo_ambient_mode"
    fun keepScreenOn(context: Context): Boolean = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("keep_on", true)
    fun setKeepScreenOn(context: Context, v: Boolean) { context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("keep_on", v).apply() }
    fun showClock(context: Context): Boolean = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("show_clock", true)
    fun setShowClock(context: Context, v: Boolean) { context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("show_clock", v).apply() }
    fun glowIntensity(context: Context): Float = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getFloat("glow", 0.72f)
    fun setGlowIntensity(context: Context, v: Float) { context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putFloat("glow", v.coerceIn(0.1f, 1f)).apply() }
}

@Composable
fun AmbientGlowBackground(
    primaryColor: Color,
    secondaryColor: Color,
    intensity: Float = 0.75f,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "ambient_mesh")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart),
        label = "ambient_angle",
    )
    Canvas(modifier = modifier.fillMaxSize().background(Color(0xFF04060B))) {
        val cx1 = size.width * (0.35f + 0.18f * cos(angle))
        val cy1 = size.height * (0.30f + 0.14f * sin(angle))
        val cx2 = size.width * (0.68f + 0.18f * sin(angle * 0.8f))
        val cy2 = size.height * (0.72f + 0.15f * cos(angle * 0.8f))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryColor.copy(alpha = 0.55f * intensity), Color.Transparent),
                center = Offset(cx1, cy1),
                radius = size.maxDimension * 0.65f,
            ),
            radius = size.maxDimension * 0.65f,
            center = Offset(cx1, cy1),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryColor.copy(alpha = 0.48f * intensity), Color.Transparent),
                center = Offset(cx2, cy2),
                radius = size.maxDimension * 0.62f,
            ),
            radius = size.maxDimension * 0.62f,
            center = Offset(cx2, cy2),
        )
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun AmbientModeScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val playerViewModel: PlayerViewModel = hiltViewModel()
    val title by playerViewModel.currentSongTitle
    val artist by playerViewModel.currentSongSinger
    val cover by playerViewModel.currentSongCoverUri
    val isPlaying by playerViewModel.currentSongPlayingState
    val queue by playerViewModel.queue

    val keepOn = remember { AmbientModePreferences.keepScreenOn(context) }
    val showClock = remember { AmbientModePreferences.showClock(context) }
    val glow = remember { AmbientModePreferences.glowIntensity(context) }

    var controlsVisible by remember { mutableStateOf(true) }
    var timeText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            timeText = fmt.format(Date())
            delay(10_000L)
        }
    }

    DisposableEffect(keepOn) {
        val activity = context as? Activity
        if (keepOn) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (keepOn) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable { controlsVisible = !controlsVisible },
    ) {
        AmbientGlowBackground(
            primaryColor = Color(0xFF38BDF8),
            secondaryColor = Color(0xFF9333EA),
            intensity = glow,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showClock) {
                    Text(
                        text = timeText,
                        fontFamily = NothingTokens.DotMatrixFont,
                        fontSize = 28.sp,
                        color = Color.White.copy(alpha = 0.88f),
                    )
                } else {
                    Spacer(Modifier.size(1.dp))
                }
                IconButton(onClick = onClose, modifier = Modifier.testTag("ambient_close_btn")) {
                    Icon(Icons.Rounded.Close, contentDescription = "Exit Ambient Mode", tint = Color.White)
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (cover.isNotBlank()) {
                    GlideImage(
                        model = cover,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(260.dp)
                            .clip(RoundedCornerShape(28.dp)),
                    )
                }
                Spacer(Modifier.height(28.dp))
                Text(
                    text = title.ifBlank { "Ambient Listening" },
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = artist.ifBlank { "Tap anywhere to toggle controls" },
                    fontSize = 16.sp,
                    color = Color.White.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (controlsVisible) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { playerViewModel.playPreviousSong(queue, context) },
                        modifier = Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)),
                    ) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Color.White)
                    }
                    IconButton(
                        onClick = {
                            playerViewModel.setPlaying(!isPlaying)
                        },
                        modifier = Modifier.size(68.dp).clip(CircleShape).background(Color.White),
                    ) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.Black,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    IconButton(
                        onClick = { playerViewModel.playNextSongs(queue, context) },
                        modifier = Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)),
                    ) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White)
                    }
                }
            } else {
                Spacer(Modifier.height(68.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmbientSettingsScreen(
    onBack: () -> Unit,
    onLaunchAmbient: () -> Unit,
) {
    val context = LocalContext.current
    var keepOn by remember { mutableStateOf(AmbientModePreferences.keepScreenOn(context)) }
    var showClock by remember { mutableStateOf(AmbientModePreferences.showClock(context)) }
    var glow by remember { mutableStateOf(AmbientModePreferences.glowIntensity(context)) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Ambient Mode") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("ambient_settings_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            NothingPillButton(
                text = "Launch Ambient Display Now",
                onClick = onLaunchAmbient,
                modifier = Modifier.fillMaxWidth().testTag("launch_ambient_btn"),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Keep Screen Awake", fontWeight = FontWeight.Medium)
                Switch(checked = keepOn, onCheckedChange = { keepOn = it; AmbientModePreferences.setKeepScreenOn(context, it) })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Show Dot-Matrix Clock", fontWeight = FontWeight.Medium)
                Switch(checked = showClock, onCheckedChange = { showClock = it; AmbientModePreferences.setShowClock(context, it) })
            }
            Column {
                Text("Ambient Mesh Glow: ${(glow * 100).toInt()}%", fontWeight = FontWeight.Medium)
                Slider(value = glow, onValueChange = { glow = it; AmbientModePreferences.setGlowIntensity(context, it) }, valueRange = 0.1f..1f)
            }
        }
    }
}
