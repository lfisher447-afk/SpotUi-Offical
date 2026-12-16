package com.music.spotui.echo.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun NothingDottedDivider(
    modifier: Modifier = Modifier,
    color: Color = LocalNothingTheme.current.border,
    dotRadius: Dp = 1.dp,
    spacing: Dp = 6.dp,
) {
    Canvas(modifier = modifier.fillMaxWidth().height(dotRadius * 2)) {
        val r = dotRadius.toPx()
        val step = spacing.toPx().coerceAtLeast(r * 3f)
        var x = r
        val y = size.height / 2f
        while (x < size.width) {
            drawCircle(color = color, radius = r, center = Offset(x, y))
            x += step
        }
    }
}

@Composable
fun NothingSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    val cfg = LocalNothingTheme.current
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title.uppercase(),
            fontFamily = NothingTokens.DotMatrixFont,
            fontSize = 15.sp,
            letterSpacing = 1.5.sp,
            color = if (cfg.enabled) cfg.textPrimary else MaterialTheme.colorScheme.onBackground,
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing.uppercase(),
                fontFamily = NothingTokens.JetBrainsMonoFont,
                fontSize = 11.sp,
                color = NothingTokens.Red,
            )
        }
    }
}

@Composable
fun NothingCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val cfg = LocalNothingTheme.current
    val bg = if (cfg.enabled) cfg.surface else MaterialTheme.colorScheme.surfaceContainerHigh
    val borderColor = if (cfg.enabled) cfg.border else MaterialTheme.colorScheme.outlineVariant
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = bg,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Box(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun NothingStatusPill(
    label: String,
    active: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val bg = if (active) NothingTokens.Red else NothingTokens.DarkSurfaceElevated
    val fg = Color.White
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, if (active) NothingTokens.Red else NothingTokens.DarkBorder, CircleShape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.uppercase(),
            fontFamily = NothingTokens.JetBrainsMonoFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
        )
    }
}

@Composable
fun NothingPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = true,
    icon: ImageVector? = null,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.minimumInteractiveComponentSize(),
        shape = CircleShape,
        color = if (accent) NothingTokens.Red else NothingTokens.DarkSurfaceElevated,
        border = BorderStroke(1.dp, if (accent) NothingTokens.Red else NothingTokens.DarkBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text.uppercase(),
                fontFamily = NothingTokens.JetBrainsMonoFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
    }
}

@Composable
fun NothingCircleTransportButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    primary: Boolean = false,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(size.coerceAtLeast(48.dp)),
        shape = CircleShape,
        color = if (primary) NothingTokens.Red else NothingTokens.DarkSurfaceElevated,
        border = BorderStroke(1.dp, if (primary) NothingTokens.Red else NothingTokens.DarkBorder),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
fun NothingSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable { onCheckedChange(!checked) }
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(52.dp)
                .height(28.dp)
                .clip(CircleShape)
                .background(if (checked) NothingTokens.Red else NothingTokens.DarkSurfaceElevated)
                .border(1.dp, if (checked) NothingTokens.Red else NothingTokens.DarkBorder, CircleShape)
                .padding(horizontal = 4.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}

@Composable
fun NothingDotEqualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    columns: Int = 5,
    rows: Int = 5,
    activeColor: Color = NothingTokens.Red,
    inactiveColor: Color = Color.White.copy(alpha = 0.16f),
) {
    val transition = rememberInfiniteTransition(label = "nothing_eq")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "eq_phase",
    )
    Canvas(modifier = modifier.size(width = (columns * 7).dp, height = (rows * 7).dp)) {
        val dx = size.width / columns
        val dy = size.height / rows
        val radius = (minOf(dx, dy) * 0.28f).coerceAtLeast(1.5f)
        for (c in 0 until columns) {
            val amp = if (isPlaying) {
                (0.25f + 0.75f * abs(sin(phase + c * 0.95f)))
            } else {
                0.2f
            }
            val litRows = (amp * rows).toInt().coerceIn(1, rows)
            for (r in 0 until rows) {
                val fromBottom = rows - 1 - r
                val lit = fromBottom < litRows
                drawCircle(
                    color = if (lit) activeColor else inactiveColor,
                    radius = radius,
                    center = Offset(dx * (c + 0.5f), dy * (r + 0.5f)),
                )
            }
        }
    }
}

@Composable
fun NothingDottedSeekbar(
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    dotCount: Int = 36,
    activeColor: Color = NothingTokens.Red,
    inactiveColor: Color = Color.White.copy(alpha = 0.22f),
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onSeek((offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onSeek((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            },
    ) {
        val clamped = progress.coerceIn(0f, 1f)
        val step = size.width / dotCount.coerceAtLeast(2)
        val cy = size.height / 2f
        val activeIdx = (clamped * (dotCount - 1)).toInt()
        for (i in 0 until dotCount) {
            val isThumb = i == activeIdx
            val isPlayed = i <= activeIdx
            drawCircle(
                color = if (isPlayed) activeColor else inactiveColor,
                radius = if (isThumb) 5.dp.toPx() else 2.2.dp.toPx(),
                center = Offset(step * (i + 0.5f), cy),
            )
        }
    }
}

@Composable
fun NothingMiniProgressLine(
    progress: Float,
    modifier: Modifier = Modifier,
    activeColor: Color = NothingTokens.Red,
) {
    Canvas(modifier = modifier.fillMaxWidth().height(3.dp)) {
        val count = 48
        val step = size.width / count
        val lit = (progress.coerceIn(0f, 1f) * count).toInt()
        for (i in 0 until count) {
            drawCircle(
                color = if (i <= lit) activeColor else Color.White.copy(alpha = 0.16f),
                radius = 1.2.dp.toPx(),
                center = Offset(step * (i + 0.5f), size.height / 2f),
            )
        }
    }
}

@Composable
fun NothingCircularProgressArtwork(
    progress: Float,
    modifier: Modifier = Modifier,
    ringColor: Color = NothingTokens.Red,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val stroke = 3.dp.toPx()
            drawArc(
                color = Color.White.copy(alpha = 0.14f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        Box(modifier = Modifier.padding(6.dp).clip(CircleShape), content = content)
    }
}

@Composable
fun NothingArtworkFrame(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .border(1.dp, NothingTokens.DarkBorder, shape)
            .background(NothingTokens.DarkSurface),
        content = content,
    )
}
