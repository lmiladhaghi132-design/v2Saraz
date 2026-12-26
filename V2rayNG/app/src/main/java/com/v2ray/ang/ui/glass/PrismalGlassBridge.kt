package com.v2ray.ang.ui.glass

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.styropyr0.prismal.components.PrismalGlassButton
import com.styropyr0.prismal.shapes.PrismalCapsule

/**
 * Real liquid glass comes from the PrismalAGSL library (github.com/styropyr0/PrismalAGSL).
 * The library supports API 25+. On API 24 the previous in-house glass is kept.
 */
internal fun isPrismalGlassSupported(): Boolean =
    // "Reduce effects" is a mutableStateOf, so composables reading this recompose live when it is toggled:
    // every Prismal branch then falls back to the flat in-house version (the same one API 24 uses).
    Build.VERSION.SDK_INT >= 25 && !GlassTokens.reduceEffects

/** Header circle button (search / add / more / close) as a Prismal glass button. */
@Composable
internal fun PrismalCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    glass: LiquidGlassState,
    modifier: Modifier,
    dark: Boolean,
    enabled: Boolean,
    selected: Boolean,
    loading: Boolean,
    size: Dp,
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    PrismalCircleButtonBase(
        onClick = onClick,
        glass = glass,
        modifier = modifier.semantics {
            this.contentDescription = contentDescription
            this.selected = selected
            if (loading) stateDescription = "Loading"
        },
        enabled = enabled,
        loading = loading,
        selected = selected,
        size = size,
        accent = pal.accent,
    ) {
        if (loading) SpinningSync(pal.ink, reduced, 24.dp)
        else Icon(icon, contentDescription = null, tint = pal.ink, modifier = Modifier.size(24.dp))
    }
}

/** Shared glass circle: any content, used by the Xray header and by the legacy screens' back buttons. */
@Composable
internal fun PrismalCircleButtonBase(
    onClick: () -> Unit,
    glass: LiquidGlassState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    selected: Boolean = false,
    size: Dp = 44.dp,
    accent: Color = GlassTokens.Accent,
    content: @Composable () -> Unit,
) {
    val usable = enabled && !loading
    Box(
        modifier
            .size(size)
            .graphicsLayer { alpha = if (enabled) 1f else GlassTokens.DISABLED_GLASS_ALPHA }
            .then(if (selected) Modifier.border(1.5.dp, accent, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        PrismalGlassButton(
            onClick = { if (usable) onClick() },
            backdrop = glass.prismal,
            modifier = Modifier.matchParentSize(),
            isInteractive = usable,
            height = null,
            shape = { PrismalCapsule() },
            tint = if (selected) accent else Color.Unspecified,
            contentPadding = PaddingValues(0.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            content()
        }
    }
}