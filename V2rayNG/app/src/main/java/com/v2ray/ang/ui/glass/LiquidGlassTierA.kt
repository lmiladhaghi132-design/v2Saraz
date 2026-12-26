package com.v2ray.ang.ui.glass

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.layer.GraphicsLayer as Layer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import com.styropyr0.prismal.sources.PrismalGlassLayer
import com.styropyr0.prismal.sources.prismalGlassLayer
import com.styropyr0.prismal.sources.rememberPrismalGlassLayer
import kotlin.math.roundToInt

const val GLASS_TIER_A_MIN_SDK = 33

fun isTierASupported(): Boolean = Build.VERSION.SDK_INT >= GLASS_TIER_A_MIN_SDK

/** Holds the recorded backdrop. Create once per screen with [rememberLiquidGlassState]. */
@Stable
class LiquidGlassState internal constructor(
    internal val backdrop: Layer,
    /** Backdrop sampled by the Prismal glass components (bottom bar, header buttons). */
    internal val prismal: PrismalGlassLayer,
) {
    internal var sourceOrigin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberLiquidGlassState(): LiquidGlassState {
    val layer = rememberGraphicsLayer()
    val prismal = rememberPrismalGlassLayer()
    return remember(layer, prismal) { LiquidGlassState(layer, prismal) }
}

/** Put on the container holding EVERYTHING that should show through the glass (incl. its background). */
fun Modifier.liquidGlassSource(state: LiquidGlassState): Modifier =
    this
        .then(if (isPrismalGlassSupported()) Modifier.prismalGlassLayer(state.prismal) else Modifier)
        .onGloballyPositioned { state.sourceOrigin = it.positionInRoot() }
        .drawWithContent {
            val l = state.backdrop
            l.record(this, layoutDirection, IntSize(size.width.roundToInt(), size.height.roundToInt())) {
                this@drawWithContent.drawContent()
            }
            drawLayer(l)
        }

/**
 * Lens (selected-tab capsule) rect in BAR-LOCAL px; alpha 0..1. Mutable on purpose:
 * one instance is reused every frame so the draw phase allocates nothing.
 */
class GlassLens {
    var left = 0f; var top = 0f; var right = 0f; var bottom = 0f; var alpha = 1f
    fun set(l: Float, t: Float, r: Float, b: Float, a: Float = 1f) {
        left = l; top = t; right = r; bottom = b; alpha = a
    }
}

/**
 * Tier A: AGSL liquid glass. Put on the bar (a sibling drawn AFTER the source).
 * [lens] is invoked in the draw phase, so animating it never recomposes.
 * Bar must have an unclipped parent with >= 48dp free around it (shadow/refraction margin).
 */
@RequiresApi(33)
@Composable
fun Modifier.liquidGlassTierA(
    state: LiquidGlassState,
    dark: Boolean,
    cornerRadiusPx: (heightPx: Float) -> Float = { it / 2f },
    lens: () -> GlassLens? = { null },
): Modifier {
    val barLayer = rememberGraphicsLayer()
    val driver = remember { TierADriver() }
    var barOrigin by remember { mutableStateOf(Offset.Zero) }
    return this
        .onGloballyPositioned { barOrigin = it.positionInRoot() }
        .drawWithContent {
            val margin = 48f * density
            val w = size.width
            val h = size.height
            val layerSize = IntSize((w + 2 * margin).roundToInt(), (h + 2 * margin).roundToInt())
            val topLeft = barOrigin - state.sourceOrigin

            driver.update(
                barLayer, state.backdrop, layerSize, topLeft, margin, w, h,
                cornerRadiusPx(h), density, GlassTokens.intensity, dark, lens(), this,
            )
            translate(-margin, -margin) { drawLayer(barLayer) }
            drawContent()
        }
}

/**
 * Owns the RuntimeShader and re-applies the RenderEffect only when an input
 * changed, so an idle bar costs one drawLayer. (One small RenderEffect object is
 * created per CHANGE, unavoidable with RenderEffect; none when nothing changed.)
 */
@RequiresApi(33)
private class TierADriver {
    private val shader = RuntimeShader(LiquidGlassAgsl.SRC)
    private var lastSize = IntSize.Zero
    private var lastTopLeft = Offset.Unspecified
    private var lastIntensity = -1f
    private var lastDark: Boolean? = null
    private var lL = 0f; private var lT = 0f; private var lR = 0f; private var lB = 0f
    private var lastLensAlpha = -1f
    private var lastGeom = 0f

    fun update(
        layer: Layer, backdrop: Layer, size: IntSize, topLeft: Offset, margin: Float,
        w: Float, h: Float, radius: Float, density: Float, intensity: Float,
        dark: Boolean, lens: GlassLens?, scope: DrawScope,
    ) {
        // Like PrismalAGSL: the glass layer is re-recorded on EVERY draw, so it can never keep a stale or
        // empty copy of the backdrop (scroll, tab switch, first frame). Uniforms are only re-applied on change.
        var dirtyRecord = false
        if (size != lastSize || topLeft != lastTopLeft) {
            lastSize = size; lastTopLeft = topLeft; dirtyRecord = true
        }
        val geom = w * 31f + h * 17f + radius + density * 1000f
        val hasLens = lens != null && lens.alpha > 0f
        val lensAlpha = if (hasLens) lens!!.alpha else 0f
        val lensMoved = hasLens &&
            (lens!!.left != lL || lens.top != lT || lens.right != lR || lens.bottom != lB)
        val dirtyUniforms = dirtyRecord || geom != lastGeom || intensity != lastIntensity ||
            dark != lastDark || lensMoved || lensAlpha != lastLensAlpha

        run {
            val ox = topLeft.x - margin
            val oy = topLeft.y - margin
            layer.record(scope, scope.layoutDirection, size) { translate(-ox, -oy) { drawLayer(backdrop) } }
        }
        if (!dirtyUniforms) return

        lastGeom = geom; lastIntensity = intensity; lastDark = dark
        lastLensAlpha = lensAlpha
        if (hasLens) { lL = lens!!.left; lT = lens.top; lR = lens.right; lB = lens.bottom }

        shader.setFloatUniform("uBarCenter", margin + w / 2f, margin + h / 2f)
        shader.setFloatUniform("uBarHalf", w / 2f, h / 2f)
        shader.setFloatUniform("uBarRadius", radius)
        if (hasLens) {
            val lw = lens!!.right - lens.left
            val lh = lens.bottom - lens.top
            shader.setFloatUniform(
                "uLens", margin + (lens.left + lens.right) / 2f, margin + (lens.top + lens.bottom) / 2f,
                lw / 2f, lh / 2f,
            )
            shader.setFloatUniform("uLensRadius", minOf(lw, lh) / 2f)
            shader.setFloatUniform("uLensAlpha", lensAlpha)
        } else {
            shader.setFloatUniform("uLens", 0f, 0f, 1f, 1f)
            shader.setFloatUniform("uLensRadius", 0f)
            shader.setFloatUniform("uLensAlpha", 0f)
        }
        shader.setFloatUniform("uDensity", density)
        shader.setFloatUniform("uIntensity", intensity.coerceIn(0f, 1f))
        shader.setFloatUniform("uDark", if (dark) 1f else 0f)
        val bg = glassPalette(dark).background
        shader.setFloatUniform("uBg", bg.red, bg.green, bg.blue)
        layer.renderEffect =
            AndroidRenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}
