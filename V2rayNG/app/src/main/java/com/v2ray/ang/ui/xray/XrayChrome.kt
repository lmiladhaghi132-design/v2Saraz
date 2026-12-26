package com.v2ray.ang.ui.xray

import androidx.compose.foundation.background
import com.v2ray.ang.ui.glass.GlassTextMagnifier
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.compose.rowSelectedFill
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.glass.GlassCircleButton
import com.v2ray.ang.ui.glass.GlassIndication
import com.v2ray.ang.ui.glass.GlassPalette
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.glass.GlassTokens
import com.v2ray.ang.ui.glass.LiquidGlassState
import com.v2ray.ang.ui.glass.glassFocusRing
import com.v2ray.ang.ui.glass.isPrismalGlassSupported
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.rememberGlassInteraction
import com.v2ray.ang.ui.glass.rememberReducedMotion
import com.v2ray.ang.ui.compose.isPersianLocale
import com.styropyr0.prismal.components.PrismalGlassMenu
import com.styropyr0.prismal.components.PrismalGlassMenuItem
import com.styropyr0.prismal.components.prismalMenuAnchor
import com.styropyr0.prismal.components.PrismalGlassButton
import com.styropyr0.prismal.shapes.PrismalCapsule

// ------------------------------------------------------------------ header

/**
 * "v2Saraz" + search / add / more as 40dp glass circles. No hamburger (Menu lives in the bottom bar).
 * While searching, the title is replaced by a flat search field and the three buttons by one close button.
 */
@Composable
fun XrayHeader(
    glass: LiquidGlassState,
    tier: GlassTier,
    dark: Boolean,
    showSearch: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchOpen: () -> Unit,
    onSearchClose: () -> Unit,
    onAdd: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    searchLabel: String = "Search",
    /** Screen title shown when not searching ("v2Saraz" on the Xray tab). */
    title: String = "v2Saraz",
    /** false = no "More" button (tabs that have no extra actions, e.g. AmneziaWG). */
    showMore: Boolean = true,
    /** false = no "Add" button (Settings tab). */
    showAdd: Boolean = true,
    /** Spinning arc next to the title (Settings: root check in progress). */
    loading: Boolean = false,
) {
    val pal = glassPalette(dark)
    val dimens = LocalXrayDimens.current
    Row(
        modifier.fillMaxWidth().height(dimens.headerHeight).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showSearch) {
            SearchField(searchQuery, onSearchQueryChange, pal, searchLabel, Modifier.weight(1f))
            GlassCircleButton(Icons.Outlined.Close, "Close search", onSearchClose, glass, tier = tier, dark = dark, size = dimens.headerButtonSize)
        } else {
            if (LocalXrayLayoutMode.current == XrayLayoutMode.Compact) {
                // Compact: a title that does not fit is hidden (like "v2Saraz" in the combined header),
                // never cut to "Amn..."; the buttons keep their place at the end.
                BoxWithConstraints(Modifier.weight(1f)) {
                    val measurer = rememberTextMeasurer()
                    val titleWidth = with(LocalDensity.current) {
                        measurer.measure(
                            text = title,
                            style = LocalTextStyle.current.merge(
                                TextStyle(fontSize = dimens.headerTitleSize, fontWeight = FontWeight.Bold),
                            ),
                            maxLines = 1, softWrap = false,
                        ).size.width.toDp()
                    }
                    if (titleWidth <= maxWidth) {
                        Text(title, color = pal.ink, fontSize = dimens.headerTitleSize, fontWeight = FontWeight.Bold,
                            maxLines = 1, softWrap = false)
                    }
                }
            } else {
                Text(title, color = pal.ink, fontSize = dimens.headerTitleSize, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            if (loading) com.v2ray.ang.ui.glass.GlassSpinner(pal.accent, rememberReducedMotion(), 20.dp)
            GlassCircleButton(Icons.Outlined.Search, searchLabel, onSearchOpen, glass, tier = tier, dark = dark, size = dimens.headerButtonSize)
            if (showAdd) GlassCircleButton(Icons.Outlined.Add, "Add", onAdd, glass, tier = tier, dark = dark, size = dimens.headerButtonSize)
            if (showMore) {
                GlassCircleButton(Icons.Outlined.MoreVert, "More", onMore, glass, tier = tier, dark = dark, size = dimens.headerButtonSize)
            }
        }
    }
}

/**
 * Landscape/Compact Xray chrome: title + flexible subscription pill + refresh/search/add/more
 * controls share one 52dp row. Search replaces the title and subscription pill with SearchField,
 * preserving the same query callbacks and focus behavior as [XrayHeader].
 */
@Composable
fun XrayCombinedHeader(
    glass: LiquidGlassState,
    tier: GlassTier,
    dark: Boolean,
    subscriptionName: String,
    showingAll: Boolean,
    showSubscription: Boolean = true,
    updating: Boolean,
    showSearch: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchOpen: () -> Unit,
    onSearchClose: () -> Unit,
    onPickSubscription: () -> Unit,
    onUpdate: () -> Unit,
    onAdd: () -> Unit,
    onMore: () -> Unit,
    searchLabel: String = "Search",
    title: String = "v2Saraz",
    modifier: Modifier = Modifier,
) {
    val pal = glassPalette(dark)
    val dimens = LocalXrayDimens.current
    val mode = LocalXrayLayoutMode.current
    val compact = mode == XrayLayoutMode.Compact
    val persian = isPersianLocale()
    fun menuText(en: String, fa: String) = if (persian) fa else en
    val buttonSize = if (compact) GlassTokens.HEADER_COMPACT_BUTTON_DP.dp else dimens.headerButtonSize
    val gap = if (compact) GlassTokens.HEADER_COMPACT_GAP_DP.dp else 4.dp
    val shape = RoundedCornerShape(50)
    var overflowExpanded by remember { mutableStateOf(false) }
    var overflowAnchor by remember { mutableStateOf(Rect.Zero) }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        // Decide from the actual width left after the rail, insets and parent padding have been applied.
        // The pill keeps a minimum usable width; if four controls no longer fit, they move into this menu.
        val requiredActionWidth = buttonSize * 4 + gap * 3 +
            GlassTokens.HEADER_COMPACT_MIN_PILL_DP.dp +
            GlassTokens.HEADER_COMPACT_START_PADDING_DP.dp + GlassTokens.HEADER_COMPACT_END_PADDING_DP.dp
        val narrowActions = compact && maxWidth < requiredActionWidth
        val titleWidth = 88.dp
        val showTitle = !compact || (!narrowActions && maxWidth >= requiredActionWidth + titleWidth + GlassTokens.HEADER_LANDSCAPE_TITLE_GAP_DP.dp)
        val horizontalStart = if (compact) GlassTokens.HEADER_COMPACT_START_PADDING_DP.dp else 8.dp
        val horizontalEnd = if (compact) GlassTokens.HEADER_COMPACT_END_PADDING_DP.dp else 8.dp

        Row(
            Modifier.fillMaxWidth()
                .height(dimens.headerHeight)
                .background(pal.background)
                .padding(start = horizontalStart, end = horizontalEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            if (showSearch) {
                SearchField(searchQuery, onSearchQueryChange, pal, searchLabel, Modifier.weight(1f))
                GlassCircleButton(
                    Icons.Outlined.Close, "Close search", onSearchClose, glass,
                    tier = tier, dark = dark, size = buttonSize,
                )
            } else {
                if (showTitle) {
                    Text(
                        title,
                        color = pal.ink,
                        fontSize = dimens.headerTitleSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = titleWidth),
                    )
                    Spacer(Modifier.width(GlassTokens.HEADER_LANDSCAPE_TITLE_GAP_DP.dp))
                }

                if (showSubscription) {
                    SubscriptionPill(
                        glass, dark, showingAll, buttonSize, onPickSubscription, Modifier.weight(1f),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(
                                start = if (compact) GlassTokens.HEADER_COMPACT_PILL_HORIZONTAL_PADDING_DP.dp else 10.dp,
                                end = if (compact) GlassTokens.HEADER_COMPACT_PILL_HORIZONTAL_PADDING_DP.dp else 8.dp,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!compact) {
                                Text(
                                    stringResource(R.string.xray_current_sub), color = pal.muted,
                                    fontSize = 12.sp, maxLines = 1,
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                subscriptionName, color = pal.ink,
                                fontSize = if (compact) 12.sp else 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Icons.Outlined.KeyboardArrowDown, null, tint = pal.muted,
                                modifier = Modifier.size(20.dp))
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }

                if (narrowActions) {
                    Box(Modifier.prismalMenuAnchor { overflowAnchor = it }) {
                        GlassCircleButton(
                            Icons.Outlined.MoreVert, menuText("More actions", "گزینه‌های بیشتر"), { overflowExpanded = true }, glass,
                            tier = tier, dark = dark, size = buttonSize,
                        )
                        if (isPrismalGlassSupported()) {
                            // Prismal glass menu (API 25+, "reduce effects" off). It lives in its own dialog
                            // window and samples the full-screen glass backdrop. Colors follow the app theme,
                            // not the system theme the library defaults to.
                            val menuTextStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp)
                            PrismalGlassMenu(
                                expanded = overflowExpanded,
                                onDismissRequest = { overflowExpanded = false },
                                anchorBounds = overflowAnchor,
                                backdrop = glass.prismal,
                                surfaceColor = if (dark) Color(0xFF1C1C1E).copy(alpha = 0.82f)
                                else Color.White.copy(alpha = 0.58f),
                            ) {
                                PrismalGlassMenuItem(
                                    text = menuText("Refresh subscription", "به‌روزرسانی اشتراک"),
                                    onClick = { overflowExpanded = false; onUpdate() },
                                    enabled = !updating,
                                    textStyle = menuTextStyle,
                                    textColor = pal.ink,
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Refresh, null, tint = pal.ink, modifier = Modifier.size(20.dp))
                                    },
                                )
                                PrismalGlassMenuItem(
                                    text = searchLabel,
                                    onClick = { overflowExpanded = false; onSearchOpen() },
                                    textStyle = menuTextStyle,
                                    textColor = pal.ink,
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Search, null, tint = pal.ink, modifier = Modifier.size(20.dp))
                                    },
                                )
                                PrismalGlassMenuItem(
                                    text = menuText("Add", "افزودن"),
                                    onClick = { overflowExpanded = false; onAdd() },
                                    textStyle = menuTextStyle,
                                    textColor = pal.ink,
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Add, null, tint = pal.ink, modifier = Modifier.size(20.dp))
                                    },
                                )
                                PrismalGlassMenuItem(
                                    text = menuText("More options", "گزینه‌های بیشتر"),
                                    onClick = { overflowExpanded = false; onMore() },
                                    textStyle = menuTextStyle,
                                    textColor = pal.ink,
                                    leadingIcon = {
                                        Icon(Icons.Outlined.MoreVert, null, tint = pal.ink, modifier = Modifier.size(20.dp))
                                    },
                                )
                            }
                        } else
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(menuText("Refresh subscription", "به‌روزرسانی اشتراک")) },
                                leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                                enabled = !updating,
                                onClick = { overflowExpanded = false; onUpdate() },
                            )
                            DropdownMenuItem(
                                text = { Text(searchLabel) },
                                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                                onClick = { overflowExpanded = false; onSearchOpen() },
                            )
                            DropdownMenuItem(
                                text = { Text(menuText("Add", "افزودن")) },
                                leadingIcon = { Icon(Icons.Outlined.Add, null) },
                                onClick = { overflowExpanded = false; onAdd() },
                            )
                            DropdownMenuItem(
                                text = { Text(menuText("More options", "گزینه‌های بیشتر")) },
                                leadingIcon = { Icon(Icons.Outlined.MoreVert, null) },
                                onClick = { overflowExpanded = false; onMore() },
                            )
                        }
                    }
                } else {
                    GlassCircleButton(
                        Icons.Outlined.Refresh, "Update subscription", onUpdate, glass,
                        tier = tier, dark = dark, enabled = !updating, loading = updating,
                        size = buttonSize,
                    )
                    GlassCircleButton(
                        Icons.Outlined.Search, searchLabel, onSearchOpen, glass,
                        tier = tier, dark = dark, size = buttonSize,
                    )
                    GlassCircleButton(
                        Icons.Outlined.Add, "Add", onAdd, glass,
                        tier = tier, dark = dark, size = buttonSize,
                    )
                    GlassCircleButton(
                        Icons.Outlined.MoreVert, "More", onMore, glass,
                        tier = tier, dark = dark, size = buttonSize,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onChange: (String) -> Unit,
    pal: GlassPalette,
    label: String,
    modifier: Modifier,
) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val dimens = LocalXrayDimens.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(50)
    GlassTextMagnifier(modifier) {
        Row(
            Modifier.fillMaxWidth().height(40.dp).background(pal.card, shape).border(1.dp, pal.hairline, shape).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Search, null, tint = pal.muted, modifier = Modifier.size(20.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(label, color = pal.muted, fontSize = dimens.bodyTextSize, maxLines = 1)
                BasicTextField(
                    value = query, onValueChange = onChange, singleLine = true,
                    textStyle = TextStyle(color = pal.ink, fontSize = dimens.bodyTextSize),
                    cursorBrush = SolidColor(pal.ink),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = label },
                )
            }
        }
    }
}

// ------------------------------------------------------------------ filter row

/**
 * Subscription bar ("Current Sub:  name  v", opens the picker; shows the "All" label while the All page is
 * current) and, as its own round button next to it, the update (refresh) button. There is no separate
 * All pill: the bar carries its role. Colors are the old All pill's: card fill + hairline, in every state (no
 * accent tint or border). The chevron is pinned to the end edge, whatever the text length.
 */
@Composable
fun XrayFilterRow(
    glass: LiquidGlassState,
    tier: GlassTier,
    dark: Boolean,
    subscriptionName: String,
    showingAll: Boolean,
    updating: Boolean,
    onPickSubscription: () -> Unit,
    onUpdate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pal = glassPalette(dark)
    val rowHeight = GlassTokens.MIN_TOUCH_DP.dp
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SubscriptionPill(glass, dark, showingAll, rowHeight, onPickSubscription, Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.xray_current_sub), color = pal.muted, fontSize = 14.sp,
                    fontWeight = FontWeight.Normal, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                Text(subscriptionName, color = pal.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Outlined.KeyboardArrowDown, null, tint = pal.muted, modifier = Modifier.size(22.dp))
            }
        }
        // Match the header's search / add / more controls: a standalone liquid-glass circle.
        GlassCircleButton(
            icon = Icons.Outlined.Refresh,
            contentDescription = "Update subscription",
            onClick = onUpdate,
            glass = glass,
            tier = tier,
            dark = dark,
            enabled = !updating,
            loading = updating,
            size = rowHeight,
        )
    }
}

/**
 * One standalone filter pill (48dp tall, used for the AmneziaWG protocol filters).
 * The outer pill owns fill, border and press feedback, so the whole shape reacts, not just the text.
 */
@Composable
fun XrayFilterPill(
    label: String,
    isSelected: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pal = glassPalette(dark)
    val dimens = LocalXrayDimens.current
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(pal.card, shape)
            .then(if (isSelected) Modifier.background(pal.rowSelectedFill(), shape) else Modifier)
            .border(if (isSelected) 1.5.dp else 1.dp, if (isSelected) pal.accent else pal.hairline, shape)
            .semantics { selected = isSelected }
            .glassClickable(shape, dark, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = pal.ink,
            fontSize = dimens.bodyTextSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The "Current Sub" bar. Same Prismal glass as the header's round buttons, as a capsule; flat card
 * fallback without Prismal (API 24 / reduce effects).
 */
@Composable
private fun SubscriptionPill(
    glass: LiquidGlassState,
    dark: Boolean,
    showingAll: Boolean,
    height: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val pal = glassPalette(dark)
    if (isPrismalGlassSupported()) {
        Box(modifier.height(height)) {
            PrismalGlassButton(
                onClick = onClick,
                backdrop = glass.prismal,
                modifier = Modifier.matchParentSize().semantics {
                    contentDescription = "Select subscription"
                    selected = showingAll
                },
                height = null,
                shape = { PrismalCapsule() },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            ) { content() }
        }
    } else {
        val shape = RoundedCornerShape(50)
        Box(
            modifier.height(height).clip(shape).background(pal.card, shape)
                .border(1.dp, pal.hairline, shape)
                .semantics { selected = showingAll },
        ) {
            PillHalf(shape, dark, onClick, Modifier.fillMaxWidth().height(height), "Select subscription") { content() }
        }
    }
}

/** A tappable region inside a pill: ink overlay for press/hover, inset focus ring, no Material ripple. */
@Composable
private fun PillHalf(
    shape: androidx.compose.ui.graphics.Shape,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    description: String,
    enabled: Boolean = true,
    loading: Boolean = false,
    showPressFeedback: Boolean = true,
    content: @Composable () -> Unit,
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val source = remember { MutableInteractionSource() }
    val ix = rememberGlassInteraction(source)
    val indication = remember(shape, dark, reduced) {
        GlassIndication(shape, pal.pressOverlay, pal.hoverOverlay, 1f, reduced) // no scale inside a pill
    }
    Box(
        modifier
            .glassFocusRing({ enabled && ix.focused.value }, RoundedCornerShape(50), pal.focusRing, inset = true)
            .clickable(interactionSource = source, indication = if (showPressFeedback) indication else null, enabled = enabled,
                role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                if (loading) stateDescription = "Loading"
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

// ------------------------------------------------------------------ "Servers" header

@Composable
fun XrayServersHeader(title: String, count: Int, dark: Boolean, modifier: Modifier = Modifier) {
    val pal = glassPalette(dark)
    val dimens = LocalXrayDimens.current
    Row(
        modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = pal.ink, fontSize = dimens.sectionTitleSize, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count.toString(), color = pal.muted, fontSize = dimens.bodyTextSize, maxLines = 1)
    }
}