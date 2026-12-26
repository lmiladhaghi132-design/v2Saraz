package com.v2ray.ang.ui.main

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.QRCodeDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (String) -> Unit,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val groups = uiState.groups
    val isLoading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val isRunning = uiState.isRunning
    val isTesting = uiState.isTesting
    val autoTestRequestId = uiState.autoTestRequestId
    val pingResultRequestId = uiState.pingResultRequestId
    val pingResultText = uiState.pingResultText
    val exitIp = uiState.exitIp
    val isCheckingIp = uiState.isCheckingIp
    val displayText = uiState.statusText
    val selectedGuid = uiState.selectedGuid
    val doubleColumnDisplay = uiState.doubleColumnDisplay
    val pinnedGuids = uiState.pinnedGuids
    val subscriptionInfoByGroup = uiState.subscriptionInfoByGroup
    val testingGuids = uiState.testingGuids
    val confirmRemove = uiState.confirmRemove
    val shareQRCodeBitmap = uiState.shareQRCodeBitmap
    val isDarkTheme = LocalDarkTheme.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // Landscape phones end up short and wide; tablets are wide in either orientation.
    // Either way, extra width past ~600dp is enough to show a second server column, so
    // wide layouts automatically reuse the grid path that today only engages via the
    // user's manual "double column" setting. Their own choice still applies on top of this.
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val windowWidthDp = with(density) { windowInfo.containerSize.width.toDp() }
    val windowHeightDp = with(density) { windowInfo.containerSize.height.toDp() }
    val isWideLayout = windowWidthDp >= 600.dp
    val effectiveDoubleColumnDisplay = doubleColumnDisplay || isWideLayout
    // Short screens (landscape phones) get denser header/pill chrome so the
    // server list keeps a usable amount of visible height.
    val isCompactHeight = windowHeightDp < 500.dp
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showDelAllConfirm by remember { mutableStateOf(false) }
    var showDelDuplicateConfirm by remember { mutableStateOf(false) }
    var showDelInvalidConfirm by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf<String?>(null) }
    var shareTarget by remember {
        mutableStateOf<Triple<String, ProfileItem, Boolean>?>(null)
    }
    var infoTarget by remember {
        mutableStateOf<ConfigInfoData?>(null)
    }
    val infoSheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true
        )
    val removeServer: (String) -> Unit = { guid ->
        if (confirmRemove) {
            showRemoveConfirm = guid
        } else {
            onAction(MainAction.RemoveServer(guid))
        }
    }
    val initialSelectedIndex = remember(groups, uiState.selectedGroupId) {
        groups.indexOfFirst { it.id == uiState.selectedGroupId }
            .takeIf { it >= 0 }
            ?: 0
    }
    val pagerState = rememberPagerState(
        initialPage = initialSelectedIndex,
        pageCount = {
            groups.size.coerceAtLeast(1)
        }
    )
    val lazyListStates = remember {
        mutableStateMapOf<String, LazyListState>()
    }
    val lazyGridStates = remember {
        mutableStateMapOf<String, LazyGridState>()
    }
    var locateInProgress by remember {
        mutableStateOf(false)
    }
    LaunchedEffect(groups) {
        val validGroupIds =
            groups.map { it.id }.toSet()
        lazyListStates.keys.retainAll(validGroupIds)
        lazyGridStates.keys.retainAll(validGroupIds)
    }
    val latestDoubleColumnDisplay =
        rememberUpdatedState(effectiveDoubleColumnDisplay)
    LaunchedEffect(
        groups,
        uiState.selectedGroupId
    ) {
        if (groups.isEmpty()) {
            return@LaunchedEffect
        }
        val selectedIndex =
            groups.indexOfFirst {
                it.id == uiState.selectedGroupId
            }
                .takeIf { it >= 0 }
                ?: 0
        if (
            !pagerState.isScrollInProgress &&
            pagerState.settledPage != selectedIndex
        ) {
            pagerState.scrollToPage(selectedIndex)
        }
    }
    val latestGroups =
        rememberUpdatedState(groups)
    val latestLocateInProgress =
        rememberUpdatedState(locateInProgress)
    LaunchedEffect(pagerState) {
        snapshotFlow {
            pagerState.settledPage
        }
            .distinctUntilChanged()
            .collect { page ->
                val currentGroups =
                    latestGroups.value
                if (
                    !latestLocateInProgress.value &&
                    page in currentGroups.indices
                ) {
                    onAction(
                        MainAction.SelectGroup(
                            currentGroups[page].id
                        )
                    )
                }
            }
    }
    LaunchedEffect(uiState.locateTarget) {
        val target =
            uiState.locateTarget
                ?: return@LaunchedEffect
        if (
            target.groupIndex !in
            0 until pagerState.pageCount
        ) {
            mainViewModel.onAction(
                MainAction.LocateHandled(target)
            )
            return@LaunchedEffect
        }
        locateInProgress = true
        try {
            if (
                pagerState.settledPage !=
                target.groupIndex
            ) {
                pagerState.navigateToPageOptimized(
                    targetPage = target.groupIndex,
                    animateAdjacentPage = false
                )
            }
            onAction(
                MainAction.SelectGroup(
                    target.groupId
                )
            )
            repeat(10) {
                val ready =
                    if (
                        latestDoubleColumnDisplay.value
                    ) {
                        lazyGridStates[target.groupId] != null
                    } else {
                        lazyListStates[target.groupId] != null
                    }
                if (ready) {
                    return@repeat
                }
                delay(16.milliseconds)
            }
            if (
                latestDoubleColumnDisplay.value
            ) {
                lazyGridStates[target.groupId]?.let { gridState ->
                    gridState.scrollToItem(
                        index = target.itemPosition,
                        scrollOffset =
                            -gridState
                                .layoutInfo
                                .viewportSize
                                .height / 3
                    )
                }
            } else {
                lazyListStates[target.groupId]?.let { listState ->
                    listState.scrollToItem(
                        index = target.itemPosition,
                        scrollOffset =
                            -listState
                                .layoutInfo
                                .viewportSize
                                .height / 3
                    )
                }
            }
        } finally {
            delay(32.milliseconds)
            locateInProgress = false
            mainViewModel.onAction(
                MainAction.LocateHandled(target)
            )
        }
    }
    MainDialogs(
        showDelAllConfirm = showDelAllConfirm,
        onDismissDelAll = {
            showDelAllConfirm = false
        },
        onConfirmDelAll = {
            showDelAllConfirm = false
            onAction(MainAction.RemoveAllServers)
        },
        showDelDuplicateConfirm = showDelDuplicateConfirm,
        onDismissDelDuplicate = {
            showDelDuplicateConfirm = false
        },
        onConfirmDelDuplicate = {
            showDelDuplicateConfirm = false
            onAction(MainAction.RemoveDuplicateServers)
        },
        showDelInvalidConfirm = showDelInvalidConfirm,
        onDismissDelInvalid = {
            showDelInvalidConfirm = false
        },
        onConfirmDelInvalid = {
            showDelInvalidConfirm = false
            onAction(MainAction.RemoveInvalidServers)
        },
        showRemoveConfirm = showRemoveConfirm,
        onDismissRemove = {
            showRemoveConfirm = null
        },
        onConfirmRemove = { guid ->
            showRemoveConfirm = null
            onAction(
                MainAction.RemoveServer(guid)
            )
        }
    )
    if (shareTarget != null) {
        val (
            guid,
            profile,
            more
        ) = shareTarget!!
        ShareMethodDialog(
            guid = guid,
            profile = profile,
            more = more,
            onDismiss = {
                shareTarget = null
            },
            onAction = onAction,
            onRemove = removeServer,
        )
    }
    if (shareQRCodeBitmap != null) {
        QRCodeDialog(
            bitmap = shareQRCodeBitmap,
            onDismiss = {
                onAction(
                    MainAction.DismissQRCodeDialog
                )
            }
        )
    }
    if (infoTarget != null) {
        ConfigInfoSheet(
            data = infoTarget!!,
            onDismiss = {
                infoTarget = null
            },
            sheetState = infoSheetState,
            onEdit = {
                val target = infoTarget
                infoTarget = null
                if (target != null) {
                    onAction(
                        MainAction.EditServer(
                            target.guid,
                            target.profile
                        )
                    )
                }
            }
        )
    }
    val hazeState = remember {
        HazeState()
    }
    val backdropState = remember {
        HazeState()
    }
    CompositionLocalProvider(
        LocalBackdropHaze provides backdropState
    ) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            scrimColor =
                Color.Black.copy(
                    alpha =
                        if (isDarkTheme) {
                            0.38f
                        } else {
                            0.16f
                        }
                ),
            drawerContent = {
                MainDrawerContent(
                    onNavigate = { route ->
                        scope.launch {
                            drawerState.close()
                        }
                        onNavigate(route)
                    }
                )
            }
        ) {
            val pageIsLight =
                MaterialTheme
                    .colorScheme
                    .surface
                    .luminance() > 0.5f
            val pageBrush =
                Brush.verticalGradient(
                    if (pageIsLight) {
                        listOf(
                            Color(0xFFF5F7FB),
                            Color(0xFFEBEEF4)
                        )
                    } else {
                        listOf(
                            Color(0xFF15171B),
                            Color(0xFF1B1E24)
                        )
                    }
                )
            Box(
                modifier =
                    Modifier.fillMaxSize()
            ) {
                Scaffold(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(pageBrush),
                    containerColor =
                        Color.Transparent,
                    contentWindowInsets =
                        ScaffoldDefaults.contentWindowInsets,
                    topBar = {
                        MainTopBar(
                            isLoading = isLoading,
                            showSearch = showSearch,
                            searchQuery = searchQuery,
                            onSearchQueryChange = { query: String ->
                                searchQuery = query
                                onAction(
                                    MainAction.Search(query)
                                )
                            },
                            onSearchClose = {
                                searchQuery = ""
                                onAction(
                                    MainAction.Search("")
                                )
                                showSearch = false
                            },
                            onSearchToggle = { show: Boolean ->
                                showSearch = show
                            },
                            onMenuClick = {
                                scope.launch {
                                    drawerState.open()
                                }
                            },
                            onAction = onAction,
                            onDelAllConfig = {
                                showDelAllConfirm = true
                            },
                            onDelDuplicateConfig = {
                                showDelDuplicateConfirm = true
                            },
                            onDelInvalidConfig = {
                                showDelInvalidConfirm = true
                            },
                            compact = isCompactHeight
                        )
                    },
                    floatingActionButton = {},
                ) { innerPadding ->
                    Box(
                        modifier =
                            Modifier.fillMaxSize()
                    ) {
                        LiquidGlassBackdrop(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .hazeSource(
                                        state = backdropState
                                    )
                        )
                        if (groups.isNotEmpty()) {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .hazeSource(
                                            state = hazeState
                                        )
                                        .padding(innerPadding)
                            ) {
                                GroupSelectorBar(
                                    groups = groups,
                                    selectedIndex =
                                        pagerState
                                            .currentPage
                                            .coerceIn(
                                                0,
                                                groups.lastIndex
                                            ),
                                    mainViewModel =
                                        mainViewModel,
                                    onSelectGroup = { targetIndex ->
                                        scope.launch {
                                            pagerState
                                                .navigateToPageOptimized(
                                                    targetPage =
                                                        targetIndex,
                                                    animateAdjacentPage =
                                                        true
                                                )
                                        }
                                    },
                                    onAction = onAction,
                                    onReorderGroups = { ids -> mainViewModel.reorderGroups(ids) },
                                    isTesting = testingGuids.isNotEmpty(),
                                    subscriptionInfoByGroup = subscriptionInfoByGroup,
                                    compact = isCompactHeight
                                )
                                HorizontalPager(
                                    state = pagerState,
                                    modifier =
                                        Modifier.fillMaxSize(),
                                    userScrollEnabled = true,
                                    beyondViewportPageCount = 1,
                                    key = { page ->
                                        groups
                                            .getOrNull(page)
                                            ?.id
                                            ?: "group-page-$page"
                                    }
                                ) { page ->
                                    val group =
                                        groups.getOrNull(page)
                                            ?: return@HorizontalPager
                                    Column(
                                        modifier =
                                            Modifier.fillMaxSize()
                                    ) {
                                        // The quota/expiry bar now lives inside
                                        // the "Select subscription" sheet (one
                                        // row per subscription), so each pager
                                        // page is just the server list.
                                        CompositionLocalProvider(
                                            LocalAutoLive provides uiState.autoStatus.takeIf { isRunning }
                                        ) {
                                        GroupPagerPage(
                                            groupId = group.id,
                                            mainViewModel = mainViewModel,
                                            selectedGuid = selectedGuid,
                                            pinnedGuids = pinnedGuids,
                                            testingGuids = testingGuids,
                                            doubleColumnDisplay =
                                                effectiveDoubleColumnDisplay,
                                            searchQuery = searchQuery,
                                            lazyListStates = lazyListStates,
                                            lazyGridStates = lazyGridStates,
                                            onSelectServer = { guid ->
                                                onAction(
                                                    MainAction.SelectServer(
                                                        guid
                                                    )
                                                )
                                            },
                                            onShareServer = { guid, profile ->
                                                shareTarget =
                                                    Triple(
                                                        guid,
                                                        profile,
                                                        false
                                                    )
                                            },
                                            onInfoServer = {
                                                    guid,
                                                    profile,
                                                    testResult,
                                                    testDelayMillis ->
                                                infoTarget =
                                                    ConfigInfoData(
                                                        guid,
                                                        profile,
                                                        testResult,
                                                        testDelayMillis
                                                    )
                                            },
                                            onRemoveServer =
                                                removeServer,
                                            onPingServer = { guid ->
                                                onAction(
                                                    MainAction.TestSingleServer(
                                                        guid
                                                    )
                                                )
                                            },
                                            onPinServer = { guid ->
                                                onAction(
                                                    MainAction.TogglePinServer(
                                                        guid
                                                    )
                                                )
                                            },
                                            contentPadding =
                                                PaddingValues(
                                                    start = 0.dp,
                                                    top = 2.dp,
                                                    end = 0.dp,
                                                    // Matches the connect pill's actual
                                                    // footprint, which shrinks in compact
                                                    // (short/landscape) layouts -- keeps
                                                    // just enough reserved space to clear
                                                    // it without over-padding the list.
                                                    bottom =
                                                        if (isCompactHeight) {
                                                            120.dp
                                                        } else {
                                                            152.dp
                                                        }
                                                ),
                                            modifier =
                                                Modifier.weight(1f)
                                        )
                                        }
                                    }
                                }
                            }
                        }
                        Box(
                            modifier =
                                Modifier
                                    .align(
                                        Alignment.BottomCenter
                                    )
                                    .padding(innerPadding)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            MainConnectPill(
                                displayText = displayText,
                                isRunning = isRunning,
                                isTesting = isTesting,
                                autoTestRequestId =
                                    autoTestRequestId,
                                pingResultRequestId =
                                    pingResultRequestId,
                                pingResultText = pingResultText,
                                onAction = onAction,
                                hazeState = hazeState,
                                blurEnabled = true,
                                canConnect =
                                    !selectedGuid.isNullOrEmpty(),
                                exitIp = exitIp,
                                isCheckingIp = isCheckingIp,
                                onCheckIp = {
                                    onAction(
                                        MainAction.CheckIpCurrentServer
                                    )
                                },
                                totalDownloadBytes = uiState.totalDownloadBytes,
                                totalUploadBytes = uiState.totalUploadBytes,
                                compact = isCompactHeight
                            )
                            }
                        }
                    }
                }
            }
        }
    }
}