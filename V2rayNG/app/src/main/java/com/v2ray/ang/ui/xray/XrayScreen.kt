package com.v2ray.ang.ui.xray


import com.v2ray.ang.ui.glass.SHEET_MAX_HEIGHT_FRACTION
import com.v2ray.ang.ui.glass.GlassSheet
import com.v2ray.ang.ui.glass.SheetScrollFadeBox
import com.v2ray.ang.ui.compose.glassSheetContainerColor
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
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import android.widget.Toast
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.awg.AwgTabActions
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.QRCodeDialog
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.glass.GlassNavBar
import com.v2ray.ang.ui.glass.GlassNavRail
import com.v2ray.ang.ui.glass.glassNavRailEndInset
import com.v2ray.ang.ui.glass.glassNavRailReservedStart
import com.v2ray.ang.ui.glass.GlassTokens
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.PrismalCircleButtonBase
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
import com.v2ray.ang.ui.main.MoreActionsSheet
import com.v2ray.ang.ui.main.ShareMethodDialog
import com.v2ray.ang.ui.settings.EmbeddedSettings
import com.v2ray.ang.ui.settings.SettingsScreen
import com.v2ray.ang.ui.settings.SettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.Job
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
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val groups = uiState.groups
    val isLoading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val selectedGuid = uiState.selectedGuid
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    val persian = isPersianLocale()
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
    var showMoreMenu by remember { mutableStateOf(false) }
    var showGroupSheet by remember { mutableStateOf(false) }
    var menuGroup by remember { mutableStateOf<com.v2ray.ang.dto.GroupMapItem?>(null) }
    var renameGroup by remember { mutableStateOf<com.v2ray.ang.dto.GroupMapItem?>(null) }
    var focusGroupId by remember { mutableStateOf<String?>(null) }
    var focusGroupRequest by remember { mutableIntStateOf(0) }
    var showDelAllConfirm by remember { mutableStateOf(false) }
    var showDelDuplicateConfirm by remember { mutableStateOf(false) }
    var showDelInvalidConfirm by remember { mutableStateOf(false) }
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

    // ---- dialogs (unchanged) ----
    pendingSwitch?.let { (guid, groupId) ->
        val name = remember(guid) { MmkvManager.decodeServerConfig(guid)?.remarks.orEmpty() }
        AlertDialog(
            onDismissRequest = { pendingSwitch = null },
            containerColor = pal.card,
            title = { Text(if (persian) "تغییر سرور؟" else "Switch server?", color = pal.ink) },
            text = {
                Text(
                    if (persian) "اتصال فعلی قطع و دوباره به «$name» وصل می‌شود."
                    else "The connection will restart using \"$name\".",
                    color = pal.muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingSwitch = null
                    if (groupId != uiState.selectedGroupId) onAction(MainAction.SelectGroup(groupId))
                    onAction(MainAction.SelectServer(guid))
                }) { Text(if (persian) "تغییر" else "Switch", color = pal.ink) }
            },
            dismissButton = {
                TextButton(onClick = { pendingSwitch = null }) {
                    Text(if (persian) "لغو" else "Cancel", color = pal.muted)
                }
            },
        )
    }

    MainDialogs(
        showDelAllConfirm = showDelAllConfirm, onDismissDelAll = { showDelAllConfirm = false },
        onConfirmDelAll = { showDelAllConfirm = false; onAction(MainAction.RemoveAllServers) },
        showDelDuplicateConfirm = showDelDuplicateConfirm, onDismissDelDuplicate = { showDelDuplicateConfirm = false },
        onConfirmDelDuplicate = { showDelDuplicateConfirm = false; onAction(MainAction.RemoveDuplicateServers) },
        showDelInvalidConfirm = showDelInvalidConfirm, onDismissDelInvalid = { showDelInvalidConfirm = false },
        onConfirmDelInvalid = { showDelInvalidConfirm = false; onAction(MainAction.RemoveInvalidServers) },
        showRemoveConfirm = showRemoveConfirm, onDismissRemove = { showRemoveConfirm = null },
        onConfirmRemove = { guid -> showRemoveConfirm = null; onAction(MainAction.RemoveServer(guid)) },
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
    if (showMoreMenu) {
        MoreActionsSheet(
            onDismiss = { showMoreMenu = false },
            onAction = onAction,
            onDelAllConfig = { showDelAllConfirm = true },
            onDelDuplicateConfig = { showDelDuplicateConfirm = true },
            onDelInvalidConfig = { showDelInvalidConfirm = true },
        )
    }
    if (showAwgAdd) {
        AwgAddSheet(
            persian = persian,
            maxHeight = maxSheetHeight, actions = awg, onDismiss = { showAwgAdd = false },
        )
    }
    val currentGroup = groups.firstOrNull { it.id == uiState.selectedGroupId } ?: groups.firstOrNull()
    if (showGroupSheet) {
        GroupSelectorSheet(
            groups = groups, selectedGroupId = currentGroup?.id, persian = persian,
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
    menuGroup?.let { group ->
        val isRealSubscription = group.id.isNotEmpty() &&
            group.id != AppConfig.DEFAULT_SUBSCRIPTION_ID
        val subscriptionLink = if (isRealSubscription) mainViewModel.subscriptionUrl(group.id) else null
        GlassSheet(onDismissRequest = { menuGroup = null },
            shape = sheetShape, containerColor = sheetColor, tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = if (group.id == AppConfig.DEFAULT_SUBSCRIPTION_ID) {
                        if (persian) "پیش‌فرض" else "Default"
                    } else group.remarks.takeIf { it.isNotEmpty() }
                        ?: if (persian) "اشتراک" else "Subscription",
                    color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                val menuRows = buildList<Triple<Int, String, () -> Unit>> {
                    if (isRealSubscription) {
                        add(
                            Triple(
                                R.drawable.ic_lg_sync_standard_24dp,
                                if (persian) "به‌روزرسانی اشتراک" else "Update subscription",
                            ) { mainViewModel.updateSubscription(group.id) },
                        )
                    }
                    if (group.id.isNotEmpty()) {
                        add(
                            Triple(
                                R.drawable.ic_lg_sort_standard_24dp,
                                if (persian) "مرتب‌سازی بر اساس پینگ" else "Sort by ping",
                            ) { mainViewModel.sortGroupByPing(group.id) },
                        )
                    }
                    add(
                        Triple(
                            R.drawable.ic_lg_speed_24dp,
                            if (uiState.isTesting) {
                                if (persian) "توقف تست" else "Stop test"
                            } else if (persian) "پینگ" else "Ping",
                        ) {
                            if (uiState.isTesting) onAction(MainAction.CancelTesting)
                            else mainViewModel.testGroupServers(group.id)
                        },
                    )
                    if (isRealSubscription) {
                        add(
                            Triple(
                                R.drawable.ic_lg_edit_standard_24dp,
                                if (persian) "تغییر نام" else "Rename",
                            ) { renameGroup = group },
                        )
                    }
                    if (subscriptionLink != null) {
                        add(
                            Triple(
                                R.drawable.ic_lg_content_copy_standard_24dp,
                                if (persian) "کپی لینک اشتراک" else "Copy subscription link",
                            ) {
                                clipboardManager.setText(AnnotatedString(subscriptionLink))
                                Toast.makeText(
                                    toastContext,
                                    if (persian) "لینک اشتراک کپی شد" else "Subscription link copied",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                        )
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(pal.card)
                        .border(1.dp, pal.hairline, RoundedCornerShape(24.dp)),
                ) {
                    menuRows.forEachIndexed { index, (iconRes, label, action) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { menuGroup = null; action() }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(pal.trackOff),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painterResource(iconRes), contentDescription = null,
                                    tint = pal.ink, modifier = Modifier.size(21.dp),
                                )
                            }
                            Spacer(Modifier.size(12.dp))
                            Text(label, color = pal.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (index < menuRows.lastIndex) {
                            Box(
                                Modifier.fillMaxWidth().padding(start = 66.dp, end = 14.dp)
                                    .height(1.dp).background(pal.hairline),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Rename a subscription group; persisted by the ViewModel in its SubscriptionItem.
    renameGroup?.let { group ->
        var nameText by remember(group.id) { mutableStateOf(group.remarks) }
        GlassSheet(onDismissRequest = { renameGroup = null },
            shape = sheetShape, containerColor = sheetColor, tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = if (persian) "تغییر نام اشتراک" else "Rename subscription",
                    color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    singleLine = true,
                    label = { Text(if (persian) "نام" else "Name") },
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
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (persian) "لغو" else "Cancel",
                        color = pal.muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { renameGroup = null }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = if (persian) "ذخیره" else "Save",
                        color = if (nameText.isBlank()) pal.muted.copy(alpha = 0.4f)
                        else pal.navSelected,
                        fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, enabled = nameText.isNotBlank()) {
                                mainViewModel.renameGroup(group.id, nameText)
                                renameGroup = null
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Details sheet for any running connection (Auto or a single server): location/ping
    // and Check IP live here now, plus Auto metrics + Auto log when Auto is running.
    if (showXrayDetails && uiState.isRunning) {
        val live = uiState.autoStatus
        GlassSheet(
            onDismissRequest = { showXrayDetails = false },
            shape = sheetShape,
            containerColor = sheetColor,
            tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() },
        ) {
            XrayDetailsSheetContent(
                live = live,
                dark = dark,
                nodeRemarks = live?.current
                    ?: selectedGuid?.let { MmkvManager.decodeServerConfig(it)?.remarks },
                pingMs = live?.latencyMs?.toString() ?: heroState.lastPingMs,
                exitIp = uiState.exitIp,
                isCheckingIp = uiState.isCheckingIp,
                onCheckIp = { onAction(MainAction.CheckIpCurrentServer) },
                autoLog = uiState.autoLog,
                downloadSpeedBps = uiState.downloadSpeedBps,
                uploadSpeedBps = uiState.uploadSpeedBps,
            )
        }
    }

    // ---- filter-row state ----
    val showingAll = currentGroup?.id?.isEmpty() == true
    val realGroups = groups.filter { it.id.isNotEmpty() }
    var lastRealId by rememberSaveable { mutableStateOf<String?>(null) }
    if (currentGroup != null && currentGroup.id.isNotEmpty()) lastRealId = currentGroup.id
    val shownSub = realGroups.firstOrNull { it.id == lastRealId } ?: realGroups.firstOrNull()
    val subName = shownSub?.remarks?.takeIf { it.isNotEmpty() }
        ?: if (persian) "انتخاب اشتراک" else "Select subscription"

    // ---- tabs: selection, per-tab saved UI state, back stack ----
    val tabs = rememberXrayTabState(if (startOnAwg) XrayTab.Awg else XrayTab.Xray)
    val tabStateHolder = rememberSaveableStateHolder()
    BackHandler(enabled = tabs.canGoBack) { tabs.back() }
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
            Box(Modifier.fillMaxSize().padding(start = railStart, end = railEnd)) {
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
                                    onCheckIp = { onAction(MainAction.CheckIpCurrentServer) },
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
                                    // The floating-button reserve is CONSTANT (not toggled by scroll state):
                                    // toggling it changed the list's total height mid-scroll, which made
                                    // the Servers page jump on the first scroll down after scroll-to-top.
                                    contentPadding = PaddingValues(
                                        start = dimens.contentHorizontalPadding,
                                        end = dimens.contentHorizontalPadding,
                                        top = 2.dp,
                                        bottom = barClearance +
                                            if (xrayUsesTwoPane(layoutMode, windowWidthDp.value)) 0.dp else 68.dp,
                                    ),
                                    modifier = Modifier.fillMaxSize(),
                                )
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
                                persian = persian,
                                searchQuery = awgQuery,
                                headerHeight = headerHeight,
                                bottomClearance = barClearance,
                                actions = awg,
                            )
                            XrayTab.Menu -> XrayMenuPage(
                                dark = dark,
                                title = if (persian) "منو" else "Menu",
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

        // LATER siblings of the source: the header glass buttons. (Normal layout used to have a
        // separate Current-Sub filter pill here; it is removed -- the subscription group card under
        // the hero now carries the group name, refresh and picker. Landscape/Compact keep the
        // subscription controls merged into the combined header below.)
        AnimatedVisibility(
            visible = tabs.current == XrayTab.Xray && layoutMode != XrayLayoutMode.Normal,
            enter = fadeIn(tween(210, delayMillis = 90)),
            exit = fadeOut(tween(90)),
            modifier = Modifier.fillMaxWidth().padding(start = railStart, end = railEnd).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).align(Alignment.TopCenter),
        ) {
            XrayCombinedHeader(
                glass = glass, tier = tier, dark = dark,
                subscriptionName = if (showingAll) (if (persian) "همه" else "All") else subName,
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
                onMore = { showMoreMenu = true },
                searchLabel = if (persian) "جستجو" else "Search",
            )
        }
        AnimatedVisibility(
            visible = tabs.current == XrayTab.Xray && layoutMode == XrayLayoutMode.Normal,
            enter = fadeIn(tween(210, delayMillis = 90)),
            exit = fadeOut(tween(90)),
            modifier = Modifier.fillMaxWidth().padding(start = railStart, end = railEnd).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).align(Alignment.TopCenter),
        ) {
            XrayHeader(
                glass = glass, tier = tier, dark = dark,
                showSearch = showSearch, searchQuery = searchQuery,
                onSearchQueryChange = { q -> searchQuery = q; onAction(MainAction.Search(q)) },
                onSearchOpen = { showSearch = true },
                onSearchClose = { searchQuery = ""; onAction(MainAction.Search("")); showSearch = false },
                onAdd = { showImportMenu = true },
                onMore = { showMoreMenu = true },
                searchLabel = if (persian) "جستجو" else "Search",
            )
        }
        AnimatedVisibility(
            visible = tabs.current == XrayTab.Awg,
            enter = fadeIn(tween(210, delayMillis = 90)),
            exit = fadeOut(tween(90)),
            modifier = Modifier.fillMaxWidth().padding(start = railStart, end = railEnd).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).align(Alignment.TopCenter),
        ) {
            XrayHeader(
                glass = glass, tier = tier, dark = dark,
                showSearch = showAwgSearch, searchQuery = awgQuery,
                onSearchQueryChange = { q -> awgQuery = q },
                onSearchOpen = { showAwgSearch = true },
                onSearchClose = { awgQuery = ""; showAwgSearch = false },
                onAdd = { showAwgAdd = true },
                onMore = {},
                searchLabel = if (persian) "جستجو" else "Search",
                title = "v2Saraz",
                titleVersion = "AWG " + AppConfig.AMNEZIAWG_CORE_VERSION,
                showMore = false,
            )
        }
        AnimatedVisibility(
            visible = tabs.current == XrayTab.Settings,
            enter = fadeIn(tween(210, delayMillis = 90)),
            exit = fadeOut(tween(90)),
            modifier = Modifier.fillMaxWidth().padding(start = railStart, end = railEnd).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).align(Alignment.TopCenter),
        ) {
            XrayHeader(
                glass = glass, tier = tier, dark = dark,
                showSearch = showSettingsSearch, searchQuery = settingsQuery,
                onSearchQueryChange = { q -> settingsQuery = q },
                onSearchOpen = { showSettingsSearch = true },
                onSearchClose = { settingsQuery = ""; showSettingsSearch = false },
                onAdd = {}, onMore = {},
                searchLabel = if (persian) "جستجو" else "Search",
                title = if (persian) "تنظیمات" else "Settings",
                showMore = false, showAdd = false, loading = settingsLoading,
            )
        }
        // Floating buttons above the bottom nav at the end side (right in LTR, left in RTL).
        // Normal layout: the hero (orb + status + connect) is FIXED above the list, so a floating
        // Connect would only duplicate it -- only scroll-to-top appears, once the list is scrolled
        // away from the top. Compact/Landscape single-pane still scrolls the hero away, so there
        // the mini Connect bar joins scroll-to-top once the hero is off-screen.
        // Sheets are separate windows and always cover both.
        val miniBarVisible = shownTab == XrayTab.Xray && tabs.current == XrayTab.Xray &&
            groups.isNotEmpty() && heroOffScreen
        val scrollTopVisible = shownTab == XrayTab.Xray && tabs.current == XrayTab.Xray &&
            groups.isNotEmpty() && currentGroup != null &&
            (miniBarVisible || listScrolled)
        // Scroll-to-top job: cancelled the moment the user drags the list, so a
        // still-running animateScrollToItem never fights the finger and jumps.
        var scrollTopJob by remember { mutableStateOf<Job?>(null) }
        LaunchedEffect(currentGroup?.id, effectiveDoubleColumn) {
            val groupId = currentGroup?.id ?: return@LaunchedEffect
            val interactions = if (effectiveDoubleColumn) lazyGridStates[SECTIONED_LIST_KEY]?.interactionSource
                else lazyListStates[SECTIONED_LIST_KEY]?.interactionSource
            interactions?.interactions?.collect { interaction ->
                if (interaction is DragInteraction.Start) scrollTopJob?.cancel()
            }
        }
        AnimatedVisibility(
            visible = scrollTopVisible,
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
                // Scroll-to-top: shows once the list is scrolled away from the top (and with the
                // mini Connect bar in Compact/Landscape), hides again at the top. Same Prismal glass circle
                // as the header buttons (backdrop blur/refraction, no shadow); flat solid
                // card + hairline fallback on API 24 / reduce effects. Reduced motion
                // jumps instead of animating.
                val scrollToTop: () -> Unit = {
                    val groupId = currentGroup?.id
                    if (groupId != null) {
                        scrollTopJob?.cancel()
                        scrollTopJob = scope.launch {
                        // Never animateScrollToItem: it ESTIMATES distance from
                        // average item size, so it can overshoot and the page jumps /
                        // rows overlap (the old hero-in-list layout made this much worse).
                        // Top item partly visible: exact-pixel animateScrollBy. Far away:
                        // instant scrollToItem(0) -- no estimation, no jump, and the
                        // floating buttons hide via the scrolled/hero-off state.
                        // Item 0 is the group header (Normal/two-pane, hero fixed outside
                        // the list) or the hero itself (Compact/Landscape single-pane).
                        if (effectiveDoubleColumn) {
                            val state = lazyGridStates[SECTIONED_LIST_KEY] ?: return@launch
                            val topItem = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
                            when {
                                reducedMotion -> state.scrollToItem(0)
                                topItem != null -> state.animateScrollBy(
                                    (topItem.offset.y - state.layoutInfo.viewportStartOffset).toFloat(),
                                    tween(320, easing = LinearOutSlowInEasing),
                                )
                                else -> state.scrollToItem(0)
                            }
                        } else {
                            val state = lazyListStates[SECTIONED_LIST_KEY] ?: return@launch
                            val topItem = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
                            when {
                                reducedMotion -> state.scrollToItem(0)
                                topItem != null -> state.animateScrollBy(
                                    (topItem.offset - state.layoutInfo.viewportStartOffset).toFloat(),
                                    tween(320, easing = LinearOutSlowInEasing),
                                )
                                else -> state.scrollToItem(0)
                            }
                        }
                        }
                    }
                }
                if (isPrismalGlassSupported()) {
                    PrismalCircleButtonBase(
                        onClick = scrollToTop,
                        glass = glass,
                        size = 52.dp,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_upward_24dp),
                            contentDescription = stringResource(R.string.scroll_to_top),
                            tint = pal.ink,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                } else {
                    Box(
                        Modifier.size(52.dp)
                            .background(pal.card, CircleShape)
                            .border(1.dp, pal.hairline, CircleShape)
                            .glassClickable(CircleShape, dark, onClick = scrollToTop),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_upward_24dp),
                            contentDescription = stringResource(R.string.scroll_to_top),
                            tint = pal.ink,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                // Mini Connect only where the hero can actually scroll away
                // (Compact/Landscape single-pane); in Normal the fixed hero is the connect button.
                AnimatedVisibility(
                    visible = miniBarVisible,
                    enter = if (reducedMotion) fadeIn(tween(120))
                    else scaleIn(tween(220, easing = LinearOutSlowInEasing), initialScale = 0.85f) + fadeIn(tween(220)),
                    exit = if (reducedMotion) fadeOut(tween(120))
                    else scaleOut(tween(160, easing = FastOutLinearInEasing), targetScale = 0.85f) + fadeOut(tween(160)),
                ) {
                    XrayMiniConnectBar(
                        hero = heroState, mainViewModel = mainViewModel,
                        glass = glass, tier = tier, dark = dark,
                    )
                }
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
                    if (persian) "برای سنجاق، تست، هم‌رسانی یا حذف، ردیف سرور را به چپ و راست بکشید."
                    else "Swipe a server left or right to pin, test, share or delete it.",
                    color = pal.ink, fontSize = 13.sp, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    showSwipeHint = false
                    hintPrefs.edit().putBoolean("swipe_hint_seen", true).apply()
                }) { Text(if (persian) "فهمیدم" else "Got it", color = pal.ink) }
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
