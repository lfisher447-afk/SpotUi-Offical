package com.music.spotui.echo.theme

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class GlassPreset(
    val label: String,
    val opacity: Float,
    val blurDp: Float,
    val borderAlpha: Float,
    val highlightAlpha: Float,
) {
    FROSTED("Frosted", 0.24f, 22f, 0.24f, 0.30f),
    CRYSTAL("Crystal", 0.14f, 28f, 0.36f, 0.44f),
    SMOKED("Smoked", 0.44f, 18f, 0.16f, 0.18f),
    NEON("Neon Prism", 0.22f, 24f, 0.45f, 0.38f),
    MINIMAL("Minimal", 0.10f, 12f, 0.14f, 0.14f),
}

data class GlassConfig(
    val enabled: Boolean = true,
    val preset: GlassPreset = GlassPreset.FROSTED,
    val surfaceOpacity: Float = 0.24f,
    val blurRadiusDp: Float = 22f,
    val borderGlowAlpha: Float = 0.26f,
    val highlightStrength: Float = 0.30f,
    val collapseNavBarOnScroll: Boolean = false,
)

val LocalGlassConfig = compositionLocalOf { GlassConfig() }

object GlassPreferences {
    private const val PREF = "echo_liquid_glass"
    private val _configFlow = MutableStateFlow(GlassConfig())
    val configFlow: StateFlow<GlassConfig> = _configFlow.asStateFlow()

    fun load(context: Context): GlassConfig {
        val p = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val preset = runCatching { GlassPreset.valueOf(p.getString("preset", GlassPreset.FROSTED.name).orEmpty()) }
            .getOrDefault(GlassPreset.FROSTED)
        val cfg = GlassConfig(
            enabled = p.getBoolean("enabled", true),
            preset = preset,
            surfaceOpacity = p.getFloat("opacity", preset.opacity).coerceIn(0.05f, 0.85f),
            blurRadiusDp = p.getFloat("blur", preset.blurDp).coerceIn(0f, 40f),
            borderGlowAlpha = p.getFloat("border", preset.borderAlpha).coerceIn(0.05f, 0.70f),
            highlightStrength = p.getFloat("highlight", preset.highlightAlpha).coerceIn(0f, 0.70f),
            collapseNavBarOnScroll = p.getBoolean("collapse_nav", false),
        )
        _configFlow.value = cfg
        return cfg
    }

    fun save(context: Context, cfg: GlassConfig) {
        val p = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        p.edit()
            .putBoolean("enabled", cfg.enabled)
            .putString("preset", cfg.preset.name)
            .putFloat("opacity", cfg.surfaceOpacity)
            .putFloat("blur", cfg.blurRadiusDp)
            .putFloat("border", cfg.borderGlowAlpha)
            .putFloat("highlight", cfg.highlightStrength)
            .putBoolean("collapse_nav", cfg.collapseNavBarOnScroll)
            .apply()
        _configFlow.value = cfg
        com.music.spotui.data.preferences.signalUiSettingsChanged()
    }

    fun reset(context: Context): GlassConfig {
        val def = GlassConfig()
        save(context, def)
        return def
    }
}

fun Modifier.liquidGlassSurface(
    config: GlassConfig,
    tint: Color = Color(0xFF141824),
    accent: Color = Color(0xFF38BDF8),
    cornerRadius: Dp = 24.dp,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    if (!config.enabled) {
        return this
            .clip(shape)
            .background(tint.copy(alpha = 0.94f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
    }
    return this
        .clip(shape)
        .background(
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = config.highlightStrength * 0.35f),
                    tint.copy(alpha = config.surfaceOpacity),
                    tint.copy(alpha = (config.surfaceOpacity + 0.16f).coerceAtMost(0.92f)),
                ),
            ),
        )
        .border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = config.borderGlowAlpha),
                    accent.copy(alpha = config.borderGlowAlpha * 0.65f),
                    Color.White.copy(alpha = config.borderGlowAlpha * 0.25f),
                ),
            ),
            shape = shape,
        )
}

@Composable
fun GlassLivePreview(config: GlassConfig, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF1D4ED8),
                        Color(0xFF7C3AED),
                        Color(0xFFDB2777),
                        Color(0xFF0F172A),
                    ),
                ),
            )
            .padding(16.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Floating liquid glass mini-player preview card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassSurface(config, tint = Color(0xFF0B1020), accent = Color(0xFF38BDF8), cornerRadius = 22.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Midnight Signal", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    "${config.preset.label} • ${(config.surfaceOpacity * 100).toInt()}% glass",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                )
            }
            Box(
                modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassEffectSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var config by remember { mutableStateOf(GlassPreferences.load(context)) }
    val update: (GlassConfig) -> Unit = { next ->
        config = next
        GlassPreferences.save(context, next)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Liquid Glass & Effects") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("glass_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { config = GlassPreferences.reset(context) },
                        modifier = Modifier.testTag("glass_reset_btn"),
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Reset")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { GlassLivePreview(config = config) }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable Liquid Glass", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Refractive translucent chrome on navigation, mini-player, and sheets", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = config.enabled,
                        onCheckedChange = { update(config.copy(enabled = it)) },
                        modifier = Modifier.testTag("glass_enable_switch"),
                    )
                }
            }

            item {
                Text("Glass Presets", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(GlassPreset.entries) { preset ->
                        FilterChip(
                            selected = config.preset == preset,
                            onClick = {
                                update(
                                    config.copy(
                                        preset = preset,
                                        surfaceOpacity = preset.opacity,
                                        blurRadiusDp = preset.blurDp,
                                        borderGlowAlpha = preset.borderAlpha,
                                        highlightStrength = preset.highlightAlpha,
                                    ),
                                )
                            },
                            label = { Text(preset.label) },
                            leadingIcon = if (config.preset == preset) {
                                { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                        )
                    }
                }
            }

            item {
                GlassSliderRow(
                    label = "Surface Opacity",
                    valueText = "${(config.surfaceOpacity * 100).toInt()}%",
                    value = config.surfaceOpacity,
                    range = 0.05f..0.85f,
                    onValueChange = { update(config.copy(surfaceOpacity = it)) },
                )
            }
            item {
                GlassSliderRow(
                    label = "Backdrop Blur Radius",
                    valueText = "${config.blurRadiusDp.toInt()} dp",
                    value = config.blurRadiusDp,
                    range = 0f..40f,
                    onValueChange = { update(config.copy(blurRadiusDp = it)) },
                )
            }
            item {
                GlassSliderRow(
                    label = "Specular Border Glow",
                    valueText = "${(config.borderGlowAlpha * 100).toInt()}%",
                    value = config.borderGlowAlpha,
                    range = 0.05f..0.70f,
                    onValueChange = { update(config.copy(borderGlowAlpha = it)) },
                )
            }
            item {
                GlassSliderRow(
                    label = "Top Highlight Reflection",
                    valueText = "${(config.highlightStrength * 100).toInt()}%",
                    value = config.highlightStrength,
                    range = 0f..0.70f,
                    onValueChange = { update(config.copy(highlightStrength = it)) },
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Collapse Navigation Bar While Scrolling", fontWeight = FontWeight.SemiBold)
                        Text("Automatically shrink the floating dock while browsing feeds", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = config.collapseNavBarOnScroll,
                        onCheckedChange = { update(config.copy(collapseNavBarOnScroll = it)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontWeight = FontWeight.Medium)
            Text(valueText, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
