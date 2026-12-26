package com.v2ray.ang.ui.glass

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * Glass tuning + numbers used by the nav bar and tiers B and C.
 * (Tier-A shader constants live in LiquidGlassAgsl.kt, in dp * density.)
 * Mutable vars are snapshot state: reading them in a draw lambda redraws, never recomposes.
 */
object GlassTokens {
    /** 0..1. Scales refraction offset and chromatic dispersion (tier A only). */
    var intensity: Float by mutableFloatStateOf(0.7f)

    /** "Reduce effects" override: forces tier C everywhere. */
    var reduceEffects: Boolean by mutableStateOf(false)

    // ---- Tier detection ----
    /** Tier A (AGSL RuntimeShader) needs API 33. */
    const val TIER_A_MIN_SDK = 33
    /** Tier B (RenderEffect blur) needs API 31. Below that -> tier C. */
    const val TIER_B_MIN_SDK = 31

    // ---- Nav bar (PrismalGlassBottomTabs: 64dp bar, library demo margins) ----
    const val NAV_HEIGHT_DP = 64f
    const val NAV_SIDE_MARGIN_DP = 30f
    const val NAV_VERTICAL_MARGIN_DP = 15f
    /** Max bar width (tablets / landscape). */
    const val NAV_MAX_WIDTH_DP = 420f
    const val NAV_ICON_DP = 27f
    const val NAV_LABEL_SP = 10f
    /** Minimum touch target (accessibility). */
    const val MIN_TOUCH_DP = 48f
    /** Tab scale while pressed (flat rows / buttons). */
    const val PRESS_SCALE = 0.92f

    // ---- Nav rail (replaces the bottom bar in Landscape / Compact windows) ----
    /** Rail width with icon + label (Landscape). */
    const val RAIL_WIDTH_DP = 76f
    /** Rail width, icons only (Compact). */
    const val RAIL_COMPACT_WIDTH_DP = 46f
    /** Item height with icon + label (Landscape). */
    const val RAIL_ITEM_DP = 60f
    /** Item height, icons only (Compact). Never below 44dp. */
    const val RAIL_COMPACT_ITEM_DP = 44f
    const val RAIL_ICON_DP = 24f
    const val RAIL_COMPACT_ICON_DP = 20f
    const val RAIL_LABEL_SP = 10f
    /** Gap between icon and label inside an item. */
    const val RAIL_LABEL_GAP_DP = 2f
    /** Gap between rail and window edge, and between rail and content. */
    const val RAIL_OUTER_MARGIN_DP = 8f
    /** Padding between the rail outline and its items. */
    const val RAIL_PADDING_DP = 4f
    const val RAIL_ITEM_GAP_DP = 4f
    /** Tighter rail spacing when the available floating-window height is constrained. */
    const val RAIL_COMPACT_PADDING_DP = 0f
    const val RAIL_COMPACT_ITEM_GAP_DP = 1f
    /** Minimum interactive rail item height. */
    const val RAIL_MIN_ITEM_DP = 44f
    const val RAIL_COMPACT_MIN_ITEM_DP = 40f
    const val RAIL_CORNER_DP = 28f
    const val RAIL_ITEM_CORNER_DP = 24f
    const val RAIL_BORDER_DP = 1f
    /** Bottom padding of scrolling content in rail mode (the navigation-bar inset is added on top). */
    const val RAIL_BOTTOM_CLEARANCE_DP = 8f
    /** Compact merged-header controls and edge-safe spacing. */
    const val HEADER_COMPACT_BUTTON_DP = 36f
    const val HEADER_COMPACT_GAP_DP = 3f
    const val HEADER_COMPACT_END_PADDING_DP = 10f
    const val HEADER_COMPACT_START_PADDING_DP = 8f
    const val HEADER_COMPACT_MIN_PILL_DP = 110f
    const val HEADER_COMPACT_PILL_HORIZONTAL_PADDING_DP = 8f
    const val HEADER_LANDSCAPE_TITLE_GAP_DP = 8f

    // ---- Tier B ("iOS 18 blur") ----
    /** Blur radius (used as sigma) in dp. */
    const val B_BLUR_DP = 18f
    /** Extra backdrop recorded around the bar so the blur edge isn't clamped (2 x sigma). */
    const val B_BLUR_MARGIN_DP = 36f
    const val B_SATURATION_LIGHT = 1.8f
    const val B_SATURATION_DARK = 1.6f
    const val B_TINT_LIGHT_ALPHA = 0.55f   // white
    const val B_TINT_DARK_ALPHA = 0.50f    // DarkTint
    /** Hairline border alpha (white in dark, black in light). */
    const val HAIRLINE_ALPHA = 0.10f
    /** Soft drop shadow elevation (my choice, not in spec). */
    const val SHADOW_DP = 16f

    // ---- Tier C ----
    const val C_FILL_ALPHA = 0.85f

    val TintLight = Color.White
    /** (0.07, 0.07, 0.09) */
    val TintDark = Color(0.07f, 0.07f, 0.09f)

    // ---- Interactive states (Stage 1D) ----
    /** Hover overlay alpha (ink color). */
    const val HOVER_ALPHA = 0.08f
    /** Pressed overlay alpha (ink color). */
    const val PRESS_ALPHA = 0.14f
    /** Flat components: disabled text/icon alpha (ink color). */
    const val DISABLED_CONTENT_ALPHA = 0.38f
    /** Glass components: whole-component alpha when disabled. */
    const val DISABLED_GLASS_ALPHA = 0.5f
    /** Keyboard / D-pad focus ring. */
    const val FOCUS_RING_DP = 2.5f
    const val FOCUS_GAP_DP = 2f
    /** Selected glass fill (accent overlay). */
    const val SELECTED_FILL_ALPHA = 0.28f
    /** Spinner / sync icon revolution. */
    const val SPINNER_MS = 900

    val Accent = Color(0xFF34C778)
    val OnAccent = Color(0xFF07140D)
}