@file:Suppress("TooManyFunctions", "LongMethod", "MagicNumber")

package com.music.spotui.accessibility

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SpatialAudio
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.audio.EqPresetCatalog
import com.music.spotui.data.preferences.Spatial8dMotionMode
import com.music.spotui.data.preferences.SpatialProfile
import com.music.spotui.di.RepeatMode
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun FloaterPlayerPanel(
    state: FloaterUiModel,
    callbacks: FloaterCallbacks,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var seeking by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(0f) }
    val dur = state.durationMs.coerceAtLeast(1L)
    val sliderPos = if (seeking) dragPos else (state.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExpressivePanelCard(title = "Active Output Route", accentColor = cs.primary) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = cs.primaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.audioDeviceName,
                        color = cs.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${state.audioRouteLabel} · ${state.sourceLabel} · ${state.qualityLabel}",
                        color = cs.onSurfaceVariant,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        ExpressivePanelCard(title = "Track Scrubber", accentColor = cs.secondary) {
            Slider(
                value = sliderPos,
                onValueChange = {
                    callbacks.onInteraction()
                    seeking = true
                    dragPos = it
                },
                onValueChangeFinished = {
                    seeking = false
                    callbacks.onHaptic(false)
                    callbacks.onSeekTo((dragPos * dur).toLong())
                },
                colors = SliderDefaults.colors(
                    thumbColor = cs.primary,
                    activeTrackColor = cs.primary,
                    inactiveTrackColor = cs.surfaceContainerHighest,
                ),
                modifier = Modifier.fillMaxWidth().testTag("floater_track_scrubber"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatFloaterDuration(if (seeking) (dragPos * dur).toLong() else state.positionMs),
                    color = cs.primary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = formatFloaterDuration(state.durationMs),
                    color = cs.onSurfaceVariant,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = { callbacks.onHaptic(false); callbacks.onSeekBy(-10_000L) },
                    shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp, topEnd = 10.dp, bottomEnd = 10.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("floater_rew10"),
                ) {
                    Icon(Icons.Rounded.Replay10, contentDescription = "Rewind 10s", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("-10s", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                FilledTonalButton(
                    onClick = { callbacks.onHaptic(false); callbacks.onSeekBy(10_000L) },
                    shape = RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp, topEnd = 20.dp, bottomEnd = 20.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("floater_fwd10"),
                ) {
                    Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10s", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("+10s", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        ExpressivePanelCard(title = "Queue Modes", accentColor = cs.tertiary) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.isShuffled,
                    onClick = { callbacks.onHaptic(true); callbacks.onToggleShuffle() },
                    leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text(if (state.isShuffled) "Shuffle On" else "Shuffle", fontSize = 11.5.sp) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = state.repeatMode != RepeatMode.OFF,
                    onClick = { callbacks.onHaptic(true); callbacks.onCycleRepeat() },
                    leadingIcon = {
                        Icon(
                            if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                    },
                    label = {
                        Text(
                            when (state.repeatMode) {
                                RepeatMode.OFF -> "Loop Off"
                                RepeatMode.ALL -> "Loop All"
                                RepeatMode.ONE -> "Loop One"
                            },
                            fontSize = 11.5.sp,
                        )
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
            }
        }
    }
}

@Composable
internal fun FloaterQueuePanel(
    state: FloaterUiModel,
    callbacks: FloaterCallbacks,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Up Next (${state.queue.size})",
                color = cs.onSurface,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(
                onClick = { callbacks.onHaptic(false); callbacks.onShuffleUpcomingQueue() },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("floater_queue_shuffle"),
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle upcoming", modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Mix", fontSize = 11.sp)
            }
            FilledTonalButton(
                onClick = { callbacks.onHaptic(false); callbacks.onDeduplicateQueue() },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("floater_queue_dedupe"),
            ) {
                Icon(Icons.Rounded.ClearAll, contentDescription = "Remove duplicates", modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Dedupe", fontSize = 11.sp)
            }
        }

        if (state.queue.isEmpty()) {
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = cs.primary)
                    Text("Queue is empty", color = cs.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("Start any track in SpotUI to inspect & jump the queue here.", color = cs.onSurfaceVariant, fontSize = 11.sp)
                }
            }
        } else {
            val preview = state.queue.take(30)
            preview.forEachIndexed { idx, song ->
                val isCurrent = idx == state.activeQueueIndex
                Surface(
                    onClick = { callbacks.onHaptic(true); callbacks.onPlayQueueIndex(idx) },
                    color = if (isCurrent) cs.primaryContainer else cs.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    border = if (isCurrent) BorderStroke(1.2.dp, cs.primary.copy(alpha = 0.65f)) else null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("floater_queue_item_$idx"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (isCurrent) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = if (isCurrent) cs.onPrimaryContainer else cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title.ifBlank { "Unknown Track" },
                                color = if (isCurrent) cs.onPrimaryContainer else cs.onSurface,
                                fontSize = 12.sp,
                                fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = song.singer.ifBlank { "Artist" },
                                color = if (isCurrent) cs.onPrimaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FloaterEqPanel(
    state: FloaterUiModel,
    callbacks: FloaterCallbacks,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val bandValues = listOf(
        state.bandSubBass,
        state.bandBass,
        state.bandLowMid,
        state.bandVocal,
        state.bandHighMid,
        state.bandTreble,
        state.bandBrilliance,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExpressiveToggleCard(
            title = "7-Band Studio Equalizer",
            subtitle = "Preset: ${state.eqPresetName}",
            checked = state.eqEnabled,
            onCheckedChange = { callbacks.onHaptic(true); callbacks.onToggleEq(it) },
            testTag = "floater_eq_master_switch",
        )

        // Interactive Live 7-Band Frequency Curve Visualizer
        ExpressivePanelCard(title = "Frequency Response Curve", accentColor = cs.primary) {
            EqResponseCurveCanvas(
                bands = bandValues,
                enabled = state.eqEnabled,
                primary = cs.primary,
                tertiary = cs.tertiary,
                gridColor = cs.outlineVariant.copy(alpha = 0.4f),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            EqPresetCatalog.presets.forEach { curve ->
                val selected = state.eqPresetName.equals(curve.name, ignoreCase = true)
                FilterChip(
                    selected = selected,
                    onClick = { callbacks.onHaptic(true); callbacks.onSelectEqPreset(curve.name) },
                    label = { Text(curve.name, fontSize = 11.sp) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        ExpressivePanelCard(title = "Parametric Bands", accentColor = cs.primary) {
            val bands = listOf(
                Triple("32Hz Sub", 0, state.bandSubBass),
                Triple("64Hz Bass", 1, state.bandBass),
                Triple("250Hz Warmth", 2, state.bandLowMid),
                Triple("1kHz Vocal", 3, state.bandVocal),
                Triple("4kHz Presence", 4, state.bandHighMid),
                Triple("10kHz Treble", 5, state.bandTreble),
                Triple("16kHz Brilliance", 6, state.bandBrilliance),
            )
            bands.forEach { (label, index, value) ->
                val dbText = formatEqSliderDb(value)
                ExpressiveSliderRow(
                    label = label,
                    valueText = dbText,
                    value = value / 100f,
                    onValueChange = { callbacks.onInteraction(); callbacks.onEqBandChange(index, it * 100f) },
                )
            }
        }

        ExpressivePanelCard(title = "Dynamics & Preamp", accentColor = cs.tertiary) {
            ExpressiveSliderRow(
                label = "Bass Boost",
                valueText = "${(state.bassBoostStrength / 10f).roundToInt()}%",
                value = state.bassBoostStrength / 1000f,
                onValueChange = { callbacks.onInteraction(); callbacks.onBassBoostChange((it * 1000f).roundToInt()) },
            )
            ExpressiveSliderRow(
                label = "Preamp Gain",
                valueText = String.format(Locale.US, "%+.1f dB", state.preampDb),
                value = ((state.preampDb + 12f) / 18f).coerceIn(0f, 1f),
                onValueChange = { callbacks.onInteraction(); callbacks.onPreampChange(-12f + it * 18f) },
            )
            ExpressiveToggleCard(
                title = "Volume Normalizer",
                subtitle = "Steady loudness across tracks",
                checked = state.normalizerEnabled,
                onCheckedChange = { callbacks.onHaptic(false); callbacks.onToggleNormalizer(it) },
            )
            ExpressiveToggleCard(
                title = "Soft Clip Limiter",
                subtitle = "Protects headroom on heavy bass boosts",
                checked = state.limiterEnabled,
                onCheckedChange = { callbacks.onHaptic(false); callbacks.onToggleLimiter(it) },
            )
            OutlinedButton(
                onClick = { callbacks.onHaptic(true); callbacks.onResetEqFlat() },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("floater_eq_reset_flat"),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reset EQ Flat", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun FloaterSpatial3dPanel(
    state: FloaterUiModel,
    callbacks: FloaterCallbacks,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExpressiveToggleCard(
            title = "3D Spatial Audio Stage",
            subtitle = "Active on ${state.audioRouteLabel}",
            checked = state.spatialEnabled,
            onCheckedChange = { callbacks.onHaptic(true); callbacks.onToggleSpatial(it) },
            testTag = "floater_spatial_master_switch",
        )

        // Live True 8D Orbit / Binaural Radar Canvas
        ExpressivePanelCard(
            title = if (state.advanced8dEnabled && state.spatial8dMotionMode != Spatial8dMotionMode.HOLOGRAPHIC_STATIC) {
                "True 8D Binaural Soundstage"
            } else {
                "Holographic 8D Soundstage"
            },
            accentColor = cs.secondary,
        ) {
            FloaterSpatial8dOrbitRadarCanvas(
                enabled = state.spatialEnabled,
                advanced8dEnabled = state.advanced8dEnabled,
                motionMode = state.spatial8dMotionMode,
                azimuthDeg = state.spatial8dAzimuthDeg,
                advanced8dDepth = state.advanced8dDepth,
                strengthFraction = (state.spatialStrength / 1000f).coerceIn(0f, 1f),
                primary = cs.primary,
                tertiary = cs.tertiary,
                gridColor = cs.outlineVariant.copy(alpha = 0.45f),
            )
            if (state.spatialEnabled && state.advanced8dEnabled) {
                val readout = if (state.spatial8dMotionMode == Spatial8dMotionMode.HOLOGRAPHIC_STATIC) {
                    "${state.spatial8dMotionMode.label} · 8-Node Dome"
                } else {
                    "${state.spatial8dMotionMode.shortLabel} · ${state.spatial8dAzimuthDeg.roundToInt()}° · ${String.format(Locale.US, "%.2f", state.spatial8dSpeedHz)} Hz"
                }
                Text(
                    text = readout,
                    color = cs.secondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SpatialProfile.entries.forEach { profile ->
                val selected = state.spatialProfile == profile
                FilterChip(
                    selected = selected,
                    onClick = { callbacks.onHaptic(true); callbacks.onSelectSpatialProfile(profile) },
                    leadingIcon = { Icon(Icons.Rounded.SpatialAudio, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    label = { Text(profile.label, fontSize = 11.sp) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        ExpressivePanelCard(title = "Stage Geometry", accentColor = cs.primary) {
            ExpressiveSliderRow(
                label = "3D Width / Depth",
                valueText = "${(state.spatialStrength / 10f).roundToInt()}%",
                value = state.spatialStrength / 1000f,
                onValueChange = { callbacks.onInteraction(); callbacks.onSpatialStrengthChange((it * 1000f).roundToInt()) },
            )
            ExpressiveSliderRow(
                label = "Room Reflections",
                valueText = "${state.spatialRoomDelayMs.roundToInt()} ms",
                value = ((state.spatialRoomDelayMs - 2f) / 26f).coerceIn(0f, 1f),
                onValueChange = { callbacks.onInteraction(); callbacks.onSpatialDelayChange(2f + it * 26f) },
            )
            ExpressiveSliderRow(
                label = "Elevation / Height",
                valueText = "${(state.spatialElevationDepth * 100f).roundToInt()}%",
                value = state.spatialElevationDepth.coerceIn(0f, 1f),
                onValueChange = { callbacks.onInteraction(); callbacks.onSpatialElevationChange(it) },
            )
        }

        ExpressivePanelCard(title = "True 8D Audio & Headphone Safe", accentColor = cs.secondary) {
            ExpressiveToggleCard(
                title = "True 8D Binaural Audio",
                subtitle = state.spatial8dMotionMode.subtitle,
                checked = state.advanced8dEnabled,
                onCheckedChange = { callbacks.onHaptic(true); callbacks.onToggle8dAudio(it) },
                testTag = "floater_8d_switch",
            )
            if (state.advanced8dEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Spatial8dMotionMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.spatial8dMotionMode == mode,
                            onClick = { callbacks.onHaptic(true); callbacks.onSelect8dMotionMode(mode) },
                            label = { Text(mode.shortLabel, fontSize = 11.sp) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("floater_8d_mode_${mode.id}"),
                        )
                    }
                }
                ExpressiveSliderRow(
                    label = "8D Immersion Depth",
                    valueText = "${(state.advanced8dDepth * 100f).roundToInt()}%",
                    value = ((state.advanced8dDepth - 0.25f) / 1.25f).coerceIn(0f, 1f),
                    onValueChange = { callbacks.onInteraction(); callbacks.on8dDepthChange(0.25f + it * 1.25f) },
                )
                if (state.spatial8dMotionMode != Spatial8dMotionMode.HOLOGRAPHIC_STATIC) {
                    ExpressiveSliderRow(
                        label = "8D Orbit / Sweep Speed",
                        valueText = "${String.format(Locale.US, "%.2f", state.spatial8dSpeedHz)} Hz",
                        value = ((state.spatial8dSpeedHz - 0.06f) / (0.45f - 0.06f)).coerceIn(0f, 1f),
                        onValueChange = { callbacks.onInteraction(); callbacks.on8dSpeedChange(0.06f + it * (0.45f - 0.06f)) },
                    )
                }
            }
            ExpressiveToggleCard(
                title = "Headphone Crossfeed",
                subtitle = "Natural speaker blend for earphones",
                checked = state.crossfeedEnabled,
                onCheckedChange = { callbacks.onHaptic(false); callbacks.onToggleCrossfeed(it) },
            )
            ExpressiveToggleCard(
                title = "Mono Correlation Guard",
                subtitle = "Prevents vocal phase hollowing",
                checked = state.correlationGuardEnabled,
                onCheckedChange = { callbacks.onHaptic(false); callbacks.onToggleCorrelationGuard(it) },
            )
        }
    }
}

@Composable
internal fun FloaterToolsPanel(
    state: FloaterUiModel,
    callbacks: FloaterCallbacks,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExpressivePanelCard(title = "CODM & f0xygen Mic Bridge v3.5", accentColor = cs.tertiary) {
            val isLiveRouting = state.micBridgePhase == "ROUTING" || state.micBridgePhase == "MANUAL_ROUTING"
            val isErrorPhase = state.micBridgePhase == "ERROR" || state.micBridgePhase == "HAL_ERROR"
            val phaseLabel = when {
                state.micBridgePhase == "MANUAL_ROUTING" -> if (state.micBridgeManualTarget.isNotBlank()) {
                    "MANUAL · ${state.micBridgeManualTarget}"
                } else {
                    "MANUAL · Force Routing"
                }
                state.micBridgePhase == "ROUTING" -> if (state.micBridgeActiveMicApp.isNotBlank()) {
                    "LIVE · ${state.micBridgeActiveMicApp}"
                } else {
                    "LIVE · Routing audio"
                }
                state.micBridgePhase == "WAITING_FOR_MIC" -> "ARMED · Waiting for mic"
                isErrorPhase -> "HAL Error · Check f0xygen logs"
                state.micBridgePhase == "DISABLED" -> "Standby · Switch on to arm"
                else -> "Non-Root / Offline · Start module"
            }
            val phaseBg = when {
                isLiveRouting -> cs.tertiaryContainer
                state.micBridgePhase == "WAITING_FOR_MIC" -> cs.primaryContainer
                isErrorPhase -> cs.errorContainer
                else -> cs.surfaceContainerHighest
            }
            val phaseFg = when {
                isLiveRouting -> cs.onTertiaryContainer
                state.micBridgePhase == "WAITING_FOR_MIC" -> cs.onPrimaryContainer
                isErrorPhase -> cs.onErrorContainer
                else -> cs.onSurfaceVariant
            }
            Surface(
                color = phaseBg,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "$phaseLabel · ${state.micBridgeFeatureCount} vars",
                        color = phaseFg,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Output: ${if (state.micBridgeOutputActive) "YES · ${state.micBridgeOutputLabel}" else state.micBridgeOutputLabel} · Mode: ${state.micBridgePrivilege}" +
                            if (state.micBridgeTranslatorRelay) " · Relay :8766 ON" else "",
                        color = phaseFg.copy(alpha = 0.85f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = { callbacks.onHaptic(true); callbacks.onApplyCodmMicPreset() },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1.1f).heightIn(min = 48.dp).testTag("floater_codm_preset_button"),
                ) {
                    Icon(Icons.Rounded.SportsEsports, contentDescription = "Apply 1-Tap CODM preset", modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("1-Tap CODM", fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { callbacks.onHaptic(false); callbacks.onRebuildMicBridgeHal() },
                    enabled = state.micBridgeDaemonRunning,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(0.9f).heightIn(min = 48.dp).testTag("floater_mic_bridge_rebuild_button"),
                ) {
                    Text("Rebuild HAL", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = state.micBridgeManualOverride,
                    onClick = { callbacks.onHaptic(true); callbacks.onToggleManualBridgeCodm() },
                    label = {
                        Text(
                            if (state.micBridgeManualOverride) "Manual CODM: ON" else "Manual CODM",
                            fontSize = 10.5.sp,
                            maxLines = 1,
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("floater_manual_codm_button"),
                )
                OutlinedButton(
                    onClick = { callbacks.onHaptic(false); callbacks.onProbeMicOutput() },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("floater_probe_mic_button"),
                ) {
                    Text("Probe Mic & Out", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            ExpressiveToggleCard(
                title = "Send Music to Mic",
                subtitle = if (state.micBridgeDaemonRunning) {
                    "Stream SpotUI music + voice into team chat"
                } else {
                    "Start module in fOxygen / AxManager first"
                },
                checked = state.micBridgeEnabled,
                onCheckedChange = { callbacks.onHaptic(true); callbacks.onToggleMicBridgeEnabled(it) },
                testTag = "floater_mic_bridge_switch",
            )
            ExpressiveToggleCard(
                title = "Only When App Uses Mic",
                subtitle = "Auto-engages when CODM opens mic",
                checked = state.micBridgeAutoOnMic,
                onCheckedChange = { callbacks.onHaptic(false); callbacks.onToggleMicBridgeAutoOnMic(it) },
                testTag = "floater_mic_bridge_auto_switch",
            )
            ExpressiveToggleCard(
                title = "Keep-Alive Silence Clock",
                subtitle = "Prevents pause from dropping game mic",
                checked = state.micBridgeKeepAlive,
                onCheckedChange = { callbacks.onHaptic(false); callbacks.onToggleMicBridgeKeepAlive(it) },
                testTag = "floater_mic_bridge_keepalive_switch",
            )
            ExpressiveToggleCard(
                title = "Mix Voice Mic + Music",
                subtitle = "Keep talking clearly with squad",
                checked = state.micBridgeMixMic,
                onCheckedChange = { callbacks.onHaptic(false); callbacks.onToggleMicBridgeMixMic(it) },
                testTag = "floater_mic_bridge_mix_switch",
            )
            ExpressiveToggleCard(
                title = "Auto-Duck Music on Voice",
                subtitle = "Lowers music when your voice hits mic",
                checked = state.micBridgeDuckOnVoice,
                onCheckedChange = { callbacks.onHaptic(false); callbacks.onToggleMicBridgeDuck(it) },
                testTag = "floater_mic_bridge_duck_switch",
            )
            ExpressiveSliderRow(
                label = "Music Feed Level",
                valueText = "${(state.micBridgeMusicGain * 100f).roundToInt()}%",
                value = state.micBridgeMusicGain,
                onValueChange = { callbacks.onInteraction(); callbacks.onMicBridgeMusicGainChange(it) },
            )
            ExpressiveSliderRow(
                label = "Voice Mic Boost",
                valueText = "${(state.micBridgeVoiceGain * 100f).roundToInt()}%",
                value = (state.micBridgeVoiceGain / 2.5f).coerceIn(0f, 1f),
                onValueChange = { callbacks.onInteraction(); callbacks.onMicBridgeVoiceGainChange(it * 2.5f) },
            )
        }

        ExpressivePanelCard(title = "Tempo & Pitch", accentColor = cs.primary) {
            ExpressiveSliderRow(
                label = "Playback Speed",
                valueText = String.format(Locale.US, "%.2fx", state.speed),
                value = ((state.speed - 0.5f) / 1.5f).coerceIn(0f, 1f),
                onValueChange = { callbacks.onInteraction(); callbacks.onSpeedChange(0.5f + it * 1.5f) },
            )
            ExpressiveSliderRow(
                label = "Vocal Pitch",
                valueText = String.format(Locale.US, "%.2fx", state.pitch),
                value = ((state.pitch - 0.75f) / 0.50f).coerceIn(0f, 1f),
                onValueChange = { callbacks.onInteraction(); callbacks.onPitchChange(0.75f + it * 0.50f) },
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(
                    onClick = { callbacks.onHaptic(false); callbacks.onResetSpeedPitch() },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text("Reset 1.0x", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                FilterChip(
                    selected = state.skipSilence,
                    onClick = { callbacks.onHaptic(false); callbacks.onToggleSkipSilence(!state.skipSilence) },
                    label = { Text("Skip Silence", fontSize = 11.sp) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
            }
        }

        ExpressivePanelCard(title = "Sleep Timer & A-B Loop", accentColor = cs.secondary) {
            val sleepLabel = if (state.sleepTimerRemainingMs > 0L) {
                "Remaining: ${formatFloaterDuration(state.sleepTimerRemainingMs)}"
            } else {
                "Timer off"
            }
            Text(sleepLabel, color = cs.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(0 to "Off", 10 to "10m", 15 to "15m", 30 to "30m", 60 to "60m").forEach { (mins, label) ->
                    FilledTonalButton(
                        onClick = { callbacks.onHaptic(true); callbacks.onSetSleepTimer(mins) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(label, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
            val abLabel = when {
                state.abLoopStartMs >= 0L && state.abLoopEndMs > state.abLoopStartMs ->
                    "Looping ${formatFloaterDuration(state.abLoopStartMs)} → ${formatFloaterDuration(state.abLoopEndMs)}"
                state.abLoopStartMs >= 0L -> "Point A: ${formatFloaterDuration(state.abLoopStartMs)} (tap Set B)"
                else -> "A-B section loop inactive"
            }
            Text(abLabel, color = cs.onSurfaceVariant, fontSize = 11.sp)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(
                    onClick = { callbacks.onHaptic(false); callbacks.onSetAbStart() },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Set A", fontSize = 11.sp) }
                FilledTonalButton(
                    onClick = { callbacks.onHaptic(false); callbacks.onSetAbEnd() },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Set B", fontSize = 11.sp) }
                OutlinedButton(
                    onClick = { callbacks.onHaptic(false); callbacks.onClearAbLoop() },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Clear", fontSize = 11.sp) }
            }
        }

        ExpressivePanelCard(title = "Overlay Preferences", accentColor = cs.tertiary) {
            ExpressiveToggleCard(
                title = "Tactile Haptics",
                subtitle = "Vibrates on transport, corner resize & toggles",
                checked = state.hapticsEnabled,
                onCheckedChange = { callbacks.onToggleHaptics(it) },
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val hideLabel = if (state.autoHideMs == 0L) "Auto-Hide: Stay" else "Auto-Hide: ${state.autoHideMs / 1000L}s"
                FilledTonalButton(
                    onClick = { callbacks.onHaptic(false); callbacks.onCycleAutoHide() },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Timer, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(hideLabel, fontSize = 10.5.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { callbacks.onHaptic(true); callbacks.onResetGeometry() },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text("Reset Size", fontSize = 10.5.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun FloaterGameTranslatePanel(
    state: FloaterUiModel,
    translationBubble: TranslationBubbleState,
    history: List<TranslationHistoryEntry>,
    hasMicPermission: Boolean,
    isListening: Boolean,
    sourceLangCode: String,
    bubbleEnabled: Boolean,
    bubbleWidthDp: Float,
    bubbleTextSizeSp: Float,
    bubbleOpacity: Float,
    callbacks: FloaterCallbacks,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var manualDraft by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            color = cs.tertiaryContainer,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        color = cs.tertiary,
                        shape = CircleShape,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (translationBubble.isTranslating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = cs.onTertiary,
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.SportsEsports,
                                    contentDescription = null,
                                    tint = cs.onTertiary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.activeGameLabel ?: if (state.alwaysUnlockTranslator) "Translator Studio Unlocked" else "Game Detected",
                            color = cs.onTertiaryContainer,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = translationBubble.statusHint,
                            color = cs.onTertiaryContainer.copy(alpha = 0.85f),
                            fontSize = 10.5.sp,
                            maxLines = 2,
                        )
                    }
                }
                if (state.speechEngineLabel.isNotBlank()) {
                    Text(
                        text = state.speechEngineLabel,
                        color = cs.onTertiaryContainer.copy(alpha = 0.78f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                val captureBadgeText = when {
                    state.translatorUsingFoxygenRelay -> "Capture Source: f0xygen PCM Relay (:8766)"
                    state.internalCaptureActive -> "Capture Source: Internal Game Audio (${state.translatorCaptureSourceId})"
                    else -> "Capture Source: ${state.translatorCaptureSourceId}"
                }
                Text(
                    text = captureBadgeText,
                    color = cs.onTertiaryContainer.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isListening) {
                    LinearProgressIndicator(
                        progress = { state.micRmsNormalized.coerceIn(0.06f, 1f) },
                        color = cs.primary,
                        trackColor = cs.surfaceContainerLowest.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    )
                }
            }
        }

        if (!hasMicPermission) {
            Surface(
                color = cs.errorContainer,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Microphone Access Needed",
                        color = cs.onErrorContainer,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Allow RECORD_AUDIO so SpotUI can hear teammates speaking Spanish, Arabic, etc. and translate live.",
                        color = cs.onErrorContainer,
                        fontSize = 10.5.sp,
                    )
                    Button(
                        onClick = { callbacks.onHaptic(true); callbacks.onRequestMicPermission() },
                        colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("floater_grant_mic_button"),
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Grant Mic Permission", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            val internalBtnBg by animateColorAsState(
                targetValue = if (state.internalCaptureActive) cs.tertiary else cs.primary,
                label = "internalCaptureBtnBg",
            )
            val internalBtnFg by animateColorAsState(
                targetValue = if (state.internalCaptureActive) cs.onTertiary else cs.onPrimary,
                label = "internalCaptureBtnFg",
            )
            Button(
                onClick = { callbacks.onHaptic(true); callbacks.onToggleInternalCapture() },
                colors = ButtonDefaults.buttonColors(containerColor = internalBtnBg, contentColor = internalBtnFg),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("floater_internal_capture_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Headphones,
                    contentDescription = "Capture internal teammate voice",
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (state.internalCaptureActive) "Stop Team Game Audio Capture" else "Capture Team Game Audio (f0xygen / Internal)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = state.clickThroughLocked,
                    onClick = { callbacks.onHaptic(false); callbacks.onToggleClickThroughLock(!state.clickThroughLocked) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (state.clickThroughLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = "Click-through lock toggle",
                            modifier = Modifier.size(14.dp),
                        )
                    },
                    label = {
                        Text(
                            if (state.clickThroughLocked) "Pass-Through: Locked" else "Pass-Through: Drag",
                            fontSize = 10.sp,
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("floater_click_through_chip"),
                )
                Surface(
                    color = cs.secondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text(
                            text = "${state.translationEngineBadge} · ${if (state.voskModelReady) "Vosk ✓" else "ML/Web"}",
                            color = cs.onSecondaryContainer,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            val micBg by animateColorAsState(
                targetValue = if (isListening) cs.error else cs.surfaceContainerHigh,
                label = "micBtnBg",
            )
            val micFg by animateColorAsState(
                targetValue = if (isListening) cs.onError else cs.onSurface,
                label = "micBtnFg",
            )
            Button(
                onClick = { callbacks.onHaptic(true); callbacks.onToggleListening() },
                colors = ButtonDefaults.buttonColors(containerColor = micBg, contentColor = micFg),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("floater_translate_mic_button"),
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isListening) "Stop Speech Recognizer Fallback" else "Start Mic Speech Fallback",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = state.continuousListen,
                    onClick = { callbacks.onHaptic(false); callbacks.onToggleContinuousListen(!state.continuousListen) },
                    label = {
                        Text(
                            if (state.continuousListen) "Loop: Continuous" else "Loop: Single-Shot",
                            fontSize = 10.5.sp,
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
                FilledTonalButton(
                    onClick = { callbacks.onHaptic(false); callbacks.onSwapTranslateLanguages() },
                    enabled = sourceLangCode != "auto",
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = "Swap source and target languages", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Swap", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        ExpressivePanelCard(
            title = "Source → Target (${sourceLangCode.uppercase(Locale.US)} → ${state.targetLangCode.uppercase(Locale.US)})",
            accentColor = cs.primary,
        ) {
            Text("Teammate Speaks", color = cs.onSurfaceVariant, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GameTranslatorEngine.supportedLanguages.forEach { option ->
                    val selected = sourceLangCode == option.code
                    val packReady = option.code == "auto" || option.code in state.downloadedModelLangs
                    FilterChip(
                        selected = selected,
                        onClick = { callbacks.onHaptic(false); callbacks.onSelectTranslateSource(option.code) },
                        leadingIcon = if (packReady) {
                            { Icon(Icons.Rounded.CloudDone, contentDescription = null, modifier = Modifier.size(13.dp)) }
                        } else null,
                        label = { Text("${option.shortLabel} · ${option.fullName}", fontSize = 11.sp) },
                        shape = RoundedCornerShape(16.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = cs.primary,
                            selectedLabelColor = cs.onPrimary,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("floater_lang_${option.code}"),
                    )
                }
            }
            Text("Translate Into", color = cs.onSurfaceVariant, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GameTranslatorEngine.supportedTargetLanguages.forEach { option ->
                    val selected = state.targetLangCode == option.code
                    FilterChip(
                        selected = selected,
                        onClick = { callbacks.onHaptic(false); callbacks.onSelectTranslateTarget(option.code) },
                        label = { Text("${option.shortLabel} · ${option.fullName}", fontSize = 11.sp) },
                        shape = RoundedCornerShape(16.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = cs.secondary,
                            selectedLabelColor = cs.onSecondary,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("floater_target_lang_${option.code}"),
                    )
                }
            }
            val missingSourcePack = sourceLangCode != "auto" && sourceLangCode !in state.downloadedModelLangs
            val missingTargetPack = state.targetLangCode !in state.downloadedModelLangs
            if (missingSourcePack || missingTargetPack) {
                val langToFetch = if (missingSourcePack) sourceLangCode else state.targetLangCode
                val isBusy = state.modelDownloadBusyLang == langToFetch
                OutlinedButton(
                    onClick = { callbacks.onHaptic(true); callbacks.onDownloadLanguagePack(langToFetch) },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (isBusy) "Downloading ${langToFetch.uppercase(Locale.US)} pack…"
                        else "Download ${langToFetch.uppercase(Locale.US)} Offline Pack",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        ExpressivePanelCard(title = "Top-Left Bubble Size & Width", accentColor = cs.secondary) {
            ExpressiveToggleCard(
                title = "Show Top-Left Bubble",
                subtitle = "Floating live translation caption over game",
                checked = bubbleEnabled,
                onCheckedChange = { callbacks.onHaptic(true); callbacks.onToggleBubbleVisible(it) },
                testTag = "floater_bubble_toggle",
            )
            ExpressiveSliderRow(
                label = "Bubble Width",
                valueText = "${bubbleWidthDp.roundToInt()} dp",
                value = ((bubbleWidthDp - 160f) / (420f - 160f)).coerceIn(0f, 1f),
                onValueChange = { callbacks.onInteraction(); callbacks.onBubbleWidthChange(160f + it * (420f - 160f)) },
            )
            ExpressiveSliderRow(
                label = "Bubble Text Size",
                valueText = "${bubbleTextSizeSp.roundToInt()} sp",
                value = ((bubbleTextSizeSp - 11f) / (24f - 11f)).coerceIn(0f, 1f),
                onValueChange = { callbacks.onInteraction(); callbacks.onBubbleTextSizeChange(11f + it * (24f - 11f)) },
            )
            ExpressiveSliderRow(
                label = "Bubble Opacity",
                valueText = "${(bubbleOpacity * 100f).roundToInt()}%",
                value = ((bubbleOpacity - 0.55f) / (0.98f - 0.55f)).coerceIn(0f, 1f),
                onValueChange = { callbacks.onInteraction(); callbacks.onBubbleOpacityChange(0.55f + it * (0.98f - 0.55f)) },
            )
            OutlinedButton(
                onClick = { callbacks.onHaptic(true); callbacks.onResetBubblePosition() },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("floater_bubble_snap_top_left"),
            ) {
                Icon(Icons.Rounded.NorthWest, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Snap Bubble to Top-Left", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        ExpressivePanelCard(title = "Quick Teammate Text → ${state.targetLangCode.uppercase(Locale.US)}", accentColor = cs.tertiary) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = manualDraft,
                    onValueChange = { callbacks.onInteraction(); manualDraft = it },
                    placeholder = { Text("Paste chat (Hola, يلا...)", fontSize = 11.sp) },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 12.sp),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = cs.primary,
                        unfocusedBorderColor = cs.outlineVariant,
                    ),
                    modifier = Modifier.weight(1f).testTag("floater_translate_input"),
                )
                IconButton(
                    onClick = {
                        if (manualDraft.isNotBlank()) {
                            callbacks.onHaptic(true)
                            callbacks.onTranslateManualText(manualDraft)
                            manualDraft = ""
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(cs.primary)
                        .testTag("floater_translate_send_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Translate", tint = cs.onPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }

        if (history.isNotEmpty()) {
            ExpressivePanelCard(title = "Recent Translations", accentColor = cs.primary) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(
                        onClick = { callbacks.onHaptic(false); callbacks.onClearTranslationHistory() },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Clear", fontSize = 11.sp)
                    }
                }
                history.take(6).forEach { item ->
                    Surface(
                        color = cs.surfaceContainerHighest,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "[${item.detectedLangCode.uppercase(Locale.US)} → ${item.targetLangCode.uppercase(Locale.US)}] ${item.translatedEnglish}",
                                color = cs.onSurface,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = item.originalText,
                                color = cs.onSurfaceVariant,
                                fontSize = 10.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EqResponseCurveCanvas(
    bands: List<Float>,
    enabled: Boolean,
    primary: Color,
    tertiary: Color,
    gridColor: Color,
) {
    val activeColor = if (enabled) primary else gridColor
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(74.dp)
            .clip(RoundedCornerShape(14.dp)),
    ) {
        val w = size.width
        val h = size.height
        val padX = 12f
        val padY = 12f
        val plotW = (w - padX * 2f).coerceAtLeast(1f)
        val plotH = (h - padY * 2f).coerceAtLeast(1f)
        val midY = padY + plotH * 0.5f

        // 0dB Center Dashed Guide
        drawLine(
            color = gridColor,
            start = Offset(padX, midY),
            end = Offset(w - padX, midY),
            strokeWidth = 1.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
        )

        val points = bands.mapIndexed { index, raw ->
            val frac = index.toFloat() / (bands.size - 1).coerceAtLeast(1)
            val normY = if (enabled) (raw / 100f).coerceIn(0f, 1f) else 0.5f
            Offset(
                x = padX + frac * plotW,
                y = padY + (1f - normY) * plotH,
            )
        }

        if (points.size >= 2) {
            val curvePath = Path().apply {
                moveTo(points.first().x, points.first().y)
                for (i in 0 until points.lastIndex) {
                    val p0 = points[i]
                    val p1 = points[i + 1]
                    val cx = (p0.x + p1.x) * 0.5f
                    cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                }
            }
            val fillPath = Path().apply {
                addPath(curvePath)
                lineTo(points.last().x, h)
                lineTo(points.first().x, h)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(activeColor.copy(alpha = 0.34f), Color.Transparent),
                ),
            )
            drawPath(
                path = curvePath,
                brush = Brush.horizontalGradient(listOf(activeColor, if (enabled) tertiary else gridColor)),
                style = Stroke(width = 4.5f, cap = StrokeCap.Round),
            )
        }

        points.forEach { pt ->
            drawCircle(color = activeColor.copy(alpha = 0.32f), radius = 8f, center = pt)
            drawCircle(color = activeColor, radius = 4.5f, center = pt)
        }
    }
}

@Composable
private fun FloaterSpatial8dOrbitRadarCanvas(
    enabled: Boolean,
    advanced8dEnabled: Boolean,
    motionMode: Spatial8dMotionMode,
    azimuthDeg: Float,
    advanced8dDepth: Float,
    strengthFraction: Float,
    primary: Color,
    tertiary: Color,
    gridColor: Color,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp),
    ) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val maxR = (size.minDimension * 0.44f).coerceAtLeast(16f)
        val stageColor = if (enabled) primary else gridColor
        val depthBoost = if (advanced8dEnabled) (0.7f + 0.3f * (advanced8dDepth / 1.5f)) else 0.72f

        // Concentric Soundstage Rings
        listOf(0.42f, 0.72f, 1.0f).forEach { factor ->
            drawCircle(
                color = gridColor,
                radius = maxR * factor,
                center = center,
                style = Stroke(width = 1.5f),
            )
        }

        // Expanding Depth Aura
        val spreadR = maxR * (0.28f + 0.70f * strengthFraction * depthBoost)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(stageColor.copy(alpha = if (enabled) 0.30f else 0.08f), Color.Transparent),
                center = center,
                radius = spreadR,
            ),
            radius = spreadR,
            center = center,
        )

        // Listener Center Anchor
        drawCircle(color = stageColor, radius = 6.5f, center = center)

        if (enabled && advanced8dEnabled && motionMode != Spatial8dMotionMode.HOLOGRAPHIC_STATIC) {
            val orbitR = spreadR * 0.90f
            val rad = (azimuthDeg * PI / 180.0) - (PI / 2.0)
            val beam = Offset(
                x = center.x + (cos(rad) * orbitR).toFloat(),
                y = center.y + (sin(rad) * orbitR).toFloat(),
            )
            drawLine(
                color = tertiary.copy(alpha = 0.65f),
                start = center,
                end = beam,
                strokeWidth = 2.5f,
            )
            drawCircle(color = tertiary.copy(alpha = 0.28f), radius = 10f, center = beam)
            drawCircle(color = primary, radius = 4.5f, center = beam)
        } else {
            val nodeCount = 8
            val haloDist = spreadR * 0.86f
            val nodeColor = if (enabled && advanced8dEnabled) tertiary else stageColor.copy(alpha = 0.7f)
            for (i in 0 until nodeCount) {
                val angle = ((2.0 * PI * i) / nodeCount - PI / 2.0).toFloat()
                val pt = Offset(
                    x = center.x + cos(angle) * haloDist,
                    y = center.y + sin(angle) * haloDist,
                )
                drawLine(
                    color = nodeColor.copy(alpha = if (enabled && advanced8dEnabled) 0.42f else 0.22f),
                    start = center,
                    end = pt,
                    strokeWidth = 1.5f,
                )
                if (enabled && advanced8dEnabled) {
                    drawCircle(
                        color = nodeColor.copy(alpha = 0.25f),
                        radius = 8.5f,
                        center = pt,
                    )
                }
                drawCircle(
                    color = nodeColor,
                    radius = if (enabled && advanced8dEnabled) 4.2f else 3f,
                    center = pt,
                )
            }
        }
    }
}

@Composable
private fun ExpressivePanelCard(
    title: String,
    accentColor: Color,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.38f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                )
                Text(
                    text = title,
                    color = cs.onSurface,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            content()
        }
    }
}

@Composable
private fun ExpressiveToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    val cardBg by animateColorAsState(
        targetValue = if (checked) cs.primaryContainer.copy(alpha = 0.52f) else cs.surfaceContainer,
        label = "toggleCardBg",
    )
    Surface(
        color = cardBg,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = cs.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = cs.onSurfaceVariant, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = cs.onPrimary,
                    checkedTrackColor = cs.primary,
                ),
                modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier,
            )
        }
    }
}

@Composable
private fun ExpressiveSliderRow(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = cs.onSurface, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(valueText, color = cs.primary, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
        }
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            colors = SliderDefaults.colors(
                thumbColor = cs.primary,
                activeTrackColor = cs.primary,
                inactiveTrackColor = cs.surfaceContainerLowest,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun formatEqSliderDb(sliderVal: Float): String {
    val db = ((sliderVal - 50f) / 50f) * 12f
    return String.format(Locale.US, "%+.1fdB", db)
}
