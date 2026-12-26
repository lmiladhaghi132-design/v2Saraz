package com.v2ray.ang.ui.glass

import android.annotation.SuppressLint
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Shared Liquid Glass components. Rules for every component here:
 *  - States: Default, Pressed, Focused, Hovered, Selected, Disabled, Loading.
 *  - Pressed/Hovered come from [GlassIndication] (no Material ripple), Focused from [glassFocusRing].
 *  - Every color is explicit (GlassPalette). Nothing reads LocalContentColor / MaterialTheme.
 *  - Loading = not clickable + stateDescription "Loading". Disabled = not clickable + disabled semantics.
 *  - Glass only on the circle button and the orb. Pill, row and toggle are flat.
 */

/** Picks the glass modifier for a tier; falls back to C when the tier is unsupported on this device. */
@SuppressLint("NewApi")
@Composable
internal fun Modifier.glassEffect(tier: GlassTier, glass: LiquidGlassState, dark: Boolean): Modifier = when {
    tier == GlassTier.A && Build.VERSION.SDK_INT >= GlassTokens.TIER_A_MIN_SDK -> liquidGlassTierA(glass, dark)
    tier == GlassTier.B && Build.VERSION.SDK_INT >= GlassTokens.TIER_B_MIN_SDK -> glassTierB(glass, dark)
    else -> glassTierC(dark)
}

// ------------------------------------------------------------------ circle button (glass)

/** Header circle button. Needs a [glass] source behind it, like [GlassNavBar]. */
@Composable
fun GlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    glass: LiquidGlassState,
    modifier: Modifier = Modifier,
    tier: GlassTier = resolveGlassTier(),
    dark: Boolean = isSystemInDarkTheme(),
    enabled: Boolean = true,
    selected: Boolean = false,
    loading: Boolean = false,
    size: Dp = GlassTokens.MIN_TOUCH_DP.dp,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    if (isPrismalGlassSupported()) {
        PrismalCircleButton(icon, contentDescription, onClick, glass, modifier, dark, enabled, selected, loading, size)
        return
    }
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val ix = rememberGlassInteraction(interactionSource)
    val usable = enabled && !loading
    val indication = rememberGlassIndication(CircleShape, dark, reduced)

    Box(
        modifier
            .size(size)
            .graphicsLayer { alpha = if (enabled) 1f else GlassTokens.DISABLED_GLASS_ALPHA }
            .clickable(
                interactionSource = interactionSource, indication = indication,
                enabled = usable, role = Role.Button, onClick = onClick,
            )
            .semantics {
                this.contentDescription = contentDescription
                this.selected = selected
                if (loading) stateDescription = "Loading"
            }
            .glassFocusRing({ usable && ix.focused.value }, CircleShape, pal.focusRing)
            .glassEffect(tier, glass, dark)
            .then(if (selected) Modifier.drawBehind { drawCircle(pal.selectedFill) } else Modifier)
            .then(if (selected) Modifier.border(1.5.dp, pal.accent, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) SpinningSync(pal.ink, reduced, 24.dp)
        else Icon(icon, contentDescription = null, tint = pal.ink, modifier = Modifier.size(24.dp))
    }
}

// ------------------------------------------------------------------ connect orb (glass)

/**
 * Connect orb. [selected] = connected (accent ring + accent fill), [loading] = connecting
 * (rotating accent arc). Icon stays ink in every state (accent on light glass is too low contrast).
 */
@Composable
fun GlassOrb(
    onClick: () -> Unit,
    glass: LiquidGlassState,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tier: GlassTier = resolveGlassTier(),
    dark: Boolean = isSystemInDarkTheme(),
    enabled: Boolean = true,
    selected: Boolean = false,
    loading: Boolean = false,
    size: Dp = 132.dp,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val ix = rememberGlassInteraction(interactionSource)
    val usable = enabled && !loading
    val indication = rememberGlassIndication(CircleShape, dark, reduced)
    val angle = rememberSpinAngle(reduced)

    Box(
        modifier
            .size(size)
            .graphicsLayer { alpha = if (enabled) 1f else GlassTokens.DISABLED_GLASS_ALPHA }
            .clickable(
                interactionSource = interactionSource, indication = indication,
                enabled = usable, role = Role.Button, onClick = onClick,
            )
            .semantics {
                this.contentDescription = contentDescription
                this.selected = selected
                if (loading) stateDescription = "Connecting"
            }
            .glassFocusRing({ usable && ix.focused.value }, CircleShape, pal.focusRing)
            .glassEffect(tier, glass, dark)
            .drawBehind {
                if (selected) drawCircle(pal.selectedFill)
                val stroke = 3.dp.toPx()
                val inset = 8.dp.toPx() + stroke / 2f
                val arcSize = Size(this.size.width - 2 * inset, this.size.height - 2 * inset)
                if (selected) {
                    drawCircle(pal.accent, radius = arcSize.width / 2f, style = Stroke(stroke))
                }
                if (loading) {
                    drawCircle(pal.hairline, radius = arcSize.width / 2f, style = Stroke(stroke))
                    rotate(angle.value) {
                        drawArc(
                            pal.accent, startAngle = -90f, sweepAngle = 100f, useCenter = false,
                            topLeft = Offset(inset, inset), size = arcSize,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Outlined.PowerSettingsNew, contentDescription = null, tint = pal.ink,
            modifier = Modifier.size(size * 0.34f),
        )
    }
}

// ------------------------------------------------------------------ pill (flat)

@Composable
fun GlassPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    enabled: Boolean = true,
    selected: Boolean = false,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val ix = rememberGlassInteraction(interactionSource)
    val usable = enabled && !loading
    val shape = RoundedCornerShape(50)
    val indication = rememberGlassIndication(shape, dark, reduced)

    val fill = when {
        selected && !enabled -> pal.accent.copy(alpha = 0.35f)
        selected -> pal.accent
        else -> pal.card
    }
    val content = when {
        !enabled -> pal.disabledInk
        selected -> pal.onAccent
        else -> pal.ink
    }

    Row(
        modifier
            .defaultMinSize(minHeight = GlassTokens.MIN_TOUCH_DP.dp)
            .clickable(
                interactionSource = interactionSource, indication = indication,
                enabled = usable, role = Role.Button, onClick = onClick,
            )
            .semantics {
                this.selected = selected
                if (loading) stateDescription = "Loading"
            }
            .glassFocusRing({ usable && ix.focused.value }, shape, pal.focusRing)
            .background(fill, shape)
            .then(if (selected) Modifier else Modifier.border(1.dp, pal.hairline, shape))
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (loading) GlassSpinner(content, reduced, 16.dp, 2f)
        else if (leadingIcon != null) Icon(leadingIcon, null, tint = content, modifier = Modifier.size(18.dp))
        Text(
            text, color = content, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

// ------------------------------------------------------------------ row (flat)

@Composable
fun GlassRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    dark: Boolean = isSystemInDarkTheme(),
    enabled: Boolean = true,
    selected: Boolean = false,
    loading: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val ix = rememberGlassInteraction(interactionSource)
    val usable = enabled && !loading
    val shape = RoundedCornerShape(24.dp)
    val indication = rememberGlassIndication(shape, dark, reduced)

    val titleColor = if (enabled) pal.ink else pal.disabledInk
    val subtitleColor = if (enabled) pal.muted else pal.disabledMuted

    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(
                interactionSource = interactionSource, indication = indication,
                enabled = usable, role = Role.Button, onClick = onClick,
            )
            .semantics {
                this.selected = selected
                if (loading) stateDescription = "Loading"
            }
            .glassFocusRing({ usable && ix.focused.value }, shape, pal.focusRing)
            .background(pal.card, shape)
            .then(if (selected) Modifier.background(pal.accent.copy(alpha = 0.10f), shape) else Modifier)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) pal.accent else pal.hairline, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, color = titleColor, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, color = subtitleColor, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        when {
            loading -> GlassSpinner(titleColor, reduced, 20.dp)
            selected -> Box(
                Modifier.size(24.dp).background(if (enabled) pal.accent else pal.accent.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Check, null, tint = if (enabled) pal.onAccent else pal.disabledInk,
                    modifier = Modifier.size(16.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ toggle (flat)

/**
 * Switch. Selected = checked (accent track). Pressed widens the thumb, hovered lightens the track,
 * loading puts a spinner on the thumb and blocks input. No ripple.
 */
@Composable
fun GlassToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    enabled: Boolean = true,
    loading: Boolean = false,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val ix = rememberGlassInteraction(interactionSource)
    val usable = enabled && !loading
    val trackShape = RoundedCornerShape(50)
    val angle = rememberSpinAngle(reduced)
    val progress = animateFloatAsState(
        if (checked) 1f else 0f, spring(stiffness = if (reduced) 100000f else 500f), label = "toggleX",
    )
    val thumbGrow = animateFloatAsState(
        if (ix.pressed.value && usable && !reduced) 1f else 0f, spring(stiffness = 700f), label = "toggleGrow",
    )
    val dim = if (enabled) 1f else GlassTokens.DISABLED_CONTENT_ALPHA

    // 56 x 48 touch target around a 52 x 32 track.
    Box(
        modifier
            .size(width = 56.dp, height = GlassTokens.MIN_TOUCH_DP.dp)
            .toggleable(
                value = checked, enabled = usable, role = Role.Switch,
                interactionSource = interactionSource, indication = null, onValueChange = onCheckedChange,
            )
            .semantics {
                this.contentDescription = contentDescription
                if (loading) stateDescription = "Loading"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 52.dp, height = 32.dp)
                .glassFocusRing({ usable && ix.focused.value }, trackShape, pal.focusRing)
                .drawBehind {
                    val trackColor = if (checked) pal.accent else pal.trackOff
                    drawRoundRect(trackColor, cornerRadius = CornerRadius(size.height / 2f), alpha = dim)
                    if (!checked) {
                        drawRoundRect(
                            pal.hairline, cornerRadius = CornerRadius(size.height / 2f),
                            style = Stroke(1.dp.toPx()), alpha = dim,
                        )
                    }
                    val hi = when {
                        !usable -> 0f
                        ix.pressed.value -> GlassTokens.PRESS_ALPHA
                        ix.hovered.value -> GlassTokens.HOVER_ALPHA
                        else -> 0f
                    }
                    if (hi > 0f) drawRoundRect(pal.ink.copy(alpha = hi), cornerRadius = CornerRadius(size.height / 2f))

                    val pad = 4.dp.toPx()
                    val thumbH = size.height - 2 * pad
                    val thumbW = thumbH + 4.dp.toPx() * thumbGrow.value
                    val travel = size.width - 2 * pad - thumbW
                    val x = pad + travel * progress.value
                    val thumbColor = if (checked) Color.White else pal.muted
                    drawRoundRect(
                        thumbColor, Offset(x, pad), Size(thumbW, thumbH), CornerRadius(thumbH / 2f), alpha = dim,
                    )
                    if (loading) {
                        val stroke = 2.dp.toPx()
                        val d = thumbH * 0.55f
                        rotate(angle.value, Offset(x + thumbW / 2f, size.height / 2f)) {
                            drawArc(
                                if (checked) pal.accent else pal.ink, 0f, 270f, false,
                                Offset(x + (thumbW - d) / 2f, (size.height - d) / 2f), Size(d, d),
                                style = Stroke(stroke, cap = StrokeCap.Round),
                            )
                        }
                    }
                },
        )
    }
}
