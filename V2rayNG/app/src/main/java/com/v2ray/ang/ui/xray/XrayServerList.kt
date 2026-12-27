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
import com.v2ray.ang.handler.AngConfigManager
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
    /** Reports (groupId, heroOffScreen) so the screen can show the floating mini connect bar. */
    onHeroOffScreen: (String, Boolean) -> Unit = { _, _ -> },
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
    fun ServerRowFor(
        serverCache: ServersCache,
        compactCell: Boolean,
        unifiedIndex: Int = -1,
        // Compact styling and swipe are separate concerns: two-pane landscape rows
        // are compact but must still swipe; portrait grid cells stay swipe-less.
        swipeEnabled: Boolean = !compactCell,
    ) {
        val profile = serverCache.profile
        val subRemarks = remember(groupId, profile.subscriptionId) {
            if (groupId.isEmpty()) {
                MmkvManager.decodeSubscription(profile.subscriptionId)?.remarks?.firstOrNull()?.toString() ?: ""
            } else ""
        }
        // Subtitle under the name is the protocol (e.g. "VLESS / TCP / Reality",
        // "Shadowsocks"), not the address. One exception, kept on purpose:
        // subscription info rows are dummy loopback entries (127.0.0.1:1), not real
        // configs, so they keep their description / masked address ("127.0.*** : 1")
        // instead of a misleading protocol. Only a config with no real protocol
        // falls back to a neutral label.
        val subtitle = remember(profile, persian) {
            val isSubscriptionInfoRow = profile.server == "127.0.0.1" && profile.serverPort == "1"
            if (isSubscriptionInfoRow) {
                profile.description?.takeIf { it.isNotBlank() }
                    ?: AngConfigManager.generateDescription(profile)
            } else {
                val protocol = getProtocolDescription(profile)
                if (protocol.isBlank() || protocol == "Custom") {
                    if (persian) "سفارشی" else "Custom"
                } else protocol
            }
        }
        val isAuto = remember(profile) { AutoGroupManager.isAutoManaged(profile) }
        XrayServerRow(
            remarks = profile.remarks,
            subtitle = subtitle,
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
            swipeEnabled = swipeEnabled,
            narrow = layoutMode == XrayLayoutMode.Compact && !twoPane && windowWidthDp < dimens.heroNarrowWindowWidth,
            hideFlag = windowWidthDp < dimens.heroVeryNarrowWindowWidth,
            swipeKey = serverCache.guid,
            openSwipeKey = openSwipeGuid,
            onSwipeOpen = { openSwipeGuid = serverCache.guid },
            autoTitle = if (persian) "خودکار" else "Auto",
            autoSubtitle = if (persian) "به‌صورت خودکار بهترین اتصال موجود را انتخاب می‌کند"
            else "Automatically selects the best available connection",
            // Single-column lists are one unified surface; grid cells stay cards.
            unified = unifiedIndex >= 0,
            isFirstInList = unifiedIndex == 0,
            isLastInList = unifiedIndex >= 0 && unifiedIndex == servers.lastIndex,
            nextIsSelected = unifiedIndex >= 0 &&
                servers.getOrNull(unifiedIndex + 1)?.guid == selectedGuid,
            nextIsSwiping = unifiedIndex >= 0 &&
                servers.getOrNull(unifiedIndex + 1)?.guid == openSwipeGuid,
        )
    }

    val headerItems = xrayHeaderItemCount(layoutMode, windowWidthDp.value)
    var previousPresentation by remember(groupId) {
        mutableStateOf(if (twoPane) "twoPane" else if (doubleColumnDisplay) "grid" else "list")
    }
    val onMove: (Int, Int) -> Unit = { from, to ->
        // Header items occupy the first indices; never move into or out of them.
        // Auto is pinned at servers[0] and is not a drop target: dragging a
        // config over it used to move the config to position 0, then
        // moveServer re-sorted Auto back to the top and the dragged row
        // visibly jumped down before the finger lifted. Clamp the target to
        // just below Auto and ignore moves of Auto itself, so the drag
        // simply stops at Auto with stable offsets.
        val autoPinned = servers.firstOrNull()?.let { AutoGroupManager.isAutoManaged(it.profile) } == true
        val minServerIndex = if (autoPinned) 1 else 0
        val fromServer = from - headerItems
        val toServer = (to - headerItems).coerceAtLeast(minServerIndex)
        if (fromServer >= minServerIndex && toServer != fromServer) {
            mainViewModel.moveServer(groupId, fromServer, toServer)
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
        // Two-pane keeps the hero pinned beside the list: the mini bar is never needed here.
        LaunchedEffect(groupId) { onHeroOffScreen(groupId, false) }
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
                // Unified list: rows touch each other inside one container surface.
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                item(key = KEY_SERVERS_HEADER) {
                    Box(Modifier.padding(bottom = dimens.listGap)) { XrayServersHeader(servedTitle, serverCount, dark) }
                }
                itemsIndexed(items = servers, key = { _, s -> s.guid }, contentType = { _, _ -> "server-row" }) { index, serverCache ->
                    if (canReorder && reorderState != null) {
                        ReorderableItem(reorderState, key = serverCache.guid, enabled = !AutoGroupManager.isAutoManaged(serverCache.profile)) { dragging ->
                            ReorderableListItem(scope = this, isDragging = dragging) {
                                ServerRowFor(serverCache, compactCell = true, unifiedIndex = index, swipeEnabled = true)
                            }
                        }
                    } else Column { ServerRowFor(serverCache, compactCell = true, unifiedIndex = index) }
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
        // Mini connect bar: report once the hero's connect button has scrolled off the top
        // (less than ~76dp of the hero remains), not only when the whole card is gone.
        val gridDensity = LocalDensity.current
        // Floating buttons only once the hero is FULLY gone (they used to
        // appear while a strip of hero was still visible, reading as a
        // glitch/overlap); hide again after 24dp of hero returns.
        var gridHeroOff by remember(groupId) { mutableStateOf(false) }
        LaunchedEffect(gridState, gridDensity) {
            snapshotFlow {
                val heroItem = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == KEY_HERO }
                if (heroItem == null) null else heroItem.offset.y + heroItem.size.height
            }.collect { remaining ->
                gridHeroOff = when {
                    remaining == null -> gridState.firstVisibleItemIndex > 0
                    remaining <= 0 -> true
                    remaining > with(gridDensity) { 24.dp.roundToPx() } -> false
                    else -> gridHeroOff
                }
            }
        }
        LaunchedEffect(groupId, gridHeroOff) { onHeroOffScreen(groupId, gridHeroOff) }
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
                    ReorderableItem(reorderState, key = serverCache.guid, enabled = !AutoGroupManager.isAutoManaged(serverCache.profile)) { dragging ->
                        ReorderableGridItem(scope = this, isDragging = dragging) { ServerRowFor(serverCache, compact) }
                    }
                } else Box { ServerRowFor(serverCache, compact) }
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
        // Mini connect bar: report once the hero's connect button has scrolled off the top
        // (less than ~76dp of the hero remains), not only when the whole card is gone.
        val listDensity = LocalDensity.current
        var listHeroOff by remember(groupId) { mutableStateOf(false) }
        LaunchedEffect(listState, listDensity) {
            snapshotFlow {
                val heroItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == KEY_HERO }
                if (heroItem == null) null else heroItem.offset + heroItem.size
            }.collect { remaining ->
                listHeroOff = when {
                    remaining == null -> listState.firstVisibleItemIndex > 0
                    remaining <= 0 -> true
                    remaining > with(listDensity) { 24.dp.roundToPx() } -> false
                    else -> listHeroOff
                }
            }
        }
        LaunchedEffect(groupId, listHeroOff) { onHeroOffScreen(groupId, listHeroOff) }
        // NOTE: no Modifier.animateItem() on rows anywhere in this file.
        // Its placement animation slid rows over each other (hero overlapping
        // the Servers list) whenever an item above changed height or the
        // list re-emitted during scroll / scroll-to-top. No-jump beats fancy.
        LazyColumn(
            state = listState,
            modifier = modifier.fillMaxSize().verticalScrollbar(listState),
            contentPadding = contentPadding,
            // Unified list: rows touch each other inside one container surface;
            // hero/header keep their spacing via bottom padding below.
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item(key = KEY_HERO) {
                Box(Modifier.padding(bottom = dimens.listGap)) {
                    XrayHeroCard(
                        hero = hero, mainViewModel = mainViewModel, tier = tier, dark = dark,
                        onCheckIp = onCheckIp, onDetails = onDetails,
                    )
                }
            }
            item(key = KEY_SERVERS_HEADER) {
                Box(Modifier.padding(bottom = dimens.listGap)) { XrayServersHeader(servedTitle, serverCount, dark) }
            }
            itemsIndexed(items = servers, key = { _, s -> s.guid }, contentType = { _, _ -> "server-row" }) { index, serverCache ->
                if (canReorder && reorderState != null) {
                    ReorderableItem(reorderState, key = serverCache.guid, enabled = !AutoGroupManager.isAutoManaged(serverCache.profile)) { dragging ->
                        ReorderableListItem(scope = this, isDragging = dragging) { ServerRowFor(serverCache, false, unifiedIndex = index) }
                    }
                } else Column { ServerRowFor(serverCache, false, unifiedIndex = index) }
            }
        }
    }
}