package com.v2ray.ang.ui.xray

import androidx.compose.ui.res.stringResource
import android.content.res.Configuration
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDirection
import java.util.Calendar
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import com.v2ray.ang.ui.glass.rememberReducedMotion
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.auto.runtime.AutoGroupManager
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.ui.compose.ReorderableGridItem
import com.v2ray.ang.ui.compose.ReorderableListItem
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.SheetScrollFadeBox
import com.v2ray.ang.ui.main.MainViewModel
import com.v2ray.ang.ui.main.SubscriptionInfoUi
import com.v2ray.ang.ui.main.getProtocolDescription
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

private const val KEY_HERO = "xray-hero"
private const val KEY_HIDE_ALL = "xray-hide-everything"

/** Key of the single sectioned list/grid state in the screen's state maps (scroll-to-top). */
internal const val SECTIONED_LIST_KEY = "__sectioned__"

/** Happ-like group card geometry, in this app's own tokens (no Happ assets). */
private val GroupCardCorner = 18.dp
private val GroupCardGap = 10.dp

private val ExpandedMapSaver: Saver<SnapshotStateMap<String, Boolean>, Any> = mapSaver(
    save = { expanded -> expanded.toMap() },
    restore = { restored ->
        mutableStateMapOf<String, Boolean>().apply {
            restored.forEach { (groupId, value) -> (value as? Boolean)?.let { put(groupId, it) } }
        }
    },
)

/** One flattened item of the sectioned list; headers and rows of a group form one container. */
private sealed interface SectionItem {
    val itemKey: String

    data object Hero : SectionItem {
        override val itemKey: String = KEY_HERO
    }

    data object HideEverything : SectionItem {
        override val itemKey: String = KEY_HIDE_ALL
    }

    data class Header(
        val group: GroupMapItem,
        val expanded: Boolean,
        val serverCount: Int,
        val hasRows: Boolean,
        /** Gap above this card (every card but the first visible one). */
        val topGap: Boolean,
    ) : SectionItem {
        override val itemKey: String = "group-header-${group.id}"
    }

    data class ServerRow(
        val group: GroupMapItem,
        val server: ServersCache,
        val indexInGroup: Int,
        val isLastInGroup: Boolean,
    ) : SectionItem {
        override val itemKey: String = "server-${group.id}-${server.guid}"
    }
}

/**
 * Happ-like Xray server page: the hero stays fixed (Normal) or pinned beside the list
 * (two-pane) and ONE sectioned list scrolls below it, holding every subscription as a
 * collapsible group card (header + rows in one container, hairlines between rows).
 * The virtual "All" group (id "") is excluded while real subscriptions exist.
 * Compact/Landscape single-pane keeps the hero as the first list item.
 *
 * Each group expands/collapses independently (saved in page state); searching forces
 * every matching group open and hides empty ones. "Hide everything" sits end-aligned
 * above the list while any group is open. Swipe actions and drag-reorder (clamped
 * inside its own group, Auto pinned at its top) work as before.
 */
@Composable
internal fun XraySectionedServerPage(
    groups: List<GroupMapItem>,
    selectedGroupId: String,
    mainViewModel: MainViewModel,
    updatingSubscriptions: Boolean = false,
    isTesting: Boolean = false,
    lastUpdatedByGroup: Map<String, Long> = emptyMap(),
    subscriptionInfoByGroup: Map<String, SubscriptionInfoUi> = emptyMap(),
    subscriptionUrlByGroup: Map<String, String> = emptyMap(),
    onUpdateGroup: (String) -> Unit = {},
    onPingGroup: (String) -> Unit = {},
    onGroupMenu: (GroupMapItem) -> Unit = {},
    /** Ask to expand + scroll to this group (subscription picker); [focusGroupRequest] increments per ask. */
    focusGroupId: String? = null,
    focusGroupRequest: Int = 0,
    locateTarget: LocateTarget? = null,
    onLocateHandled: (LocateTarget) -> Unit = {},
    selectedGuid: String?,
    pinnedGuids: Set<String>,
    testingGuids: Set<String>,
    doubleColumnDisplay: Boolean,
    searchQuery: String,
    lazyListStates: MutableMap<String, LazyListState>,
    lazyGridStates: MutableMap<String, LazyGridState>,
    lazyListPositions: MutableMap<String, Pair<Int, Int>>,
    lazyGridPositions: MutableMap<String, Pair<Int, Int>>,
    dark: Boolean,
    hero: XrayHeroState,
    tier: GlassTier,
    onCheckIp: () -> Unit,
    onDetails: () -> Unit,
    onSelectServer: (String, String) -> Unit,
    onShareServer: (String, ProfileItem) -> Unit,
    onInfoServer: (String, ProfileItem, String, Long) -> Unit,
    onRemoveServer: (String) -> Unit,
    onPingServer: (String, String) -> Unit,
    onPinServer: (String) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onHeroOffScreen: (Boolean) -> Unit = {},
    onListScrolled: (Boolean) -> Unit = {},
) {
    val layoutMode = LocalXrayLayoutMode.current
    val dimens = LocalXrayDimens.current
    val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val twoPane = xrayUsesTwoPane(layoutMode, windowWidthDp.value)
    val heroFixed = layoutMode == XrayLayoutMode.Normal && !twoPane
    val searching = searchQuery.isNotEmpty()

    // Real subscriptions only; the virtual "All" group shows only when nothing else exists.
    val shownGroups = remember(groups) {
        val real = groups.filter { it.id.isNotEmpty() }
        if (real.isNotEmpty()) real else groups
    }

    // Collect every group's flow (the ViewModel preloads them all) into one snapshot map.
    val serversByGroup = remember { mutableStateMapOf<String, List<ServersCache>>() }
    shownGroups.forEach { group ->
        key(group.id) {
            LaunchedEffect(group.id) {
                mainViewModel.serversForGroup(group.id).collect { servers ->
                    serversByGroup[group.id] = servers
                }
            }
        }
    }

    // Independent expand/collapse per group, persisted in page state. Default: the
    // selected group (or a lone group) open, the rest closed, Happ-style.
    val expandedByGroup = rememberSaveable(saver = ExpandedMapSaver) {
        mutableStateMapOf<String, Boolean>()
    }
    fun isExpanded(group: GroupMapItem): Boolean =
        expandedByGroup[group.id] ?: (group.id == selectedGroupId || shownGroups.size == 1)

    val anyExpanded = shownGroups.any { isExpanded(it) }

    // Group open / close: one curtain edge travels over the group. The animated height is
    // read in the COMPOSITION phase (not layout): a layout-phase size change does not make
    // LazyColumn re-place the following items in the same frame, which is exactly how the
    // next card used to slide over still-visible rows and leave dead space behind.
    // Null = nothing animating.
    val reducedMotion = rememberReducedMotion()
    var groupAnim by remember { mutableStateOf<GroupAnim?>(null) }
    val activeAnim = groupAnim?.takeIf { !searching }
    LaunchedEffect(groupAnim) {
        val anim = groupAnim ?: return@LaunchedEffect
        anim.progress.animateTo(
            if (anim.opening) 1f else 0f,
            tween(GROUP_ANIM_MS, easing = FastOutSlowInEasing),
        )
        groupAnim = null
    }
    // Natural height of every row ever composed, keyed "groupId/guid". The curtain maths
    // uses a fixed snapshot of these taken at tap time; heights discovered mid-animation
    // (rows scrolling into view as space frees up) must not move the edge.
    val rowHeightsPx = remember { mutableStateMapOf<String, Int>() }
    val pageDensity = LocalDensity.current
    // [index] is the row's position inside its group. Called from the item's composition,
    // so reading progress here recomposes just that item every frame and LazyColumn
    // re-measures and re-places everything below it in the same frame: no overlap,
    // no dead space. Content keeps its natural height and is clipped at the edge.
    //
    // The clip must be a LAYER clip, not clipToBounds() alone: clipToBounds is a
    // draw-phase clip, and the row subtree contains its own graphicsLayers (swipe
    // tray, press scale, ReorderableItem's drag/placement layer), which escape a
    // draw clip on Android. Every row below the curtain edge then still painted at
    // full height from the same zero-height offset, and the last composed one showed
    // up as a single stray row detached above the next group's header. A
    // graphicsLayer with clip = true clips the whole subtree, layers included, to
    // the animated bounds; rows at height 0 are not composed at all (see
    // curtainHidden), so nothing below the edge can paint, be tapped, or be read
    // by accessibility while the curtain is moving.
    fun curtainHeightPx(groupId: String, index: Int): Int? {
        val anim = activeAnim?.takeIf { it.groupId == groupId } ?: return null
        return anim.heightFor(index, anim.progress.value)
    }

    /** True while the curtain edge has not reached this row yet / has passed it. */
    fun curtainHidden(groupId: String, index: Int): Boolean =
        curtainHeightPx(groupId, index) == 0

    fun revealFor(groupId: String, index: Int): Modifier {
        val anim = activeAnim?.takeIf { it.groupId == groupId } ?: return Modifier
        val heightPx = anim.heightFor(index, anim.progress.value)
        return Modifier
            .height(with(pageDensity) { heightPx.toDp() })
            .graphicsLayer {
                clip = true
                shape = RectangleShape
                alpha = if (heightPx <= 0) 0f else 1f
            }
            .clipToBounds()
            // Pin the content to the top: without this, requiredHeight inside a shorter
            // parent centres the row, so it drifts while the curtain moves.
            .wrapContentHeight(align = Alignment.Top, unbounded = true)
            // Content is measured at its natural height (bounded, so fillMaxHeight
            // inside the row stays safe) and clipped by the animated outer height.
            .requiredHeight(with(pageDensity) { anim.lineHeightFor(index).toDp() })
    }
    fun recordRowHeight(groupId: String, guid: String): Modifier =
        Modifier.onSizeChanged { size ->
            // Never record a clipped mid-animation height as the natural one.
            if (groupAnim?.groupId != groupId && size.height > 0) {
                val key = "$groupId/$guid"
                if (rowHeightsPx[key] != size.height) rowHeightsPx[key] = size.height
            }
        }

    // Only one row may keep its swipe actions open. Null = none (also set when the list scrolls).
    var openSwipeGuid by rememberSaveable { mutableStateOf<String?>(null) }

    val includeHeroInList = !twoPane && !doubleColumnDisplay && !heroFixed
    val flatItems: List<SectionItem> = buildList {
        if (includeHeroInList) add(SectionItem.Hero)
        // Always present in this path: the row reserves its height in every state,
        // so opening a group never shifts the cards below it.
        if (includeHeroInList) add(SectionItem.HideEverything)
        var firstCard = true
        shownGroups.forEach { group ->
            val servers = serversByGroup[group.id].orEmpty()
            if (searching && servers.isEmpty()) return@forEach
            val expanded = searching || isExpanded(group)
            val count = servers.count { !AutoGroupManager.isAutoManaged(it.profile) }
            val animating = activeAnim?.groupId == group.id
            val closing = animating && activeAnim?.opening == false
            val showRows = expanded || closing
            add(
                SectionItem.Header(
                    group, expanded, count,
                    hasRows = showRows && servers.isNotEmpty(),
                    topGap = !firstCard,
                ),
            )
            firstCard = false
            if (showRows) {
                // Every row stays an item for the whole animation (LazyColumn only
                // composes the visible ones). Capping the rows used to delete the tail
                // of a tall group instantly at tap time and shift the scroll anchor.
                servers.forEachIndexed { index, server ->
                    add(SectionItem.ServerRow(group, server, index, isLastInGroup = index == servers.lastIndex))
                }
            }
        }
    }
    val latestFlatItems = rememberUpdatedState(flatItems)

    // Rows slide only right after a pure reorder (pin, sort, drag). Scrolling, searching,
    // deleting and hero height changes keep instant placement.
    val rowOrder = flatItems.mapNotNull { (it as? SectionItem.ServerRow)?.itemKey }
    var settledOrder by remember { mutableStateOf(rowOrder) }
    val reordering = !reducedMotion && groupAnim == null && rowOrder != settledOrder &&
        rowOrder.size == settledOrder.size && rowOrder.toHashSet() == settledOrder.toHashSet()
    LaunchedEffect(rowOrder) {
        delay(ROW_MOVE_WINDOW_MS.milliseconds)
        settledOrder = rowOrder
    }

    // Single list/grid state for the whole sectioned page (scroll-to-top reads the same maps).
    val listState = remember {
        lazyListStates.getOrPut(SECTIONED_LIST_KEY) {
            val position = lazyListPositions[SECTIONED_LIST_KEY] ?: (0 to 0)
            LazyListState(position.first, position.second)
        }
    }
    val gridState = remember {
        lazyGridStates.getOrPut(SECTIONED_LIST_KEY) {
            val position = lazyGridPositions[SECTIONED_LIST_KEY] ?: (0 to 0)
            LazyGridState(position.first, position.second)
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { lazyListPositions[SECTIONED_LIST_KEY] = it }
    }
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { lazyGridPositions[SECTIONED_LIST_KEY] = it }
    }

    // Hero-off (mini connect bar) + scrolled-away (scroll-to-top) reporting.
    val listDensity = LocalDensity.current
    LaunchedEffect(listState, gridState, twoPane, doubleColumnDisplay, heroFixed, listDensity) {
        if (twoPane || doubleColumnDisplay || heroFixed) {
            onHeroOffScreen(false)
        } else {
            snapshotFlow {
                val heroItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == KEY_HERO }
                if (heroItem == null) null else heroItem.offset + heroItem.size
            }.collect { remaining ->
                onHeroOffScreen(
                    when {
                        remaining == null -> listState.firstVisibleItemIndex > 0
                        remaining <= 0 -> true
                        remaining > with(listDensity) { 24.dp.roundToPx() } -> false
                        else -> false
                    },
                )
            }
        }
    }
    LaunchedEffect(listState, gridState, doubleColumnDisplay) {
        if (doubleColumnDisplay) {
            snapshotFlow { gridState.firstVisibleItemIndex > 3 }
                .distinctUntilChanged()
                .collect { onListScrolled(it) }
        } else {
            snapshotFlow { listState.firstVisibleItemIndex > 3 }
                .distinctUntilChanged()
                .collect { onListScrolled(it) }
        }
    }
    LaunchedEffect(listState.isScrollInProgress, gridState.isScrollInProgress) {
        if (listState.isScrollInProgress || gridState.isScrollInProgress) openSwipeGuid = null
    }

    // Subscription picker: expand that group and scroll its header into view.
    LaunchedEffect(focusGroupRequest) {
        val groupId = focusGroupId ?: return@LaunchedEffect
        if (focusGroupRequest == 0) return@LaunchedEffect
        expandedByGroup[groupId] = true
        repeat(20) {
            val index = latestFlatItems.value.indexOfFirst {
                it is SectionItem.Header && it.group.id == groupId
            }
            if (index >= 0) {
                if (doubleColumnDisplay) gridState.scrollToItem(index) else listState.scrollToItem(index)
                return@LaunchedEffect
            }
            delay(16.milliseconds)
        }
    }

    // Locate selected server: expand its group, then scroll the row into view.
    LaunchedEffect(locateTarget) {
        val target = locateTarget ?: return@LaunchedEffect
        try {
            expandedByGroup[target.groupId] = true
            repeat(30) {
                val items = latestFlatItems.value
                val rowIndex = items.indexOfFirst {
                    // Match by guid: positions can shift while a cleared search reloads the rows.
                    it is SectionItem.ServerRow && it.group.id == target.groupId &&
                        it.server.guid == selectedGuid
                }
                val headerIndex = items.indexOfFirst {
                    it is SectionItem.Header && it.group.id == target.groupId
                }
                val index = if (rowIndex >= 0) rowIndex else headerIndex
                if (index >= 0 && (rowIndex >= 0 || it == 29)) {
                    if (doubleColumnDisplay) {
                        gridState.scrollToItem(index, -gridState.layoutInfo.viewportSize.height / 3)
                    } else {
                        listState.scrollToItem(index, -listState.layoutInfo.viewportSize.height / 3)
                    }
                    return@LaunchedEffect
                }
                delay(16.milliseconds)
            }
        } finally {
            onLocateHandled(target)
        }
    }

    // Drag reorder, clamped inside the dragged row's own group; Auto stays pinned at its top.
    val canReorder = !searching
    val onMove: (Int, Int) -> Unit = { from, to ->
        val items = latestFlatItems.value
        val fromItem = items.getOrNull(from) as? SectionItem.ServerRow
        if (fromItem != null && !AutoGroupManager.isAutoManaged(fromItem.server.profile)) {
            val groupRows = items.withIndex().filter {
                it.value is SectionItem.ServerRow &&
                    (it.value as SectionItem.ServerRow).group.id == fromItem.group.id
            }
            if (groupRows.isNotEmpty()) {
                val firstRowFlat = groupRows.first().index
                val lastRowFlat = groupRows.last().index
                val autoPinned = (groupRows.first().value as SectionItem.ServerRow).let {
                    AutoGroupManager.isAutoManaged(it.server.profile)
                }
                val minFlat = firstRowFlat + if (autoPinned) 1 else 0
                val targetFlat = to.coerceIn(minFlat, lastRowFlat)
                val toServer = targetFlat - firstRowFlat
                if (toServer != fromItem.indexInGroup) {
                    mainViewModel.moveServer(fromItem.group.id, fromItem.indexInGroup, toServer)
                }
            }
        }
    }

    @Composable
    fun ServerRowFor(item: SectionItem.ServerRow, compactCell: Boolean, unified: Boolean) {
        val groupId = item.group.id
        val serverCache = item.server
        val profile = serverCache.profile
        // Protocol subtitle, with the subscription-info dummy-row exception (as before).
        val customLabel = stringResource(R.string.xray_custom)
        val subtitle = remember(profile, customLabel) {
            val isSubscriptionInfoRow = profile.server == "127.0.0.1" && profile.serverPort == "1"
            if (isSubscriptionInfoRow) {
                profile.description?.takeIf { it.isNotBlank() }
                    ?: AngConfigManager.generateDescription(profile)
            } else {
                val protocol = getProtocolDescription(profile)
                if (protocol.isBlank() || protocol == "Custom") {
                    customLabel
                } else protocol
            }
        }
        val isAuto = remember(profile) { AutoGroupManager.isAutoManaged(profile) }
        val servers = serversByGroup[groupId].orEmpty()
        XrayServerRow(
            remarks = profile.remarks,
            subtitle = subtitle,
            testResult = serverCache.testDelayString,
            testDelayMillis = serverCache.testDelayMillis,
            isSelected = serverCache.guid == selectedGuid,
            isPinned = serverCache.guid in pinnedGuids,
            isTesting = serverCache.guid in testingGuids,
            isAutoGroup = isAuto,
            subscriptionRemarks = "",
            dark = dark,
            onClick = { onSelectServer(serverCache.guid, groupId) },
            onShare = { onShareServer(serverCache.guid, profile) },
            onRemove = { onRemoveServer(serverCache.guid) },
            onInfo = { onInfoServer(serverCache.guid, profile, serverCache.testDelayString, serverCache.testDelayMillis) },
            onPing = { onPingServer(serverCache.guid, groupId) },
            onPin = { onPinServer(serverCache.guid) },
            compactCell = compactCell,
            swipeEnabled = !compactCell || twoPane,
            narrow = layoutMode == XrayLayoutMode.Compact && !twoPane && windowWidthDp < dimens.heroNarrowWindowWidth,
            hideFlag = windowWidthDp < dimens.heroVeryNarrowWindowWidth,
            swipeKey = serverCache.guid,
            openSwipeKey = openSwipeGuid,
            onSwipeOpen = { openSwipeGuid = serverCache.guid },
            autoTitle = stringResource(R.string.xray_auto),
            autoSubtitle = stringResource(R.string.xray_automatically_selects_the_best_available),
            unified = unified,
            // The group header provides the container's top corners; only the
            // group's last row rounds the bottom.
            isFirstInList = false,
            isLastInList = item.isLastInGroup,
            nextIsSelected = servers.getOrNull(item.indexInGroup + 1)?.guid == selectedGuid,
            nextIsSwiping = servers.getOrNull(item.indexInGroup + 1)?.guid == openSwipeGuid,
            happStyle = unified,
            unifiedCorner = GroupCardCorner,
        )
    }

    @Composable
    fun HeaderFor(item: SectionItem.Header, container: Boolean) {
        val group = item.group
        // The bottom corners follow the curtain edge: they flatten as the first rows
        // appear and round again as the last ones leave, with no one-frame snap.
        val anim = activeAnim?.takeIf { it.groupId == group.id }
        val bottomCorner = when {
            !container || !item.hasRows -> GroupCardCorner
            anim == null -> 0.dp
            else -> with(pageDensity) {
                (GroupCardCorner.toPx() - anim.edgePx(anim.progress.value))
                    .coerceAtLeast(0f).toDp()
            }
        }
        XraySubscriptionGroupHeader(
            groupName = if (group.id == AppConfig.DEFAULT_SUBSCRIPTION_ID) {
                stringResource(R.string.xray_default)
            } else group.remarks?.takeIf { it.isNotEmpty() }
                ?: if (group.id.isEmpty()) {
                    stringResource(R.string.xray_all)
                } else stringResource(R.string.xray_servers),
            serverCount = item.serverCount,
            lastUpdatedMillis = lastUpdatedByGroup[group.id] ?: -1L,
            subscriptionInfo = subscriptionInfoByGroup[group.id],
            subscriptionUrl = subscriptionUrlByGroup[group.id],
            expanded = item.expanded,
            toggleEnabled = !searching,
            containerTopOnly = container && item.hasRows,
            bottomCorner = bottomCorner,
            dark = dark,
            onToggleExpanded = {
                val opening = !isExpanded(group)
                // A second tap mid-way reverses from where the animation is now.
                val running = groupAnim?.takeIf { it.groupId == group.id }
                val from = running?.progress?.value ?: if (opening) 0f else 1f
                // The curtain only travels from this header to the bottom of the list.
                val useGrid = !twoPane && doubleColumnDisplay
                val curtainPx = if (useGrid) {
                    val info = gridState.layoutInfo
                    info.visibleItemsInfo.firstOrNull { it.key == item.itemKey }
                        ?.let { info.viewportEndOffset - (it.offset.y + it.size.height) }
                        ?: info.viewportSize.height
                } else {
                    val info = listState.layoutInfo
                    info.visibleItemsInfo.firstOrNull { it.key == item.itemKey }
                        ?.let { info.viewportEndOffset - (it.offset + it.size) }
                        ?: info.viewportSize.height
                }
                val servers = serversByGroup[group.id].orEmpty()
                groupAnim = if (reducedMotion || servers.isEmpty()) {
                    null
                } else {
                    // Fixed height snapshot for the whole run: recorded natural heights
                    // where known, one uniform estimate for rows never composed yet.
                    val known = servers.mapNotNull { rowHeightsPx["${group.id}/${it.guid}"] }
                    val estimate = known.sorted().getOrNull(known.size / 2)
                        ?: rowHeightsPx.values.sorted().let { it.getOrNull(it.size / 2) }
                        ?: with(pageDensity) { 57.dp.roundToPx() }
                    GroupAnim(
                        groupId = group.id,
                        opening = opening,
                        progress = Animatable(from),
                        curtainPx = curtainPx.coerceAtLeast(1),
                        columns = if (useGrid) 2 else 1,
                        autoCount = servers.count { AutoGroupManager.isAutoManaged(it.profile) },
                        rowHeights = IntArray(servers.size) { i ->
                            rowHeightsPx["${group.id}/${servers[i].guid}"] ?: estimate
                        },
                    )
                }
                expandedByGroup[group.id] = opening
            },
            // Refresh / ping live in the three-dot menu now (mockup header).
            onGroupMenu = { onGroupMenu(group) },
        )
    }

    /**
     * Fixed reserved row above the scrolling list: height is ALWAYS reserved so
     * opening a group never shifts the cards, and the action stays visible
     * without scrolling back to the top. Text shows only while a group is open.
     */
    @Composable
    fun HideEverythingRow(visible: Boolean = !searching && anyExpanded) {
        val pal = glassPalette(dark)
        val layoutDirection = LocalLayoutDirection.current
        Box(
            Modifier.fillMaxWidth().height(28.dp).padding(
                start = contentPadding.calculateStartPadding(layoutDirection),
                end = contentPadding.calculateEndPadding(layoutDirection),
                bottom = 2.dp,
            ),
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (visible) Text(
                text = stringResource(R.string.xray_hide_everything),
                color = pal.muted,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                    ) {
                        shownGroups.forEach { expandedByGroup[it.id] = false }
                    }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }

    /** The fixed hero above the scrolling list (Normal layout). */
    @Composable
    fun FixedHero() {
        val layoutDirection = LocalLayoutDirection.current
        Box(
            Modifier.padding(
                start = contentPadding.calculateStartPadding(layoutDirection),
                end = contentPadding.calculateEndPadding(layoutDirection),
                top = contentPadding.calculateTopPadding(),
                bottom = dimens.listGap,
            ),
        ) {
            XrayHeroCard(
                hero = hero, mainViewModel = mainViewModel, tier = tier, dark = dark,
                onCheckIp = onCheckIp, onDetails = onDetails,
            )
        }
    }

    @Composable
    fun listOnlyContentPadding(): PaddingValues {
        val layoutDirection = LocalLayoutDirection.current
        return PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDirection),
            end = contentPadding.calculateEndPadding(layoutDirection),
            top = 0.dp,
            bottom = contentPadding.calculateBottomPadding(),
        )
    }

    // Do not give rows an unconditional Modifier.animateItem(): placement animation slid them
    // over each other during scroll / scroll-to-top. See `reordering` and GroupAnim.
    @Composable
    fun SectionedList(listModifier: Modifier, includeHero: Boolean, compactRows: Boolean) {
        val reorderState = if (canReorder) {
            rememberReorderableLazyListState(listState) { from, to -> onMove(from.index, to.index) }
        } else {
            null
        }
        // Edge fade over the scrolling list only: the fixed hero / Hide-everything row
        // stay outside it, and the bottom fade extends over the glass nav bar area.
        SheetScrollFadeBox(
            listState,
            modifier = listModifier,
            fadeColor = glassPalette(dark).background,
            bottomInset = contentPadding.calculateBottomPadding(),
            alwaysShowBottomFade = true,
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().verticalScrollbar(listState).springOverscroll(
                canScrollBackward = { listState.canScrollBackward },
                canScrollForward = { listState.canScrollForward },
            ),
            overscrollEffect = null, // springOverscroll replaces the default stretch/glow
            contentPadding = if (includeHero) contentPadding else listOnlyContentPadding(),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            itemsIndexed(
                items = flatItems,
                key = { _, item -> item.itemKey },
                contentType = { _, item ->
                    when (item) {
                        is SectionItem.ServerRow -> "server-row"
                        is SectionItem.Header -> "group-header"
                        else -> "section-chrome"
                    }
                },
            ) { _, item ->
                when (item) {
                    is SectionItem.Hero -> Box(Modifier.padding(bottom = dimens.listGap)) {
                        XrayHeroCard(
                            hero = hero, mainViewModel = mainViewModel, tier = tier, dark = dark,
                            onCheckIp = onCheckIp, onDetails = onDetails,
                        )
                    }
                    is SectionItem.HideEverything -> HideEverythingRow()
                    is SectionItem.Header -> Box(
                        // The inter-card gap sits ABOVE each card: it then travels with
                        // the following card during a close instead of popping in below
                        // the header on the frame the rows are finally removed.
                        Modifier.padding(top = if (item.topGap) GroupCardGap else 0.dp),
                    ) { HeaderFor(item, container = true) }
                    is SectionItem.ServerRow -> {
                        val rowModifier = revealFor(item.group.id, item.indexInGroup)
                            .then(recordRowHeight(item.group.id, item.server.guid))
                        val moveModifier = if (reordering) Modifier.animateItem(
                            fadeInSpec = null, placementSpec = rowMoveSpec, fadeOutSpec = null,
                        ) else Modifier
                        if (canReorder && reorderState != null) {
                            ReorderableItem(
                                reorderState,
                                key = item.itemKey,
                                modifier = rowModifier,
                                enabled = !AutoGroupManager.isAutoManaged(item.server.profile),
                                animateItemModifier = moveModifier,
                            ) { dragging ->
                                ReorderableListItem(scope = this, isDragging = dragging) {
                                    // Below the curtain edge: compose nothing, so the
                                    // row cannot paint outside the card at all.
                                    if (!curtainHidden(item.group.id, item.indexInGroup)) {
                                        ServerRowFor(item, compactCell = compactRows, unified = true)
                                    }
                                }
                            }
                        } else {
                            Column(moveModifier.then(rowModifier)) {
                                if (!curtainHidden(item.group.id, item.indexInGroup)) {
                                    ServerRowFor(item, compactCell = compactRows, unified = true)
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (twoPane) {
        val heroPaneScroll = rememberScrollState()
        val layoutDirection = LocalLayoutDirection.current
        Column(modifier = modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(dimens.listGap),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.43f)
                        .widthIn(max = 360.dp)
                        .fillMaxHeight()
                        .then(if (layoutMode == XrayLayoutMode.Compact) Modifier else Modifier.verticalScroll(heroPaneScroll))
                        .padding(
                            start = contentPadding.calculateStartPadding(layoutDirection),
                            end = contentPadding.calculateEndPadding(layoutDirection),
                            top = contentPadding.calculateTopPadding(),
                            bottom = contentPadding.calculateBottomPadding(),
                        ),
                ) {
                    XrayHeroCard(
                        hero = hero, mainViewModel = mainViewModel, tier = tier, dark = dark,
                        onCheckIp = onCheckIp, onDetails = onDetails,
                    )
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    HideEverythingRow()
                    SectionedList(
                        Modifier.weight(1f).fillMaxWidth(),
                        includeHero = false,
                        compactRows = false,
                    )
                }
            }
        }
    } else if (doubleColumnDisplay) {
        val reorderState = if (canReorder) {
            rememberReorderableLazyGridState(gridState) { from, to -> onMove(from.index, to.index) }
        } else {
            null
        }
        Column(modifier = modifier.fillMaxSize()) {
            FixedHero()
            HideEverythingRow()
            SheetScrollFadeBox(
                gridState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                fadeColor = glassPalette(dark).background,
                bottomInset = contentPadding.calculateBottomPadding(),
                alwaysShowBottomFade = true,
            ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = gridState,
                modifier = Modifier.fillMaxSize().verticalScrollbar(gridState).springOverscroll(
                    canScrollBackward = { gridState.canScrollBackward },
                    canScrollForward = { gridState.canScrollForward },
                ),
                overscrollEffect = null,
                contentPadding = listOnlyContentPadding(),
                horizontalArrangement = Arrangement.spacedBy(dimens.listGap),
                // The gap lives inside each item, so it shrinks together with a closing group.
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                gridItemsIndexed(
                    items = flatItems,
                    key = { _, item -> item.itemKey },
                    span = { _, item ->
                        when (item) {
                            is SectionItem.ServerRow ->
                                if (AutoGroupManager.isAutoManaged(item.server.profile)) {
                                    GridItemSpan(maxLineSpan)
                                } else {
                                    GridItemSpan(1)
                                }
                            else -> GridItemSpan(maxLineSpan)
                        }
                    },
                    contentType = { _, item ->
                        when (item) {
                            is SectionItem.ServerRow -> "server-row"
                            is SectionItem.Header -> "group-header"
                            else -> "section-chrome"
                        }
                    },
                ) { _, item ->
                    when (item) {
                        is SectionItem.Hero -> Box {
                            XrayHeroCard(
                                hero = hero, mainViewModel = mainViewModel, tier = tier, dark = dark,
                                onCheckIp = onCheckIp, onDetails = onDetails,
                            )
                        }
                        is SectionItem.HideEverything -> HideEverythingRow()
                        is SectionItem.Header -> Box(Modifier.padding(bottom = dimens.listGap)) {
                            HeaderFor(item, container = false)
                        }
                        is SectionItem.ServerRow -> {
                            val auto = AutoGroupManager.isAutoManaged(item.server.profile)
                            val compact = !auto && !isLandscape
                            val rowModifier = revealFor(item.group.id, item.indexInGroup)
                                .then(recordRowHeight(item.group.id, item.server.guid))
                            val moveModifier = if (reordering) Modifier.animateItem(
                                fadeInSpec = null, placementSpec = rowMoveSpec, fadeOutSpec = null,
                            ) else Modifier
                            if (canReorder && reorderState != null) {
                                ReorderableItem(
                                    reorderState,
                                    key = item.itemKey,
                                    modifier = rowModifier,
                                    enabled = !auto,
                                    animateItemModifier = moveModifier,
                                ) { dragging ->
                                    ReorderableGridItem(scope = this, isDragging = dragging) {
                                        if (!curtainHidden(item.group.id, item.indexInGroup)) {
                                            Box(Modifier.padding(bottom = dimens.listGap)) {
                                                ServerRowFor(item, compactCell = compact, unified = false)
                                            }
                                        }
                                    }
                                }
                            } else {
                                Box(moveModifier.then(rowModifier)) {
                                    if (!curtainHidden(item.group.id, item.indexInGroup)) {
                                        Box(Modifier.padding(bottom = dimens.listGap)) {
                                            ServerRowFor(item, compactCell = compact, unified = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    } else if (heroFixed) {
        Column(modifier = modifier.fillMaxSize()) {
            FixedHero()
            HideEverythingRow()
            SectionedList(Modifier.weight(1f).fillMaxWidth(), includeHero = false, compactRows = false)
        }
    } else {
        Column(modifier = modifier.fillMaxSize()) {
            SectionedList(Modifier.weight(1f).fillMaxWidth(), includeHero = true, compactRows = false)
        }
    }
}

private const val GROUP_ANIM_MS = 280
private const val ROW_MOVE_WINDOW_MS = 450

private val rowMoveSpec = spring(
    stiffness = Spring.StiffnessMediumLow,
    visibilityThreshold = IntOffset.VisibilityThreshold,
)

/**
 * One running open / close. A new instance per tap restarts the effect that drives it.
 * [rowHeights] is a fixed snapshot taken at tap time, so the curtain edge is a pure
 * function of progress: rows above the edge are full height, the row on the edge is
 * clipped, rows below take no space, and the following card moves in the same frame.
 */
private class GroupAnim(
    val groupId: String,
    val opening: Boolean,
    val progress: Animatable<Float, AnimationVector1D>,
    curtainPx: Int,
    private val columns: Int,
    private val autoCount: Int,
    rowHeights: IntArray,
) {
    /** Visual line of a row: Auto rows span the whole width, the rest share lines in a grid. */
    private fun lineOf(index: Int): Int =
        if (index < autoCount) index else autoCount + (index - autoCount) / columns

    /** Natural height of each visual line (a grid line is as tall as its tallest row). */
    private val lineHeights: IntArray = run {
        val lines = if (rowHeights.isEmpty()) 0 else lineOf(rowHeights.lastIndex) + 1
        IntArray(lines).also { heights ->
            rowHeights.forEachIndexed { index, height ->
                val line = lineOf(index)
                if (height > heights[line]) heights[line] = height
            }
        }
    }

    /** Height of all lines above each line. */
    private val aboveLine: IntArray = IntArray(lineHeights.size).also { above ->
        var sum = 0
        for (i in lineHeights.indices) {
            above[i] = sum
            sum += lineHeights[i]
        }
    }

    // A short group stops at its own height, so there is no dead time; a tall one only
    // travels to the bottom of the list, everything below stays clipped away.
    private val travel: Int = minOf(aboveLine.lastOrNull()?.plus(lineHeights.last()) ?: 0, curtainPx)

    /** Natural height of the visual line the row at [index] sits on. */
    fun lineHeightFor(index: Int): Int = lineHeights.getOrElse(lineOf(index)) { 0 }

    /** Distance the curtain edge has travelled below the header. */
    fun edgePx(progress: Float): Float = travel * progress.coerceIn(0f, 1f)

    /** Animated layout height of the row at [index] for curtain [progress] in 0..1. */
    fun heightFor(index: Int, progress: Float): Int {
        val line = lineOf(index)
        if (line !in lineHeights.indices) return 0
        val edge = travel * progress.coerceIn(0f, 1f)
        return (edge - aboveLine[line]).roundToInt().coerceIn(0, lineHeights[line])
    }
}

private const val EXPIRY_WARNING_DAYS = 3

/** Whole calendar days from [from] to [to] in the device time zone (minSdk 24 safe). */
private fun calendarDaysBetween(from: Long, to: Long): Int {
    fun startOfDay(millis: Long) = Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    // Rounding absorbs 23 h / 25 h DST days.
    return ((startOfDay(to) - startOfDay(from)) / 86_400_000.0).roundToInt()
}

/** Host part of a subscription URL for the header line ("panel.example.com"). */
private fun subscriptionDomain(url: String?): String? {
    val raw = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val host = raw.substringAfter("://", raw)
        .substringBefore('/').substringBefore('?').substringBefore('#')
        .substringAfter('@').substringBefore(':')
    return host.takeIf { it.isNotBlank() }
}

/** "12.4 GB" / "512 MB" for the usage line. */
private fun formatUsageBytes(bytes: Long): String {
    if (bytes < 0L) return "—"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    val tb = gb * 1024.0
    return when {
        bytes < mb.toLong() -> String.format(Locale.US, "%.0f KB", bytes / kb)
        bytes < gb.toLong() -> String.format(Locale.US, "%.0f MB", bytes / mb)
        bytes < tb.toLong() -> String.format(Locale.US, "%.1f GB", bytes / gb)
        else -> String.format(Locale.US, "%.1f TB", bytes / tb)
    }
}

/**
 * Happ-style subscription group card header: name, then "domain • expiry" (or
 * last-update / server-count fallback), then usage text + progress bar when the
 * provider sent subscription-userinfo. Only the three-dot menu and the expand
 * chevron sit at the end; update / ping live inside that menu. Tapping the
 * header toggles the group; the header is not sticky. Flat palette card in this
 * app's tokens: it sits inside the screen's liquid-glass source, so it must not
 * sample glass itself.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun XraySubscriptionGroupHeader(
    groupName: String,
    serverCount: Int,
    lastUpdatedMillis: Long,
    subscriptionInfo: SubscriptionInfoUi?,
    subscriptionUrl: String?,
    expanded: Boolean,
    toggleEnabled: Boolean,
    containerTopOnly: Boolean,
    bottomCorner: Dp,
    dark: Boolean,
    onToggleExpanded: () -> Unit,
    onGroupMenu: () -> Unit,
) {
    val pal = glassPalette(dark)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shape = RoundedCornerShape(
        topStart = GroupCardCorner,
        topEnd = GroupCardCorner,
        bottomStart = bottomCorner,
        bottomEnd = bottomCorner,
    )
    // Collapsed: chevron points toward the content (> in LTR, < in RTL); expanded: down.
    val chevronRotation by animateFloatAsState(
        targetValue = when {
            expanded -> 90f
            isRtl -> 180f
            else -> 0f
        },
        animationSpec = tween(200),
        label = "groupChevron",
    )
    val domain = remember(subscriptionUrl, subscriptionInfo?.url) {
        subscriptionDomain(subscriptionUrl ?: subscriptionInfo?.url)
    }
    val expireMillis = subscriptionInfo?.expireEpochSeconds?.takeIf { it > 0L }?.times(1000L)
    // Re-read the clock when the window regains focus, so "today" / "expired" stay true.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val now = remember(windowFocused, expireMillis) { System.currentTimeMillis() }
    val serverCountText = if (serverCount == 1) {
        stringResource(R.string.xray_server_count_one, serverCount.toString())
    } else {
        stringResource(R.string.xray_server_count_other, serverCount.toString())
    }
    val subtitle = remember(domain, lastUpdatedMillis, serverCountText) {
        val updated = lastUpdatedMillis.takeIf { it > 0L }?.let {
            SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(Date(it))
        }
        listOfNotNull(domain, updated).joinToString(" • ").ifEmpty { serverCountText }
    }
    val warnColor = if (dark) pal.amber else Color(0xFF8A5A00)
    var expiryText: String? = null
    var expiryColor = pal.muted
    if (expireMillis != null) {
        val date = SimpleDateFormat("dd.MM.yyyy", Locale.US).format(Date(expireMillis))
        val days = calendarDaysBetween(now, expireMillis)
        when {
            expireMillis <= now -> {
                expiryText = stringResource(R.string.xray_expired_on, date)
                expiryColor = pal.danger
            }
            days == 0 -> {
                expiryText = stringResource(R.string.xray_expires_today)
                expiryColor = warnColor
            }
            days <= EXPIRY_WARNING_DAYS -> {
                expiryText = if (days == 1) {
                    stringResource(R.string.xray_days_left_one)
                } else {
                    stringResource(R.string.xray_days_left_other, days.toString())
                }
                expiryColor = warnColor
            }
            else -> expiryText = stringResource(R.string.xray_expires, date)
        }
    }
    // Usage: used = upload + download (missing sides count as 0), total may be
    // unlimited (<= 0) in which case only the used text shows, no bar fraction.
    val usedBytes = subscriptionInfo?.let {
        val up = it.uploadBytes.coerceAtLeast(0L)
        val down = it.downloadBytes.coerceAtLeast(0L)
        if (it.uploadBytes < 0L && it.downloadBytes < 0L) null else up + down
    }
    val totalBytes = subscriptionInfo?.totalBytes?.takeIf { it > 0L }
    val usageFraction = if (usedBytes != null && totalBytes != null) {
        (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }
    val exhausted = usageFraction != null && usageFraction >= 1f
    val usageColor = when {
        usageFraction == null -> pal.navSelected
        usageFraction >= 0.9f -> pal.danger
        usageFraction >= 0.65f -> warnColor
        else -> pal.navSelected
    }
    val animatedFraction by animateFloatAsState(
        // Any real usage stays visible as at least a small dot.
        targetValue = usageFraction?.let { if (it > 0f) it.coerceAtLeast(0.02f) else 0f } ?: 0f,
        animationSpec = if (rememberReducedMotion()) snap() else tween(450),
        label = "groupUsage",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    // Stack usage and expiry when large text would squeeze them on one line.
    val stacked = LocalDensity.current.fontScale > 1.3f
    val cardColor = if (dark) Color(0xFF1D2142) else Color(0xFFE9EBFF)
    val edgeColor = if (dark) Color(0xFF8B93FF) else Color(0xFF4B55C9)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardColor)
            .border(1.dp, edgeColor.copy(alpha = 0.28f), shape),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    when {
                        pressed -> pal.pressOverlay
                        hovered -> pal.hoverOverlay
                        else -> Color.Transparent
                    }
                )
                .border(2.dp, if (focused) pal.focusRing else Color.Transparent, shape)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = toggleEnabled,
                    role = Role.Button,
                    onClickLabel = when {
                        !toggleEnabled -> stringResource(R.string.xray_expanded_while_searching)
                        expanded -> stringResource(R.string.xray_collapse_servers)
                        else -> stringResource(R.string.xray_expand_servers)
                    },
                    onLongClickLabel = stringResource(R.string.xray_subscription_options),
                    onLongClick = onGroupMenu,
                    onClick = onToggleExpanded,
                )
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 4.dp)) {
                    Text(
                        text = groupName,
                        color = pal.ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        color = pal.muted,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onGroupMenu, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Filled.MoreHoriz,
                        contentDescription = stringResource(R.string.xray_subscription_options),
                        tint = pal.muted,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(
                    onClick = onToggleExpanded,
                    enabled = toggleEnabled,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(
                            if (expanded) R.string.xray_collapse_servers
                            else R.string.xray_expand_servers
                        ),
                        tint = if (toggleEnabled) pal.muted else pal.disabledMuted,
                        modifier = Modifier
                            .size(30.dp)
                            .background(edgeColor.copy(alpha = 0.18f), RoundedCornerShape(15.dp))
                            .padding(4.dp)
                            .rotate(chevronRotation),
                    )
                }
            }
            if (usedBytes != null || expiryText != null) {
                Column(Modifier.fillMaxWidth().padding(end = 12.dp, top = 8.dp)) {
                    val usage: @Composable () -> Unit = {
                        if (usedBytes != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (totalBytes != null) {
                                        "${formatUsageBytes(usedBytes)} / ${formatUsageBytes(totalBytes)}"
                                    } else {
                                        stringResource(R.string.xray_usage_used, formatUsageBytes(usedBytes))
                                    },
                                    // Keep "used / total" in order under RTL.
                                    style = if (totalBytes != null) {
                                        LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                                    } else LocalTextStyle.current,
                                    color = pal.muted,
                                    fontSize = 12.sp,
                                )
                                if (usageFraction != null) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = when {
                                            exhausted -> stringResource(R.string.xray_quota_used_up)
                                            usageFraction > 0f && usageFraction < 0.01f -> "<1%"
                                            else -> "${(usageFraction * 100).toInt()}%"
                                        },
                                        color = usageColor,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                    val expiryLabel: @Composable () -> Unit = {
                        expiryText?.let { text ->
                            Row(
                                Modifier
                                    .background(expiryColor.copy(alpha = 0.14f), RoundedCornerShape(50))
                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Icon, so the warning does not rely on color alone.
                                if (expiryColor != pal.muted) {
                                    Icon(
                                        imageVector = Icons.Filled.Warning,
                                        contentDescription = null,
                                        tint = expiryColor,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(text = text, color = expiryColor, fontSize = 12.sp)
                            }
                        }
                    }
                    if (stacked) {
                        usage()
                        expiryLabel()
                    } else {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f)) { usage() }
                            expiryLabel()
                        }
                    }
                    if (usageFraction != null) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(pal.ink.copy(alpha = 0.10f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(animatedFraction)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(usageColor),
                            )
                        }
                    }
                }
            }
        }
        // Hairline between the header and its first row (one container).
        if (containerTopOnly) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp)
                    .height(1.dp)
                    .background(pal.hairline),
            )
        }
    }
}
