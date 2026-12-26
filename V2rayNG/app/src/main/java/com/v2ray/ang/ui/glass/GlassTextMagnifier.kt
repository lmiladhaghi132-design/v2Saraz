package com.v2ray.ang.ui.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.styropyr0.prismal.components.PrismalTextMagnifierHost
import com.styropyr0.prismal.sources.rememberPrismalCanvasSource
import com.v2ray.ang.ui.compose.currentGlassPalette

/**
 * Replaces the text drag magnifier of the field inside [content] with the Prismal glass loupe (API 28+).
 *
 * The backdrop is a solid [surface] colour, not a captured layer, on purpose: it can never contain the
 * loupe itself (RenderNode recursion, native crash) and it also works inside dialog windows.
 * Without Prismal (API 24 / reduce effects) the field keeps the system magnifier.
 */
@Composable
fun GlassTextMagnifier(
    modifier: Modifier = Modifier,
    surface: Color = currentGlassPalette().background,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!isPrismalGlassSupported()) {
        Box(modifier, content = content)
        return
    }
    val drawSurface: DrawScope.() -> Unit = remember(surface) { { drawRect(surface) } }
    PrismalTextMagnifierHost(
        backdrop = rememberPrismalCanvasSource(drawSurface),
        modifier = modifier,
        enabled = enabled,
        content = content,
    )
}
