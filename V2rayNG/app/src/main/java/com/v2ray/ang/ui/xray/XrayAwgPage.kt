package com.v2ray.ang.ui.xray

import com.v2ray.ang.ui.glass.GlassSheet
import com.v2ray.ang.ui.glass.SheetScrollFadeBox
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.AwgTunnelProfile
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.handler.AwgTunnelManager
import com.v2ray.ang.ui.awg.AwgTabActions
import com.v2ray.ang.ui.compose.GlassSheetActionTile
import com.v2ray.ang.ui.compose.GlassSheetGroup
import com.v2ray.ang.ui.compose.currentGlassPalette
import com.v2ray.ang.ui.compose.GlassDivider
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.ui.glass.GlassToggle
import com.v2ray.ang.ui.glass.glassPalette
import kotlinx.coroutines.launch
import org.amnezia.awg.backend.Tunnel
import com.v2ray.ang.ui.main.SheetMenuItem

/** Protocol filter of the AmneziaWG tab (the tunnel list has no subscriptions/groups). */
private enum class AwgFilter { All, WireGuard, AmneziaWG }

/**
 * AmneziaWG tab. Same skeleton as the Xray tab: header (added by XrayScreen, same [XrayHeader]),
 * a filter row built from [XrayFilterPill], then the list with the [XrayServersHeader] section
 * title and [XrayServerRow] rows. Every WireGuard/AmneziaWG function of the old screen is kept:
 * list, tap row = edit, connect/disconnect toggle (VPN permission + busy state), new / clipboard /
 * file / QR import. The filter and the scroll position are saved per tab by XrayScreen.
 */
@Composable
internal fun XrayAwgPage(
    dark: Boolean,
    persian: Boolean,
    searchQuery: String,
    headerHeight: Dp,
    bottomClearance: Dp,
    actions: AwgTabActions,
    modifier: Modifier = Modifier,
) {
    val pal = glassPalette(dark)
    val tunnels by AwgTunnelManager.tunnels.collectAsState(initial = AwgTunnelManager.list())
    var filterOrdinal by rememberSaveable { mutableIntStateOf(0) }
    val filter = AwgFilter.entries.getOrElse(filterOrdinal) { AwgFilter.All }

    val shown = remember(tunnels, filter, searchQuery) {
        val q = searchQuery.trim()
        tunnels.filter { t ->
            val protocolOk = when (filter) {
                AwgFilter.All -> true
                AwgFilter.WireGuard -> !t.isAmneziaWg()
                AwgFilter.AmneziaWG -> t.isAmneziaWg()
            }
            protocolOk && (q.isEmpty() ||
                t.name.contains(q, ignoreCase = true) ||
                t.displaySubtitle().contains(q, ignoreCase = true) ||
                t.endpoint.contains(q, ignoreCase = true))
        }
    }

    val dimens = LocalXrayDimens.current
    Column(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
        Spacer(Modifier.height(headerHeight))
        // Scrollable: in narrow windows the last pill keeps its natural width instead of being squeezed.
        val pillScroll = rememberScrollState()
        Row(
            Modifier.fillMaxWidth().horizontalScroll(pillScroll)
                .padding(horizontal = dimens.contentHorizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(dimens.filterPillGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            XrayFilterPill(if (persian) "همه" else "All", filter == AwgFilter.All, dark, { filterOrdinal = AwgFilter.All.ordinal })
            XrayFilterPill("WireGuard", filter == AwgFilter.WireGuard, dark, { filterOrdinal = AwgFilter.WireGuard.ordinal })
            XrayFilterPill("AmneziaWG", filter == AwgFilter.AmneziaWG, dark, { filterOrdinal = AwgFilter.AmneziaWG.ordinal })
        }
        Spacer(Modifier.height(dimens.filterRowGap))

        val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
        val useGrid = xrayWindowHasTwoColumns(windowWidthDp.value)
        val contentPadding = PaddingValues(
            start = dimens.contentHorizontalPadding,
            end = dimens.contentHorizontalPadding,
            top = dimens.awgListTopPadding,
            bottom = bottomClearance,
        )
        val emptyText = when {
            tunnels.isEmpty() -> if (persian) "هنوز تونلی وجود ندارد — برای افزودن + را بزنید" else "No tunnels yet — tap + to add one"
            else -> if (persian) "تونلی پیدا نشد" else "No matching tunnels"
        }
        val layoutStateHolder = rememberSaveableStateHolder()
        layoutStateHolder.SaveableStateProvider(if (useGrid) "awg-grid" else "awg-list") {
        if (useGrid) {
            val gridState = rememberLazyGridState()
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = gridState,
                modifier = Modifier.fillMaxSize().verticalScrollbar(gridState),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(dimens.serverRowGap),
                horizontalArrangement = Arrangement.spacedBy(dimens.listGap),
            ) {
                item(key = "awg-header", span = { GridItemSpan(maxLineSpan) }) {
                    XrayServersHeader(if (persian) "تونل‌ها" else "Tunnels", shown.size, dark)
                }
                if (shown.isEmpty()) {
                    item(key = "awg-empty", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = emptyText,
                            color = pal.muted,
                            fontSize = dimens.bodyTextSize,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = dimens.emptyStateVerticalPadding),
                        )
                    }
                } else {
                    gridItems(shown, key = { it.guid }, span = { GridItemSpan(1) }, contentType = { "awg-row" }) { profile ->
                        Column(Modifier.animateItem()) {
                            AwgTunnelListRow(profile, dark, actions)
                        }
                    }
                }
            }
        } else {
            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().verticalScrollbar(listState),
                contentPadding = contentPadding,
                // Unified list: rows touch each other inside one container surface.
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                item(key = "awg-header") {
                    Box(Modifier.padding(bottom = dimens.serverRowGap)) {
                        XrayServersHeader(if (persian) "تونل‌ها" else "Tunnels", shown.size, dark)
                    }
                }
                if (shown.isEmpty()) {
                    item(key = "awg-empty") {
                        Text(
                            text = emptyText,
                            color = pal.muted,
                            fontSize = dimens.bodyTextSize,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = dimens.emptyStateVerticalPadding),
                        )
                    }
                } else {
                    itemsIndexed(shown, key = { _, it -> it.guid }, contentType = { _, _ -> "awg-row" }) { index, profile ->
                        Column(Modifier.animateItem()) {
                            AwgTunnelListRow(profile, dark, actions, unifiedIndex = index, lastIndex = shown.lastIndex)
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * One tunnel as an [XrayServerRow]: lock tile (or flag if the name starts with one), name, subtitle,
 * accent tint while the tunnel is up, and the glass toggle as the trailing control.
 * Connect/disconnect logic is the old AwgTunnelRow's, unchanged.
 */
@Composable
private fun AwgTunnelListRow(profile: AwgTunnelProfile, dark: Boolean, actions: AwgTabActions, unifiedIndex: Int = -1, lastIndex: Int = -1) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by AwgTunnelManager.stateFlow(profile).collectAsState()
    val isUp = state == Tunnel.State.UP
    // This library version's Tunnel.State only has DOWN/UP (no TOGGLE), so
    // "busy while connecting/disconnecting" is tracked locally instead.
    var isBusy by remember(profile.guid) { mutableStateOf(false) }
    val title = profile.name.ifBlank { "(unnamed)" }

    XrayServerRow(
        remarks = title,
        subtitle = profile.displaySubtitle(),
        testResult = "",
        testDelayMillis = 0L,
        isSelected = isUp,
        isPinned = false,
        isTesting = false,
        isAutoGroup = false,
        subscriptionRemarks = "",
        dark = dark,
        onClick = { actions.onEdit(profile.guid) },
        onShare = {}, onRemove = {}, onInfo = {}, onPing = {}, onPin = {},
        swipeEnabled = false,
        showInfo = false,
        unified = unifiedIndex >= 0,
        isFirstInList = unifiedIndex == 0,
        isLastInList = unifiedIndex >= 0 && unifiedIndex == lastIndex,
        fallbackIconRes = R.drawable.ic_lock_24dp,
        trailing = {
            GlassToggle(
                checked = isUp,
                loading = isBusy,
                dark = dark,
                contentDescription = title,
                onCheckedChange = { checked ->
                    if (checked) {
                        actions.onEnsureVpnPermission {
                            scope.launch {
                                isBusy = true
                                try {
                                    val err = AwgTunnelManager.connect(context, profile.guid)
                                    if (err != null) context.toastError(err)
                                } finally {
                                    isBusy = false
                                }
                            }
                        }
                    } else {
                        scope.launch {
                            isBusy = true
                            try {
                                AwgTunnelManager.disconnect(context, profile.guid)
                            } finally {
                                isBusy = false
                            }
                        }
                    }
                },
            )
        },
    )
}

/**
 * "+" sheet of the tab: New tunnel / Paste from clipboard / Import from file (.conf) / Scan QR code.
 * Same shape, container colour and row component as the Xray tab's import sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AwgAddSheet(
    persian: Boolean,
    maxHeight: Dp,
    actions: AwgTabActions,
    onDismiss: () -> Unit,
) {
    GlassSheet(
        onDismissRequest = onDismiss,
        shape = GlassSheetShape, containerColor = glassSheetContainerColor(), tonalElevation = 0.dp,
        dragHandle = { GlassSheetHandle() },
    ) {
        // Old three-dot sheet language, like the Xray "+" sheet: two large action tiles
        // on top, then a grouped card of chip rows with a hairline divider.
        val awgAddScrollState = rememberScrollState()
        SheetScrollFadeBox(awgAddScrollState) {
        Box(Modifier.heightIn(max = maxHeight).verticalScroll(awgAddScrollState).padding(horizontal = 8.dp)) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlassSheetActionTile(
                        painter = painterResource(R.drawable.ic_lg_add_circle_outline_24dp),
                        label = if (persian) "تونل جدید" else "New tunnel",
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = { onDismiss(); actions.onNew() },
                    )
                    GlassSheetActionTile(
                        painter = painterResource(R.drawable.ic_lg_content_paste_24dp),
                        label = if (persian) "چسباندن از کلیپ‌بورد" else "Paste from clipboard",
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = { onDismiss(); actions.onImportClipboard() },
                    )
                }
                Spacer(Modifier.height(12.dp))
                GlassSheetGroup {
                    SheetMenuItem(
                        R.drawable.ic_lg_folder_open_24dp,
                        if (persian) "وارد کردن از فایل (.conf)" else "Import from file (.conf)",
                    ) { onDismiss(); actions.onImportFile() }
                    GlassDivider()
                    SheetMenuItem(
                        R.drawable.ic_lg_qr_code_scanner_24dp,
                        if (persian) "اسکن کد QR" else "Scan QR code",
                    ) { onDismiss(); actions.onImportQr() }
                }
            }
        }
        }
    }
}
