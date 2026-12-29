package com.v2ray.ang.ui.xray

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.LiquidGlassState
import com.v2ray.ang.ui.glass.PrismalCircleButtonBase
import com.v2ray.ang.ui.glass.isPrismalGlassSupported

/**
 * The big round connect button: Prismal glass ring, coloured core, spinning arc while the tunnel
 * changes state and a soft pulse once connected. [animate] is false for reduced motion / not started.
 */
@Composable
internal fun HeroOrbButton(
    kind: HeroButtonKind,
    onClick: () -> Unit,
    glass: LiquidGlassState,
    dark: Boolean,
    animate: Boolean,
    contentDescription: String,
    stateText: String,
) {
    val pal = glassPalette(dark)
    val busy = kind == HeroButtonKind.CONNECTING || kind == HeroButtonKind.DISCONNECTING ||
        kind == HeroButtonKind.TESTING
    val connected = kind == HeroButtonKind.DISCONNECT
    val usable = kind != HeroButtonKind.DISCONNECTING
    val tint by animateColorAsState(
        when (kind) {
            HeroButtonKind.RETRY -> pal.danger
            HeroButtonKind.CONNECTING, HeroButtonKind.TESTING -> pal.amber
            HeroButtonKind.DISCONNECTING -> pal.muted
            else -> pal.accent
        },
        tween(350), label = "orbTint",
    )
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && usable) 0.93f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "orbPress",
    )

    Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
        // Two quiet halos around the button give it depth.
        Box(Modifier.size(190.dp).clip(CircleShape).background(tint.copy(alpha = 0.05f)))
        Box(Modifier.size(170.dp).clip(CircleShape).background(tint.copy(alpha = 0.07f)))
        // Animated rings live in their own composables so idle states run no frame clock.
        if (animate && connected) OrbPulse(tint)
        if (busy) OrbArc(tint, animate)

        val core: @Composable () -> Unit = {
            Box(
                Modifier.size(118.dp).clip(CircleShape)
                    .background(tint.copy(alpha = if (connected) 1f else 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PowerSettingsNew, contentDescription = null,
                    tint = if (connected) pal.onAccent else tint, modifier = Modifier.size(52.dp),
                )
            }
        }
        val pressScale = Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .semantics {
                this.contentDescription = contentDescription
                stateDescription = stateText
            }
        if (isPrismalGlassSupported()) {
            PrismalCircleButtonBase(
                onClick = onClick, glass = glass, modifier = pressScale,
                enabled = usable, size = 146.dp, content = core,
            )
        } else {
            Box(
                pressScale.size(146.dp).clip(CircleShape)
                    .background(pal.ink.copy(alpha = 0.06f))
                    .border(1.dp, pal.hairline, CircleShape)
                    .clickable(
                        interactionSource = source, indication = null,
                        enabled = usable, role = Role.Button, onClick = onClick,
                    ),
                contentAlignment = Alignment.Center,
            ) { core() }
        }
    }
}

@Composable
private fun OrbPulse(tint: Color) {
    val t by rememberInfiniteTransition(label = "orbPulse").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "p",
    )
    Canvas(Modifier.size(190.dp)) {
        val r = 73.dp.toPx() + (size.minDimension / 2 - 73.dp.toPx()) * t
        drawCircle(tint.copy(alpha = 0.35f * (1f - t)), radius = r, style = Stroke(2.dp.toPx()))
    }
}

@Composable
private fun OrbArc(tint: Color, animate: Boolean) {
    val angle = if (animate) {
        val a by rememberInfiniteTransition(label = "orbArc").animateFloat(
            0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "a",
        )
        a
    } else 0f
    Canvas(Modifier.size(162.dp)) {
        val sw = 4.dp.toPx()
        drawArc(
            tint, startAngle = angle - 90f, sweepAngle = 96f, useCenter = false,
            topLeft = Offset(sw / 2, sw / 2), size = Size(size.width - sw, size.height - sw),
            style = Stroke(sw, cap = StrokeCap.Round),
        )
    }
}
