package com.v2ray.ang.ui.xray

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Layout class of the Xray screen, derived from the REAL window size (not from screen orientation),
 * so floating windows, split-screen and freeform resizing all work.
 *
 *  - [Normal]    : everything that is neither of the two below (phone portrait, tablets, tall windows).
 *  - [Landscape] : window wider than tall, and tall enough (>= 480dp) not to be [Compact].
 *  - [Compact]   : window shorter than 480dp, or narrower than 400dp while also shorter than 600dp.
 */
enum class XrayLayoutMode { Normal, Landscape, Compact }

private const val COMPACT_MAX_HEIGHT_DP = 480f
private const val COMPACT_NARROW_WIDTH_DP = 400f
private const val COMPACT_NARROW_MAX_HEIGHT_DP = 600f

/** Pure function so it can be unit-tested without Compose. Size 0 (first frame) -> [XrayLayoutMode.Normal]. */
internal fun xrayLayoutModeFor(widthDp: Float, heightDp: Float): XrayLayoutMode {
    if (widthDp <= 0f || heightDp <= 0f) return XrayLayoutMode.Normal
    val compact = heightDp < COMPACT_MAX_HEIGHT_DP ||
        (widthDp < COMPACT_NARROW_WIDTH_DP && heightDp < COMPACT_NARROW_MAX_HEIGHT_DP)
    return when {
        compact -> XrayLayoutMode.Compact
        widthDp > heightDp -> XrayLayoutMode.Landscape
        else -> XrayLayoutMode.Normal
    }
}

/** Two panes need enough width for both the hero controls and a useful server list. */
private const val TWO_PANE_MIN_WIDTH_DP = 520f
private const val TWO_COLUMN_MIN_WIDTH_DP = 600f

internal fun xrayWindowHasTwoColumns(widthDp: Float): Boolean = widthDp >= TWO_COLUMN_MIN_WIDTH_DP

internal fun xrayIsWideLandscape(widthDp: Float, heightDp: Float): Boolean =
    xrayWindowHasTwoColumns(widthDp) && widthDp > heightDp

internal fun xrayUsesTwoPane(mode: XrayLayoutMode, widthDp: Float): Boolean =
    mode != XrayLayoutMode.Normal && widthDp >= TWO_PANE_MIN_WIDTH_DP

/**
 * Items before the first server row inside the scrolling list/grid.
 * Normal: the hero is FIXED above the list (Happ-style), so only the group header is in the list.
 * Two-pane: hero is pinned in the side pane, again only the group header.
 * Compact/Landscape single-pane: the window is too short to pin the hero without crushing the
 * list, so the hero stays as item 0 in the list, followed by the group header.
 */
internal fun xrayHeaderItemCount(mode: XrayLayoutMode, widthDp: Float): Int =
    if (xrayUsesTwoPane(mode, widthDp) || mode == XrayLayoutMode.Normal) 1 else 2

/** Current mode from [LocalWindowInfo] container size (the window, not the display). */
@Composable
fun rememberXrayLayoutMode(): XrayLayoutMode {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current.density // px per dp, fontScale is NOT included
    return remember(size, density) {
        xrayLayoutModeFor(size.width / density, size.height / density)
    }
}

/** Provided once in XrayScreen. Default [XrayLayoutMode.Normal] so previews and other hosts behave as today. */
val LocalXrayLayoutMode = staticCompositionLocalOf { XrayLayoutMode.Normal }

/**
 * Every size that changes with [XrayLayoutMode]. [Normal] reproduces the values currently hard-coded in
 * XrayScreen / XrayChrome / XrayHeroCard / XrayServerRow / GlassTokens, so portrait on a normal phone is unchanged.
 * Read them with `LocalXrayDimens.current`. Step 3A: the hero card consumes the hero fields.
 */
@Immutable
data class XrayDimens(
    // ---- page chrome ----
    val headerHeight: Dp,
    val headerButtonSize: Dp,
    val headerTitleSize: TextUnit,
    val filterRowHeight: Dp,
    /** Space between the filter row and the first list item. */
    val filterRowGap: Dp,
    val contentHorizontalPadding: Dp,
    val listGap: Dp,
    /** Vertical spacing between server rows. */
    val serverRowGap: Dp,
    /** Vertical padding inside a server row. */
    val serverRowVerticalPadding: Dp,
    /** Flag / neutral icon tile size in server rows. */
    val serverFlagSize: Dp,
    val navIconSize: Dp,
    // ---- hero card ----
    val heroPadding: Dp,
    val heroCorner: Dp,
    val heroHeaderHeight: Dp,
    /** 0.dp = the route strip (and the gap under it) is not shown. */
    val heroRouteStripHeight: Dp,
    val heroLabelRowHeight: Dp,
    val heroServerRowHeight: Dp,
    val heroStatsHeight: Dp,
    val heroButtonHeight: Dp,
    /** Compact single-pane card is capped to this preferred viewport height. */
    val heroCompactPreferredCardHeight: Dp,
    /** Space reserved below the hero viewport for page controls / safe edges. */
    val heroCompactViewportBottomReserve: Dp,
    /** Extra gap above a pinned compact connect button. */
    val heroCompactPinnedButtonGap: Dp,
    /** Button height allowed only in extremely short Compact windows. */
    val heroVeryShortButtonHeight: Dp,
    /** Height threshold below which the compact button uses its reduced size. */
    val heroVeryShortWindowHeight: Dp,
    /** Narrow-window card padding and corner radius. */
    val heroNarrowWindowWidth: Dp,
    val heroVeryNarrowWindowWidth: Dp,
    val heroNarrowPadding: Dp,
    val heroNarrowCorner: Dp,
    /** Traffic-cell horizontal inset and typography bounds. */
    val heroServerRowHorizontalPadding: Dp,
    val heroNarrowServerRowHorizontalPadding: Dp,
    val heroLatencyMaxWidth: Dp,
    val heroNarrowLatencyMaxWidth: Dp,
    val heroServerRowInnerGap: Dp,
    val heroServerFlagGap: Dp,
    val heroServerRowCorner: Dp,
    val heroLatencyUnitSize: TextUnit,
    val heroNarrowTrafficWeight: Float,
    val heroNarrowIpWeight: Float,
    val heroVeryShortPinnedButtonGap: Dp,
    val heroVeryShortBottomPadding: Dp,
    val heroTrafficCellHorizontalPadding: Dp,
    val heroTrafficArrowSize: TextUnit,
    val heroTrafficValueSize: TextUnit,
    val heroTrafficMinValueSize: TextUnit,
    val heroIpMinValueSize: TextUnit,
    val heroIpPromptSize: TextUnit,
    val heroIpAddressSize: TextUnit,
    val heroInnerGap: Dp,
    val heroButtonGap: Dp,
    val heroFlagSize: Dp,
    /** Compact hero: one-line header (title + timer, short status on the same line), Details link fills the label row. */
    val compactHero: Boolean,
    /** fontScale multiplier cap applied to the hero's fixed row heights. */
    val heroFontScaleMax: Float,
    /** Max width of the short status text next to the title in the one-line (compact) header. */
    val heroInlineSubtitleMaxWidth: Dp,
    // ---- text ----
    val heroTitleSize: TextUnit,
    val heroServerNameSize: TextUnit,
    /** Latency number in the hero server row. */
    val heroStatValueSize: TextUnit,
    val heroCaptionSize: TextUnit,
    /** Labels under the hero stats values. */
    val heroSmallSize: TextUnit,
    val bodyTextSize: TextUnit,
    /** Server list row title / subtitle (a step smaller than body text). */
    val serverRowTitleSize: TextUnit,
    val serverRowSubtitleSize: TextUnit,
    val sectionTitleSize: TextUnit,
    // ---- Menu / Settings / secondary page dimensions ----
    val settingsItemMinHeight: Dp,
    val settingsItemGroupedVerticalPadding: Dp,
    val settingsItemFloatingVerticalPadding: Dp,
    val settingsItemTitleSize: TextUnit,
    val settingsContentMaxWidth: Dp,
    val filterPillGap: Dp,
    val emptyStateVerticalPadding: Dp,
    val menuTitleSize: TextUnit,
    val menuSectionGap: Dp,
    val menuRowVerticalPadding: Dp,
    val menuAboutSectionGap: Dp,
    val settingsGroupMarginHorizontal: Dp,
    val settingsGroupMarginVertical: Dp,
    val settingsGroupCorner: Dp,
    // Menu page geometry (Normal values preserve the existing page exactly).
    val menuTopPadding: Dp,
    val menuTitleStartPadding: Dp,
    val menuMetaSize: TextUnit,
    val menuMetaTopPadding: Dp,
    val menuSectionLabelSize: TextUnit,
    val menuSectionLabelLetterSpacing: TextUnit,
    val menuSectionLabelStartPadding: Dp,
    val menuSectionLabelBottomPadding: Dp,
    val menuCardCorner: Dp,
    val menuRowMinHeight: Dp,
    val menuRowHorizontalPadding: Dp,
    val menuIconTileSize: Dp,
    val menuIconTileCorner: Dp,
    val menuIconSize: Dp,
    val menuIconGap: Dp,
    val menuTrailingGap: Dp,
    val menuDividerStartPadding: Dp,
    val menuChevronWidth: Dp,
    val menuChevronHeight: Dp,
    val menuRowTextSize: TextUnit,
    val menuCardBorderWidth: Dp,
    val menuDividerHeight: Dp,
    val menuChevronStrokeWidth: Dp,
    val awgSheetBorderWidth: Dp,
    // AmneziaWG page / import sheet geometry.
    val awgListTopPadding: Dp,
    val awgSheetHorizontalPadding: Dp,
    val awgSheetVerticalPadding: Dp,
    val awgSheetCardCorner: Dp,
    val awgSheetCardHorizontalPadding: Dp,
    // ---- Compact refinements (defaults are never read in Normal / Landscape) ----
    /** Stats row height when the Download / Upload / IP subtitles are hidden (they do not fit, or single-pane). */
    val heroStatsHeightNoSubtitles: Dp = 36.dp,
    /** Width of the "Details" chevron shown at the end of the hero server row (Compact single-pane). */
    val heroDetailsAffordanceWidth: Dp = 24.dp,
    /** The hero server row hides its flag tile when the name would get less than this width. */
    val heroFlagHideNameWidth: Dp = 64.dp,
    /** Narrow single-pane Compact server list rows. */
    val serverRowNarrowFlagSize: Dp = 28.dp,
    val serverRowNarrowVerticalPadding: Dp = 6.dp,
    val serverRowNarrowHorizontalPadding: Dp = 8.dp,
    val serverRowNarrowGap: Dp = 8.dp,
    /** Tile of the Auto row when the flag/tile column is reduced in very narrow windows. */
    val serverRowTinyTileSize: Dp = 24.dp,
    /** Narrow server rows: preferred / minimum name size before the name wraps to a second line. */
    val serverRowNarrowNameSize: TextUnit = 13.sp,
    val serverRowNarrowNameMinSize: TextUnit = 12.sp,
    /** Height of the fade at the bottom of the scrolling hero body (Compact, only while it can scroll). */
    val heroScrollFadeHeight: Dp = 12.dp,
    /** Max content width on wide windows (tablet/foldable): content centres instead of stretching. */
    val contentMaxWidth: Dp = 840.dp,
) {
    /**
     * [route strip + gap] (only when the strip is shown) + label row + server row + gap + stats.
     * Normal = 204dp, the old fixed slot. The slot itself now wraps its content.
     */
    val heroSlotHeight: Dp
        get() = (if (heroRouteStripHeight > 0.dp) heroRouteStripHeight + heroInnerGap else 0.dp) +
            heroLabelRowHeight + heroServerRowHeight + heroInnerGap + heroStatsHeight

    /** Whole hero card before fontScale (Normal = 364dp). */
    val heroTotalHeight: Dp
        get() = heroPadding * 2 + heroHeaderHeight + heroInnerGap + heroSlotHeight + heroButtonGap + heroButtonHeight
}

private val NormalDimens = XrayDimens(
    headerHeight = 56.dp, headerButtonSize = 40.dp, headerTitleSize = 28.sp,
    filterRowHeight = 48.dp, filterRowGap = 12.dp, contentHorizontalPadding = 16.dp,
    listGap = 8.dp, serverRowGap = 8.dp, serverRowVerticalPadding = 9.dp, serverFlagSize = 32.dp, navIconSize = 27.dp,
    heroPadding = 16.dp, heroCorner = 28.dp, heroHeaderHeight = 48.dp, heroRouteStripHeight = 44.dp,
    heroLabelRowHeight = 32.dp, heroServerRowHeight = 52.dp, heroStatsHeight = 60.dp,
    heroButtonHeight = 60.dp,
    heroCompactPreferredCardHeight = 360.dp, heroCompactViewportBottomReserve = 24.dp,
    heroCompactPinnedButtonGap = 8.dp, heroVeryShortButtonHeight = 40.dp, heroVeryShortWindowHeight = 240.dp,
    heroNarrowWindowWidth = 360.dp, heroVeryNarrowWindowWidth = 300.dp,
    heroNarrowPadding = 16.dp, heroNarrowCorner = 28.dp,
    heroServerRowHorizontalPadding = 10.dp, heroNarrowServerRowHorizontalPadding = 8.dp,
    heroLatencyMaxWidth = 90.dp, heroNarrowLatencyMaxWidth = 72.dp,
    heroServerRowInnerGap = 8.dp, heroServerFlagGap = 12.dp, heroServerRowCorner = 14.dp,
    heroLatencyUnitSize = 12.sp, heroNarrowTrafficWeight = 1f, heroNarrowIpWeight = 1f,
    heroVeryShortPinnedButtonGap = 0.dp, heroVeryShortBottomPadding = 0.dp,
    heroTrafficCellHorizontalPadding = 4.dp, heroTrafficArrowSize = 16.sp,
    heroTrafficValueSize = 18.sp, heroTrafficMinValueSize = 11.sp, heroIpMinValueSize = 11.sp,
    heroIpPromptSize = 18.sp, heroIpAddressSize = 15.sp,
    heroInnerGap = 8.dp, heroButtonGap = 12.dp, heroFlagSize = 32.dp,
    compactHero = false, heroFontScaleMax = 1.3f, heroInlineSubtitleMaxWidth = 120.dp,
    heroTitleSize = 18.sp, heroServerNameSize = 19.sp, heroStatValueSize = 28.sp, heroCaptionSize = 14.sp,
    heroSmallSize = 13.sp, bodyTextSize = 15.sp, serverRowTitleSize = 14.sp, serverRowSubtitleSize = 13.sp, sectionTitleSize = 20.sp,
    settingsItemMinHeight = 56.dp, settingsItemGroupedVerticalPadding = 11.dp,
    settingsItemFloatingVerticalPadding = 13.dp, settingsItemTitleSize = 15.sp,
    settingsContentMaxWidth = 640.dp, filterPillGap = 8.dp, emptyStateVerticalPadding = 24.dp,
    menuTitleSize = 26.sp, menuSectionGap = 20.dp, menuRowVerticalPadding = 11.dp,
    menuAboutSectionGap = 22.dp,
    settingsGroupMarginHorizontal = 16.dp, settingsGroupMarginVertical = 5.dp, settingsGroupCorner = 22.dp,
    menuTopPadding = 8.dp, menuTitleStartPadding = 4.dp, menuMetaSize = 12.5.sp, menuMetaTopPadding = 2.dp,
    menuSectionLabelSize = 12.sp, menuSectionLabelLetterSpacing = 1.sp,
    menuSectionLabelStartPadding = 8.dp, menuSectionLabelBottomPadding = 8.dp,
    menuCardCorner = 22.dp, menuRowMinHeight = 56.dp, menuRowHorizontalPadding = 14.dp,
    menuIconTileSize = 34.dp, menuIconTileCorner = 10.dp, menuIconSize = 20.dp,
    menuIconGap = 14.dp, menuTrailingGap = 8.dp, menuDividerStartPadding = 62.dp,
    menuChevronWidth = 8.dp, menuChevronHeight = 14.dp,
    menuRowTextSize = 14.5.sp, menuCardBorderWidth = 1.dp, menuDividerHeight = 1.dp, menuChevronStrokeWidth = 1.8.dp, awgSheetBorderWidth = 1.dp,
    awgListTopPadding = 2.dp, awgSheetHorizontalPadding = 16.dp, awgSheetVerticalPadding = 0.dp,
    awgSheetCardCorner = 22.dp, awgSheetCardHorizontalPadding = 16.dp,
)

/** About 20% smaller; hero card 364dp -> 288dp. */
private val LandscapeDimens = XrayDimens(
    headerHeight = 52.dp, headerButtonSize = 40.dp, headerTitleSize = 20.sp,
    filterRowHeight = 40.dp, filterRowGap = 8.dp, contentHorizontalPadding = 16.dp,
    listGap = 8.dp, serverRowGap = 8.dp, serverRowVerticalPadding = 10.dp, serverFlagSize = 36.dp, navIconSize = 24.dp,
    heroPadding = 12.dp, heroCorner = 24.dp, heroHeaderHeight = 38.dp, heroRouteStripHeight = 34.dp,
    heroLabelRowHeight = 26.dp, heroServerRowHeight = 42.dp, heroStatsHeight = 48.dp,
    heroButtonHeight = 48.dp,
    heroCompactPreferredCardHeight = 320.dp, heroCompactViewportBottomReserve = 24.dp,
    heroCompactPinnedButtonGap = 6.dp, heroVeryShortButtonHeight = 40.dp, heroVeryShortWindowHeight = 240.dp,
    heroNarrowWindowWidth = 360.dp, heroVeryNarrowWindowWidth = 300.dp,
    heroNarrowPadding = 12.dp, heroNarrowCorner = 24.dp,
    heroServerRowHorizontalPadding = 10.dp, heroNarrowServerRowHorizontalPadding = 8.dp,
    heroLatencyMaxWidth = 76.dp, heroNarrowLatencyMaxWidth = 60.dp,
    heroServerRowInnerGap = 8.dp, heroServerFlagGap = 12.dp, heroServerRowCorner = 14.dp,
    heroLatencyUnitSize = 12.sp, heroNarrowTrafficWeight = 1f, heroNarrowIpWeight = 1f,
    heroVeryShortPinnedButtonGap = 0.dp, heroVeryShortBottomPadding = 0.dp,
    heroTrafficCellHorizontalPadding = 4.dp, heroTrafficArrowSize = 16.sp,
    heroTrafficValueSize = 18.sp, heroTrafficMinValueSize = 11.sp, heroIpMinValueSize = 11.sp,
    heroIpPromptSize = 18.sp, heroIpAddressSize = 15.sp,
    heroInnerGap = 6.dp, heroButtonGap = 10.dp, heroFlagSize = 28.dp,
    compactHero = false, heroFontScaleMax = 1.3f, heroInlineSubtitleMaxWidth = 120.dp,
    heroTitleSize = 17.sp, heroServerNameSize = 17.sp, heroStatValueSize = 24.sp, heroCaptionSize = 13.sp,
    heroSmallSize = 12.sp, bodyTextSize = 14.sp, serverRowTitleSize = 13.sp, serverRowSubtitleSize = 12.sp, sectionTitleSize = 18.sp,
    settingsItemMinHeight = 52.dp, settingsItemGroupedVerticalPadding = 9.dp,
    settingsItemFloatingVerticalPadding = 10.dp, settingsItemTitleSize = 15.sp,
    settingsContentMaxWidth = 640.dp, filterPillGap = 7.dp, emptyStateVerticalPadding = 18.dp,
    menuTitleSize = 22.sp, menuSectionGap = 14.dp, menuRowVerticalPadding = 9.dp,
    menuAboutSectionGap = 16.dp,
    settingsGroupMarginHorizontal = 12.dp, settingsGroupMarginVertical = 3.dp, settingsGroupCorner = 16.dp,
    menuTopPadding = 6.dp, menuTitleStartPadding = 4.dp, menuMetaSize = 12.sp, menuMetaTopPadding = 2.dp,
    menuSectionLabelSize = 11.sp, menuSectionLabelLetterSpacing = 0.8.sp,
    menuSectionLabelStartPadding = 8.dp, menuSectionLabelBottomPadding = 6.dp,
    menuCardCorner = 18.dp, menuRowMinHeight = 48.dp, menuRowHorizontalPadding = 12.dp,
    menuIconTileSize = 30.dp, menuIconTileCorner = 9.dp, menuIconSize = 18.dp,
    menuIconGap = 10.dp, menuTrailingGap = 6.dp, menuDividerStartPadding = 52.dp,
    menuChevronWidth = 7.dp, menuChevronHeight = 12.dp,
    menuRowTextSize = 13.5.sp, menuCardBorderWidth = 1.dp, menuDividerHeight = 1.dp, menuChevronStrokeWidth = 1.6.dp, awgSheetBorderWidth = 1.dp,
    awgListTopPadding = 2.dp, awgSheetHorizontalPadding = 14.dp, awgSheetVerticalPadding = 2.dp,
    awgSheetCardCorner = 18.dp, awgSheetCardHorizontalPadding = 12.dp,
)

/** Compact values; the single-pane hero uses a 220dp preferred card viewport and scrolls when shorter. */
private val CompactDimens = XrayDimens(
    headerHeight = 52.dp, headerButtonSize = 40.dp, headerTitleSize = 20.sp,
    filterRowHeight = 36.dp, filterRowGap = 6.dp, contentHorizontalPadding = 12.dp,
    listGap = 6.dp, serverRowGap = 6.dp, serverRowVerticalPadding = 8.dp, serverFlagSize = 32.dp, navIconSize = 22.dp,
    heroPadding = 10.dp, heroCorner = 20.dp, heroHeaderHeight = 36.dp, heroRouteStripHeight = 0.dp,
    heroLabelRowHeight = 28.dp, heroServerRowHeight = 44.dp, heroStatsHeight = 48.dp,
    heroButtonHeight = 48.dp,
    heroCompactPreferredCardHeight = 220.dp, heroCompactViewportBottomReserve = 24.dp,
    heroCompactPinnedButtonGap = 4.dp, heroVeryShortButtonHeight = 40.dp, heroVeryShortWindowHeight = 240.dp,
    heroNarrowWindowWidth = 360.dp, heroVeryNarrowWindowWidth = 300.dp,
    heroNarrowPadding = 8.dp, heroNarrowCorner = 16.dp,
    heroServerRowHorizontalPadding = 8.dp, heroNarrowServerRowHorizontalPadding = 4.dp,
    heroLatencyMaxWidth = 64.dp, heroNarrowLatencyMaxWidth = 48.dp,
    heroServerRowInnerGap = 6.dp, heroServerFlagGap = 6.dp, heroServerRowCorner = 12.dp,
    heroLatencyUnitSize = 10.sp, heroNarrowTrafficWeight = 1.3f, heroNarrowIpWeight = 0.6f,
    heroVeryShortPinnedButtonGap = 4.dp, heroVeryShortBottomPadding = 0.dp,
    heroTrafficCellHorizontalPadding = 2.dp, heroTrafficArrowSize = 14.sp,
    heroTrafficValueSize = 16.sp, heroTrafficMinValueSize = 11.sp, heroIpMinValueSize = 11.sp,
    heroIpPromptSize = 16.sp, heroIpAddressSize = 14.sp,
    heroInnerGap = 4.dp, heroButtonGap = 8.dp, heroFlagSize = 28.dp,
    compactHero = true, heroFontScaleMax = 1.15f, heroInlineSubtitleMaxWidth = 120.dp,
    heroTitleSize = 16.sp, heroServerNameSize = 16.sp, heroStatValueSize = 22.sp, heroCaptionSize = 12.sp,
    heroSmallSize = 11.sp, bodyTextSize = 13.sp, serverRowTitleSize = 12.5.sp, serverRowSubtitleSize = 11.5.sp, sectionTitleSize = 16.sp,
    settingsItemMinHeight = 44.dp, settingsItemGroupedVerticalPadding = 7.dp,
    settingsItemFloatingVerticalPadding = 8.dp, settingsItemTitleSize = 14.sp,
    settingsContentMaxWidth = 640.dp, filterPillGap = 6.dp, emptyStateVerticalPadding = 12.dp,
    menuTitleSize = 20.sp, menuSectionGap = 10.dp, menuRowVerticalPadding = 8.dp,
    menuAboutSectionGap = 10.dp,
    settingsGroupMarginHorizontal = 12.dp, settingsGroupMarginVertical = 3.dp, settingsGroupCorner = 16.dp,
    menuTopPadding = 4.dp, menuTitleStartPadding = 4.dp, menuMetaSize = 11.sp, menuMetaTopPadding = 1.dp,
    menuSectionLabelSize = 10.sp, menuSectionLabelLetterSpacing = 0.6.sp,
    menuSectionLabelStartPadding = 8.dp, menuSectionLabelBottomPadding = 5.dp,
    menuCardCorner = 16.dp, menuRowMinHeight = 44.dp, menuRowHorizontalPadding = 10.dp,
    menuIconTileSize = 28.dp, menuIconTileCorner = 8.dp, menuIconSize = 17.dp,
    menuIconGap = 8.dp, menuTrailingGap = 5.dp, menuDividerStartPadding = 46.dp,
    menuChevronWidth = 7.dp, menuChevronHeight = 11.dp,
    menuRowTextSize = 12.5.sp, menuCardBorderWidth = 1.dp, menuDividerHeight = 1.dp, menuChevronStrokeWidth = 1.5.dp, awgSheetBorderWidth = 1.dp,
    awgListTopPadding = 2.dp, awgSheetHorizontalPadding = 12.dp, awgSheetVerticalPadding = 2.dp,
    awgSheetCardCorner = 16.dp, awgSheetCardHorizontalPadding = 10.dp,
)

fun xrayDimensFor(mode: XrayLayoutMode): XrayDimens = when (mode) {
    // Wide portrait (tablet/foldable) keeps the portrait design, centred at 840dp.
    XrayLayoutMode.Normal -> NormalDimens
    // Landscape two-pane can use more width, but rows still must not stretch endlessly.
    XrayLayoutMode.Landscape -> LandscapeDimens.copy(contentMaxWidth = 1200.dp)
    XrayLayoutMode.Compact -> CompactDimens.copy(contentMaxWidth = Dp.Infinity)
}

/** Expanded width class (tablet, unfolded foldable, wide split-screen). */
internal fun xrayIsExpandedWidth(widthDp: Float): Boolean = widthDp >= 840f

val LocalXrayDimens = staticCompositionLocalOf { NormalDimens }