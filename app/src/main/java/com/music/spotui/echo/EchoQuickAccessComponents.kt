package com.music.spotui.echo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.echo.theme.NothingTokens
import com.music.spotui.ui.navigation.Routes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight deep-link bridge for Quick Settings Tiles (e.g. Echo Find) -> MyNavHost.
 */
object EchoDeepLinkRouter {
    private val _pendingRoute = MutableStateFlow<String?>(null)
    val pendingRoute: StateFlow<String?> = _pendingRoute.asStateFlow()

    fun openRoute(route: String) {
        _pendingRoute.value = route
    }

    fun consume() {
        _pendingRoute.value = null
    }
}

private data class EchoQuickChip(
    val label: String,
    val route: String,
    val icon: ImageVector,
    val accent: Boolean = false,
)

private val homeEchoChips = listOf(
    EchoQuickChip("Echo Studio", Routes.EchoHub.route, Icons.Rounded.Hub, accent = true),
    EchoQuickChip("Music Flow", Routes.EchoMusicFlow.route, Icons.Rounded.GraphicEq),
    EchoQuickChip("Wrapped", Routes.EchoWrapped.route, Icons.Rounded.AutoAwesome),
    EchoQuickChip("Echo Find", Routes.EchoFind.route, Icons.Rounded.Mic),
    EchoQuickChip("Echo Brain", Routes.EchoTasteGenerate.route, Icons.Rounded.Hub),
    EchoQuickChip("Charts", Routes.EchoCharts.route, Icons.Rounded.Public),
    EchoQuickChip("Audio Lab", Routes.EchoAudioLab.route, Icons.Rounded.Tune),
    EchoQuickChip("Axion EQ", Routes.EchoAxionEq.route, Icons.Rounded.Equalizer),
    EchoQuickChip("Nothing OS 5", Routes.EchoAppearance.route, Icons.Rounded.Palette),
)

@Composable
fun EchoHomeQuickStrip(
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(homeEchoChips, key = { it.route }) { chip ->
                Surface(
                    onClick = { onNavigate(chip.route) },
                    modifier = Modifier.testTag("home_echo_chip_${chip.route}"),
                    shape = RoundedCornerShape(999.dp),
                    color = if (chip.accent) NothingTokens.Red else Color(0xFF1A1D26),
                    border = BorderStroke(
                        1.dp,
                        if (chip.accent) NothingTokens.Red else Color.White.copy(alpha = 0.14f),
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = chip.icon,
                            contentDescription = chip.label,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = chip.label,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EchoSettingsSuiteCard(
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    NothingCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Echo Music Studio Suite",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        "Nothing OS 5.0, Liquid Glass, Axion Parametric EQ, Smart Crossmix, Echo Brain, Music Flow, Wrapped, USB DAC, Cloud & Tools",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                NothingStatusPill(label = "ALL 41", active = true)
            }
            Spacer(Modifier.height(12.dp))
            NothingPillButton(
                text = "Open Echo Studio Hub (Searchable)",
                onClick = { onNavigate(Routes.EchoHub.route) },
                modifier = Modifier.fillMaxWidth().testTag("settings_open_echo_hub"),
            )
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val shortcuts = listOf(
                    "Nothing OS 5" to Routes.EchoAppearance.route,
                    "Player Style" to Routes.EchoPlayerStyle.route,
                    "Liquid Glass" to Routes.EchoGlass.route,
                    "Lyrics Sync" to Routes.EchoLyricsSuite.route,
                    "Audio Lab & DAC" to Routes.EchoAudioLab.route,
                    "Axion EQ" to Routes.EchoAxionEq.route,
                    "Smart Crossmix" to Routes.EchoTransitions.route,
                    "Auto-Playlists" to Routes.EchoSmartAutoPlaylists.route,
                    "Canvas & Odesli" to Routes.EchoCanvasStudio.route,
                    "Local Media" to Routes.EchoLocalMedia.route,
                    "Auto & Cache" to Routes.EchoAutoAndCache.route,
                    "Echo Connect" to Routes.EchoConnect.route,
                    "Cloud Servers" to Routes.EchoCloudServers.route,
                    "Discord & LB" to Routes.EchoDiscordLb.route,
                    "Echo Backup" to Routes.EchoBackup.route,
                )
                items(shortcuts, key = { it.second }) { (label, route) ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .testTag("settings_echo_quick_$route")
                            .clickable { onNavigate(route) },
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}
