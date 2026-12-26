package com.v2ray.ang.ui.main

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.core.auto.runtime.AutoGroupManager
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.compose.ReorderableGridItem
import com.v2ray.ang.ui.compose.ReorderableListItem
import com.v2ray.ang.ui.compose.colorFabActive
import com.v2ray.ang.ui.compose.colorPingRed
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.compose.verticalScrollbar
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun GroupPagerPage(
    groupId: String,
    mainViewModel: MainViewModel,
    selectedGuid: String?,
    pinnedGuids: Set<String>,
    testingGuids: Set<String>,
    doubleColumnDisplay: Boolean,
    searchQuery: String,
    lazyListStates: MutableMap<String, LazyListState>,
    lazyGridStates: MutableMap<String, LazyGridState>,
    onSelectServer: (String) -> Unit,
    onShareServer: (String, ProfileItem) -> Unit,
    onInfoServer: (String, ProfileItem, String, Long) -> Unit,
    onRemoveServer: (String) -> Unit,
    onPingServer: (String) -> Unit,
    onPinServer: (String) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    val serverFlow = remember(groupId) {
        mainViewModel.serversForGroup(groupId)
    }
    val servers by serverFlow.collectAsStateWithLifecycle()
    val canReorder = groupId.isNotEmpty() && searchQuery.isEmpty()
    ServerListPage(
        servers = servers,
        selectedGuid = selectedGuid,
        pinnedGuids = pinnedGuids,
        testingGuids = testingGuids,
        canReorder = canReorder,
        doubleColumnDisplay = doubleColumnDisplay,
        groupId = groupId,
        subscriptionId = groupId,
        lazyListStates = lazyListStates,
        lazyGridStates = lazyGridStates,
        onSelectServer = onSelectServer,
        onShareServer = onShareServer,
        onInfoServer = onInfoServer,
        onRemoveServer = onRemoveServer,
        onPingServer = onPingServer,
        onPinServer = onPinServer,
        onMoveServer = { fromIndex, toIndex -> mainViewModel.moveServer(groupId, fromIndex, toIndex) },
        contentPadding = contentPadding,
        modifier = modifier
    )
}

@Composable
private fun ServerListPage(
    servers: List<ServersCache>,
    selectedGuid: String?,
    pinnedGuids: Set<String>,
    testingGuids: Set<String>,
    canReorder: Boolean,
    doubleColumnDisplay: Boolean,
    groupId: String,
    subscriptionId: String,
    lazyListStates: MutableMap<String, LazyListState>,
    lazyGridStates: MutableMap<String, LazyGridState>,
    onSelectServer: (String) -> Unit,
    onShareServer: (String, ProfileItem) -> Unit,
    onInfoServer: (String, ProfileItem, String, Long) -> Unit,
    onRemoveServer: (String) -> Unit,
    onPingServer: (String) -> Unit,
    onPinServer: (String) -> Unit,
    onMoveServer: (Int, Int) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier
) {
    if (doubleColumnDisplay) {
        val gridState = remember(groupId) {
            lazyGridStates.getOrPut(groupId) { LazyGridState() }
        }
        val reorderableGridState = if (canReorder) {
            rememberReorderableLazyGridState(gridState) { from, to ->
                onMoveServer(from.index, to.index)
            }
        } else null
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = modifier
                .fillMaxSize()
                .verticalScrollbar(gridState),
            contentPadding = contentPadding
        ) {
            itemsIndexed(
                items = servers,
                key = { _, item -> item.guid },
                // The Auto card always takes a full row of its own in the two-column grid;
                // every other server keeps the normal single-cell span.
                span = { _, item ->
                    if (isAutoGroupProfile(item.profile)) GridItemSpan(maxLineSpan) else GridItemSpan(1)
                },
                contentType = { _, item ->
                    if (isAutoGroupProfile(item.profile)) "auto-row" else "server-row"
                }
            ) { _, serverCache ->
                val content: @Composable () -> Unit = {
                    ServerItemColumn(
                        serverCache = serverCache,
                        selectedGuid = selectedGuid,
                        subscriptionId = subscriptionId,
                        isPinned = serverCache.guid in pinnedGuids,
                        isTesting = serverCache.guid in testingGuids,
                        onSelectServer = onSelectServer,
                        onShareServer = onShareServer,
                        onInfoServer = onInfoServer,
                        onRemoveServer = onRemoveServer,
                        onPingServer = onPingServer
                    )
                }
                if (canReorder && reorderableGridState != null) {
                    ReorderableItem(
                        reorderableGridState,
                        key = serverCache.guid
                    ) { isDragging ->
                        ReorderableGridItem(
                            scope = this,
                            isDragging = isDragging
                        ) { content() }
                    }
                } else {
                    Box(Modifier.animateItem()) { content() }
                }
            }
        }
    } else {
        val listState = remember(groupId) {
            lazyListStates.getOrPut(groupId) { LazyListState() }
        }
        val reorderableState = if (canReorder) {
            rememberReorderableLazyListState(listState) { from, to ->
                onMoveServer(from.index, to.index)
            }
        } else null
        LazyColumn(
            state = listState,
            modifier = modifier
                .fillMaxSize()
                .verticalScrollbar(listState),
            contentPadding = contentPadding
        ) {
            itemsIndexed(
                items = servers,
                key = { _, item -> item.guid },
                contentType = { _, _ -> "server-row" }
            ) { _, serverCache ->
                if (canReorder && reorderableState != null) {
                    ReorderableItem(
                        reorderableState,
                        key = serverCache.guid
                    ) { isDragging ->
                        ReorderableListItem(
                            scope = this,
                            isDragging = isDragging
                        ) {
                            ServerItemRow(
                                serverCache = serverCache,
                                selectedGuid = selectedGuid,
                                subscriptionId = subscriptionId,
                                isPinned = serverCache.guid in pinnedGuids,
                                isTesting = serverCache.guid in testingGuids,
                                onPinServer = onPinServer,
                                onSelectServer = onSelectServer,
                                onShareServer = onShareServer,
                                onInfoServer = onInfoServer,
                                onRemoveServer = onRemoveServer,
                                onPingServer = onPingServer
                            )
                        }
                    }
                } else {
                    Column(Modifier.animateItem()) {
                        ServerItemRow(
                            serverCache = serverCache,
                            selectedGuid = selectedGuid,
                            subscriptionId = subscriptionId,
                            isPinned = serverCache.guid in pinnedGuids,
                            isTesting = serverCache.guid in testingGuids,
                            onPinServer = onPinServer,
                            onSelectServer = onSelectServer,
                            onShareServer = onShareServer,
                            onInfoServer = onInfoServer,
                            onRemoveServer = onRemoveServer,
                            onPingServer = onPingServer
                        )
                    }
                }
            }
        }
    }
}

/** True for the single Auto/SMART policy-group entry that the Auto card represents. */
private fun isAutoGroupProfile(profile: ProfileItem): Boolean =
    AutoGroupManager.isAutoManaged(profile)

@Composable
private fun ServerItemRow(
    serverCache: ServersCache,
    selectedGuid: String?,
    subscriptionId: String,
    isPinned: Boolean,
    isTesting: Boolean,
    onPinServer: (String) -> Unit,
    onSelectServer: (String) -> Unit,
    onShareServer: (String, ProfileItem) -> Unit,
    onInfoServer: (String, ProfileItem, String, Long) -> Unit,
    onRemoveServer: (String) -> Unit,
    onPingServer: (String) -> Unit
) {
    val profile = serverCache.profile
    // decodeSubscription hits MMKV and generateDescription builds strings; doing
    // that on every recomposition of every visible row is what made scrolling
    // stutter. Both only depend on the profile, so cache them per row.
    val subRemarks = remember(subscriptionId, profile.subscriptionId) {
        if (subscriptionId.isEmpty()) {
            MmkvManager.decodeSubscription(profile.subscriptionId)?.remarks?.firstOrNull()
                ?.toString() ?: ""
        } else ""
    }
    val statistics = remember(profile) {
        profile.description.nullIfBlank() ?: AngConfigManager.generateDescription(profile)
    }
    val typeDescription = remember(profile) { getProtocolDescription(profile) }
    val isAutoGroup = remember(profile) {
        AutoGroupManager.isAutoManaged(profile)
    }
    val protoIconRes = remember(profile, isAutoGroup) {
        when {
            isAutoGroup -> R.drawable.ic_lg_auto_awesome_24dp
            profile.configType.isComplexType() -> R.drawable.ic_lg_star_24dp
            else -> R.drawable.ic_lg_language_24dp
        }
    }
    val isComplexProto = remember(profile) { profile.configType.isComplexType() }
    ServerListItem(
        remarks = profile.remarks,
        statistics = statistics,
        typeDescription = typeDescription,
        testResult = serverCache.testDelayString,
        testDelayMillis = serverCache.testDelayMillis,
        isSelected = serverCache.guid == selectedGuid,
        subscriptionRemarks = subRemarks,
        doubleColumnDisplay = false,
        protoIconRes = protoIconRes,
        isComplexProto = isComplexProto,
        isAutoGroup = isAutoGroup,
        onClick = { onSelectServer(serverCache.guid) },
        onShare = { onShareServer(serverCache.guid, profile) },
        onRemove = { onRemoveServer(serverCache.guid) },
        onInfo = { onInfoServer(serverCache.guid, profile, serverCache.testDelayString, serverCache.testDelayMillis) },
        onPing = { onPingServer(serverCache.guid) },
        isPinned = isPinned,
        isTesting = isTesting,
        onPin = { onPinServer(serverCache.guid) }
    )
}

@Composable
private fun ServerItemColumn(
    serverCache: ServersCache,
    selectedGuid: String?,
    subscriptionId: String,
    isPinned: Boolean,
    isTesting: Boolean,
    onSelectServer: (String) -> Unit,
    onShareServer: (String, ProfileItem) -> Unit,
    onInfoServer: (String, ProfileItem, String, Long) -> Unit,
    onRemoveServer: (String) -> Unit,
    onPingServer: (String) -> Unit
) {
    val profile = serverCache.profile
    val subRemarks = remember(subscriptionId, profile.subscriptionId) {
        if (subscriptionId.isEmpty()) {
            MmkvManager.decodeSubscription(profile.subscriptionId)?.remarks?.firstOrNull()?.toString() ?: ""
        } else ""
    }
    val statistics = remember(profile) {
        profile.description.nullIfBlank() ?: AngConfigManager.generateDescription(profile)
    }
    val typeDescription = remember(profile) { getProtocolDescription(profile) }
    val isAutoGroup = remember(profile) {
        AutoGroupManager.isAutoManaged(profile)
    }
    val protoIconRes = remember(profile, isAutoGroup) {
        when {
            isAutoGroup -> R.drawable.ic_lg_auto_awesome_24dp
            profile.configType.isComplexType() -> R.drawable.ic_lg_star_24dp
            else -> R.drawable.ic_lg_language_24dp
        }
    }
    val isComplexProto = remember(profile) { profile.configType.isComplexType() }
    Column {
        ServerListItem(
            remarks = profile.remarks,
            statistics = statistics,
            typeDescription = typeDescription,
            testResult = serverCache.testDelayString,
            testDelayMillis = serverCache.testDelayMillis,
            isSelected = serverCache.guid == selectedGuid,
            subscriptionRemarks = subRemarks,
            doubleColumnDisplay = true,
            protoIconRes = protoIconRes,
            isComplexProto = isComplexProto,
            isAutoGroup = isAutoGroup,
            onClick = { onSelectServer(serverCache.guid) },
            onShare = { onShareServer(serverCache.guid, profile) },
            onRemove = { onRemoveServer(serverCache.guid) },
            onInfo = { onInfoServer(serverCache.guid, profile, serverCache.testDelayString, serverCache.testDelayMillis) },
            onPing = { onPingServer(serverCache.guid) },
            isPinned = isPinned,
            isTesting = isTesting
        )
    }
}

@Composable
fun ServerListItem(
    remarks: String,
    statistics: String,
    typeDescription: String,
    testResult: String,
    testDelayMillis: Long,
    isSelected: Boolean,
    subscriptionRemarks: String,
    doubleColumnDisplay: Boolean,
    protoIconRes: Int,
    isComplexProto: Boolean,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onRemove: () -> Unit,
    onInfo: () -> Unit,
    onPing: () -> Unit,
    modifier: Modifier = Modifier,
    isPinned: Boolean = false,
    isTesting: Boolean = false,
    onPin: () -> Unit = {},
    dragModifier: Modifier = Modifier,
    isAutoGroup: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val isLight = scheme.surface.luminance() > 0.5f
    val persian = isPersianLocale()
    // Auto/SMART group rows use a fixed identity ("Auto" + a plain-language
    // tagline) instead of the group's actual remarks/description — matching
    // the design goal that a casual user never needs to read anything
    // technical about this row. Advanced users who want the real strategy
    // detail can still see it via onInfo, unchanged from any other row.
    val autoGroupTitle = if (persian) "خودکار" else "Auto"
    val autoGroupSubtitle =
        if (persian) "به‌صورت خودکار بهترین اتصال موجود را انتخاب می‌کند"
        else "Automatically selects the best available connection"
    // Live Auto status (provided only while the VPN runs). Read ONLY for the Auto row so that
    // every other row is untouched when the status changes.
    val autoLive = if (isAutoGroup) LocalAutoLive.current else null
    var autoExpanded by remember { mutableStateOf(false) }
    // Landscape two-column cards are wide enough to keep the ping badge;
    // portrait two-column hides it (and the protocol icon) so the remarks /
    // address text gets the full card width.
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val cardShape = RoundedCornerShape(18.dp)
    // Flat "liquid glass concept" card: a plain sheet with a light tint when
    // selected, and solid-color actions revealed by swiping the row left or
    // right. No per-row blur or shadow here — that is what caused the scroll
    // stutter that was fixed earlier in this project.
    val cardBg = when {
        isSelected -> if (isLight) Color(0xFFE1F5EA) else Color(0xFF17301F)
        isLight -> Color.White
        else -> Color(0xFF20242B)
    }
    // Auto/SMART row gets a distinct brand gradient instead of a flat tint,
    // so it reads as a special "magic" row at a glance in both themes. The
    // dark-theme stops are deepened (not just the light-theme colors reused)
    // so the row doesn't glow unnaturally bright against a dark surface.
    val autoGroupGradient = remember(isLight) {
        Brush.linearGradient(
            colors = if (isLight) {
                listOf(Color(0xFF575FFD), Color(0xFF1CB7F1), Color(0xFF52C9B0))
            } else {
                listOf(Color(0xFF3A3FB8), Color(0xFF15789C), Color(0xFF399478))
            }
        )
    }
    val cardBrush = if (isAutoGroup) autoGroupGradient else Brush.linearGradient(listOf(cardBg, cardBg))
    val swipeGreen = Color(0xFF2FB26A)
    val swipePurple = Color(0xFF6B63D6)
    val density = LocalDensity.current
    // offsetX below is a LOGICAL value: positive always means "reveal the
    // Pin/Test/Share group", whichever physical side that group sits on.
    // Modifier.offset auto-mirrors in RTL while raw drag deltas do not, and
    // that double flip is what reversed the swipe in Persian.
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Pin | Test | Share behind a right swipe, matching the concept's row actions.
    val leftActionsWidth = 186.dp
    val rightActionsWidth = if (isAutoGroup) 0.dp else 72.dp // Auto is never deletable
    val leftLimitPx = with(density) { leftActionsWidth.toPx() }
    val rightLimitPx = with(density) { rightActionsWidth.toPx() }
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    // Reads offsetX inside a derived state so only this row recomposes while
    // it is dragged, instead of the whole list.
    val actionsRevealed = remember { derivedStateOf { offsetX.value != 0f } }.value
    fun settleTo(target: Float) {
        scope.launch {
            offsetX.animateTo(target, animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f))
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            // Two-column cards sit side by side, so a slimmer outer margin
            // fills the empty gap between the columns while keeping a small
            // breathing space.
            .padding(
                horizontal = if (doubleColumnDisplay) 8.dp else 14.dp,
                vertical = 5.dp
            )
            .clip(cardShape)
            .then(dragModifier)
    ) {
        // Off-screen culling, list edition: the four action buttons are only
        // built while this row is actually swiped open. At rest, they are pure
        // overdraw multiplied by every visible row, which is what made the
        // list stutter while scrolling.
        if (!doubleColumnDisplay && actionsRevealed) {
            // Swipe actions live behind the sliding content: test + share on
            // the left, delete on the right, matching the concept.
            Row(Modifier.matchParentSize()) {
                Row(Modifier.fillMaxHeight().width(leftActionsWidth)) {
                    SwipeActionButton(
                        label = if (isPinned) "Unpin" else "Pin",
                        iconRes = R.drawable.ic_lg_push_pin_24dp,
                        color = Color(0xFF454854),
                        onClick = { settleTo(0f); onPin() },
                        modifier = Modifier.weight(1f)
                    )
                    SwipeActionButton(
                        label = "Test",
                        iconRes = R.drawable.ic_flash_on_24dp,
                        color = swipeGreen,
                        onClick = { settleTo(0f); onPing() },
                        modifier = Modifier.weight(1f)
                    )
                    SwipeActionButton(
                        label = "Share",
                        iconRes = R.drawable.ic_share_24dp,
                        color = swipePurple,
                        onClick = { settleTo(0f); onShare() },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxHeight().width(rightActionsWidth)) {
                    SwipeActionButton(
                        label = "Delete",
                        iconRes = R.drawable.ic_delete_24dp,
                        color = colorPingRed,
                        onClick = { settleTo(0f); onRemove() },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (!doubleColumnDisplay) {
                        Modifier
                            .absoluteOffset {
                                val physical =
                                    if (isRtl) -offsetX.value else offsetX.value
                                IntOffset(physical.roundToInt(), 0)
                            }
                            .pointerInput(isRtl) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        val v = offsetX.value
                                        val target = when {
                                            v > leftLimitPx * 0.45f -> leftLimitPx
                                            v < -rightLimitPx * 0.45f -> -rightLimitPx
                                            else -> 0f
                                        }
                                        settleTo(target)
                                    },
                                    onDragCancel = { settleTo(0f) }
                                ) { change, dragAmount ->
                                    change.consume()
                                    val logicalDrag = if (isRtl) -dragAmount else dragAmount
                                    val newValue = (offsetX.value + logicalDrag)
                                        .coerceIn(-rightLimitPx, leftLimitPx)
                                    scope.launch { offsetX.snapTo(newValue) }
                                }
                            }
                    } else {
                        Modifier
                    }
                )
                // The card background must come AFTER the offset modifier,
                // otherwise it stays put while only the text slides and the
                // swipe actions behind it are never revealed.
                .background(cardBrush)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) {
                    if (offsetX.value != 0f) {
                        settleTo(0f)
                    } else if (isAutoGroup && isSelected && autoLive != null) {
                        // Already connected through Auto: tapping the card opens/closes its details
                        // instead of re-selecting it.
                        autoExpanded = !autoExpanded
                    } else {
                        onClick()
                    }
                }
                .padding(
                    horizontal = if (doubleColumnDisplay) 10.dp else 14.dp,
                    vertical = 12.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isAutoGroup) {
                // One merged card: tagline when idle, live status when connected through Auto.
                AutoGroupContent(
                    title = autoGroupTitle,
                    subtitle = autoGroupSubtitle,
                    isSelected = isSelected,
                    live = autoLive,
                    expanded = autoExpanded,
                    // The Auto card spans the whole row in two-column mode, so it uses the roomy layout.
                    compact = doubleColumnDisplay && !isLandscape && !isAutoGroup,
                    iconRes = protoIconRes,
                    iconDescription = typeDescription,
                )
            } else {
                // The protocol tile is dropped in two-column mode (portrait and
                // landscape alike) so the text column gets ~50dp more width.
                if (!doubleColumnDisplay) {
                    ProtoIcon(iconRes = protoIconRes, isComplex = isComplexProto, isLight = isLight, contentDescription = typeDescription)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        // Pinned rows already float to the top of the group, but that
                        // is invisible on its own once the list is long. A small
                        // leading marker makes the reason for the ordering obvious.
                        if (isPinned) {
                            Box(
                                Modifier
                                    .padding(end = 6.dp)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isLight) Color(0xFFFDEBD0) else Color(0xFF3A2E1C)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lg_push_pin_24dp),
                                    contentDescription = null,
                                    tint = if (isLight) Color(0xFF8A5A00) else Color(0xFFFFC857),
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                        Text(
                            remarks,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        // Ping badge: always shown in single column and in
                        // landscape two-column; hidden only in portrait
                        // two-column where the card is too narrow.
                        if (!doubleColumnDisplay || isLandscape) {
                            PingBadge(
                                testResult = testResult,
                                testDelayMillis = testDelayMillis,
                                isLight = isLight,
                                isTesting = isTesting
                            )
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        remember(statistics) { prioritizeStatsOrder(statistics) },
                        Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // Only populated when this row is shown outside its own group tab
                    // (e.g. while searching across every subscription at once), so it
                    // tells you at a glance which subscription a mixed-in result is from.
                    if (subscriptionRemarks.isNotEmpty()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            subscriptionRemarks,
                            Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                run {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onInfo),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "\u203A",
                            color = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/** Small 38dp vector tile used for the protocol icon. */
@Composable
private fun ProtoIcon(iconRes: Int, isComplex: Boolean, isLight: Boolean, contentDescription: String? = null) {
    val bg = when {
        isComplex -> colorFabActive
        isLight -> Color(0xFF454854)
        else -> Color(0xFF2E323B)
    }
    Box(
        Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(19.dp)
        )
    }
}

/** One color-coded action button revealed behind a swiped row. */
@Composable
private fun SwipeActionButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
    iconRes: Int,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .fillMaxHeight()
            .background(color)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.height(3.dp))
            Text(
                label,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/** Small pill that color-codes the latency result. */
@Composable
private fun PingBadge(
    testResult: String,
    testDelayMillis: Long,
    isLight: Boolean,
    isTesting: Boolean = false
) {
    // A bulk test clears the previous result up front (see clearAllTestDelayResults).
    // Without this branch, a row being tested would show no badge at all until its
    // result lands — exactly the "did anything happen?" gap this is meant to fix.
    if (isTesting) {
        PingTestingBadge(isLight = isLight)
        return
    }
    // Three distinct states:
    //  - never tested  -> no badge at all
    //  - test failed   -> muted red badge with a cross, so the user knows the
    //                     test actually ran and this server is unreachable
    //  - real latency  -> colored badge with the measured value
    val trimmed = testResult.trim()
    val isFailure = testDelayMillis < 0L || trimmed == "-1ms" || trimmed == "-1 ms"
    if (trimmed.isEmpty() && testDelayMillis == 0L) return
    val label = if (isFailure) "\u2715" else trimmed
    if (label.isEmpty()) return
    val badgeColor = when {
        isFailure -> colorPingRed
        testDelayMillis == 0L -> if (isLight) Color(0xFF9AA3AF) else Color(0xFF7C8593)
        testDelayMillis < 300L -> Color(0xFF1DB954)
        testDelayMillis < 800L -> Color(0xFFF2A73B)
        testDelayMillis < 1500L -> Color(0xFFEF7C2B)
        else -> colorPingRed
    }
    // Plain value instead of animateColorAsState: one animation per visible row
    // for a badge that changes at most once per test is not worth the cost.
    val animatedColor = badgeColor
    val contentAlpha = if (isFailure) 0.7f else 1f
    Box(
        Modifier
            .padding(start = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(animatedColor.copy(alpha = if (isFailure) 0.10f else 0.15f))
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(animatedColor.copy(alpha = contentAlpha))
            )
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = animatedColor.copy(alpha = contentAlpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Neutral pulsing dot shown in place of the result while a bulk real-ping/tcping
 * test is in flight for this row. It's just enough motion to read as "working on it",
 * matching the concept's frosted, low-key visual language rather than a loud spinner.
 *
 * This is only ever composed for rows LazyColumn currently keeps around (visible
 * rows plus its small off-screen buffer). So the infinite animation is torn down
 * the moment a row scrolls out, and recreated if it scrolls back. It's the same
 * "don't animate what's off-screen" budget a game loop enforces manually — here
 * it comes for free from the list itself.
 */
@Composable
private fun PingTestingBadge(isLight: Boolean) {
    val transition = rememberInfiniteTransition(label = "pingTestingPulse")
    val alpha by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pingTestingAlpha"
    )
    val dotColor = if (isLight) Color(0xFF6B7280) else Color(0xFF9AA3AF)
    Box(
        Modifier
            .padding(start = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(dotColor.copy(alpha = 0.12f))
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor.copy(alpha = alpha))
        )
    }
}

/**
 * The row's meta line (e.g. "T:1000.00GB | L:851.23GB | EXP:29D | User:Milad") is generated
 * upstream and is often wider than the row, so it gets ellipsized from the right -- which used
 * to cut off expiry/user info while the least useful field (total quota) stayed visible.
 * Re-orders known "Label:value" segments so the ones people actually glance at (remaining data,
 * expiry) come first and are the last to be truncated; unrecognized segments are left in place
 * and appended after, so unfamiliar formats degrade to the original order instead of breaking.
 */
private val STATS_SEGMENT_PRIORITY = listOf("L", "EXP", "T", "USER")
private fun prioritizeStatsOrder(text: String): String {
    if (!text.contains('|')) return text
    val segments = text.split('|').map { it.trim() }.filter { it.isNotEmpty() }
    if (segments.size < 2) return text
    fun keyOf(segment: String): String? =
        segment.substringBefore(':', missingDelimiterValue = "")
            .trim()
            .uppercase()
            .takeIf { it.isNotEmpty() }
    val known = segments.filter { keyOf(it) in STATS_SEGMENT_PRIORITY }
    val unknown = segments.filter { keyOf(it) !in STATS_SEGMENT_PRIORITY }
    if (known.isEmpty()) return text
    val ordered = known.sortedBy { segment ->
        STATS_SEGMENT_PRIORITY.indexOf(keyOf(segment)).let { if (it < 0) STATS_SEGMENT_PRIORITY.size else it }
    }
    return (ordered + unknown).joinToString(" | ")
}

/** Display name with proper casing, e.g. VMess instead of the enum's VMESS. */
internal fun EConfigType.displayName(): String = when (this) {
    EConfigType.VMESS -> "VMess"
    EConfigType.VLESS -> "VLESS"
    EConfigType.TROJAN -> "Trojan"
    EConfigType.SHADOWSOCKS -> "Shadowsocks"
    EConfigType.SOCKS -> "SOCKS"
    EConfigType.WIREGUARD -> "WireGuard"
    EConfigType.HTTP -> "HTTP"
    EConfigType.CUSTOM -> "Custom"
    EConfigType.POLICYGROUP -> "PolicyGroup"
    EConfigType.PROXYCHAIN -> "ProxyChain"
}

internal fun getProtocolDescription(profile: ProfileItem): String {
    if (profile.configType.isComplexType()) return profile.configType.displayName()
    val parts = mutableListOf(profile.configType.displayName())
    // Transport is always written out, TCP included (it used to be omitted as
    // the default, which made "VLESS / Reality" look like the transport was
    // missing next to the detail sheet's "VLESS / tcp / reality"). Stream
    // protocols with no network set run over TCP, so that is what we show.
    val network = profile.network?.takeIf { it.isNotBlank() }
        ?: if (profile.configType in setOf(EConfigType.VMESS, EConfigType.VLESS, EConfigType.TROJAN)) "tcp" else null
    network?.let { net ->
        parts.add(
            when (net.lowercase()) {
                "tcp" -> "TCP"
                "ws" -> "WS"
                "grpc" -> "gRPC"
                "xhttp", "splithttp" -> "XHTTP"
                "httpupgrade" -> "HTTPUpgrade"
                "kcp" -> "KCP"
                "quic" -> "QUIC"
                else -> net.replaceFirstChar { it.uppercase() }
            }
        )
    }
    profile.security?.let { sec ->
        if (sec.isNotBlank() && !sec.equals("none", ignoreCase = true)) {
            val label = when (sec.lowercase()) {
                "tls" -> "TLS"
                "reality" -> "Reality"
                else -> sec.replaceFirstChar { it.uppercase() }
            }
            if (profile.insecure == true && sec.equals("tls", ignoreCase = true)) {
                parts.add("$label insecure")
            } else {
                parts.add(label)
            }
        }
    }
    return parts.joinToString(" / ")
}

internal suspend fun PagerState.navigateToPageOptimized(
    targetPage: Int,
    animateAdjacentPage: Boolean = true
) {
    if (pageCount <= 0) return
    val target = targetPage.coerceIn(0, pageCount - 1)
    val current = settledPage.coerceIn(0, pageCount - 1)
    if (target == current) return
    if (abs(target - current) == 1 && animateAdjacentPage) {
        animateScrollToPage(target)
    } else {
        scrollToPage(target)
    }
}