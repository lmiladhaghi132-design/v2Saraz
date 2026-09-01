package com.v2ray.ang.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/**
 * Backdrop that every glass surface on the main screen samples from.
 * Provided once by MainScreen so no composable needs the state in its signature.
 */
val LocalBackdropHaze = compositionLocalOf<HazeState?> { null }

@Composable
fun isLightSurface(): Boolean = MaterialTheme.colorScheme.surface.luminance() > 0.5f

/**
 * Ambient background. This used to be five drifting radial-gradient orbs
 * animated at 60fps behind the whole screen — that animation clock competed
 * with list scrolling for frame budget and also forced Haze to keep
 * re-sampling a moving layer. It is now a single static two-colour wash: one
 * cheap draw, no animation, no per-frame cost at all.
 */
@Composable
fun LiquidGlassBackdrop(modifier: Modifier = Modifier) {
    val isLight = isLightSurface()

    val base = remember(isLight) {
        if (isLight) {
            listOf(Color(0xFFEFF3FB), Color(0xFFE3EAF6))
        } else {
            listOf(Color(0xFF0E1117), Color(0xFF161A22))
        }
    }

    Box(modifier = modifier.background(Brush.verticalGradient(base)))
}

/**
 * Liquid-glass surface: real backdrop blur, a translucent body, and a rim light.
 *
 * @param overlay optional brush painted over the glass (used for selected states)
 * @param highlight scales the body opacity; lower it when an overlay is present
 * @param blur real backdrop blur. Turn it off for surfaces that repeat many
 *   times (list cards): one blur pass per row is what makes scrolling stutter,
 *   and the translucent body alone still reads as glass over the backdrop.
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    radius: Dp = 30.dp,
    tint: Color = Color.Unspecified,
    highlight: Float = 1f,
    overlay: Brush? = null,
    rim: Brush? = null,
    rimWidth: Dp = 1.dp,
    blur: Boolean = true
): Modifier {
    val state = LocalBackdropHaze.current
    val isLight = isLightSurface()

    val glassTint = if (tint == Color.Unspecified) {
        if (isLight) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f)
    } else {
        tint
    }

    val body = remember(isLight, highlight, blur) {
        if (blur) {
            // Blurred surfaces can carry a top-to-bottom sheen: the blur itself
            // already unifies what is behind them.
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = (if (isLight) 0.46f else 0.10f) * highlight),
                    (if (isLight) Color.White else Color.Black).copy(
                        alpha = (if (isLight) 0.30f else 0.12f) * highlight
                    )
                )
            )
        } else {
            // Unblurred surfaces must be a FLAT fill. A white-to-black vertical
            // gradient over an unfiltered backdrop is what made every card look
            // split into two different colours from top to bottom.
            val flat = Color.White.copy(alpha = (if (isLight) 0.38f else 0.07f) * highlight)
            Brush.verticalGradient(listOf(flat, flat))
        }
    }

    val defaultRim = remember(isLight) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = if (isLight) 0.95f else 0.40f),
                Color.White.copy(alpha = if (isLight) 0.28f else 0.10f),
                Color.White.copy(alpha = if (isLight) 0.62f else 0.20f)
            )
        )
    }
    val rimBrush = rim ?: defaultRim

    // Without a blur pass the backdrop shows through the card unfiltered, so a
    // card sitting over the mint orb reads green while its neighbour over the
    // lilac orb reads purple. Blur used to average those colours away; a neutral
    // scrim in the surface colour does the same job for free.
    val scrim = MaterialTheme.colorScheme.surface.copy(alpha = if (isLight) 0.74f else 0.78f)

    var m: Modifier = this.clip(shape)
    if (!blur) {
        m = m.background(scrim)
    }
    if (state != null && blur) {
        m = m.hazeEffect(state = state) {
            backgroundColor = Color.Transparent
            blurRadius = radius
            noiseFactor = 0.04f
            tints = listOf(HazeTint(glassTint))
        }
    }
    m = m.background(body)
    if (overlay != null) {
        m = m.background(overlay)
    }
    return m.border(rimWidth, rimBrush, shape)
}
