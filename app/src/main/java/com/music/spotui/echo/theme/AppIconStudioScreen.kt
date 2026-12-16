package com.music.spotui.echo.theme

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.music.spotui.MainActivity

data class EchoAppIconPreset(
    val id: String,
    val label: String,
    val subtitle: String,
    val startColor: Color,
    val endColor: Color,
    val glyphColor: Color = Color.White,
)

object AppIconPresets {
    val all = listOf(
        EchoAppIconPreset("spotui_default", "SpotUI Prism", "Default electric cyan", Color(0xFF0EA5E9), Color(0xFF1E293B)),
        EchoAppIconPreset("echo_classic", "Echo Classic", "Deep cobalt studio wave", Color(0xFF2563EB), Color(0xFF0F172A)),
        EchoAppIconPreset("nothing_dot", "Nothing OS 5", "OLED black & Nothing Red", Color(0xFF000000), Color(0xFFD71921)),
        EchoAppIconPreset("gta6_vice", "Vice City VI", "Sunset magenta & Miami cyan", Color(0xFFFF2E93), Color(0xFF00E5FF)),
        EchoAppIconPreset("liquid_glass", "Liquid Glass", "Frosted silver prism", Color(0xFFE2E8F0), Color(0xFF64748B), Color(0xFF0F172A)),
        EchoAppIconPreset("pure_oled", "Pure OLED", "Monochrome stealth black", Color(0xFF09090B), Color(0xFF27272A)),
        EchoAppIconPreset("emerald_hi_res", "Hi-Res Gold", "Audiophile gold & obsidian", Color(0xFFF59E0B), Color(0xFF18181B)),
        EchoAppIconPreset("sunset_glow", "Sunset Pulse", "Coral & warm amber", Color(0xFFFF6B6B), Color(0xFFF59E0B)),
    )

    fun selectedId(context: Context): String =
        context.getSharedPreferences("echo_app_icons", Context.MODE_PRIVATE).getString("selected", "spotui_default") ?: "spotui_default"

    fun setSelectedId(context: Context, id: String) {
        context.getSharedPreferences("echo_app_icons", Context.MODE_PRIVATE).edit().putString("selected", id).apply()
    }

    fun pinCustomShortcut(context: Context, label: String, startColor: Color, endColor: Color, glyphColor: Color) {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            Toast.makeText(context, "Launcher does not support pinned custom icons", Toast.LENGTH_SHORT).show()
            return
        }
        val bmp = renderIconBitmap(startColor.toArgb(), endColor.toArgb(), glyphColor.toArgb())
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val shortcut = ShortcutInfoCompat.Builder(context, "custom_icon_${System.currentTimeMillis()}")
            .setShortLabel(label.ifBlank { "SpotUI" })
            .setIcon(IconCompat.createWithBitmap(bmp))
            .setIntent(launchIntent)
            .build()
        ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        Toast.makeText(context, "Pinned \"$label\" icon to home screen", Toast.LENGTH_SHORT).show()
    }

    private fun renderIconBitmap(startArgb: Int, endArgb: Int, glyphArgb: Int): Bitmap {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), startArgb, endArgb, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 56f, 56f, bgPaint)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = glyphArgb }
        val heights = floatArrayOf(64f, 128f, 168f, 112f, 76f)
        val barWidth = 22f
        val gap = 14f
        val totalW = heights.size * barWidth + (heights.size - 1) * gap
        var x = (size - totalW) / 2f
        for (h in heights) {
            val top = (size - h) / 2f
            canvas.drawRoundRect(RectF(x, top, x + barWidth, top + h), 11f, 11f, barPaint)
            x += barWidth + gap
        }
        return bmp
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppIconSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(AppIconPresets.selectedId(context)) }
    var showCustomDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("App Icon Studio") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("icon_studio_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showCustomDialog = true }, modifier = Modifier.testTag("custom_icon_add_btn")) {
                        Icon(Icons.Rounded.Add, contentDescription = "Create Custom Shortcut Icon")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Text(
                text = "Tap any style to select & pin a custom launcher shortcut icon (including Vice City VI & Nothing OS 5).",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyVerticalGrid(
                columns = GridCells.Adaptive(148.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(AppIconPresets.all) { preset ->
                    val isSelected = selected == preset.id
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selected = preset.id
                                AppIconPresets.setSelectedId(context, preset.id)
                                AppIconPresets.pinCustomShortcut(
                                    context = context,
                                    label = preset.label,
                                    startColor = preset.startColor,
                                    endColor = preset.endColor,
                                    glyphColor = preset.glyphColor,
                                )
                            }
                            .testTag("icon_preset_${preset.id}"),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            if (isSelected) 2.dp else 1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Brush.linearGradient(listOf(preset.startColor, preset.endColor))),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = preset.glyphColor, modifier = Modifier.size(34.dp))
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(Color.White),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(12.dp))
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(preset.label, fontWeight = FontWeight.Bold, fontSize = 14.sp, textAlign = TextAlign.Center)
                            Text(preset.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }

    if (showCustomDialog) {
        CustomIconEditorDialog(
            onDismiss = { showCustomDialog = false },
            onCreate = { label, start, end ->
                AppIconPresets.pinCustomShortcut(context, label, start, end, Color.White)
                showCustomDialog = false
            },
        )
    }
}

@Composable
fun CustomIconEditorDialog(
    onDismiss: () -> Unit,
    onCreate: (label: String, start: Color, end: Color) -> Unit,
) {
    var label by remember { mutableStateOf("SpotUI") }
    val swatches = listOf(
        Color(0xFFD71921) to Color(0xFF000000),
        Color(0xFFFF2E93) to Color(0xFF00E5FF),
        Color(0xFF10B981) to Color(0xFF0F172A),
        Color(0xFF6366F1) to Color(0xFFEC4899),
        Color(0xFFF59E0B) to Color(0xFF7C2D12),
    )
    var chosenIdx by remember { mutableStateOf(0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom Home Screen Icon") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(20) },
                    label = { Text("Shortcut Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    swatches.forEachIndexed { idx, (s, e) ->
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(s, e)))
                                .border(
                                    width = if (chosenIdx == idx) 3.dp else 1.dp,
                                    color = if (chosenIdx == idx) Color.White else Color.Gray,
                                    shape = CircleShape,
                                )
                                .clickable { chosenIdx = idx },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val (s, e) = swatches[chosenIdx]
                onCreate(label, s, e)
            }) { Text("Pin Icon") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

object EchoHaptics {
    private const val PREF = "echo_haptics"
    fun enabled(context: Context): Boolean = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("enabled", true)
    fun setEnabled(context: Context, v: Boolean) { context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("enabled", v).apply() }
    fun strength(context: Context): Float = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getFloat("strength", 0.7f)
    fun setStrength(context: Context, v: Float) { context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putFloat("strength", v.coerceIn(0.1f, 1f)).apply() }

    fun pulse(context: Context, durationMs: Long = 16L) {
        if (!enabled(context)) return
        val amp = (strength(context) * 255f).toInt().coerceIn(20, 255)
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, amp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HapticsSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(EchoHaptics.enabled(context)) }
    var strength by remember { mutableStateOf(EchoHaptics.strength(context)) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Haptics & Tactile Feedback") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("haptics_back_btn")) {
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Tactile Haptics", fontWeight = FontWeight.Bold)
                    Text("Crisp feedback for scrubber ticks, likes, EQ detents, and Music Flow swipes", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = enabled, onCheckedChange = { enabled = it; EchoHaptics.setEnabled(context, it) })
            }
            Column {
                Text("Intensity: ${(strength * 100).toInt()}%", fontWeight = FontWeight.Medium)
                Slider(
                    value = strength,
                    onValueChange = { strength = it; EchoHaptics.setStrength(context, it) },
                    onValueChangeFinished = { EchoHaptics.pulse(context) },
                    valueRange = 0.1f..1f,
                )
            }
            NothingPillButton(
                text = "Test Haptic Pulse",
                icon = Icons.Rounded.Vibration,
                onClick = { EchoHaptics.pulse(context, 28L) },
                modifier = Modifier.fillMaxWidth().testTag("test_haptics_btn"),
            )
        }
    }
}
