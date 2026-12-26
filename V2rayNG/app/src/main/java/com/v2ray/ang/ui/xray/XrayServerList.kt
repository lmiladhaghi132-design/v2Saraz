package com.v2ray.ang.ui.xray

import android.content.res.Configuration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.core.auto.runtime.AutoGroupManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.compose.ReorderableGridItem
import com.v2ray.ang.ui.compose.ReorderableListItem
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.ui.main.MainViewModel
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.main.getProtocolDescription
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import sh.calvin.reorderable.rememberReorderableLazyListState

private const val KEY_HERO = "xray-hero"
private const val KEY_SERVERS_HEADER = "xray-servers-header"

/** One pager page: hero connection card, "Servers" header, then the rows. Same data flow as the old GroupPagerPage. */
@Composable
internal fun XrayServerPage(
    groupId: String,
    mainViewModel: MainViewModel,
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
    onSelectServer: (String) -> Unit,
    onShareServer: (String, ProfileItem) -> Unit,
    onInfoServer: (String, ProfileItem, String, Long) -> Unit,
    onRemoveServer: (String) -> Unit,
    onPingServer: (String) -> Unit,
    onPinServer: (String) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val serverFlow = remember(groupId) { mainViewModel.serversForGroup(groupId) }
    val servers by serverFlow.collectAsStateWithLifecycle()
    val canReorder = groupId.isNotEmpty() && searchQuery.isEmpty()
    val serverCount = remember(servers) { servers.count { !AutoGroupManager.isAutoManaged(it.profile) } }
    val persian = isPersianLocale()
    val layoutMode = LocalXrayLayoutMode.current
    val dimens = LocalXrayDimens.current
    val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val twoPane = xrayUsesTwoPane(layoutMode, windowWidthDp.value)

    // Only one row may keep its swipe actions open. Null = none (also set when the list scrolls).
    var openSwipeGuid by rememberSaveable(groupId) { mutableStateOf<String?>(null) }

    @Composable
    fun ServerRowFor(serverCache: ServersCache, compactCell: Boolean) {
        val profile = serverCache.profile
        val subRemarks = remember(groupId, profile.subscriptionId) {
            if (groupId.isEmpty()) {
                MmkvManager.decodeSubscription(profile.subscriptionId)?.remarks?.firstOrNull()?.toString() ?: ""
            } else ""
        }
        val address = remember(profile) {
            if (!profile.server.isNullOrBlank()) "${profile.server} : ${profile.serverPort.orEmpty()}"
            else profile.description.nullIfBlank() ?: getProtocolDescription(profile)
        }
        val isAuto = remember(profile) { AutoGroupManager.isAutoManaged(profile) }
        XrayServerRow(
            remarks = profile.remarks,
            address = address,
            testResult = serverCache.testDelayString,
            testDelayMillis = serverCache.testDelayMillis,
            isSelected = serverCache.guid == selectedGuid,
            isPinned = serverCache.guid in pinnedGuids,
            isTesting = serverCache.guid in testingGuids,
            isAutoGroup = isAuto,
            subscriptionRemarks = subRemarks,
            dark = dark,
            onClick = { onSelectServer(serverCache.guid) },
            onShare = { onShareServer(serverCache.guid, profile) },
            onRemove = { onRemoveServer(serverCache.guid) },
            onInfo = { onInfoServer(serverCache.guid, profile, serverCache.testDelayString, serverCache.testDelayMillis) },
            onPing = { onPingServer(serverCache.guid) },
            onPin = { onPinServer(serverCache.guid) },
            compactCell = compactCell,
            narrow = layoutMode == XrayLayoutMode.Compact && !twoPane && windowWidthDp < dimens.heroNarrowWindowWidth,
            hideFlag = windowWidthDp < dimens.heroVeryNarrowWindowWidth,
            swipeKey = serverCache.guid,
            openSwipeKey = openSwipeGuid,
            onSwipeOpen = { openSwipeGuid = serverCache.guid },
            autoTitle = if (persian) "خودکار" else "Auto",
            autoSubtitle = if (persian) "به‌صورت خودکار بهترین اتصال موجود را انتخاب می‌کند"
            else "Automatically selects the best available connection",
        )
    }

    val headerItems = xrayHeaderItemCount(layoutMode, windowWidthDp.value)
    var previousPresentation by remember(groupId) {
        mutableStateOf(if (twoPane) "twoPane" else if (doubleColumnDisplay) "grid" else "list")
    }
    val onMove: (Int, Int) -> Unit = { from, to ->
        // Header items occupy the first indices; never move into or out of them.
        if (from >= headerItems && to >= headerItems) {
            mainViewModel.moveServer(groupId, from - headerItems, to - headerItems)
        }
    }
    val servedTitle = if (persian) "سرورها" else "Servers"
    val serverRowGap = LocalXrayDimens.current.serverRowGap

    if (twoPane) {
        val listState = remember(groupId) {
            lazyListStates.getOrPut(groupId) {
                val position = lazyListPositions[groupId] ?: (0 to 0)
                LazyListState(position.first, position.second)
            }
        }
        LaunchedEffect(groupId, listState) {
            snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                .distinctUntilChanged()
                .collect { lazyListPositions[groupId] = it }
        }
        LaunchedEffect(previousPresentation, headerItems, servers) {
            when (previousPresentation) {
                "list" -> {
                    val oldIndex = listState.firstVisibleItemIndex
                    if (oldIndex >= 2) listState.scrollToItem(oldIndex - 1, listState.firstVisibleItemScrollOffset)
                    else listState.scrollToItem(0)
                }
                "grid" -> {
                    val key = lazyGridStates[groupId]?.layoutInfo?.visibleItemsInfo
                        ?.firstOrNull { it.key is String && it.key != KEY_HERO && it.key != KEY_SERVERS_HEADER }
                        ?.key as? String
                    val serverIndex = servers.indexOfFirst { it.guid == key }
                    if (serverIndex >= 0) listState.scrollToItem(serverIndex + headerItems)
                    else listState.scrollToItem(0)
                }
            }
            previousPresentation = "twoPane"
        }
        val reorderState = if (canReorder) rememberReorderableLazyListState(listState) { f, t -> onMove(f.index, t.index) } else null
        val layoutDirection = LocalLayoutDirection.current
        LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) openSwipeGuid = null }

        // Compact: the hero card is bounded (scrollable body + pinned connect button), so this pane must NOT
        // scroll as a whole, otherwise the pinned button would move with it and could sit below the fold.
        val heroPaneScroll = rememberScrollState()
        Row(
            modifier = modifier.fillMaxSize(),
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

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxHeight().verticalScrollbar(listState),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(dimens.listGap),
            ) {
                item(key = KEY_SERVERS_HEADER) { XrayServersHeader(servedTitle, serverCount, dark) }
                itemsIndexed(items = servers, key = { _, s -> s.guid }, contentType = { _, _ -> "server-row" }) { _, serverCache ->
                    if (canReorder && reorderState != null) {
                        ReorderableItem(reorderState, key = serverCache.guid) { dragging ->
                            ReorderableListItem(scope = this, isDragging = dragging) {
                                ServerRowFor(serverCache, compactCell = true)
                            }
                        }
                    } else Column(Modifier.animateItem()) { ServerRowFor(serverCache, compactCell = true) }
                }
            }
        }
    } else if (doubleColumnDisplay) {
        val gridState = remember(groupId) {
            lazyGridStates.getOrPut(groupId) {
                val position = lazyGridPositions[groupId] ?: (0 to 0)
                LazyGridState(position.first, position.second)
            }
        }
        LaunchedEffect(groupId, gridState) {
            snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
                .distinctUntilChanged()
                .collect { lazyGridPositions[groupId] = it }
        }
        LaunchedEffect(previousPresentation, servers) {
            if (previousPresentation == "twoPane") {
                val key = lazyListStates[groupId]?.layoutInfo?.visibleItemsInfo
                    ?.firstOrNull { it.key is String && it.key != KEY_SERVERS_HEADER }
                    ?.key as? String
                val serverIndex = servers.indexOfFirst { it.guid == key }
                if (serverIndex >= 0) gridState.scrollToItem(serverIndex + 2)
                else gridState.scrollToItem(0)
            }
            previousPresentation = "grid"
        }
        val reorderState = if (canReorder) rememberReorderableLazyGridState(gridState) { f, t -> onMove(f.index, t.index) } else null
        LaunchedEffect(gridState.isScrollInProgress) { if (gridState.isScrollInProgress) openSwipeGuid = null }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2), state = gridState,
            modifier = modifier.fillMaxSize().verticalScrollbar(gridState),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(dimens.listGap),
            verticalArrangement = Arrangement.spacedBy(dimens.listGap),
        ) {
            item(key = KEY_HERO, span = { GridItemSpan(maxLineSpan) }) {
                XrayHeroCard(
                    hero = hero, mainViewModel = mainViewModel, tier = tier, dark = dark,
                    onCheckIp = onCheckIp, onDetails = onDetails,
                )
            }
            item(key = KEY_SERVERS_HEADER, span = { GridItemSpan(maxLineSpan) }) { XrayServersHeader(servedTitle, serverCount, dark) }
            gridItemsIndexed(
                items = servers, key = { _, s -> s.guid },
                span = { _, s -> if (AutoGroupManager.isAutoManaged(s.profile)) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                contentType = { _, s -> if (AutoGroupManager.isAutoManaged(s.profile)) "auto-row" else "server-row" },
            ) { _, serverCache ->
                val auto = AutoGroupManager.isAutoManaged(serverCache.profile)
                val compact = !auto && !isLandscape
                if (canReorder && reorderState != null) {
                    ReorderableItem(reorderState, key = serverCache.guid) { dragging ->
                        ReorderableGridItem(scope = this, isDragging = dragging) { ServerRowFor(serverCache, compact) }
                    }
                } else Box(Modifier.animateItem()) { ServerRowFor(serverCache, compact) }
            }
        }
    } else {
        val listState = remember(groupId) {
            lazyListStates.getOrPut(groupId) {
                val position = lazyListPositions[groupId] ?: (0 to 0)
                LazyListState(position.first, position.second)
            }
        }
        LaunchedEffect(groupId, listState) {
            snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                .distinctUntilChanged()
                .collect { lazyListPositions[groupId] = it }
        }
        LaunchedEffect(previousPresentation, headerItems, servers) {
            when (previousPresentation) {
                "twoPane" -> {
                    val oldIndex = listState.firstVisibleItemIndex
                    if (oldIndex >= 1) listState.scrollToItem(oldIndex + 1, listState.firstVisibleItemScrollOffset)
                }
                "grid" -> {
                    val key = lazyGridStates[groupId]?.layoutInfo?.visibleItemsInfo
                        ?.firstOrNull { it.key is String && it.key != KEY_HERO && it.key != KEY_SERVERS_HEADER }
                        ?.key as? String
                    val serverIndex = servers.indexOfFirst { it.guid == key }
                    if (serverIndex >= 0) listState.scrollToItem(serverIndex + headerItems)
                    else listState.scrollToItem(0)
                }
            }
            previousPresentation = "list"
        }
        val reorderState = if (canReorder) rememberReorderableLazyListState(listState) { f, t -> onMove(f.index, t.index) } else null
        LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) openSwipeGuid = null }
        LazyColumn(
            state = listState,
            modifier = modifier.fillMaxSize().verticalScrollbar(listState),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(dimens.listGap),
        ) {
            item(key = KEY_HERO) {
                XrayHeroCard(
                    hero = hero, mainViewModel = mainViewModel, tier = tier, dark = dark,
                    onCheckIp = onCheckIp, onDetails = onDetails,
                )
            }
            item(key = KEY_SERVERS_HEADER) { XrayServersHeader(servedTitle, serverCount, dark) }
            itemsIndexed(items = servers, key = { _, s -> s.guid }, contentType = { _, _ -> "server-row" }) { _, serverCache ->
                if (canReorder && reorderState != null) {
                    ReorderableItem(reorderState, key = serverCache.guid) { dragging ->
                        ReorderableListItem(scope = this, isDragging = dragging) { ServerRowFor(serverCache, false) }
                    }
                } else Column(Modifier.animateItem()) { ServerRowFor(serverCache, false) }
            }
        }
    }
}