package com.v2ray.ang.ui.glass

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.ui.res.painterResource
import com.v2ray.ang.R
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Pressed / focused / hovered as State: read them in draw lambdas to avoid recomposition. */
@Stable
class GlassInteraction(val pressed: State<Boolean>, val focused: State<Boolean>, val hovered: State<Boolean>)

@Composable
fun rememberGlassInteraction(source: InteractionSource): GlassInteraction =
    GlassInteraction(
        source.collectIsPressedAsState(), source.collectIsFocusedAsState(), source.collectIsHoveredAsState(),
    )

// ---------------------------------------------------------------- indication

/**
 * Custom indication (replaces the Material ripple): press = scale + ink overlay, hover = lighter overlay.
 * Focus is NOT handled here, see [glassFocusRing]. Everything is animated and read in the draw phase.
 * Reduced motion: no scale, no easing (snaps).
 */
data class GlassIndication(
    val shape: Shape,
    val pressOverlay: Color,
    val hoverOverlay: Color,
    val pressScale: Float,
    val reduced: Boolean,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        GlassIndicationNode(interactionSource, this)
}

private class GlassIndicationNode(
    private val source: InteractionSource,
    private val spec: GlassIndication,
) : androidx.compose.ui.Modifier.Node(), DrawModifierNode {
    private val press = Animatable(0f)
    private val hover = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { i ->
                val inMs = if (spec.reduced) 0 else 70
                val outMs = if (spec.reduced) 0 else 200
                when (i) {
                    is PressInteraction.Press -> launch { press.animateTo(1f, tween(inMs)) }
                    is PressInteraction.Release, is PressInteraction.Cancel ->
                        launch { press.animateTo(0f, tween(outMs)) }
                    is HoverInteraction.Enter -> launch { hover.animateTo(1f, tween(outMs / 2 + inMs)) }
                    is HoverInteraction.Exit -> launch { hover.animateTo(0f, tween(outMs)) }
                    else -> Unit
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val p = press.value
        val h = hover.value
        val s = if (spec.reduced) 1f else 1f - (1f - spec.pressScale) * p
        scale(s, s, center) {
            this@draw.drawContent()
            if (h > 0f || p > 0f) {
                val outline = spec.shape.createOutline(size, layoutDirection, this)
                if (h > 0f) drawGlassOutline(outline, spec.hoverOverlay, alpha = h)
                if (p > 0f) drawGlassOutline(outline, spec.pressOverlay, alpha = p)
            }
        }
    }
}

@Composable
fun rememberGlassIndication(shape: Shape, dark: Boolean, reduced: Boolean): Indication {
    val pal = glassPalette(dark)
    return remember(shape, dark, reduced) {
        GlassIndication(shape, pal.pressOverlay, pal.hoverOverlay, GlassTokens.PRESS_SCALE, reduced)
    }
}

// ---------------------------------------------------------------- focus ring

/**
 * Keyboard / D-pad focus ring, [GlassTokens.FOCUS_RING_DP] thick with a [GlassTokens.FOCUS_GAP_DP] gap.
 * Drawn AFTER content and outside the bounds (or inside with [inset], for things clipped by a parent).
 * [visible] is read in the draw phase. Place it OUTSIDE any clip/background modifier.
 */
fun Modifier.glassFocusRing(
    visible: () -> Boolean,
    shape: Shape,
    color: Color,
    inset: Boolean = false,
): Modifier = drawWithContent {
    drawContent()
    if (visible()) {
        val stroke = GlassTokens.FOCUS_RING_DP * density
        val gap = GlassTokens.FOCUS_GAP_DP * density
        val grow = if (inset) -(gap + stroke / 2f) else (gap + stroke / 2f)
        val w = size.width + 2f * grow
        val h = size.height + 2f * grow
        if (w > 0f && h > 0f) {
            val outline = shape.createOutline(Size(w, h), layoutDirection, this)
            translate(-grow, -grow) { drawGlassOutline(outline, color, style = Stroke(stroke)) }
        }
    }
}

// ---------------------------------------------------------------- loading

/** Angle 0..360 looping. Under reduced motion it stays 0 (no infinite animation is created). */
@Composable
internal fun rememberSpinAngle(reduced: Boolean): State<Float> =
    if (reduced) remember { mutableFloatStateOf(0f) as MutableFloatState }
    else rememberInfiniteTransition(label = "glassSpin").animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(GlassTokens.SPINNER_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "glassSpinAngle",
    )

/** Spinning refresh-cw icon (res/drawable/ic_refresh_cw): the loading state of icon buttons, e.g. update subscription. */
@Composable
internal fun SpinningSync(tint: Color, reduced: Boolean, size: Dp) {
    val angle = rememberSpinAngle(reduced)
    Icon(
        painterResource(R.drawable.ic_refresh_cw), contentDescription = null, tint = tint,
        modifier = Modifier.size(size).graphicsLayer { rotationZ = angle.value },
    )
}

/** Small arc spinner (rows, pills, toggle). Static arc under reduced motion. */
@Composable
internal fun GlassSpinner(color: Color, reduced: Boolean, size: Dp = 20.dp, strokeDp: Float = 2.5f) {
    val angle = rememberSpinAngle(reduced)
    Canvas(Modifier.size(size)) {
        val stroke = strokeDp * density
        rotate(angle.value) {
            drawArc(
                color, startAngle = 0f, sweepAngle = 270f, useCenter = false,
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(this.size.width - stroke, this.size.height - stroke),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * Own outline painter (no dependency on where the platform helper lives): rectangle, rounded
 * rectangle and generic outlines all end up as one filled or stroked shape.
 */
internal fun DrawScope.drawGlassOutline(
    outline: Outline,
    color: Color,
    alpha: Float = 1f,
    style: DrawStyle = Fill,
) {
    when (outline) {
        is Outline.Rectangle -> drawRect(
            color, outline.rect.topLeft, Size(outline.rect.width, outline.rect.height), alpha, style,
        )
        is Outline.Rounded -> drawPath(Path().apply { addRoundRect(outline.roundRect) }, color, alpha, style)
        is Outline.Generic -> drawPath(outline.path, color, alpha, style)
    }
}

// ---------------------------------------------------------------- shared row interaction (Stage 1D, everywhere)

@Composable
private fun rememberRowIndication(shape: Shape, dark: Boolean): Indication {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    // Rows never scale (pressScale = 1): only the ink overlay shows press / hover.
    return remember(shape, dark, reduced) { GlassIndication(shape, pal.pressOverlay, pal.hoverOverlay, 1f, reduced) }
}

/**
 * Drop-in replacement for Modifier.clickable on rows, headers and segments: custom press/hover
 * overlay (no Material ripple), inset keyboard/D-pad focus ring, disabled semantics from [enabled].
 */
@Composable
fun Modifier.glassClickable(
    shape: Shape,
    dark: Boolean,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val ix = rememberGlassInteraction(source)
    val indication = rememberRowIndication(shape, dark)
    val pal = glassPalette(dark)
    return this
        .clickable(
            interactionSource = source, indication = indication, enabled = enabled,
            role = role, onClickLabel = onClickLabel, onClick = onClick,
        )
        .glassFocusRing({ enabled && ix.focused.value }, shape, pal.focusRing, inset = true)
}

/** Same as [glassClickable] for a whole row that toggles a switch (the Switch itself is not focusable). */
@Composable
fun Modifier.glassToggleable(
    value: Boolean,
    shape: Shape,
    dark: Boolean,
    enabled: Boolean = true,
    role: Role? = Role.Switch,
    onValueChange: (Boolean) -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val ix = rememberGlassInteraction(source)
    val indication = rememberRowIndication(shape, dark)
    val pal = glassPalette(dark)
    return this
        .toggleable(
            value = value, interactionSource = source, indication = indication,
            enabled = enabled, role = role, onValueChange = onValueChange,
        )
        .glassFocusRing({ enabled && ix.focused.value }, shape, pal.focusRing, inset = true)
}

/** True when the system animator duration scale is 0 (Developer options / battery saver). Live. */
@Composable
internal fun rememberReducedMotion(): Boolean {
    val ctx = LocalContext.current
    fun read() = Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var reduced by remember { mutableStateOf(read()) }
    DisposableEffect(ctx) {
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = read() }
        }
        ctx.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, obs,
        )
        onDispose { ctx.contentResolver.unregisterContentObserver(obs) }
    }
    return reduced
}
