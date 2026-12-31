package com.v2ray.ang.ui.xray

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import com.v2ray.ang.ui.glass.GlassTextMagnifier
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.compose.rowSelectedFill
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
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
import com.styropyr0.prismal.components.PrismalGlassMenu
import com.styropyr0.prismal.components.PrismalGlassMenuItem
import com.styropyr0.prismal.components.prismalMenuAnchor
import com.styropyr0.prismal.components.PrismalGlassButton
import com.styropyr0.prismal.shapes.PrismalCapsule

// ------------------------------------------------------------------ header

/**
 * Telegram-style search morph shared by both headers, driven by ONE progress value so every
 * piece moves together (the old AnimatedContent swap expanded the whole row from the end edge
 * -- not from the search button, which has Add/More after it -- plus an extra slide and an
 * independently-timed back arrow, which is what made it feel off).
 *
 * Opening (300ms, cubic-bezier(0.2,0,0,1)): the field is a capsule that starts exactly over the
 * measured search-button circle and grows to its final rect; the magnifier icon travels with it
 * from the button centre to the field's start inset; title/subscription fade and drift toward
 * the start, the other action circles fade/scale/drift toward the end, and the back arrow
 * rotates in (-70deg, mirrored in RTL) at the start. Focus is requested halfway through so the
 * keyboard rises with the second half instead of popping over the first frames. Closing runs
 * the same morph in reverse (260ms) back into the search circle, clearing focus immediately.
 * Reduced motion: plain 140ms crossfade at the final geometry, no travel/rotation.
 * The normal header stays composed underneath (faded out, semantics cleared, touches swallowed)
 * so the anchor measurement and layout never jump.
 */
private fun smoothStep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Title / subscription pill exit: quick fade, slight drift toward the start side. */
private fun Modifier.headerTitleExit(progress: Float, rtl: Boolean, reduced: Boolean): Modifier =
    graphicsLayer {
        alpha = 1f - smoothStep(0f, 0.45f, progress)
        if (!reduced) {
            translationX = (if (rtl) 14f else -14f).dp.toPx() * smoothStep(0f, 0.6f, progress)
        }
    }

/**
 * Action-circle exit. The search circle itself only fades (the morphing capsule + travelling
 * magnifier take over from it in place); the others also shrink a touch and drift to the end.
 */
private fun Modifier.headerActionExit(
    progress: Float,
    rtl: Boolean,
    reduced: Boolean,
    isSearch: Boolean = false,
): Modifier = graphicsLayer {
    alpha = if (isSearch) 1f - smoothStep(0f, 0.22f, progress)
    else 1f - smoothStep(0.04f, 0.48f, progress)
    if (!reduced && !isSearch) {
        val q = smoothStep(0f, 0.6f, progress)
        translationX = (if (rtl) -10f else 10f).dp.toPx() * q
        val scale = 1f - 0.15f * q
        scaleX = scale
        scaleY = scale
    }
}

@Composable
private fun HeaderSearchMorph(
    showSearch: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchClose: () -> Unit,
    glass: LiquidGlassState,
    tier: GlassTier,
    dark: Boolean,
    pal: GlassPalette,
    searchLabel: String,
    buttonSize: androidx.compose.ui.unit.Dp,
    gap: androidx.compose.ui.unit.Dp,
    startPadding: androidx.compose.ui.unit.Dp,
    endPadding: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    normal: @Composable (progress: Float, searchAnchor: Modifier) -> Unit,
) {
    val reduced = rememberReducedMotion()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val progress = remember { Animatable(if (showSearch) 1f else 0f) }
    LaunchedEffect(showSearch, reduced) {
        val target = if (showSearch) 1f else 0f
        if (progress.value != target) {
            progress.animateTo(
                target,
                tween(
                    durationMillis = when {
                        reduced -> 140
                        showSearch -> 300
                        else -> 260
                    },
                    easing = CubicBezierEasing(0.2f, 0f, 0f, 1f),
                ),
            )
        }
    }
    var boxOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    // Measures the real search circle (its position depends on which actions follow it, RTL,
    // and the compact overflow layout). Frozen while morphing so exit transforms can't feed back.
    val searchAnchor = Modifier.onGloballyPositioned { coords ->
        if (progress.value <= 0.01f) {
            val pos = coords.positionInWindow() - boxOrigin
            val rect = Rect(
                pos,
                androidx.compose.ui.geometry.Size(
                    coords.size.width.toFloat(), coords.size.height.toFloat(),
                ),
            )
            if (anchor != rect) anchor = rect
        }
    }
    BoxWithConstraints(modifier.onGloballyPositioned { boxOrigin = it.positionInWindow() }) {
        val p = progress.value
        val totalW = constraints.maxWidth.toFloat()
        val totalH = constraints.maxHeight.toFloat()
        val buttonPx = with(density) { buttonSize.toPx() }
        val startPx = with(density) { startPadding.toPx() }
        val endPx = with(density) { endPadding.toPx() }
        val gapPx = with(density) { gap.toPx() }
        // Geometry is in "distance from the start edge" space: Modifier.offset is
        // layout-direction aware, so start-space coordinates mirror themselves in RTL.
        // (Physical coordinates here would double-mirror: back arrow on the wrong side.)
        val finalLeft = startPx + buttonPx + gapPx
        val finalRight = totalW - endPx
        val finalTop = (totalH - buttonPx) / 2f
        val startRect = anchor?.let { rect ->
            if (rtl) Rect(totalW - rect.right, rect.top, totalW - rect.left, rect.bottom)
            else rect
        } ?: Rect(
            left = totalW - endPx - buttonPx,
            top = finalTop,
            right = totalW - endPx,
            bottom = finalTop + buttonPx,
        )
        val e = if (reduced) 1f else p
        val fieldLeft = lerp(startRect.left, finalLeft, e)
        val fieldRight = lerp(startRect.right, finalRight, e)
        val fieldTop = lerp(startRect.top, finalTop, e)
        val fieldHeight = lerp(startRect.height, buttonPx, e)
        val shape = RoundedCornerShape(with(density) { (fieldHeight / 2f).toDp() })

        Box(
            Modifier.fillMaxSize()
                .then(if (showSearch) Modifier.clearAndSetSemantics { } else Modifier)
        ) {
            normal(p, searchAnchor)
        }

        if (p > 0.01f) {
            // Swallow touches aimed at the fading header underneath.
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            )
            // Back arrow: rotates/fades in at the start, on the same progress as everything else.
            val backQ = smoothStep(0.15f, 0.8f, p)
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            startPx.roundToInt(),
                            finalTop.roundToInt(),
                        )
                    }
                    .graphicsLayer {
                        alpha = if (reduced) p else backQ
                        if (!reduced) {
                            rotationZ = (if (rtl) 70f else -70f) *
                                (1f - smoothStep(0.1f, 0.9f, p))
                            translationX = (if (rtl) 10f else -10f).dp.toPx() * (1f - backQ)
                            val scale = 0.8f + 0.2f * backQ
                            scaleX = scale
                            scaleY = scale
                        }
                    }
            ) {
                GlassCircleButton(
                    Icons.AutoMirrored.Outlined.ArrowBack, "Close search", onSearchClose, glass,
                    tier = tier, dark = dark, size = buttonSize,
                )
            }
            // The morphing capsule: search circle -> full-width pill, radius stays height/2.
            Box(
                Modifier
                    .offset { IntOffset(fieldLeft.roundToInt(), fieldTop.roundToInt()) }
                    .size(
                        width = with(density) {
                            (fieldRight - fieldLeft).coerceAtLeast(0f).toDp()
                        },
                        height = with(density) { fieldHeight.toDp() },
                    )
                    .clip(shape)
            ) {
                SearchField(
                    searchQuery, onSearchQueryChange, pal, searchLabel,
                    showSearch = showSearch, reduced = reduced,
                    contentAlpha = if (reduced) p else smoothStep(0.4f, 0.88f, p),
                    fillAlpha = if (reduced) p else smoothStep(0f, 0.55f, p),
                    borderAlpha = if (reduced) p else smoothStep(0.1f, 0.7f, p),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // The magnifier itself travels from the button centre to the field's start inset.
            val iconPx = with(density) { 20.dp.toPx() }
            val insetPx = with(density) { 24.dp.toPx() } // 14dp padding + half the icon
            val iconCx = lerp(
                startRect.center.x,
                finalLeft + insetPx,
                e,
            )
            val iconCy = lerp(startRect.center.y, finalTop + buttonPx / 2f, e)
            Icon(
                Icons.Outlined.Search, null, tint = pal.muted,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (iconCx - iconPx / 2f).roundToInt(),
                            (iconCy - iconPx / 2f).roundToInt(),
                        )
                    }
                    .size(20.dp)
                    .graphicsLayer {
                        alpha = if (reduced) p else smoothStep(0f, 0.18f, p)
                    },
            )
        }
    }
}


/** Header title with an optional small muted version suffix (e.g. "AmneziaWG v3.1.5"). */
@Composable
private fun HeaderTitleWithVersion(title: String, version: String?, pal: GlassPalette, titleSize: androidx.compose.ui.unit.TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = pal.ink, fontSize = titleSize, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false)
        if (version != null) {
            Text(version, color = pal.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, softWrap = false,
                modifier = Modifier.padding(start = 6.dp).offset(y = 3.dp))
        }
    }
}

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
    /** Small muted version text after the title (AmneziaWG core version). */
    titleVersion: String? = null,
    /** false = no "More" button (tabs that have no extra actions, e.g. AmneziaWG). */
    showMore: Boolean = true,
    /** false = no "Add" button (Settings tab). */
    showAdd: Boolean = true,
    /** Spinning arc next to the title (Settings: root check in progress). */
    loading: Boolean = false,
) {
    val pal = glassPalette(dark)
    val dimens = LocalXrayDimens.current
    val reduced = rememberReducedMotion()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    HeaderSearchMorph(
        showSearch, searchQuery, onSearchQueryChange, onSearchClose, glass, tier, dark, pal,
        searchLabel,
        buttonSize = dimens.headerButtonSize, gap = 10.dp,
        startPadding = 16.dp, endPadding = 16.dp,
        modifier = modifier.fillMaxWidth().height(dimens.headerHeight),
    ) { progress, searchAnchor ->
    Row(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
            if (LocalXrayLayoutMode.current == XrayLayoutMode.Compact) {
                // Compact: a title that does not fit is hidden (like "v2Saraz" in the combined header),
                // never cut to "Amn..."; the buttons keep their place at the end.
                BoxWithConstraints(Modifier.weight(1f).headerTitleExit(progress, rtl, reduced)) {
                    val measurer = rememberTextMeasurer()
                    val titleWidth = with(LocalDensity.current) {
                        measurer.measure(
                            text = if (titleVersion != null) "$title  $titleVersion" else title,
                            style = LocalTextStyle.current.merge(
                                TextStyle(fontSize = dimens.headerTitleSize, fontWeight = FontWeight.Bold),
                            ),
                            maxLines = 1, softWrap = false,
                        ).size.width.toDp()
                    }
                    if (titleWidth <= maxWidth) {
                        HeaderTitleWithVersion(title, titleVersion, pal, dimens.headerTitleSize)
                    }
                }
            } else {
                Box(Modifier.weight(1f).headerTitleExit(progress, rtl, reduced)) {
                    HeaderTitleWithVersion(title, titleVersion, pal, dimens.headerTitleSize)
                }
            }
            if (loading) {
                Box(Modifier.headerActionExit(progress, rtl, reduced)) {
                    com.v2ray.ang.ui.glass.GlassSpinner(pal.accent, rememberReducedMotion(), 20.dp)
                }
            }
            GlassCircleButton(
                Icons.Outlined.Search, searchLabel, onSearchOpen, glass, tier = tier, dark = dark,
                size = dimens.headerButtonSize,
                modifier = Modifier.headerActionExit(progress, rtl, reduced, isSearch = true)
                    .then(searchAnchor),
            )
            if (showAdd) GlassCircleButton(
                Icons.Outlined.Add, "Add", onAdd, glass, tier = tier, dark = dark,
                size = dimens.headerButtonSize,
                modifier = Modifier.headerActionExit(progress, rtl, reduced),
            )
            if (showMore) {
                GlassCircleButton(
                    Icons.Outlined.MoreVert, "More", onMore, glass, tier = tier, dark = dark,
                    size = dimens.headerButtonSize,
                    modifier = Modifier.headerActionExit(progress, rtl, reduced),
                )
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
    val buttonSize = if (compact) GlassTokens.HEADER_COMPACT_BUTTON_DP.dp else dimens.headerButtonSize
    val gap = if (compact) GlassTokens.HEADER_COMPACT_GAP_DP.dp else 4.dp
    val shape = RoundedCornerShape(50)
    val reduced = rememberReducedMotion()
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

        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        HeaderSearchMorph(
            showSearch, searchQuery, onSearchQueryChange, onSearchClose, glass, tier, dark, pal,
            searchLabel,
            buttonSize = buttonSize, gap = gap,
            startPadding = horizontalStart, endPadding = horizontalEnd,
            modifier = Modifier.fillMaxWidth().height(dimens.headerHeight)
                .background(pal.background),
        ) { progress, searchAnchor ->
        Row(
            Modifier.fillMaxSize()
                .padding(start = horizontalStart, end = horizontalEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
                if (showTitle) {
                    Text(
                        title,
                        color = pal.ink,
                        fontSize = dimens.headerTitleSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = titleWidth)
                            .headerTitleExit(progress, rtl, reduced),
                    )
                    Spacer(Modifier.width(GlassTokens.HEADER_LANDSCAPE_TITLE_GAP_DP.dp))
                }

                if (showSubscription) {
                    SubscriptionPill(
                        glass, dark, showingAll, buttonSize, onPickSubscription,
                        Modifier.weight(1f).headerTitleExit(progress, rtl, reduced),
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
                    Box(Modifier.headerActionExit(progress, rtl, reduced).then(searchAnchor)
                        .prismalMenuAnchor { overflowAnchor = it }) {
                        GlassCircleButton(
                            Icons.Outlined.MoreVert, stringResource(R.string.xray_more_actions), { overflowExpanded = true }, glass,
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
                                    text = stringResource(R.string.xray_refresh_subscription),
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
                                    text = stringResource(R.string.xray_add),
                                    onClick = { overflowExpanded = false; onAdd() },
                                    textStyle = menuTextStyle,
                                    textColor = pal.ink,
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Add, null, tint = pal.ink, modifier = Modifier.size(20.dp))
                                    },
                                )
                                PrismalGlassMenuItem(
                                    text = stringResource(R.string.xray_more_actions),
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
                                text = { Text(stringResource(R.string.xray_refresh_subscription)) },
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
                                text = { Text(stringResource(R.string.xray_add)) },
                                leadingIcon = { Icon(Icons.Outlined.Add, null) },
                                onClick = { overflowExpanded = false; onAdd() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.xray_more_actions)) },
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
                        modifier = Modifier.headerActionExit(progress, rtl, reduced),
                    )
                    GlassCircleButton(
                        Icons.Outlined.Search, searchLabel, onSearchOpen, glass,
                        tier = tier, dark = dark, size = buttonSize,
                        modifier = Modifier.headerActionExit(
                            progress, rtl, reduced, isSearch = true
                        ).then(searchAnchor),
                    )
                    GlassCircleButton(
                        Icons.Outlined.Add, "Add", onAdd, glass,
                        tier = tier, dark = dark, size = buttonSize,
                        modifier = Modifier.headerActionExit(progress, rtl, reduced),
                    )
                    GlassCircleButton(
                        Icons.Outlined.MoreVert, "More", onMore, glass,
                        tier = tier, dark = dark, size = buttonSize,
                        modifier = Modifier.headerActionExit(progress, rtl, reduced),
                    )
                }
        }
        }
    }
}

/**
 * Field content only; the capsule background/border and the travelling magnifier live in
 * [HeaderSearchMorph]. Text starts after the magnifier's final inset (42dp = 14 + 20 + 8).
 * Focus is requested halfway through the opening morph so the keyboard rises with it;
 * closing clears focus at once so the keyboard drops with the reverse morph.
 */
@Composable
private fun SearchField(
    query: String,
    onChange: (String) -> Unit,
    pal: GlassPalette,
    label: String,
    showSearch: Boolean,
    reduced: Boolean,
    contentAlpha: Float,
    fillAlpha: Float,
    borderAlpha: Float,
    modifier: Modifier,
) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val dimens = LocalXrayDimens.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LaunchedEffect(showSearch) {
        if (showSearch) {
            delay(if (reduced) 60L else 150L)
            runCatching { focus.requestFocus() }
        } else {
            focusManager.clearFocus()
        }
    }
    val clearAlpha by animateFloatAsState(
        targetValue = if (query.isNotEmpty()) 1f else 0f,
        animationSpec = tween(150),
        label = "clearSearch",
    )
    // Fill/border live inside the magnifier host: it paints its own surface over anything
    // behind it, which would swallow a background applied to the morphing capsule outside.
    GlassTextMagnifier(modifier, surface = pal.card) {
        Box(
            Modifier.fillMaxSize()
                .background(pal.card.copy(alpha = fillAlpha), RoundedCornerShape(50))
                .border(
                    1.dp, pal.hairline.copy(alpha = pal.hairline.alpha * borderAlpha),
                    RoundedCornerShape(50)
                )
        )
        Row(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    alpha = contentAlpha
                    if (!reduced) {
                        translationX = (if (rtl) -8f else 8f).dp.toPx() * (1f - contentAlpha)
                    }
                }
                .padding(start = 42.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(label, color = pal.muted, fontSize = dimens.bodyTextSize, maxLines = 1)
                BasicTextField(
                    value = query, onValueChange = onChange, singleLine = true,
                    enabled = showSearch,
                    textStyle = TextStyle(color = pal.ink, fontSize = dimens.bodyTextSize),
                    cursorBrush = SolidColor(pal.ink),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = label },
                )
            }
            if (clearAlpha > 0.01f) {
                Icon(
                    Icons.Outlined.Close, "Clear search", tint = pal.muted,
                    modifier = Modifier.size(20.dp)
                        .graphicsLayer {
                            alpha = clearAlpha
                            val scale = 0.7f + 0.3f * clearAlpha
                            scaleX = scale
                            scaleY = scale
                        }
                        .clickable(
                            enabled = showSearch && query.isNotEmpty(),
                            role = Role.Button,
                        ) { onChange("") }
                        .semantics { contentDescription = "Clear search" },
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
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun XrayServersHeader(
    title: String,
    count: Int,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onMenu: (() -> Unit)? = null,
) {
    val pal = glassPalette(dark)
    val dimens = LocalXrayDimens.current
    Row(
        modifier.fillMaxWidth()
            // Previous UI had no three-dot here (the menu lives in the top header);
            // long-press still opens the group options (rename/copy/delete subscription).
            .then(
                if (onMenu != null) Modifier.combinedClickable(onClick = {}, onLongClick = onMenu)
                else Modifier
            )
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = pal.ink, fontSize = dimens.sectionTitleSize, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count.toString(), color = pal.muted, fontSize = dimens.bodyTextSize, maxLines = 1)
    }
}