package com.v2ray.ang.ui.xray

import com.v2ray.ang.ui.glass.GlassSheet
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.v2ray.ang.awg.AwgLiveStats
import kotlinx.coroutines.delay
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
import com.v2ray.ang.ui.compose.GlassDivider
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.glass.rememberLiquidGlassState
import com.v2ray.ang.ui.glass.resolveGlassTier
import com.v2ray.ang.ui.glass.glassPalette
import kotlinx.coroutines.launch
import org.amnezia.awg.backend.Tunnel
import com.v2ray.ang.ui.main.SheetMenuItem
import com.v2ray.ang.ui.main.DetailsSheet
import androidx.compose.material3.rememberModalBottomSheetState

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
    // Tapping a row only selects; the hero button connects (same model as the Xray tab).
    var pickedGuid by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val selected = tunnels.firstOrNull { it.guid == pickedGuid }
        ?: tunnels.firstOrNull { it.guid == activeGuid }
        ?: tunnels.maxByOrNull { it.lastConnectedTime ?: 0L }
    val toggleSelected: () -> Unit = toggle@{
        val target = selected ?: return@toggle
        if (busy) return@toggle
        fun run(connect: Boolean) {
            scope.launch {
                busy = true
                try {
                    val err = if (connect) AwgTunnelManager.connect(context, target.guid)
                    else AwgTunnelManager.disconnect(context, target.guid)
                    if (err != null) context.toastError(err)
                } finally {
                    busy = false
                }
            }
        }
        if (target.guid == activeGuid) run(false) else actions.onEnsureVpnPermission { run(true) }
    }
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
                if (selected != null) {
                    item(key = "awg-hero", span = { GridItemSpan(maxLineSpan) }) {
                        AwgHero(
                            profile = selected, isUp = selected.guid == activeGuid, busy = busy,
                            stats = if (selected.guid == activeGuid) liveStats else null,
                            nowMillis = nowMillis, dark = dark, persian = persian, onToggle = toggleSelected,
                        )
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
                            AwgTunnelListRow(profile, profile.guid == selected?.guid, dark, persian, pingResults[profile.guid], onSelect = { pickedGuid = profile.guid }) { detailGuid = profile.guid }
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
                if (selected != null) {
                    item(key = "awg-hero") {
                        Box(Modifier.padding(bottom = dimens.serverRowGap)) {
                            AwgHero(
                                profile = selected, isUp = selected.guid == activeGuid, busy = busy,
                                stats = if (selected.guid == activeGuid) liveStats else null,
                                nowMillis = nowMillis, dark = dark, persian = persian, onToggle = toggleSelected,
                            )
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
                            AwgTunnelListRow(profile, profile.guid == selected?.guid, dark, persian, pingResults[profile.guid], unifiedIndex = index, lastIndex = shown.lastIndex, onSelect = { pickedGuid = profile.guid }) { detailGuid = profile.guid }
                        }
                    }
                }
            }
        }
        }
    }
    detailGuid?.let { guid ->
        tunnels.firstOrNull { it.guid == guid }?.let { profile ->
            AwgTunnelDetailSheet(profile, persian, pingResults[guid], actions) { detailGuid = null }
        }
    }
}

/** Auto-generated "Imported 1798..." names say nothing: show the server address instead. */
private fun AwgTunnelProfile.displayTitle(): String = when {
    name.startsWith("Imported ") && endpoint.isNotBlank() -> endpoint
    else -> name.ifBlank { "(unnamed)" }
}

/** One tunnel as an [XrayServerRow]: tap selects, the chevron (or long press) opens the details. */
@Composable
private fun AwgTunnelListRow(profile: AwgTunnelProfile, isSelected: Boolean, dark: Boolean, persian: Boolean, ping: AwgTunnelManager.AwgPing?, unifiedIndex: Int = -1, lastIndex: Int = -1, onSelect: () -> Unit, onDetail: () -> Unit) {
    XrayServerRow(
        remarks = profile.displayTitle(),
        subtitle = profile.displaySubtitle() +
            if (profile.endpoint.isNotBlank()) " · ${profile.endpoint}:${profile.endpointPort}" else "",
        testResult = "",
        testDelayMillis = 0L,
        isSelected = isSelected,
        isPinned = false,
        isTesting = false,
        isAutoGroup = false,
        subscriptionRemarks = "",
        dark = dark,
        onClick = onSelect,
        onLongClick = onDetail,
        onShare = {}, onRemove = {}, onInfo = onDetail, onPing = {}, onPin = {},
        swipeEnabled = false,
        showInfo = true,
        unified = unifiedIndex >= 0,
        isFirstInList = unifiedIndex == 0,
        isLastInList = unifiedIndex >= 0 && unifiedIndex == lastIndex,
        fallbackIconRes = R.drawable.ic_lock_24dp,
        trailing = { AwgPingIndicator(profile, ping, dark, persian) },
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

/** Always-visible connection card of the tab: selected tunnel, traffic and the shared connect button. */
@Composable
private fun AwgHero(
    profile: AwgTunnelProfile,
    isUp: Boolean,
    busy: Boolean,
    stats: AwgLiveStats?,
    nowMillis: Long,
    dark: Boolean,
    persian: Boolean,
    onToggle: () -> Unit,
) {
    val pal = glassPalette(dark)
    // Own backdrop: the page's content is itself a glass source (same as the Xray hero).
    val glass = rememberLiquidGlassState()
    val state = when {
        busy -> if (persian) "لطفاً صبر کنید…" else "Please wait…"
        isUp -> if (persian) "متصل" else "Connected"
        else -> if (persian) "متصل نیست" else "Not connected"
    }
    val button = when {
        busy && isUp -> if (persian) "در حال قطع…" else "Disconnecting…"
        busy -> if (persian) "در حال اتصال…" else "Connecting…"
        isUp -> if (persian) "قطع اتصال" else "Disconnect"
        else -> if (persian) "اتصال" else "Connect"
    }
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(pal.card)
            .border(1.dp, pal.hairline, RoundedCornerShape(22.dp))
            .padding(16.dp),
    ) {
        Text(state, color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(
            profile.displayTitle() + " · " + profile.displaySubtitle() +
                (profile.lastConnectedTime?.takeIf { isUp }?.let { " · " + formatDuration(nowMillis - it, persian) } ?: ""),
            color = pal.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth()) {
            AwgStatCell(if (persian) "دریافت" else "Download", stats?.let { formatBytes(it.rxBytes) } ?: "—", dark, Modifier.weight(1f))
            AwgStatCell(if (persian) "ارسال" else "Upload", stats?.let { formatBytes(it.txBytes) } ?: "—", dark, Modifier.weight(1f))
            AwgStatCell(if (persian) "آخرین هندشیک" else "Last handshake", stats?.let { formatAgo(it.latestHandshakeEpochMillis, nowMillis, persian) } ?: "—", dark, Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        HeroConnectButton(
            kind = when {
                busy && isUp -> HeroButtonKind.DISCONNECTING
                busy -> HeroButtonKind.CONNECTING
                isUp -> HeroButtonKind.DISCONNECT
                else -> HeroButtonKind.CONNECT
            },
            label = button,
            onClick = onToggle,
            glass = glass, tier = resolveGlassTier(GlassTier.C), dark = dark,
            contentDescription = button, stateText = state,
        )
    }
}

@Composable
private fun AwgStatCell(label: String, value: String, dark: Boolean, modifier: Modifier = Modifier) {
    val pal = glassPalette(dark)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = pal.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = pal.muted, fontSize = 12.sp)
    }
}

/** Tunnel details (chevron / long-press): the same sheet as the Xray tab. Rename and delete live in the editor. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AwgTunnelDetailSheet(
    profile: AwgTunnelProfile,
    persian: Boolean,
    ping: AwgTunnelManager.AwgPing?,
    actions: AwgTabActions,
    onDismiss: () -> Unit,
) {
    val millis = ping?.millis ?: profile.lastPingMillis
    DetailsSheet(
        title = profile.displayTitle(),
        rows = listOf(
            (if (persian) "آدرس" else "Address") to profile.endpoint.ifBlank { "\u2014" },
            (if (persian) "پورت" else "Port") to
                if (profile.endpoint.isBlank()) "\u2014" else profile.endpointPort.toString(),
            (if (persian) "پروتکل" else "Protocol") to profile.displaySubtitle(),
            (if (persian) "تأخیر" else "Latency") to when {
                millis == null -> "\u2014"
                millis < 0 -> if (persian) "بدون پاسخ" else "No reply"
                else -> "$millis ms"
            },
        ),
        onDismiss = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        onEdit = { onDismiss(); actions.onEdit(profile.guid) },
    )
}
