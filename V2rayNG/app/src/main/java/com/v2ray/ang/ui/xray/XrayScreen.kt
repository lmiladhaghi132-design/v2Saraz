package com.v2ray.ang.ui.xray


import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.compose.DeleteConfirmDialog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import com.v2ray.ang.ui.glass.SheetBoundedScroll
import com.v2ray.ang.ui.glass.SHEET_MAX_HEIGHT_FRACTION
import com.v2ray.ang.ui.glass.GlassSheet
import com.v2ray.ang.ui.glass.SheetScrollFadeBox
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.compose.ConfirmDialog
import com.v2ray.ang.ui.compose.GlassDialogAction
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetShape
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import android.widget.Toast
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.awg.AwgTabActions
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.QRCodeDialog
import com.v2ray.ang.ui.glass.GlassNavBar
import com.v2ray.ang.ui.glass.GlassNavRail
import com.v2ray.ang.ui.glass.glassNavRailEndInset
import com.v2ray.ang.ui.glass.glassNavRailReservedStart
import com.v2ray.ang.ui.glass.GlassTokens
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.isPrismalGlassSupported
import com.v2ray.ang.ui.glass.liquidGlassSource
import com.v2ray.ang.ui.glass.rememberLiquidGlassState
import com.v2ray.ang.ui.glass.resolveGlassTier
import com.v2ray.ang.ui.main.ConfigInfoData
import com.v2ray.ang.ui.main.ConfigInfoSheet
import com.v2ray.ang.ui.main.GroupSelectorSheet
import com.v2ray.ang.ui.main.ImportMenuContent
import com.v2ray.ang.ui.main.LocalAutoLive
import com.v2ray.ang.ui.main.MainAction
import com.v2ray.ang.ui.main.MainDialogs
import com.v2ray.ang.ui.main.MainViewModel
import com.v2ray.ang.ui.main.ShareMethodDialog
import com.v2ray.ang.ui.settings.EmbeddedSettings
import com.v2ray.ang.ui.settings.SettingsScreen
import com.v2ray.ang.ui.settings.SettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

// Tab switch transition (see AnimatedContent "xrayTabs" in XrayScreen).
private const val TAB_EXIT_MS = 90          // old page fades out
private const val TAB_ENTER_MS = 210        // new page fades in + scales up
private const val TAB_ENTER_SCALE = 0.92f   // start scale of the new page (ends at 1f)

/** Saveable representation of per-group LazyList/LazyGrid scroll coordinates. */
private val ScrollPositionMapSaver: Saver<SnapshotStateMap<String, Pair<Int, Int>>, Any> = mapSaver(
    save = { positions ->
        positions.mapValues { (_, position) -> listOf(position.first, position.second) }
    },
    restore = { restored ->
        mutableStateMapOf<String, Pair<Int, Int>>().apply {
            restored.forEach { (key, value) ->
                val coordinates = value as? List<*>
                val index = coordinates?.getOrNull(0) as? Int
                val offset = coordinates?.getOrNull(1) as? Int
                if (index != null && offset != null) put(key, index to offset)
            }
        }
    },
)

/**
 * Xray tab, rebuilt (Stage 2B): header, hero connection card, subscription group card, server list.
 * Normal layout has no separate Current-Sub filter pill: group switching lives on the group card
 * below the hero (tap its name for the picker); Landscape/Compact keep it in the combined header.
 * Same contract as the old MainScreen (same ViewModel, same MainAction handling by the Activity).
 *
 * Glass: the content box carries [liquidGlassSource]; the header buttons and the nav bar are LATER
 * siblings, never descendants of it.
 * Bottom tabs (Stages 4-5): Xray, AmneziaWG and Menu are in-page tabs switched with AnimatedContent (see [XrayTabState]);
 * Settings still opens its existing activity. The old drawer is no longer used here; its entries live
 * on [XrayMenuPage], and the AmneziaWG list/editor/import functions live on [XrayAwgPage].
 */
@OptIn(ExperimentalMaterial3Api::class)

@Composable
fun XrayScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (String) -> Unit,
    awg: AwgTabActions,
    settingsViewModel: SettingsViewModel,
    onModeHelp: () -> Unit,
    /** Called when the Settings tab is left: the host applies pending setting changes (restart, group refresh). */
    onSettingsLeft: () -> Unit,
    /** Cold start with the AmneziaWG page locked on (see MainActivity): open on that tab. */
    startOnAwg: Boolean = false,
    /** Bumped by the host each time the VPN permission dialog is declined. */
    permissionDeniedCount: Int = 0,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val groups = uiState.groups
    val isLoading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val selectedGuid = uiState.selectedGuid
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    val scope = rememberCoroutineScope()

    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val windowWidthDp = with(density) { windowInfo.containerSize.width.toDp() }
    val windowHeightDp = with(density) { windowInfo.containerSize.height.toDp() }
    // Layout class from the real window size; provided to the whole screen below.
    val layoutMode = rememberXrayLayoutMode()
    val effectiveDoubleColumn = layoutMode == XrayLayoutMode.Normal &&
        (uiState.doubleColumnDisplay || xrayWindowHasTwoColumns(windowWidthDp.value))
    val dimens = remember(layoutMode) { xrayDimensFor(layoutMode) }

    var showSearch by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showImportMenu by remember { mutableStateOf(false) }
    var showGroupSheet by remember { mutableStateOf(false) }
    var removeSubGroup by remember { mutableStateOf<com.v2ray.ang.dto.GroupMapItem?>(null) }
    var menuGroup by remember { mutableStateOf<com.v2ray.ang.dto.GroupMapItem?>(null) }
    var renameGroup by remember { mutableStateOf<com.v2ray.ang.dto.GroupMapItem?>(null) }
    var focusGroupId by remember { mutableStateOf<String?>(null) }
    var focusGroupRequest by remember { mutableIntStateOf(0) }
    // Bulk delete waiting for confirmation: what to delete, and in which group.
    var deleteRequest by remember {
        mutableStateOf<Pair<GroupDelete, com.v2ray.ang.dto.GroupMapItem>?>(null)
    }
    var showRemoveConfirm by remember { mutableStateOf<String?>(null) }
    // Persist only GUIDs and scalar sheet arguments; ProfileItem itself is deliberately not put in a Bundle.
    var shareTargetGuid by remember { mutableStateOf<String?>(null) }
    // (guid, groupId) waiting for the user's OK before the running tunnel restarts.
    var pendingSwitch by remember { mutableStateOf<Pair<String, String>?>(null) }
    var shareTargetMore by remember { mutableStateOf(false) }
    var infoTargetGuid by remember { mutableStateOf<String?>(null) }
    var infoTargetResult by remember { mutableStateOf("") }
    var infoTargetDelay by remember { mutableStateOf(0L) }
    var showXrayDetails by remember { mutableStateOf(false) }
    // AmneziaWG tab: own search + add-sheet state (the Xray search drives the ViewModel, this one is local).
    var showAwgSearch by rememberSaveable { mutableStateOf(false) }
    var awgQuery by rememberSaveable { mutableStateOf("") }
    var showAwgAdd by remember { mutableStateOf(false) }
    // Settings tab: own search (the settings filter lives in SettingsScreen, driven by this query).
    var showSettingsSearch by rememberSaveable { mutableStateOf(false) }
    var settingsQuery by rememberSaveable { mutableStateOf("") }
    val settingsLoading by settingsViewModel.isLoading.collectAsStateWithLifecycle()
    val infoSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(Unit) {
        if (searchQuery.isNotEmpty()) onAction(MainAction.Search(searchQuery))
    }
    val removeServer: (String) -> Unit = { guid ->
        // Swipe delete cannot be undone, so the Xray screen always asks first.
        showRemoveConfirm = guid
    }

    // One hero state for the whole Xray screen. It remains remembered across window-size and
    // configuration changes because MainActivity handles those changes without recreation.
    // Do not serialize transient connection optimism, ping jobs/results, or a running timer into
    // the saved-instance Bundle: after process death the real service/ViewModel state is authoritative.
    val heroState = rememberXrayHeroState(
        isRunning = uiState.isRunning,
        canConnect = !uiState.selectedGuid.isNullOrBlank(),
        autoTestRequestId = uiState.autoTestRequestId,
        pingResultRequestId = uiState.pingResultRequestId,
        pingResultText = uiState.pingResultText,
        totalDownloadBytes = uiState.totalDownloadBytes,
        totalUploadBytes = uiState.totalUploadBytes,
        onAction = onAction,
    )
    LaunchedEffect(permissionDeniedCount) {
        if (permissionDeniedCount > 0) heroState.onPermissionDenied()
    }

    // ---- sectioned server list state (Happ-like: all groups in one list, no pager) ----
    val lazyListStates = remember { mutableStateMapOf<String, LazyListState>() }
    val lazyGridStates = remember { mutableStateMapOf<String, LazyGridState>() }
    var heroOffScreen by remember { mutableStateOf(false) }
    var listScrolled by remember { mutableStateOf(false) }
    val lazyListPositions = rememberSaveable(saver = ScrollPositionMapSaver) { mutableStateMapOf<String, Pair<Int, Int>>() }
    val lazyGridPositions = rememberSaveable(saver = ScrollPositionMapSaver) { mutableStateMapOf<String, Pair<Int, Int>>() }
    // Last-update time per group for the group-card subtitle; re-read after an update finishes.
    val lastUpdatedByGroup = remember(groups, isLoading) {
        groups.associate { group ->
            group.id to (MmkvManager.decodeSubscription(group.id)?.lastUpdated ?: -1L)
        }
    }
    // Subscription URL per group, for the header's domain line.
    val subscriptionUrlByGroup = remember(groups, isLoading) {
        groups.mapNotNull { group ->
            MmkvManager.decodeSubscription(group.id)?.url
                ?.takeIf { it.isNotBlank() }?.let { group.id to it }
        }.toMap()
    }

    // Group and server count named in the bulk delete dialogs.
    val deleteScope = deleteRequest?.second?.let { group ->
        val count = remember(deleteRequest) {
            mainViewModel.serversForGroup(group.id).value.count {
                !com.v2ray.ang.core.auto.runtime.AutoGroupManager.isAutoManaged(it.profile)
            }
        }
        stringResource(
            if (searchQuery.isEmpty()) R.string.xray_scope else R.string.xray_scope_search,
            // Isolated so a Latin group name does not reorder the Persian sentence.
            "\u2068" + groupTitle(group) + "\u2069",
            count,
        )
    }

    // ---- dialogs ----
    removeSubGroup?.let { group ->
        DeleteConfirmDialog(
            message = stringResource(R.string.xray_delete_subscription_message, groupTitle(group)),
            onConfirm = {
                SettingsManager.removeSubscriptionWithDefault(group.id)
                mainViewModel.setupGroupTab(forceRefresh = true)
                removeSubGroup = null
            },
            onDismiss = { removeSubGroup = null },
        )
    }
    pendingSwitch?.let { (guid, groupId) ->
        val name = remember(guid) { MmkvManager.decodeServerConfig(guid)?.remarks.orEmpty() }
        ConfirmDialog(
            title = stringResource(R.string.xray_switch_server),
            message = stringResource(R.string.xray_switch_message, name.toString()),
            confirmText = stringResource(R.string.xray_switch),
            dismissText = stringResource(R.string.xray_cancel),
            onConfirm = {
                pendingSwitch = null
                if (groupId != uiState.selectedGroupId) onAction(MainAction.SelectGroup(groupId))
                onAction(MainAction.SelectServer(guid))
            },
            onDismiss = { pendingSwitch = null },
        )
    }

    MainDialogs(
        showDelAllConfirm = deleteRequest?.first == GroupDelete.All,
        onDismissDelAll = { deleteRequest = null },
        onConfirmDelAll = {
            deleteRequest?.second?.let { mainViewModel.removeAllServerAsync(it.id) }
            deleteRequest = null
        },
        showDelDuplicateConfirm = deleteRequest?.first == GroupDelete.Duplicate,
        onDismissDelDuplicate = { deleteRequest = null },
        onConfirmDelDuplicate = {
            deleteRequest?.second?.let { mainViewModel.removeDuplicateServerAsync(it.id) }
            deleteRequest = null
        },
        showDelInvalidConfirm = deleteRequest?.first == GroupDelete.Invalid,
        onDismissDelInvalid = { deleteRequest = null },
        onConfirmDelInvalid = {
            deleteRequest?.second?.let { mainViewModel.removeInvalidServerAsync(it.id) }
            deleteRequest = null
        },
        showRemoveConfirm = showRemoveConfirm, onDismissRemove = { showRemoveConfirm = null },
        onConfirmRemove = { guid -> showRemoveConfirm = null; onAction(MainAction.RemoveServer(guid)) },
        deleteScope = deleteScope,
    )
    shareTargetGuid?.let { guid ->
        val profile = remember(guid) { MmkvManager.decodeServerConfig(guid) }
        if (profile != null) {
            ShareMethodDialog(guid = guid, profile = profile, more = shareTargetMore,
                onDismiss = { shareTargetGuid = null }, onAction = onAction, onRemove = removeServer)
        } else {
            LaunchedEffect(guid) { shareTargetGuid = null }
        }
    }
    uiState.shareQRCodeBitmap?.let { bmp ->
        QRCodeDialog(bitmap = bmp, onDismiss = { onAction(MainAction.DismissQRCodeDialog) })
    }
    infoTargetGuid?.let { guid ->
        val profile = remember(guid) { MmkvManager.decodeServerConfig(guid) }
        if (profile != null) {
            val data = ConfigInfoData(guid, profile, infoTargetResult, infoTargetDelay)
            ConfigInfoSheet(data = data, onDismiss = { infoTargetGuid = null }, sheetState = infoSheetState, onEdit = {
                infoTargetGuid = null
                onAction(MainAction.EditServer(guid, profile))
            })
        } else {
            LaunchedEffect(guid) { infoTargetGuid = null }
        }
    }

    // ---- sheets: Add / More (same content as the old top bar) and the existing subscription picker ----
    val safeTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val safeBottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val availableSheetHeight = (windowHeightDp - safeTop - safeBottom - 20.dp).coerceAtLeast(0.dp)
    val maxSheetHeight = minOf(availableSheetHeight, availableSheetHeight * SHEET_MAX_HEIGHT_FRACTION)
    // Glass tier ignores shape/colour; they only style the flat fallback sheet (API < 33), so use the palette.
    val sheetColor = glassSheetContainerColor()
    val sheetShape = GlassSheetShape
    if (showImportMenu) {
        GlassSheet(onDismissRequest = { showImportMenu = false },
            shape = sheetShape, containerColor = sheetColor, tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }) {
            val importScrollState = rememberScrollState()
            SheetScrollFadeBox(importScrollState) {
                Box(Modifier.heightIn(max = maxSheetHeight).verticalScroll(importScrollState).padding(horizontal = 8.dp)) {
                    ImportMenuContent(onAction = { a -> showImportMenu = false; onAction(a) })
                }
            }
        }
    }
    if (showAwgAdd) {
        AwgAddSheet(
            maxHeight = maxSheetHeight, actions = awg, onDismiss = { showAwgAdd = false },
        )
    }
    val currentGroup = groups.firstOrNull { it.id == uiState.selectedGroupId } ?: groups.firstOrNull()
    if (showGroupSheet) {
        GroupSelectorSheet(
            groups = groups, selectedGroupId = currentGroup?.id,
            maxListHeight = (maxSheetHeight - 56.dp).coerceAtLeast(0.dp), sheetShape = sheetShape, sheetContainerColor = sheetColor,
            serverFlowFor = { id -> mainViewModel.serversForGroup(id) },
            subscriptionInfoByGroup = uiState.subscriptionInfoByGroup,
            onSelect = { id ->
                onAction(MainAction.SelectGroup(id))
                focusGroupId = id
                focusGroupRequest++
            },
            onReorder = { ids -> mainViewModel.reorderGroups(ids) },
            onDismiss = { showGroupSheet = false },
        )
    }

    // Happ-like group menu (three dots on a group card), in the requested order:
    // Update subscription, Sort by ping, Ping, Rename, Copy subscription link.
    // Default / All have no subscription link: sub-only rows are hidden there.
    val clipboardManager = LocalClipboardManager.current
    val hintContext = LocalContext.current
    val hintPrefs = remember(hintContext) {
        hintContext.getSharedPreferences("xray_ui_hints", android.content.Context.MODE_PRIVATE)
    }
    var showSwipeHint by remember { mutableStateOf(!hintPrefs.getBoolean("swipe_hint_seen", false)) }
    val toastContext = LocalContext.current
    val linkCopiedText = stringResource(R.string.xray_link_copied)
    menuGroup?.let { group ->
        val isRealSubscription = group.id.isNotEmpty() &&
            group.id != AppConfig.DEFAULT_SUBSCRIPTION_ID
        val subscriptionLink = if (isRealSubscription) mainViewModel.subscriptionUrl(group.id) else null
        val servers by remember(group.id) { mainViewModel.serversForGroup(group.id) }
            .collectAsStateWithLifecycle()
        val serverCount = servers.count {
            !com.v2ray.ang.core.auto.runtime.AutoGroupManager.isAutoManaged(it.profile)
        }
        // Every row closes the sheet first, then runs.
        fun then(action: () -> Unit): () -> Unit = { menuGroup = null; action() }
        GlassSheet(onDismissRequest = { menuGroup = null },
            shape = sheetShape, containerColor = sheetColor, tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }) {
            SheetBoundedScroll {
                XrayGroupMenuContent(
                    title = groupTitle(group),
                    subtitle = stringResource(
                        if (serverCount == 1) R.string.xray_server_count_one
                        else R.string.xray_server_count_other,
                        serverCount.toString(),
                    ),
                    isRunning = uiState.isRunning,
                    isTesting = uiState.isTesting,
                    onRestart = then { onAction(MainAction.RestartService) },
                    onTcping = then { mainViewModel.testAllRealPing(onlyTcp = true, groupIdOverride = group.id) },
                    onRealDelay = then { mainViewModel.testGroupServers(group.id) },
                    onStopTest = then { onAction(MainAction.CancelTesting) },
                    onSort = then {
                        if (group.id.isEmpty()) onAction(MainAction.SortByTestResults)
                        else mainViewModel.sortGroupByPing(group.id)
                    },
                    // The default group has nothing to update; "" means every subscription.
                    onUpdate = if (group.id == AppConfig.DEFAULT_SUBSCRIPTION_ID) null
                    else then { mainViewModel.updateSubscription(group.id) },
                    onRename = if (isRealSubscription) then { renameGroup = group } else null,
                    onCopyLink = subscriptionLink?.let { link ->
                        then {
                            clipboardManager.setText(AnnotatedString(link))
                            Toast.makeText(toastContext, linkCopiedText, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onExport = then { mainViewModel.exportAllAsync(group.id) },
                    onDeleteAll = then { deleteRequest = GroupDelete.All to group },
                    onDeleteDuplicate = then { deleteRequest = GroupDelete.Duplicate to group },
                    onDeleteInvalid = then { deleteRequest = GroupDelete.Invalid to group },
                    onDeleteSubscription = if (isRealSubscription) then { removeSubGroup = group } else null,
                )
            }
        }
    }

    // Rename a subscription group; persisted by the ViewModel in its SubscriptionItem.
    renameGroup?.let { group ->
        // Starts with the cursor at the end of the current name.
        var nameField by remember(group.id) {
            mutableStateOf(TextFieldValue(group.remarks, TextRange(group.remarks.length)))
        }
        val nameText = nameField.text
        GlassSheet(onDismissRequest = { renameGroup = null },
            shape = sheetShape, containerColor = sheetColor, tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }) {
            SheetBoundedScroll {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        text = stringResource(R.string.xray_rename_subscription),
                        color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                    OutlinedTextField(
                        value = nameField,
                        onValueChange = { nameField = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.xray_name)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = pal.ink, unfocusedTextColor = pal.ink,
                            focusedBorderColor = pal.navSelected, unfocusedBorderColor = pal.hairline,
                            focusedLabelColor = pal.navSelected, unfocusedLabelColor = pal.muted,
                            cursorColor = pal.navSelected,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassDialogAction(
                            text = stringResource(R.string.xray_cancel),
                            onClick = { renameGroup = null },
                            modifier = Modifier.weight(1f),
                            accent = false,
                        )
                        GlassDialogAction(
                            text = stringResource(R.string.xray_save),
                            onClick = {
                                mainViewModel.renameGroup(group.id, nameText)
                                renameGroup = null
                            },
                            modifier = Modifier.weight(1f),
                            enabled = nameText.isNotBlank(),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    // Details sheet for any running connection (Auto or a single server): location/ping
    // and Check IP live here now, plus Auto metrics + Auto log when Auto is running.
    LaunchedEffect(uiState.isRunning) {
        if (!uiState.isRunning) showXrayDetails = false
    }
    if (showXrayDetails && uiState.isRunning) {
        val live = uiState.autoStatus
        // Manual ping from the sheet; reset when the server changes.
        val latestUi by rememberUpdatedState(uiState)
        var pingRequest by remember(selectedGuid, live?.current) { mutableStateOf(0L) }
        var manualPing by remember(selectedGuid, live?.current) { mutableStateOf<String?>(null) }
        var pingFailed by remember(selectedGuid, live?.current) { mutableStateOf(false) }
        var manualPinging by remember(selectedGuid, live?.current) { mutableStateOf(false) }
        LaunchedEffect(pingRequest) {
            val id = pingRequest
            if (id == 0L) return@LaunchedEffect
            onAction(MainAction.TestCurrentServer(id))
            val text = withTimeoutOrNull(8_000L) {
                snapshotFlow { latestUi }.first { it.pingResultRequestId == id }.pingResultText
            }
            val ms = text?.let {
                Regex("""([\d\u06F0-\u06F9\u0660-\u0669]+)(?:[.,][\d\u06F0-\u06F9\u0660-\u0669]+)?\s*ms""", RegexOption.IGNORE_CASE)
                    .find(it)?.groupValues?.get(1)
                    ?.map { ch -> Character.digit(ch, 10) }?.joinToString("")
            }
            manualPing = ms
            pingFailed = ms == null
            heroState.lastPingMs = ms ?: ""
            manualPinging = false
        }
        GlassSheet(
            onDismissRequest = { showXrayDetails = false },
            shape = sheetShape,
            containerColor = sheetColor,
            tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() },
        ) {
            SheetBoundedScroll {
                XrayDetailsSheetContent(
                    live = live,
                    dark = dark,
                    nodeRemarks = live?.current
                        ?: selectedGuid?.let { MmkvManager.decodeServerConfig(it)?.remarks },
                    pingMs = manualPing ?: live?.latencyMs?.toString() ?: heroState.lastPingMs,
                    // The hero's own ping would override ours, so wait for it to finish.
                    isPinging = manualPinging || heroState.isPinging,
                    pingFailed = pingFailed,
                    onCheckPing = {
                        manualPinging = true
                        pingFailed = false
                        pingRequest = System.nanoTime()
                    },
                    exitIp = uiState.exitIp,
                    isCheckingIp = uiState.isCheckingIp,
                    onCheckIp = { onAction(MainAction.CheckIpCurrentServer) },
                    downloadSpeedBps = uiState.downloadSpeedBps,
                    uploadSpeedBps = uiState.uploadSpeedBps,
                )
            }
        }
    }

    // ---- filter-row state ----
    val showingAll = currentGroup?.id?.isEmpty() == true
    val realGroups = groups.filter { it.id.isNotEmpty() }
    var lastRealId by rememberSaveable { mutableStateOf<String?>(null) }
    if (currentGroup != null && currentGroup.id.isNotEmpty()) lastRealId = currentGroup.id
    val shownSub = realGroups.firstOrNull { it.id == lastRealId } ?: realGroups.firstOrNull()
    val subName = shownSub?.remarks?.takeIf { it.isNotEmpty() }
        ?: stringResource(R.string.xray_select_subscription)

    // ---- tabs: selection, per-tab saved UI state, back stack ----
    val tabs = rememberXrayTabState(if (startOnAwg) XrayTab.Awg else XrayTab.Xray)
    val tabStateHolder = rememberSaveableStateHolder()
    BackHandler(enabled = tabs.canGoBack) { tabs.back() }
    // Registered after the tab handler, so Back closes an open search first.
    BackHandler(enabled = showSearch || showAwgSearch || showSettingsSearch) {
        when {
            showSearch -> { searchQuery = ""; onAction(MainAction.Search("")); showSearch = false }
            showAwgSearch -> { awgQuery = ""; showAwgSearch = false }
            else -> { settingsQuery = ""; showSettingsSearch = false }
        }
    }
    // "AWG page locked" (old behavior: the app comes back to the AWG page): on while this tab shows.
    var previousTab by remember { mutableStateOf(tabs.current) }
    LaunchedEffect(tabs.current) {
        // Same moment the old settingsActivityLauncher result ran: leaving Settings applies its changes.
        if (previousTab == XrayTab.Settings && tabs.current != XrayTab.Settings) {
            showSettingsSearch = false; settingsQuery = ""
            onSettingsLeft()
        }
        previousTab = tabs.current
        awg.onPageActive(tabs.current == XrayTab.Awg)
        if (tabs.current != XrayTab.Awg && (showAwgSearch || awgQuery.isNotEmpty())) {
            showAwgSearch = false; awgQuery = ""
        }
    }

    // The page content switches two frames AFTER the selection. Composing the new tab in the same
    // frame as the tap made the droplet's first frames stutter; now the droplet starts moving first.
    var shownTab by remember { mutableStateOf(tabs.current) }
    LaunchedEffect(tabs.current) {
        if (shownTab != tabs.current) {
            withFrameNanos { }
            withFrameNanos { }
            shownTab = tabs.current
        }
    }

    val reducedMotion = com.v2ray.ang.ui.glass.rememberReducedMotion()

    // ---- layout ----
    val glass = rememberLiquidGlassState()
    val tier = resolveGlassTier(if (layoutMode == XrayLayoutMode.Compact) GlassTier.C else null)
    val headerHeight = dimens.headerHeight
    // Normal = floating bottom pill (unchanged). Landscape / Compact = vertical rail on the START side:
    // no bottom bar, so the list only keeps a small bottom gap, and the content is moved off the rail.
    val railMode = layoutMode != XrayLayoutMode.Normal
    val compactRail = layoutMode == XrayLayoutMode.Compact
    val navInsetBottom: Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barClearance: Dp = if (railMode) {
        GlassTokens.RAIL_BOTTOM_CLEARANCE_DP.dp + navInsetBottom
    } else {
        GlassTokens.NAV_HEIGHT_DP.dp + GlassTokens.NAV_VERTICAL_MARGIN_DP.dp + navInsetBottom + 16.dp
    }
    val railStart: Dp = if (railMode) glassNavRailReservedStart(compactRail) else 0.dp
    val railEnd: Dp = if (railMode) glassNavRailEndInset() else 0.dp

    CompositionLocalProvider(
        com.v2ray.ang.ui.glass.LocalLiquidGlass provides glass,
        com.v2ray.ang.ui.glass.LocalGlassSheetBackdrop provides glass,
        LocalXrayLayoutMode provides layoutMode,
        LocalXrayDimens provides dimens,
    ) {
    Box(Modifier.fillMaxSize()) {
        // SOURCE: page background + list. Contains no glass.
        Box(Modifier.fillMaxSize().imePadding().liquidGlassSource(glass).background(pal.background)) {
            // Content area: moved off the rail (start) and clear of system bars / cutout (end) in rail mode.
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = railStart, end = railEnd),
                contentAlignment = Alignment.TopCenter,
            ) {
            Box(Modifier.fillMaxHeight().widthIn(max = dimens.contentMaxWidth).fillMaxWidth()) {
                // Xray tab is KEPT COMPOSED (pager + hero + lists): re-creating it on every return from another tab
                // froze the nav droplet. It fades/scales by graphicsLayer; while hidden it is measured but not placed,
                // so it draws nothing and gets no touches. NOTE: no SaveableStateProvider here (it is never disposed);
                // the Xray branch inside AnimatedContent is only a placeholder, so the "Xray" key is used exactly once.
                val xrayAlpha = remember { Animatable(if (shownTab == XrayTab.Xray) 1f else 0f) }
                val xrayScale = remember { Animatable(1f) }
                LaunchedEffect(shownTab, reducedMotion, layoutMode) {
                    if (reducedMotion) {
                        xrayAlpha.snapTo(if (shownTab == XrayTab.Xray) 1f else 0f)
                        xrayScale.snapTo(1f)
                    } else if (shownTab == XrayTab.Xray) {
                        if (layoutMode == XrayLayoutMode.Compact) {
                            xrayScale.snapTo(1f)
                        } else {
                            if (xrayAlpha.value == 0f) xrayScale.snapTo(TAB_ENTER_SCALE)
                            launch { xrayScale.animateTo(1f, tween(TAB_ENTER_MS, TAB_EXIT_MS, LinearOutSlowInEasing)) }
                        }
                        xrayAlpha.animateTo(1f, tween(TAB_ENTER_MS, TAB_EXIT_MS, LinearOutSlowInEasing))
                    } else {
                        xrayAlpha.animateTo(0f, tween(TAB_EXIT_MS, easing = FastOutLinearInEasing))
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .layout { m, cs ->
                            val pl = m.measure(cs)
                            val hidden = shownTab != XrayTab.Xray && xrayAlpha.value == 0f
                            layout(pl.width, pl.height) { if (!hidden) pl.place(0, 0) }
                        }
                        .graphicsLayer {
                            alpha = xrayAlpha.value
                            scaleX = xrayScale.value; scaleY = xrayScale.value
                        },
                ) {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
                        Spacer(Modifier.height(headerHeight))
                        if (groups.isNotEmpty()) {
                            // Happ-like: one sectioned list with every subscription group card
                            // under the fixed hero; no pager, no Current-Sub pill.
                            CompositionLocalProvider(
                                LocalAutoLive provides uiState.autoStatus.takeIf { uiState.isRunning },
                            ) {
                                XraySectionedServerPage(
                                    groups = groups,
                                    selectedGroupId = uiState.selectedGroupId,
                                    mainViewModel = mainViewModel,
                                    updatingSubscriptions = isLoading,
                                    isTesting = uiState.isTesting,
                                    lastUpdatedByGroup = lastUpdatedByGroup,
                                    subscriptionInfoByGroup = uiState.subscriptionInfoByGroup,
                                    subscriptionUrlByGroup = subscriptionUrlByGroup,
                                    onUpdateGroup = { groupId -> mainViewModel.updateSubscription(groupId) },
                                    onPingGroup = { groupId ->
                                        if (uiState.isTesting) onAction(MainAction.CancelTesting)
                                        else mainViewModel.testGroupServers(groupId)
                                    },
                                    onGroupMenu = { group -> menuGroup = group },
                                    focusGroupId = focusGroupId,
                                    focusGroupRequest = focusGroupRequest,
                                    locateTarget = uiState.locateTarget,
                                    onLocateHandled = { target ->
                                        mainViewModel.onAction(MainAction.LocateHandled(target))
                                    },
                                    selectedGuid = selectedGuid, pinnedGuids = uiState.pinnedGuids,
                                    testingGuids = uiState.testingGuids, doubleColumnDisplay = effectiveDoubleColumn,
                                    searchQuery = searchQuery, lazyListStates = lazyListStates, lazyGridStates = lazyGridStates,
                                    lazyListPositions = lazyListPositions, lazyGridPositions = lazyGridPositions,
                                    dark = dark,
                                    hero = heroState,
                                    tier = tier,
                                    onCheckIp = { onAction(MainAction.RevalidateIpCurrentServer) },
                                    onDetails = { showXrayDetails = true },
                                    onSelectServer = { guid, groupId ->
                                        if (uiState.isRunning && guid != uiState.selectedGuid) {
                                            pendingSwitch = guid to groupId
                                        } else {
                                            if (groupId != uiState.selectedGroupId) {
                                                onAction(MainAction.SelectGroup(groupId))
                                            }
                                            onAction(MainAction.SelectServer(guid))
                                        }
                                    },
                                    onShareServer = { guid, _ -> shareTargetGuid = guid; shareTargetMore = false },
                                    onInfoServer = { guid, _, result, millis ->
                                        infoTargetGuid = guid
                                        infoTargetResult = result
                                        infoTargetDelay = millis
                                    },
                                    onRemoveServer = removeServer,
                                    onPingServer = { guid, groupId ->
                                        mainViewModel.testSingleServerRealPing(guid, groupId)
                                    },
                                    onPinServer = { guid -> onAction(MainAction.TogglePinServer(guid)) },
                                    onHeroOffScreen = { off -> heroOffScreen = off },
                                    onListScrolled = { scrolled -> listScrolled = scrolled },
                                    // Bottom padding = bar height + margins (+ inset): rows scroll UNDER the glass bar.
                                    // The extra 68.dp reserve is ONLY for the floating mini Connect, which
                                    // exists solely in Compact/Landscape single-pane. In Normal (fixed hero)
                                    // and two-pane there is no floating button anymore (scroll-to-top was
                                    // removed), so reserving it left dead scrollable space at the bottom:
                                    // the spring settled with the first group header scrolled away and a
                                    // blank gap under the last card. It stays CONSTANT per layout mode
                                    // (never toggled by scroll state, which jumped the page mid-scroll).
                                    contentPadding = PaddingValues(
                                        start = dimens.contentHorizontalPadding,
                                        end = dimens.contentHorizontalPadding,
                                        top = 2.dp,
                                        bottom = barClearance +
                                            if (layoutMode == XrayLayoutMode.Normal ||
                                                xrayUsesTwoPane(layoutMode, windowWidthDp.value)
                                            ) 0.dp else 68.dp,
                                    ),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        } else {
                            // A25: first run / everything deleted -- explain and offer import
                            // instead of a blank page under the header.
                            Column(
                                Modifier.fillMaxSize().padding(dimens.contentHorizontalPadding),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    stringResource(R.string.xray_no_servers),
                                    color = pal.ink,
                                    fontSize = dimens.sectionTitleSize,
                                )
                                Text(
                                    stringResource(R.string.xray_no_servers_hint),
                                    color = pal.muted,
                                    fontSize = dimens.bodyTextSize,
                                )
                                TextButton(onClick = { showImportMenu = true }) {
                                    Text(stringResource(R.string.xray_add))
                                }
                            }
                        }
                    }
                }
                AnimatedContent(
                    targetState = shownTab,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        // Fade-through: the old page fades out in 90 ms, then the new page fades in and
                        // grows gently from 0.92 to 1 over 210 ms (starts when the exit ends, so the two
                        // pages never overlap; same 90 ms delay / 210 ms timing as the header fades below).
                        // Both effects are pure graphicsLayer (alpha/scale), no relayout. This page is the
                        // glass source of the nav bar, so the glass resamples while it animates; reduced
                        // motion switches the transition off completely.
                        if (reducedMotion) (EnterTransition.None togetherWith ExitTransition.None).using(null)
                        else if (layoutMode == XrayLayoutMode.Compact) (
                            fadeIn(tween(TAB_ENTER_MS, delayMillis = TAB_EXIT_MS, easing = LinearOutSlowInEasing)) togetherWith
                                fadeOut(tween(TAB_EXIT_MS, easing = FastOutLinearInEasing))
                            ).using(null)
                        else (
                            (fadeIn(tween(TAB_ENTER_MS, delayMillis = TAB_EXIT_MS, easing = LinearOutSlowInEasing)) +
                                scaleIn(
                                    initialScale = TAB_ENTER_SCALE,
                                    animationSpec = tween(TAB_ENTER_MS, delayMillis = TAB_EXIT_MS, easing = LinearOutSlowInEasing),
                                )) togetherWith
                                fadeOut(tween(TAB_EXIT_MS, easing = FastOutLinearInEasing))
                            ).using(null)
                    },
                    label = "xrayTabs",
                ) { tab ->
                    // saveState/restoreState: each tab keeps its own saved UI state while it is off screen.
                    tabStateHolder.SaveableStateProvider(tab.name) {
                        when (tab) {
                            XrayTab.Xray -> Spacer(Modifier.fillMaxSize()) // real content lives in the keep-alive layer above
                            XrayTab.Awg -> XrayAwgPage(
                                dark = dark,
                                searchQuery = awgQuery,
                                headerHeight = headerHeight,
                                bottomClearance = barClearance,
                                actions = awg,
                            )
                            XrayTab.Menu -> XrayMenuPage(
                                dark = dark,
                                title = stringResource(R.string.xray_menu),
                                bottomClearance = barClearance,
                                onNavigate = onNavigate,
                            )
                            XrayTab.Settings -> SettingsScreen(
                                viewModel = settingsViewModel,
                                onBackClick = { tabs.back() },
                                onModeHelpClicked = onModeHelp,
                                embedded = EmbeddedSettings(
                                    query = settingsQuery,
                                    topPadding = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + headerHeight,
                                    bottomClearance = barClearance,
                                ),
                            )
                        }
                    }
                }
            }
            }
        }

        // LATER siblings of the source: the header glass buttons. (Normal layout used to have a
        // separate Current-Sub filter pill here; it is removed -- the subscription group card under
        // the hero now carries the group name, refresh and picker. Landscape/Compact keep the
        // subscription controls merged into the combined header below.)
        AnimatedVisibility(
            visible = tabs.current == XrayTab.Xray && layoutMode != XrayLayoutMode.Normal,
            enter = fadeIn(tween(210, delayMillis = 90)),
            exit = fadeOut(tween(90)),
            modifier = Modifier.fillMaxWidth().padding(start = railStart, end = railEnd).widthIn(max = dimens.contentMaxWidth).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).align(Alignment.TopCenter),
        ) {
            XrayCombinedHeader(
                glass = glass, tier = tier, dark = dark,
                subscriptionName = if (showingAll) (stringResource(R.string.xray_all)) else subName,
                showingAll = showingAll,
                showSubscription = groups.isNotEmpty(),
                updating = isLoading,
                showSearch = showSearch,
                searchQuery = searchQuery,
                onSearchQueryChange = { q -> searchQuery = q; onAction(MainAction.Search(q)) },
                onSearchOpen = { showSearch = true },
                onSearchClose = { searchQuery = ""; onAction(MainAction.Search("")); showSearch = false },
                onPickSubscription = { showGroupSheet = true },
                onUpdate = { onAction(MainAction.UpdateSubscriptions) },
                onAdd = { showImportMenu = true },
                searchLabel = stringResource(R.string.xray_search),
            )
        }
        AnimatedVisibility(
            visible = tabs.current == XrayTab.Xray && layoutMode == XrayLayoutMode.Normal,
            enter = fadeIn(tween(210, delayMillis = 90)),
            exit = fadeOut(tween(90)),
            modifier = Modifier.fillMaxWidth().padding(start = railStart, end = railEnd).widthIn(max = dimens.contentMaxWidth).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).align(Alignment.TopCenter),
        ) {
            XrayHeader(
                glass = glass, tier = tier, dark = dark,
                showSearch = showSearch, searchQuery = searchQuery,
                onSearchQueryChange = { q -> searchQuery = q; onAction(MainAction.Search(q)) },
                onSearchOpen = { showSearch = true },
                onSearchClose = { searchQuery = ""; onAction(MainAction.Search("")); showSearch = false },
                onAdd = { showImportMenu = true },
                onMore = {},
                showMore = false,
                searchLabel = stringResource(R.string.xray_search),
            )
        }
        AnimatedVisibility(
            visible = tabs.current == XrayTab.Awg,
            enter = fadeIn(tween(210, delayMillis = 90)),
            exit = fadeOut(tween(90)),
            modifier = Modifier.fillMaxWidth().padding(start = railStart, end = railEnd).widthIn(max = dimens.contentMaxWidth).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).align(Alignment.TopCenter),
        ) {
            XrayHeader(
                glass = glass, tier = tier, dark = dark,
                showSearch = showAwgSearch, searchQuery = awgQuery,
                onSearchQueryChange = { q -> awgQuery = q },
                onSearchOpen = { showAwgSearch = true },
                onSearchClose = { awgQuery = ""; showAwgSearch = false },
                onAdd = { showAwgAdd = true },
                onMore = {},
                searchLabel = stringResource(R.string.xray_search),
                title = "v2Saraz",
                titleVersion = "AWG " + AppConfig.AMNEZIAWG_CORE_VERSION,
                showMore = false,
            )
        }
        AnimatedVisibility(
            visible = tabs.current == XrayTab.Settings,
            enter = fadeIn(tween(210, delayMillis = 90)),
            exit = fadeOut(tween(90)),
            modifier = Modifier.fillMaxWidth().padding(start = railStart, end = railEnd).widthIn(max = dimens.contentMaxWidth).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).align(Alignment.TopCenter),
        ) {
            XrayHeader(
                glass = glass, tier = tier, dark = dark,
                showSearch = showSettingsSearch, searchQuery = settingsQuery,
                onSearchQueryChange = { q -> settingsQuery = q },
                onSearchOpen = { showSettingsSearch = true },
                onSearchClose = { settingsQuery = ""; showSettingsSearch = false },
                onAdd = {}, onMore = {},
                searchLabel = stringResource(R.string.xray_search),
                title = stringResource(R.string.xray_settings),
                showMore = false, showAdd = false, loading = settingsLoading,
            )
        }
        // Floating mini Connect above the bottom nav at the end side (right in LTR, left in RTL).
        // Only where the hero can scroll away (Compact/Landscape single-pane); in Normal the
        // fixed hero is the connect button. Sheets are separate windows and always cover it.
        val miniBarVisible = shownTab == XrayTab.Xray && tabs.current == XrayTab.Xray &&
            groups.isNotEmpty() && heroOffScreen
        AnimatedVisibility(
            visible = miniBarVisible,
            enter = if (reducedMotion) fadeIn(tween(120)) else slideInVertically(tween(240, easing = LinearOutSlowInEasing)) { it } + fadeIn(tween(240)),
            exit = if (reducedMotion) fadeOut(tween(120)) else slideOutVertically(tween(200, easing = FastOutLinearInEasing)) { it } + fadeOut(tween(200)),
            // Mirror the bottom nav container exactly (same side margin + max width,
            // centered) so the floating buttons' end edge is flush with the nav bar's
            // end edge on phones and wide windows alike; RTL mirrors automatically.
            // Rail mode has no bottom bar, so it keeps the content padding.
            modifier = if (railMode) {
                Modifier.align(Alignment.BottomEnd)
                    .padding(start = railStart, end = railEnd)
                    .padding(
                        start = dimens.contentHorizontalPadding,
                        end = dimens.contentHorizontalPadding,
                        bottom = navInsetBottom + 12.dp,
                    )
            } else {
                Modifier.align(Alignment.BottomCenter)
                    .padding(horizontal = GlassTokens.NAV_SIDE_MARGIN_DP.dp)
                    .widthIn(max = GlassTokens.NAV_MAX_WIDTH_DP.dp)
                    .fillMaxWidth()
                    .padding(
                        bottom = GlassTokens.NAV_HEIGHT_DP.dp +
                            GlassTokens.NAV_VERTICAL_MARGIN_DP.dp + navInsetBottom + 8.dp,
                    )
            },
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                XrayMiniConnectBar(
                    hero = heroState, mainViewModel = mainViewModel,
                    glass = glass, tier = tier, dark = dark,
                )
            }
        }
        // Navigation: LATER sibling of the liquidGlassSource box (documented rule), same onSelect for both.
        AnimatedVisibility(
            visible = showSwipeHint && !effectiveDoubleColumn && shownTab == XrayTab.Xray &&
                tabs.current == XrayTab.Xray && groups.isNotEmpty() && !miniBarVisible && !listScrolled,
            enter = if (reducedMotion) fadeIn(tween(120))
            else slideInVertically(tween(280, easing = LinearOutSlowInEasing)) { it / 2 } + fadeIn(tween(280)),
            exit = if (reducedMotion) fadeOut(tween(120))
            else slideOutVertically(tween(180, easing = FastOutLinearInEasing)) { it / 2 } + fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = railStart, end = railEnd)
                .padding(start = 16.dp, end = 16.dp, bottom = barClearance),
        ) {
            Row(
                Modifier
                    .widthIn(max = 480.dp)
                    .background(pal.card, RoundedCornerShape(18.dp))
                    .border(1.dp, pal.hairline, RoundedCornerShape(18.dp))
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.xray_swipe_a_server_left_or),
                    color = pal.ink, fontSize = 13.sp, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    showSwipeHint = false
                    hintPrefs.edit().putBoolean("swipe_hint_seen", true).apply()
                }) { Text(stringResource(R.string.xray_got_it), color = pal.ink) }
            }
        }

        val onNavSelect: (Int) -> Unit = { i -> XrayTab.entries.firstOrNull { it.navIndex == i }?.let { tabs.select(it) } }
        if (railMode) {
            GlassNavRail(
                selected = tabs.current.navIndex,
                onSelect = onNavSelect,
                dark = dark,
                compact = compactRail,
                modifier = Modifier.align(Alignment.CenterStart),
            )
        } else {
            GlassNavBar(
                selected = tabs.current.navIndex,
                onSelect = onNavSelect,
                glass = glass, dark = dark,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
    }
}

/** Display name of a group, for its menu and dialogs. */
@Composable
private fun groupTitle(group: com.v2ray.ang.dto.GroupMapItem): String = when (group.id) {
    "" -> stringResource(R.string.xray_all_subscriptions)
    AppConfig.DEFAULT_SUBSCRIPTION_ID -> stringResource(R.string.xray_default)
    else -> group.remarks.takeIf { it.isNotEmpty() } ?: stringResource(R.string.xray_subscription)
}

private enum class GroupDelete { All, Duplicate, Invalid }
