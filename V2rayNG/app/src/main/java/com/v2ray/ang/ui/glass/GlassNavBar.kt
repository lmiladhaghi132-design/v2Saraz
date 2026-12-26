package com.v2ray.ang.ui.glass

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.styropyr0.prismal.components.LocalPrismalBottomTabHighlightedIndex
import com.styropyr0.prismal.components.PrismalGlassBottomTab
import com.styropyr0.prismal.components.PrismalGlassBottomTabs

data class GlassNavItem(val icon: ImageVector, val label: String)

val DefaultGlassNavItems = listOf(
    GlassNavItem(Icons.Outlined.Layers, "Xray"),
    GlassNavItem(Icons.Outlined.Lock, "AmneziaWG"),
    GlassNavItem(Icons.Outlined.Menu, "Menu"),
    GlassNavItem(Icons.Outlined.Settings, "Settings"),
)

/**
 * Floating bottom tab bar: [PrismalGlassBottomTabs] from PrismalAGSL with its default glass settings
 * (the only tuning is the library demo's own `pressGlow` per theme). API 24 has no Prismal and gets a
 * flat bar with the same layout.
 *
 * Place it as a LATER sibling of the content that carries [liquidGlassSource]
 * (e.g. `Modifier.align(Alignment.BottomCenter)` in a Box). It applies its own margins and the
 * navigation-bar inset.
 */
@Composable
fun GlassNavBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    glass: LiquidGlassState,
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    items: List<GlassNavItem> = DefaultGlassNavItems,
    /** false = no system nav-bar inset (debug preview embeds bars in a scrolling page). */
    insets: Boolean = true,
) {
    val placed = modifier
        .then(if (insets) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier)
        .padding(
            horizontal = GlassTokens.NAV_SIDE_MARGIN_DP.dp,
            vertical = GlassTokens.NAV_VERTICAL_MARGIN_DP.dp,
        )
        .widthIn(max = GlassTokens.NAV_MAX_WIDTH_DP.dp)
        .fillMaxWidth()
    if (isPrismalGlassSupported()) PrismalNavBar(selected, onSelect, glass, placed, dark, items)
    else FlatNavBar(selected, onSelect, placed, dark, items)
}

@Composable
private fun PrismalNavBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    glass: LiquidGlassState,
    modifier: Modifier,
    dark: Boolean,
    items: List<GlassNavItem>,
) {
    // The library re-initialises when the selectedTabIndex lambda instance changes and calls
    // onTabSelected from an effect that captured its first lambda. Pass two stable lambdas that
    // read the latest values.
    val selectedState = rememberUpdatedState(selected)
    val onSelectState = rememberUpdatedState(onSelect)
    val selectedProvider = remember { { selectedState.value } }
    val onTabSelected = remember<(Int) -> Unit> { { i -> if (i != selectedState.value) onSelectState.value(i) } }

    // The library reads isSystemInDarkTheme() for its glass tint. The app's Light/Dark setting can
    // differ from the system, so hand the library a configuration that matches the app theme.
    val config = LocalConfiguration.current
    val themed = remember(config, dark) {
        Configuration(config).apply {
            val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        }
    }
    val pal = glassPalette(dark)

    CompositionLocalProvider(LocalConfiguration provides themed) {
        PrismalGlassBottomTabs(
            selectedTabIndex = selectedProvider,
            onTabSelected = onTabSelected,
            backdrop = glass.prismal,
            tabsCount = items.size,
            modifier = modifier,
            dropletContentTint = pal.navSelected,
            pressGlow = if (dark) 0.25f else 0.7f, // same split as the library's own demo
        ) {
            items.forEachIndexed { i, item ->
                val isSelected = LocalPrismalBottomTabHighlightedIndex.current() == i
                PrismalGlassBottomTab(
                    onClick = { onTabSelected(i) },
                    modifier = Modifier.semantics { this.selected = isSelected },
                ) { NavTabContent(item, pal.ink) }
            }
        }
    }
}

/** API 24 only. */
@Composable
private fun FlatNavBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier,
    dark: Boolean,
    items: List<GlassNavItem>,
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val pill = RoundedCornerShape(50)
    Row(
        modifier
            .height(GlassTokens.NAV_HEIGHT_DP.dp)
            .background(pal.card, pill)
            .border(1.dp, pal.hairline, pill)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        items.forEachIndexed { i, item ->
            val isSelected = i == selected
            val source = remember { MutableInteractionSource() }
            val ix = rememberGlassInteraction(source)
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(pill)
                    .background(if (isSelected) pal.selectedFill else Color.Transparent)
                    .glassFocusRing({ ix.focused.value }, pill, pal.focusRing, inset = true)
                    .selectable(
                        selected = isSelected, interactionSource = source,
                        indication = rememberGlassIndication(pill, dark, reduced),
                        role = Role.Tab, onClick = { if (!isSelected) onSelect(i) },
                    ),
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { NavTabContent(item, if (isSelected) pal.navSelected else pal.ink) }
        }
    }
}

@Composable
private fun NavTabContent(item: GlassNavItem, tint: Color) {
    Icon(item.icon, contentDescription = null, tint = tint, modifier = Modifier.size(GlassTokens.NAV_ICON_DP.dp))
    Text(
        item.label, color = tint, fontSize = GlassTokens.NAV_LABEL_SP.sp, fontWeight = FontWeight.Medium,
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
    )
}

// ------------------------------------------------------------------ navigation rail

/** Insets the rail must respect: status / navigation / caption bars and the display cutout. */
@Composable
fun glassNavRailInsets(): WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

fun glassNavRailWidth(compact: Boolean): Dp =
    (if (compact) GlassTokens.RAIL_COMPACT_WIDTH_DP else GlassTokens.RAIL_WIDTH_DP).dp

/** Width the rail takes at the START edge: start inset + margin + rail + margin. Content is padded by this much. */
@Composable
fun glassNavRailReservedStart(compact: Boolean): Dp {
    val startInset = glassNavRailInsets().asPaddingValues().calculateStartPadding(LocalLayoutDirection.current)
    return startInset + glassNavRailWidth(compact) + (GlassTokens.RAIL_OUTER_MARGIN_DP * 2f).dp
}

/** System-bar / cutout inset at the END edge (3-button nav bar or camera cutout in landscape). */
@Composable
fun glassNavRailEndInset(): Dp =
    glassNavRailInsets().asPaddingValues().calculateEndPadding(LocalLayoutDirection.current)

/**
 * Vertical navigation rail on the START side (mirrors in RTL because it only uses start/end).
 * Same items and selection behaviour as [GlassNavBar]. The Prismal droplet is a horizontal widget, so the
 * rail uses the same flat selection as the API 24 bar; it therefore works on every API level.
 *
 * Place it as a LATER sibling of the content that carries [liquidGlassSource], with
 * `Modifier.align(Alignment.CenterStart)`. It applies its own margin and the start / top / bottom insets.
 * [compact] = icons only, 40dp minimum touch items, narrower rail.
 */
@Composable
fun GlassNavRail(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    compact: Boolean = false,
    items: List<GlassNavItem> = DefaultGlassNavItems,
    /** false = no system insets (debug preview). */
    insets: Boolean = true,
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val pillShape = RoundedCornerShape(GlassTokens.RAIL_CORNER_DP.dp)
    val itemShape = RoundedCornerShape(GlassTokens.RAIL_ITEM_CORNER_DP.dp)
    val preferredItemHeight = (if (compact) GlassTokens.RAIL_COMPACT_ITEM_DP else GlassTokens.RAIL_ITEM_DP).dp
    val railPadding = (if (compact) GlassTokens.RAIL_COMPACT_PADDING_DP else GlassTokens.RAIL_PADDING_DP).dp
    val itemGap = (if (compact) GlassTokens.RAIL_COMPACT_ITEM_GAP_DP else GlassTokens.RAIL_ITEM_GAP_DP).dp

    BoxWithConstraints(
        modifier
            .fillMaxHeight()
            .then(
                if (insets) Modifier.windowInsetsPadding(
                    glassNavRailInsets().only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
                ) else Modifier,
            )
            .padding(GlassTokens.RAIL_OUTER_MARGIN_DP.dp),
        contentAlignment = if (compact) Alignment.TopStart else Alignment.CenterStart,
    ) {
        // Fit all four items when possible. If even 44dp items cannot fit, the bounded
        // scroll viewport remains available and every destination can still be reached.
        val availableForItems = (maxHeight - railPadding * 2 - itemGap * (items.size - 1).coerceAtLeast(0))
            .coerceAtLeast(0.dp)
        val fittedItemHeight = if (items.isEmpty()) preferredItemHeight else
            (availableForItems / items.size).coerceAtMost(preferredItemHeight)
        val itemHeight = fittedItemHeight.coerceAtLeast((if (compact) GlassTokens.RAIL_COMPACT_MIN_ITEM_DP else GlassTokens.RAIL_MIN_ITEM_DP).dp)

        Column(
            Modifier
                .width(glassNavRailWidth(compact))
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .background(pal.card, pillShape)
                .border(GlassTokens.RAIL_BORDER_DP.dp, pal.hairline, pillShape)
                .padding(railPadding)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(itemGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items.forEachIndexed { i, item ->
                val isSelected = i == selected
                val source = remember { MutableInteractionSource() }
                val ix = rememberGlassInteraction(source)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .height(itemHeight)
                        .clip(itemShape)
                        .background(if (isSelected) pal.selectedFill else Color.Transparent)
                        .glassFocusRing({ ix.focused.value }, itemShape, pal.focusRing, inset = true)
                        .selectable(
                            selected = isSelected, interactionSource = source,
                            indication = rememberGlassIndication(itemShape, dark, reduced),
                            role = Role.Tab, onClick = { if (!isSelected) onSelect(i) },
                        ),
                    verticalArrangement = Arrangement.spacedBy(GlassTokens.RAIL_LABEL_GAP_DP.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { RailTabContent(item, if (isSelected) pal.navSelected else pal.ink, compact) }
            }
        }
    }
}

@Composable
private fun RailTabContent(item: GlassNavItem, tint: Color, compact: Boolean) {
    Icon(
        item.icon,
        // Icons-only rail: the icon carries the accessible name.
        contentDescription = if (compact) item.label else null,
        tint = tint,
        modifier = Modifier.size((if (compact) GlassTokens.RAIL_COMPACT_ICON_DP else GlassTokens.RAIL_ICON_DP).dp),
    )
    if (!compact) {
        Text(
            item.label, color = tint, fontSize = GlassTokens.RAIL_LABEL_SP.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}