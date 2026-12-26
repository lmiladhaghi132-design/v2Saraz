package com.v2ray.ang.ui.glass

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val PillShape: Shape = RoundedCornerShape(50)

private fun Modifier.softShadow(): Modifier = shadow(
    elevation = GlassTokens.SHADOW_DP.dp, shape = PillShape, clip = false,
    ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.25f),
)

private fun Modifier.hairline(dark: Boolean): Modifier = border(
    Dp.Hairline,
    (if (dark) Color.White else Color.Black).copy(alpha = GlassTokens.HAIRLINE_ALPHA),
    PillShape,
)

private fun tint(dark: Boolean): Color =
    if (dark) GlassTokens.TintDark.copy(alpha = GlassTokens.B_TINT_DARK_ALPHA)
    else GlassTokens.TintLight.copy(alpha = GlassTokens.B_TINT_LIGHT_ALPHA)

/**
 * Tier C ("reduce effects" / unsupported glass): flat palette-card fill + hairline, no shadow.
 * Must match the flat fallback of neighbouring surfaces (Current Sub pill, cards use pal.card);
 * the old TintDark fill (~#121217 at 85%) read near-black next to them in dark theme.
 */
@Composable
internal fun Modifier.glassTierC(dark: Boolean): Modifier {
    val pal = glassPalette(dark)
    return this.clip(PillShape).background(pal.card).border(1.dp, pal.hairline, PillShape)
}

/** Tier B: blurred + saturated copy of the content behind the bar, flat tint, hairline, shadow. */
@RequiresApi(31)
@Composable
internal fun Modifier.glassTierB(state: LiquidGlassState, dark: Boolean): Modifier {
    val layer = rememberGraphicsLayer()
    val driver = remember { TierBDriver() }
    var barOrigin by remember { mutableStateOf(Offset.Zero) }
    val tintColor = tint(dark)
    return this
        .softShadow()
        .clip(PillShape)
        .onGloballyPositioned { barOrigin = it.positionInRoot() }
        .drawWithContent {
            val margin = GlassTokens.B_BLUR_MARGIN_DP * density
            val layerSize = IntSize(
                (size.width + 2 * margin).roundToInt(), (size.height + 2 * margin).roundToInt(),
            )
            driver.update(layer, state.backdrop, layerSize, barOrigin - state.sourceOrigin, margin, density, dark, this)
            translate(-margin, -margin) { drawLayer(layer) }
            drawRect(tintColor)
            drawContent()
        }
        .hairline(dark)
}

/** Re-records / rebuilds the effect only when an input changes. */
@RequiresApi(31)
private class TierBDriver {
    private var lastSize = IntSize.Zero
    private var lastTopLeft = Offset.Unspecified
    private var lastDark: Boolean? = null
    private var lastDensity = -1f

    fun update(
        layer: GraphicsLayer, backdrop: GraphicsLayer, size: IntSize, topLeft: Offset,
        margin: Float, density: Float, dark: Boolean, scope: DrawScope,
    ) {
        // Re-record every draw (PrismalAGSL does the same): below API 33 the renderer can otherwise keep
        // showing a stale copy of the backdrop inside this layer while the page scrolls.
        lastSize = size; lastTopLeft = topLeft
        val ox = topLeft.x - margin
        val oy = topLeft.y - margin
        layer.record(scope, scope.layoutDirection, size) { translate(-ox, -oy) { drawLayer(backdrop) } }
        if (dark != lastDark || density != lastDensity) {
            lastDark = dark; lastDensity = density
            val sigma = GlassTokens.B_BLUR_DP * density
            val blur = AndroidRenderEffect.createBlurEffect(sigma, sigma, Shader.TileMode.CLAMP)
            val sat = ColorMatrix().apply {
                setSaturation(if (dark) GlassTokens.B_SATURATION_DARK else GlassTokens.B_SATURATION_LIGHT)
            }
            layer.renderEffect = AndroidRenderEffect
                .createColorFilterEffect(ColorMatrixColorFilter(sat), blur)
                .asComposeRenderEffect()
        }
    }
}
