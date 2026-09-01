package com.v2ray.ang.ui.main

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val ConnectedColor = Color(0xFF1DB954)
private val IdleColor = Color(0xFFFF8A3D)

/**
 * Floating connect pill that replaces the old bottom bar + overlapping FAB.
 * Icons are drawn with Canvas so no material-icons dependency is required.
 */
@Composable
fun MainConnectPill(
    displayText: String,
    isRunning: Boolean,
    isDarkTheme: Boolean,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current

    val accent by animateColorAsState(
        targetValue = if (isRunning) ConnectedColor else IdleColor,
        animationSpec = tween(durationMillis = 450),
        label = "accent"
    )

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "pressScale"
    )

    val infinite = rememberInfiniteTransition(label = "halo")
    val halo by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing)
        ),
        label = "haloProgress"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .height(72.dp),
        shape = RoundedCornerShape(36.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 10.dp,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(56.dp)) {
                if (isRunning) {
                    Canvas(modifier = Modifier.size(56.dp)) {
                        val r = size.minDimension / 2f
                        drawCircle(
                            color = accent.copy(alpha = (1f - halo) * 0.30f),
                            radius = r * (1f + halo * 0.45f)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .graphicsLayer {
                            scaleX = pressScale
                            scaleY = pressScale
                        }
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(accent.copy(alpha = 0.95f), accent.copy(alpha = 0.75f))
                            )
                        )
                        .clickable(
                            interactionSource = interaction,
                            indication = null
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onAction(MainAction.ToggleService)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = isRunning,
                        transitionSpec = {
                            (fadeIn(tween(180)) + scaleIn(initialScale = 0.6f))
                                .togetherWith(fadeOut(tween(140)) + scaleOut(targetScale = 0.6f))
                        },
                        label = "connectIcon"
                    ) { running ->
                        ConnectGlyph(
                            isRunning = running,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            // Strip the redundant "Connected" prefix that statusText already carries,
            // so the title line and the detail line never duplicate each other.
            val detailText = remember(displayText, isRunning) {
                val cleaned = displayText.trim()
                    .removePrefix("Connected")
                    .trimStart(',', ' ', '-', ':')
                    .trim()
                when {
                    cleaned.isNotEmpty() -> cleaned.replaceFirstChar { it.uppercaseChar() }
                    isRunning -> "Tap to test connection"
                    else -> "Tap the power button to start"
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(enabled = isRunning) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onAction(MainAction.TestCurrentServer)
                    }
                    .padding(vertical = 6.dp, horizontal = 4.dp)
            ) {
                AnimatedContent(
                    targetState = isRunning,
                    transitionSpec = {
                        (slideInVertically { it / 2 } + fadeIn(tween(200)))
                            .togetherWith(slideOutVertically { -it / 2 } + fadeOut(tween(150)))
                    },
                    label = "connectTitle"
                ) { running ->
                    Text(
                        text = if (running) "Connected" else "Not connected",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                AnimatedContent(
                    targetState = detailText,
                    transitionSpec = {
                        fadeIn(tween(200)).togetherWith(fadeOut(tween(150)))
                    },
                    label = "connectDetail"
                ) { detail ->
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .padding(end = 8.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
        }
    }
}

/**
 * Power symbol when idle, rounded stop square when running.
 * Drawn manually to avoid depending on androidx.compose.material:material-icons-*.
 */
@Composable
private fun ConnectGlyph(
    isRunning: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        if (isRunning) {
            val side = size.minDimension * 0.46f
            drawRoundRect(
                color = tint,
                topLeft = Offset(cx - side / 2f, cy - side / 2f),
                size = Size(side, side),
                cornerRadius = CornerRadius(side * 0.22f, side * 0.22f)
            )
        } else {
            val stroke = size.minDimension * 0.11f
            val r = size.minDimension * 0.34f
            drawArc(
                color = tint,
                startAngle = -60f,
                sweepAngle = 300f,
                useCenter = false,
                topLeft = Offset(cx - r, cy - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawLine(
                color = tint,
                start = Offset(cx, cy - r * 1.22f),
                end = Offset(cx, cy - r * 0.10f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
    }
}
