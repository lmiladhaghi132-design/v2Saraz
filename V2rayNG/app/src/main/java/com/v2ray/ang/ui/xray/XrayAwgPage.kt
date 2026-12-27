package com.v2ray.ang.ui.xray

import com.v2ray.ang.ui.glass.GlassSheet
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.v2ray.ang.awg.AwgLiveStats
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.fmt.AwgConfFmt
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.delay
import java.util.UUID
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
    val pingResults by AwgTunnelManager.pingResults.collectAsState()
    val activeGuid by AwgTunnelManager.activeGuid.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detailGuid by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { AwgTunnelManager.refreshActive() }
    val activeProfile = tunnels.firstOrNull { it.guid == activeGuid }
    var liveStats by remember(activeGuid) { mutableStateOf<AwgLiveStats?>(null) }
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeGuid) {
        while (activeGuid != null) {
            liveStats = AwgTunnelManager.liveStats(context, activeGuid!!)
            nowMillis = System.currentTimeMillis()
            delay(1000)
        }
        liveStats = null
    }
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
            if (shown.isNotEmpty()) {
                XrayFilterPill(
                    if (persian) "تست پینگ همه" else "Ping all", false, dark,
                    { AwgTunnelManager.testAllPing(context, shown.map { it.guid }) },
                )
            }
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
            tunnels.isEmpty() -> if (persian)
                "هنوز تونلی وجود ندارد\nبا + فایل .conf وارد کنید، از کلیپ‌بورد بچسبانید یا QR اسکن کنید"
            else
                "No tunnels yet\nTap + to import a .conf file, paste from clipboard, or scan a QR code"
            else -> if (persian) "تونلی پیدا نشد — فیلتر یا جستجو را عوض کنید" else "No matching tunnels — change the filter or search"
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
                if (activeProfile != null) {
                    item(key = "awg-hero", span = { GridItemSpan(maxLineSpan) }) {
                        AwgConnectedHero(activeProfile, liveStats, nowMillis, dark, persian) {
                            scope.launch { AwgTunnelManager.disconnect(context, activeProfile.guid) }
                        }
                    }
                }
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
                            AwgTunnelListRow(profile, dark, persian, pingResults[profile.guid], actions) { detailGuid = profile.guid }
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
                if (activeProfile != null) {
                    item(key = "awg-hero") {
                        Box(Modifier.padding(bottom = dimens.serverRowGap)) {
                            AwgConnectedHero(activeProfile, liveStats, nowMillis, dark, persian) {
                                scope.launch { AwgTunnelManager.disconnect(context, activeProfile.guid) }
                            }
                        }
                    }
                }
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
                            AwgTunnelListRow(profile, dark, persian, pingResults[profile.guid], actions, unifiedIndex = index, lastIndex = shown.lastIndex) { detailGuid = profile.guid }
                        }
                    }
                }
            }
        }
        }
    }
    detailGuid?.let { guid ->
        tunnels.firstOrNull { it.guid == guid }?.let { profile ->
            AwgTunnelDetailSheet(
                profile = profile, dark = dark, persian = persian,
                ping = pingResults[guid],
                isUp = guid == activeGuid,
                liveStats = if (guid == activeGuid) liveStats else null,
                actions = actions,
                onDismiss = { detailGuid = null },
            )
        }
    }
}

/**
 * One tunnel as an [XrayServerRow]: lock tile (or flag if the name starts with one), name, subtitle,
 * accent tint while the tunnel is up, and the glass toggle as the trailing control.
 * Connect/disconnect logic is the old AwgTunnelRow's, unchanged.
 */
@Composable
private fun AwgTunnelListRow(profile: AwgTunnelProfile, dark: Boolean, persian: Boolean, ping: AwgTunnelManager.AwgPing?, actions: AwgTabActions, unifiedIndex: Int = -1, lastIndex: Int = -1, onDetail: () -> Unit) {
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
        subtitle = profile.displaySubtitle() +
            if (profile.endpoint.isNotBlank()) " · ${profile.endpoint}:${profile.endpointPort}" else "",
        testResult = "",
        testDelayMillis = 0L,
        isSelected = isUp,
        isPinned = false,
        isTesting = false,
        isAutoGroup = false,
        subscriptionRemarks = "",
        dark = dark,
        onClick = onDetail,
        onLongClick = onDetail,
        onShare = {}, onRemove = {}, onInfo = {}, onPing = {}, onPin = {},
        swipeEnabled = false,
        showInfo = false,
        unified = unifiedIndex >= 0,
        isFirstInList = unifiedIndex == 0,
        isLastInList = unifiedIndex >= 0 && unifiedIndex == lastIndex,
        fallbackIconRes = R.drawable.ic_lock_24dp,
        trailing = {
            AwgPingIndicator(profile, ping, dark, persian)
            Spacer(Modifier.width(10.dp))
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
 * "+" sheet of the tab: Import from file (.conf) / Paste from clipboard / New tunnel / Scan QR code.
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
                        painter = painterResource(R.drawable.ic_lg_folder_open_24dp),
                        label = if (persian) "وارد کردن از فایل (.conf)" else "Import from file (.conf)",
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = { onDismiss(); actions.onImportFile() },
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
                        R.drawable.ic_lg_add_circle_outline_24dp,
                        if (persian) "تونل جدید" else "New tunnel",
                    ) { onDismiss(); actions.onNew() }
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

/** Ping dot + number, same thresholds as the Xray list (300 / 1500 ms). */
@Composable
private fun AwgPingIndicator(
    profile: AwgTunnelProfile,
    ping: AwgTunnelManager.AwgPing?,
    dark: Boolean,
    persian: Boolean,
) {
    val pal = glassPalette(dark)
    val millis = ping?.millis ?: profile.lastPingMillis
    when {
        ping?.testing == true -> Text(
            if (persian) "…" else "…", color = pal.muted, fontSize = 12.sp,
        )
        millis == null -> Unit
        millis < 0 -> Text(
            if (persian) "بدون پاسخ" else "no reply", color = pal.danger, fontSize = 11.sp,
        )
        else -> Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(8.dp).clip(CircleShape).background(
                    when {
                        millis < 300 -> pal.accent
                        millis < 1500 -> pal.amber
                        else -> pal.danger
                    },
                ),
            )
            Spacer(Modifier.width(5.dp))
            Text("$millis ms", color = pal.muted, fontSize = 12.sp)
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
}

private fun formatDuration(millis: Long, persian: Boolean): String {
    val totalSec = (millis / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val sec = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

private fun formatAgo(epochMillis: Long, nowMillis: Long, persian: Boolean): String {
    if (epochMillis <= 0) return if (persian) "هرگز" else "never"
    val sec = ((nowMillis - epochMillis) / 1000).coerceAtLeast(0)
    return when {
        sec < 5 -> if (persian) "همین حالا" else "just now"
        sec < 60 -> if (persian) "$sec ثانیه پیش" else "${sec}s ago"
        sec < 3600 -> if (persian) "${sec / 60} دقیقه پیش" else "${sec / 60}m ago"
        else -> if (persian) "${sec / 3600} ساعت پیش" else "${sec / 3600}h ago"
    }
}

/** Connected-tunnel hero: name, session duration, traffic, last handshake, disconnect. */
@Composable
private fun AwgConnectedHero(
    profile: AwgTunnelProfile,
    stats: AwgLiveStats?,
    nowMillis: Long,
    dark: Boolean,
    persian: Boolean,
    onDisconnect: () -> Unit,
) {
    val pal = glassPalette(dark)
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(pal.card)
            .border(1.dp, pal.hairline, RoundedCornerShape(22.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(pal.accent))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    profile.name.ifBlank { "(unnamed)" },
                    color = pal.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    (if (persian) "متصل" else "Connected") + " · " + profile.displaySubtitle() +
                        (profile.lastConnectedTime?.let {
                            " · " + formatDuration(nowMillis - it, persian)
                        } ?: ""),
                    color = pal.muted, fontSize = 12.sp,
                )
            }
            Text(
                if (persian) "قطع اتصال" else "Disconnect",
                color = pal.danger, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                    .clickable { onDisconnect() }.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            AwgStatCell(if (persian) "دریافت" else "Download", stats?.let { formatBytes(it.rxBytes) } ?: "—", dark)
            AwgStatCell(if (persian) "ارسال" else "Upload", stats?.let { formatBytes(it.txBytes) } ?: "—", dark)
            AwgStatCell(
                if (persian) "آخرین هندشیک" else "Last handshake",
                stats?.let { formatAgo(it.latestHandshakeEpochMillis, nowMillis, persian) } ?: "—",
                dark,
            )
        }
    }
}

@Composable
private fun AwgStatCell(label: String, value: String, dark: Boolean) {
    val pal = glassPalette(dark)
    Column {
        Text(value, color = pal.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = pal.muted, fontSize = 11.sp)
    }
}

@Composable
private fun AwgDetailRow(label: String, value: String, dark: Boolean) {
    if (value.isBlank()) return
    val pal = glassPalette(dark)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = pal.muted, fontSize = 13.sp)
        Spacer(Modifier.width(16.dp))
        Text(
            value, color = pal.ink, fontSize = 13.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
        )
    }
}

/**
 * Tunnel detail sheet (tap / long-press a row): status, endpoint, protocol and
 * obfuscation summary, ping test, and edit / copy .conf / duplicate / rename /
 * delete actions in the app's sheet style.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AwgTunnelDetailSheet(
    profile: AwgTunnelProfile,
    dark: Boolean,
    persian: Boolean,
    ping: AwgTunnelManager.AwgPing?,
    isUp: Boolean,
    liveStats: AwgLiveStats?,
    actions: AwgTabActions,
    onDismiss: () -> Unit,
) {
    val pal = glassPalette(dark)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showRename by remember(profile.guid) { mutableStateOf(false) }
    var showDelete by remember(profile.guid) { mutableStateOf(false) }
    val nowMillis = System.currentTimeMillis()

    GlassSheet(
        onDismissRequest = onDismiss,
        shape = GlassSheetShape, containerColor = glassSheetContainerColor(), tonalElevation = 0.dp,
        dragHandle = { GlassSheetHandle() },
    ) {
        val scrollState = rememberScrollState()
        SheetScrollFadeBox(scrollState) {
            Column(
                Modifier.verticalScroll(scrollState)
                    .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            ) {
                Text(
                    profile.name.ifBlank { "(unnamed)" },
                    color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    profile.displaySubtitle() +
                        if (isUp) (if (persian) " · متصل" else " · Connected") else "",
                    color = if (isUp) pal.accent else pal.muted, fontSize = 13.sp,
                )
                Spacer(Modifier.height(12.dp))
                AwgDetailRow(
                    if (persian) "اندپوینت" else "Endpoint",
                    if (profile.endpoint.isBlank()) "" else "${profile.endpoint}:${profile.endpointPort}",
                    dark,
                )
                AwgDetailRow(
                    if (persian) "پینگ" else "Ping",
                    when {
                        ping?.testing == true -> if (persian) "در حال تست…" else "Testing…"
                        (ping?.millis ?: profile.lastPingMillis) == null ->
                            if (persian) "تست نشده" else "Not tested"
                        (ping?.millis ?: profile.lastPingMillis)!! < 0 ->
                            if (persian) "بدون پاسخ" else "No reply"
                        else -> "${ping?.millis ?: profile.lastPingMillis} ms"
                    },
                    dark,
                )
                if (isUp && liveStats != null) {
                    AwgDetailRow(
                        if (persian) "ترافیک" else "Traffic",
                        "↓ ${formatBytes(liveStats.rxBytes)} · ↑ ${formatBytes(liveStats.txBytes)}",
                        dark,
                    )
                    AwgDetailRow(
                        if (persian) "آخرین هندشیک" else "Last handshake",
                        formatAgo(liveStats.latestHandshakeEpochMillis, nowMillis, persian),
                        dark,
                    )
                }
                AwgDetailRow("DNS", profile.dns, dark)
                AwgDetailRow("AllowedIPs", profile.allowedIPs, dark)
                AwgDetailRow("MTU", profile.mtu?.toString().orEmpty(), dark)
                AwgDetailRow(
                    "Keepalive",
                    if (profile.persistentKeepalive > 0) "${profile.persistentKeepalive}s" else "",
                    dark,
                )
                if (profile.isAmneziaWg()) {
                    val obf = buildList {
                        profile.junkPacketCount?.let { add("Jc=$it") }
                        if (profile.junkPacketMinSize != null && profile.junkPacketMaxSize != null) {
                            add("Jmin/Jmax=${profile.junkPacketMinSize}/${profile.junkPacketMaxSize}")
                        }
                        profile.initPacketJunkSize?.let { add("S1=$it") }
                        profile.responsePacketJunkSize?.let { add("S2=$it") }
                        if (!profile.initPacketMagicHeader.isNullOrBlank()) add("H1–H4")
                        if (!profile.specialJunk1.isNullOrBlank()) add("I1")
                        if (!profile.headerProtectionKey.isNullOrBlank()) add("HeaderProtection")
                    }.joinToString(" · ")
                    AwgDetailRow(if (persian) "مبهم‌سازی" else "Obfuscation", obf, dark)
                }
                AwgDetailRow(
                    if (persian) "آخرین اتصال" else "Last connected",
                    profile.lastConnectedTime?.let { formatAgo(it, nowMillis, persian) }.orEmpty(),
                    dark,
                )
                Spacer(Modifier.height(14.dp))
                GlassSheetGroup {
                    SheetMenuItem(
                        R.drawable.ic_lg_speed_24dp,
                        if (persian) "تست پینگ" else "Test ping",
                    ) { scope.launch { AwgTunnelManager.testPing(context, profile.guid) } }
                    GlassDivider()
                    SheetMenuItem(
                        R.drawable.ic_lg_edit_standard_24dp,
                        if (persian) "ویرایش" else "Edit",
                    ) { onDismiss(); actions.onEdit(profile.guid) }
                    GlassDivider()
                    SheetMenuItem(
                        R.drawable.ic_lg_content_copy_standard_24dp,
                        if (persian) "کپی کانفیگ (.conf)" else "Copy config (.conf)",
                    ) {
                        Utils.setClipboard(context, AwgConfFmt.toConf(profile))
                        context.toastSuccess(R.string.toast_success)
                    }
                    GlassDivider()
                    SheetMenuItem(
                        R.drawable.ic_copy,
                        if (persian) "تکثیر" else "Duplicate",
                    ) {
                        val base = profile.name + if (persian) " (کپی)" else " (copy)"
                        val taken = AwgTunnelManager.list().map { it.name }.toSet()
                        var name = base
                        var n = 2
                        while (name in taken) { name = "$base ($n)"; n++ }
                        AwgTunnelManager.save(
                            profile.copy(
                                guid = UUID.randomUUID().toString(),
                                name = name,
                                lastConnectedTime = null,
                                lastPingMillis = null,
                                lastPingTime = null,
                            ),
                        )
                        context.toastSuccess(R.string.toast_success)
                        onDismiss()
                    }
                    GlassDivider()
                    SheetMenuItem(
                        R.drawable.ic_edit_24dp,
                        if (persian) "تغییر نام" else "Rename",
                    ) { showRename = true }
                    GlassDivider()
                    SheetMenuItem(
                        R.drawable.ic_delete_24dp,
                        if (persian) "حذف" else "Delete",
                        danger = true,
                    ) { showDelete = true }
                }
            }
        }
    }

    if (showRename) {
        var newName by remember(profile.guid) { mutableStateOf(profile.name) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text(if (persian) "تغییر نام" else "Rename", color = pal.ink) },
            text = {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        AwgTunnelManager.save(profile.copy(name = newName.trim()))
                    }
                    showRename = false
                    onDismiss()
                }) { Text(if (persian) "ذخیره" else "Save", color = pal.navSelected) }
            },
            dismissButton = {
                TextButton(onClick = { showRename = false }) {
                    Text(stringResourceCancel(persian), color = pal.muted)
                }
            },
            containerColor = pal.card,
        )
    }
    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(if (persian) "حذف تونل؟" else "Delete tunnel?", color = pal.ink) },
            text = {
                Text(
                    profile.name,
                    color = pal.muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        if (isUp) AwgTunnelManager.disconnect(context, profile.guid)
                        AwgTunnelManager.delete(profile.guid)
                    }
                    showDelete = false
                    onDismiss()
                }) { Text(if (persian) "حذف" else "Delete", color = pal.danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text(stringResourceCancel(persian), color = pal.muted)
                }
            },
            containerColor = pal.card,
        )
    }
}

private fun stringResourceCancel(persian: Boolean): String =
    if (persian) "لغو" else "Cancel"
