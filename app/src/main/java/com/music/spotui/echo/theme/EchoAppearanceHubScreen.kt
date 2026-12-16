package com.music.spotui.echo.theme

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.ui.theme.ExpressiveThemePreset
import com.music.spotui.ui.theme.ThemePreferences

@Composable
fun PlayerLivePreview(modifier: Modifier = Modifier) {
    val nothing = LocalNothingTheme.current
    val glass = LocalGlassConfig.current
    val accent = if (nothing.enabled) NothingTokens.Red else MaterialTheme.colorScheme.primary
    val bg = if (nothing.enabled) nothing.background else MaterialTheme.colorScheme.surfaceContainerHigh

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = bg,
        border = BorderStroke(1.dp, if (nothing.enabled) nothing.border else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(accent.copy(alpha = 0.24f), Color.Transparent),
                    ),
                )
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NothingStatusPill(
                    label = if (nothing.enabled) "NOTHING OS 5.0" else "LIVE PREVIEW",
                    active = nothing.enabled,
                )
                NothingDotEqualizer(isPlaying = true, activeColor = accent)
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(glass, cornerRadius = 18.dp)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(accent, Color(0xFF0F172A)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Echo Pulse (Lossless)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        fontFamily = if (nothing.enabled) NothingTokens.DotMatrixFont else MaterialTheme.typography.titleMedium.fontFamily,
                    )
                    Text("24-bit • 96 kHz • Smart Mix", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = null, modifier = Modifier.size(20.dp))
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
                    Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            NothingMiniProgressLine(progress = 0.62f, activeColor = accent)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoAppearanceHubScreen(
    onBack: () -> Unit,
    onOpenGlass: () -> Unit,
    onOpenFonts: () -> Unit,
    onOpenIcons: () -> Unit,
    onOpenHaptics: () -> Unit,
    onOpenAmbient: () -> Unit,
) {
    val context = LocalContext.current
    var currentPreset by remember { mutableStateOf(ThemePreferences.preset(context)) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Echo Appearance Studio") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("appearance_hub_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { PlayerLivePreview() }

            item {
                Text("Theme Engine (Including Nothing OS 5.0)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ExpressiveThemePreset.entries.filter {
                        it != ExpressiveThemePreset.CUSTOM_JSON && it != ExpressiveThemePreset.IMAGE_DERIVED
                    }) { preset ->
                        FilterChip(
                            selected = currentPreset == preset,
                            onClick = {
                                currentPreset = preset
                                ThemePreferences.setPreset(context, preset)
                            },
                            label = { Text(preset.label) },
                            modifier = Modifier.testTag("theme_preset_${preset.name.lowercase()}"),
                        )
                    }
                }
            }

            item {
                AppearanceNavCard(
                    title = "Liquid Glass & Blur Effects",
                    subtitle = "Configure frosted refraction, specular highlights, and dock collapse",
                    icon = Icons.Rounded.BlurOn,
                    onClick = onOpenGlass,
                    tag = "nav_glass_settings",
                )
            }
            item {
                AppearanceNavCard(
                    title = "Typography & Custom Fonts",
                    subtitle = "DotGothic16, Inter, Plus Jakarta Sans, Outfit, JetBrains Mono",
                    icon = Icons.Rounded.FontDownload,
                    onClick = onOpenFonts,
                    tag = "nav_font_settings",
                )
            }
            item {
                AppearanceNavCard(
                    title = "App Icon Studio",
                    subtitle = "Nothing OS 5, Vice City VI, Liquid Glass & custom pinned shortcuts",
                    icon = Icons.Rounded.Apps,
                    onClick = onOpenIcons,
                    tag = "nav_icon_settings",
                )
            }
            item {
                AppearanceNavCard(
                    title = "Ambient Display Mode",
                    subtitle = "Edge-to-edge living mesh glow, dot-matrix clock & bedside controls",
                    icon = Icons.Rounded.NightsStay,
                    onClick = onOpenAmbient,
                    tag = "nav_ambient_settings",
                )
            }
            item {
                AppearanceNavCard(
                    title = "Haptics & Tactile Engine",
                    subtitle = "Fine-tune vibration intensity for scrubbing, likes & swipes",
                    icon = Icons.Rounded.Vibration,
                    onClick = onOpenHaptics,
                    tag = "nav_haptics_settings",
                )
            }
        }
    }
}

@Composable
private fun AppearanceNavCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    tag: String,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(tag),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}
