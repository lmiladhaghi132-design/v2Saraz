package com.v2ray.ang.ui.glass

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Round glass button with a colour tint and a content slot (Stage 2B: the hero card's connect button).
 *
 * Same glass pipeline, press/hover indication and focus ring as [GlassOrb]; what differs:
 *  - [tint] is painted over the glass (pass a transparent colour for plain glass; animate it from the caller);
 *  - the glyph is whatever [content] draws (the caller owns it, so it can morph or show a spinner);
 *  - [busy] draws a rotating white arc and blocks input (connecting / disconnecting);
 *  - semantics are a switch: [contentDescription] names it, [stateText] says where it stands.
 *
 * Needs a [glass] source behind it that is NOT one of its own ancestors (see XrayHeroCard).
 */
@Composable
fun GlassConnectOrb(
    onClick: () -> Unit,
    glass: LiquidGlassState,
    contentDescription: String,
    tint: Color,
    modifier: Modifier = Modifier,
    tier: GlassTier = resolveGlassTier(),
    dark: Boolean = isSystemInDarkTheme(),
    enabled: Boolean = true,
    busy: Boolean = false,
    stateText: String? = null,
    diameter: Dp = 60.dp,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable BoxScope.() -> Unit,
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val ix = rememberGlassInteraction(interactionSource)
    val usable = enabled && !busy
    val indication = rememberGlassIndication(CircleShape, dark, reduced)
    val angle = rememberSpinAngle(reduced)

    Box(
        modifier
            .size(diameter)
            .graphicsLayer { alpha = if (enabled) 1f else GlassTokens.DISABLED_GLASS_ALPHA }
            .clickable(
                interactionSource = interactionSource, indication = indication,
                enabled = usable, role = Role.Switch, onClick = onClick,
            )
            .semantics {
                this.contentDescription = contentDescription
                if (stateText != null) stateDescription = stateText
            }
            .glassFocusRing({ usable && ix.focused.value }, CircleShape, pal.focusRing)
            .glassEffect(tier, glass, dark)
            .drawBehind {
                if (tint.alpha > 0f) drawCircle(tint)
                // Soft highlight from the top-left, then a thin rim: reads as a glass bead on every tier.
                drawCircle(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = if (dark) 0.22f else 0.32f), Color.Transparent),
                        start = Offset.Zero,
                        end = Offset(this.size.width, this.size.height),
                    ),
                )
                drawCircle(
                    Color.White.copy(alpha = if (dark) 0.26f else 0.45f),
                    radius = this.size.minDimension / 2f - 0.5.dp.toPx(),
                    style = Stroke(1.dp.toPx()),
                )
                if (busy) {
                    val stroke = 3.dp.toPx()
                    val inset = 6.dp.toPx() + stroke / 2f
                    val arcSize = Size(this.size.width - 2f * inset, this.size.height - 2f * inset)
                    drawCircle(Color.White.copy(alpha = 0.25f), radius = arcSize.width / 2f, style = Stroke(stroke))
                    rotate(angle.value) {
                        drawArc(
                            Color.White.copy(alpha = 0.95f), startAngle = -90f, sweepAngle = 100f, useCenter = false,
                            topLeft = Offset(inset, inset), size = arcSize,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center,
        content = content,
    )
}
