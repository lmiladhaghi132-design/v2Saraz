package com.v2ray.ang.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Explicit colors for every state. Shared components NEVER read LocalContentColor or
 * MaterialTheme: they take `dark` and pull from here, so a state can't fall back to a default color.
 */
@Immutable
class GlassPalette(
    val dark: Boolean,
    val background: Color,
    val card: Color,
    val hairline: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
    val amber: Color,
    /** Selected tab icon/label: the accent on dark, a darker green on light (accent is too pale on white glass). */
    val navSelected: Color,
) {
    /** Max-contrast ring on both themes (white on dark, near-black on light). */
    val focusRing: Color get() = ink
    val hoverOverlay: Color get() = ink.copy(alpha = GlassTokens.HOVER_ALPHA)
    val pressOverlay: Color get() = ink.copy(alpha = GlassTokens.PRESS_ALPHA)
    val disabledInk: Color get() = ink.copy(alpha = GlassTokens.DISABLED_CONTENT_ALPHA)
    val disabledMuted: Color get() = muted.copy(alpha = GlassTokens.DISABLED_CONTENT_ALPHA)
    /** Toggle track when off. */
    val trackOff: Color get() = ink.copy(alpha = 0.16f)
    val selectedFill: Color get() = accent.copy(alpha = GlassTokens.SELECTED_FILL_ALPHA)
}

private val DarkPalette = GlassPalette(
    dark = true,
    background = Color(0xFF0C0E14), card = Color(0xFF181B25),
    hairline = Color.White.copy(alpha = 0.08f),
    ink = Color(0xFFF4F6FC), muted = Color(0xFF969DB2),
    accent = GlassTokens.Accent, onAccent = GlassTokens.OnAccent,
    danger = Color(0xFFE0584F), amber = Color(0xFFF5AA32),
    navSelected = GlassTokens.Accent,
)

private val LightPalette = GlassPalette(
    dark = false,
    background = Color(0xFFF2F3F7), card = Color.White,
    hairline = Color.Black.copy(alpha = 0.08f),
    ink = Color(0xFF15171F), muted = Color(0xFF5A5F70),
    accent = GlassTokens.Accent, onAccent = GlassTokens.OnAccent,
    danger = Color(0xFFD64540), amber = Color(0xFFF5AA32),
    navSelected = Color(0xFF0B7A3B),
)

fun glassPalette(dark: Boolean): GlassPalette = if (dark) DarkPalette else LightPalette
