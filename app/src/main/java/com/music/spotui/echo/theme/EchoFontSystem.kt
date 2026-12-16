package com.music.spotui.echo.theme

import android.content.Context
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class EchoFontChoice(
    val displayName: String,
    val description: String,
    val fontFamily: FontFamily,
) {
    SYSTEM("System Sans", "Clean native Android typography", FontFamily.SansSerif),
    INTER("Inter", "Precision neo-grotesque designed for high legibility", NothingTokens.InterFont),
    PLUS_JAKARTA_SANS("Plus Jakarta Sans", "Geometric modern editorial display & body type", NothingTokens.PlusJakartaSansFont),
    OUTFIT("Outfit", "Warm contemporary geometric sans-serif", NothingTokens.OutfitFont),
    JETBRAINS_MONO("JetBrains Mono", "Technical monospace for studio & audiophile clarity", NothingTokens.JetBrainsMonoFont),
    DOT_GOTHIC_16("DotGothic16 (Nothing)", "Signature Nothing OS 5.0 dot-matrix display typography", NothingTokens.DotMatrixFont),
}

object EchoFontPreferences {
    private const val PREF = "echo_font_prefs"
    private const val KEY_FONT = "selected_font"

    fun currentFont(context: Context): EchoFontChoice {
        val raw = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_FONT, EchoFontChoice.PLUS_JAKARTA_SANS.name).orEmpty()
        return runCatching { EchoFontChoice.valueOf(raw) }.getOrDefault(EchoFontChoice.PLUS_JAKARTA_SANS)
    }

    fun setFont(context: Context, choice: EchoFontChoice) {
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY_FONT, choice.name).apply()
        com.music.spotui.data.preferences.signalUiSettingsChanged()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontSelectionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(EchoFontPreferences.currentFont(context)) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Typography & Fonts") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("font_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(EchoFontChoice.entries) { choice ->
                val isSelected = choice == selected
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selected = choice
                            EchoFontPreferences.setFont(context, choice)
                        }
                        .testTag("font_option_${choice.name.lowercase()}"),
                    shape = RoundedCornerShape(18.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = choice.displayName,
                                fontFamily = choice.fontFamily,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (isSelected) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = choice.description,
                            fontFamily = choice.fontFamily,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Now Playing • 24-bit / 96 kHz • 03:42",
                            fontFamily = choice.fontFamily,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}
