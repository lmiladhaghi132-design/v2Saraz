package com.v2ray.ang.ui.xray

import androidx.compose.ui.res.stringResource
import android.content.res.Configuration
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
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
import com.v2ray.ang.ui.glass.rememberReducedMotion
import com.v2ray.ang.ui.main.MainViewModel
import com.v2ray.ang.ui.main.SubscriptionInfoUi
import com.v2ray.ang.ui.main.getProtocolDescription
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.time.Duration.Companion.milliseconds

private const val KEY_HERO = "xray-hero"

/** Key of the single sectioned list/grid state in the screen's state maps (scroll-to-top). */
internal const val SECTIONED_LIST_KEY = "__sectioned__"


/** One flattened item of the sectioned list; headers and rows of a group form one container. */
private sealed interface SectionItem {
    val itemKey: String

    data object Hero : SectionItem {
        override val itemKey: String = KEY_HERO
    }

    data class ServersHeader(val group: GroupMapItem?, val count: Int) : SectionItem {
        override val itemKey: String = "xray-servers-header"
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
 * Previous-UI Xray server page: the hero scrolls with one flat server list
 * for the selected group (picker sheet switches groups; "All" shows every
 * real group's rows). Swipe actions and drag-reorder (clamped inside its
 * own group, Auto pinned at its top) work as before.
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
    val heroFixed = false // Reverted: the hero scrolls with the list again, never fixed.
    val searching = searchQuery.isNotEmpty()

    // Previous UI: one flat list for the selected group only (the picker sheet
    // switches groups). The virtual "All" group shows every real group's rows.
    val shownGroups = remember(groups, selectedGroupId) {
        val real = groups.filter { it.id.isNotEmpty() }
        when {
            selectedGroupId.isEmpty() -> if (real.isNotEmpty()) real else groups
            else -> listOfNotNull(
                groups.firstOrNull { it.id == selectedGroupId } ?: real.firstOrNull() ?: groups.firstOrNull(),
            )
        }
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

    // Only one row may keep its swipe actions open. Null = none (also set when the list scrolls).
    var openSwipeGuid by rememberSaveable { mutableStateOf<String?>(null) }

    val includeHeroInList = !twoPane
    val flatItems: List<SectionItem> = buildList {
        if (includeHeroInList) add(SectionItem.Hero)
        val totalRows = shownGroups.sumOf { serversByGroup[it.id].orEmpty().size }
        if (totalRows > 0) {
            add(SectionItem.ServersHeader(shownGroups.singleOrNull(), totalRows))
        }
        shownGroups.forEach { group ->
            val servers = serversByGroup[group.id].orEmpty()
            if (searching && servers.isEmpty()) return@forEach
            servers.forEachIndexed { index, server ->
                add(SectionItem.ServerRow(group, server, index, isLastInGroup = index == servers.lastIndex))
            }
        }
    }
    val latestFlatItems = rememberUpdatedState(flatItems)

    // Row movement animation (same spring the Current Sub switch used for
    // rows): slide only right after a pure reorder (pin, sort, drag).
    // Scrolling, searching, deleting, subscription switching and hero
    // height changes keep instant placement, so the list never jumps.
    val reducedMotion = rememberReducedMotion()
    val rowOrder = flatItems.mapNotNull { (it as? SectionItem.ServerRow)?.itemKey }
    var settledOrder by remember { mutableStateOf(rowOrder) }
    val reordering = !reducedMotion && rowOrder != settledOrder &&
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

    // Subscription picker: scroll the picked group's first row into view.
    LaunchedEffect(focusGroupRequest) {
        val groupId = focusGroupId ?: return@LaunchedEffect
        if (focusGroupRequest == 0) return@LaunchedEffect
        repeat(20) {
            val index = latestFlatItems.value.indexOfFirst {
                it is SectionItem.ServerRow && it.group.id == groupId
            }
            if (index >= 0) {
                if (doubleColumnDisplay) gridState.scrollToItem(index) else listState.scrollToItem(index)
                return@LaunchedEffect
            }
            delay(16.milliseconds)
        }
    }

    // Locate selected server: scroll its row into view.
    LaunchedEffect(locateTarget) {
        val target = locateTarget ?: return@LaunchedEffect
        try {
            repeat(30) {
                val items = latestFlatItems.value
                val rowIndex = items.indexOfFirst {
                    // Match by guid: positions can shift while a cleared search reloads the rows.
                    it is SectionItem.ServerRow && it.group.id == target.groupId &&
                        it.server.guid == selectedGuid
                }
                val index = rowIndex
                if (index >= 0) {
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
            isFirstInList = item.indexInGroup == 0,
            isLastInList = item.isLastInGroup,
            nextIsSelected = servers.getOrNull(item.indexInGroup + 1)?.guid == selectedGuid,
            nextIsSwiping = servers.getOrNull(item.indexInGroup + 1)?.guid == openSwipeGuid,
            happStyle = false,
        )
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

    // Rows get placement animation only while `reordering` (see above);
    // unconditional animateItem slid rows over each other during scroll.
    @Composable
    fun SectionedList(listModifier: Modifier, includeHero: Boolean, compactRows: Boolean) {
        val reorderState = if (canReorder) {
            rememberReorderableLazyListState(listState) { from, to -> onMove(from.index, to.index) }
        } else {
            null
        }
        Box(listModifier) {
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
                    is SectionItem.ServersHeader -> XrayServersHeader(
                        stringResource(R.string.xray_servers), item.count, dark,
                        onMenu = item.group?.let { group -> { onGroupMenu(group) } },
                    )
                    is SectionItem.ServerRow -> {
                        val moveModifier = if (reordering) Modifier.animateItem(
                            fadeInSpec = null, placementSpec = rowMoveSpec, fadeOutSpec = null,
                        ) else Modifier
                        if (canReorder && reorderState != null) {
                            ReorderableItem(
                                reorderState,
                                key = item.itemKey,
                                modifier = Modifier,
                                enabled = !AutoGroupManager.isAutoManaged(item.server.profile),
                                animateItemModifier = moveModifier,
                            ) { dragging ->
                                ReorderableListItem(scope = this, isDragging = dragging) {
ServerRowFor(item, compactCell = compactRows, unified = true)
                                }
                            }
                        } else {
                            Column(moveModifier) {
ServerRowFor(item, compactCell = compactRows, unified = true)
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
            Box(Modifier.weight(1f).fillMaxWidth()) {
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
                        is SectionItem.ServersHeader -> XrayServersHeader(
                            stringResource(R.string.xray_servers), item.count, dark,
                            onMenu = item.group?.let { group -> { onGroupMenu(group) } },
                        )
                        is SectionItem.ServerRow -> {
                            val auto = AutoGroupManager.isAutoManaged(item.server.profile)
                            val compact = !auto && !isLandscape
                            val moveModifier = if (reordering) Modifier.animateItem(
                                fadeInSpec = null, placementSpec = rowMoveSpec, fadeOutSpec = null,
                            ) else Modifier
                            if (canReorder && reorderState != null) {
                                ReorderableItem(
                                    reorderState,
                                    key = item.itemKey,
                                    modifier = Modifier,
                                    enabled = !auto,
                                    animateItemModifier = moveModifier,
                                ) { dragging ->
                                    ReorderableGridItem(scope = this, isDragging = dragging) {
Box(Modifier.padding(bottom = dimens.listGap)) {
                                            ServerRowFor(item, compactCell = compact, unified = false)
                                        }
                                    }
                                }
                            } else {
                                Box(moveModifier) {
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
    } else {
        Column(modifier = modifier.fillMaxSize()) {
            SectionedList(Modifier.weight(1f).fillMaxWidth(), includeHero = true, compactRows = false)
        }
    }
}

private const val ROW_MOVE_WINDOW_MS = 450

/** Spring used for server-row movement on pin/sort/reorder. */
private val rowMoveSpec = spring(
    dampingRatio = 0.82f,
    stiffness = 320f,
    visibilityThreshold = IntOffset.VisibilityThreshold,
)
