package com.v2ray.ang.ui.xray

import com.v2ray.ang.handler.SpeedtestManager
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.stringResource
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
 * AmneziaWG tab (previous UI): status card with connect button, protocol
 * filter pills, then one flat tunnel list. Tap a row to select it.
 */
@Composable
internal fun XrayAwgPage(
    dark: Boolean,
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
    var failedGuid by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(failedGuid) {
        if (failedGuid != null) {
            delay(15_000L)
            failedGuid = null
        }
    }
    val selected = tunnels.firstOrNull { it.guid == pickedGuid }
        ?: tunnels.firstOrNull { it.guid == activeGuid }
        ?: tunnels.maxByOrNull { it.lastConnectedTime ?: 0L }
    val toggleSelected: () -> Unit = toggle@{
        val target = selected ?: return@toggle
        if (busy) return@toggle
        fun run(connect: Boolean) {
            scope.launch {
                busy = true
                failedGuid = null
                try {
                    val err = if (connect) AwgTunnelManager.connect(context, target.guid)
                    else AwgTunnelManager.disconnect(context, target.guid)
                    if (err != null) {
                        context.toastError(err)
                        if (connect) failedGuid = target.guid
                    }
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
    // Exit IP and a first ping once a tunnel is up, like the Xray tab.
    var exitIp by rememberSaveable(activeGuid) { mutableStateOf("") }
    LaunchedEffect(activeGuid) {
        val guid = activeGuid ?: return@LaunchedEffect
        delay(1_500L)
        launch { AwgTunnelManager.testPing(context, guid) }
        if (AwgTunnelManager.get(guid)?.routesAllTraffic() != true) return@LaunchedEffect
        var backoffMs = 1_000L
        while (exitIp.isBlank()) {
            val info = withContext(Dispatchers.IO) {
                runCatching { SpeedtestManager.getRemoteIPInfo(direct = true) }.getOrNull()
            }
            if (!info.isNullOrBlank()) {
                exitIp = info
            } else {
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(10_000L)
            }
        }
    }
    var filterOrdinal by rememberSaveable { mutableStateOf(AwgFilter.All.ordinal) }
    val filter = AwgFilter.entries.getOrElse(filterOrdinal) { AwgFilter.All }
    var showAdd by remember { mutableStateOf(false) }
    val query = searchQuery.trim()
    val shown = remember(tunnels, query) {
        tunnels.filter { t ->
            query.isEmpty() ||
                t.name.contains(query, ignoreCase = true) ||
                t.displaySubtitle().contains(query, ignoreCase = true) ||
                t.endpoint.contains(query, ignoreCase = true)
        }
    }
    val filtered = when (filter) {
        AwgFilter.All -> shown
        AwgFilter.WireGuard -> shown.filter { !it.isAmneziaWg() }
        AwgFilter.AmneziaWG -> shown.filter { it.isAmneziaWg() }
    }

    val dimens = LocalXrayDimens.current
    val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val columns = if (xrayWindowHasTwoColumns(windowWidthDp.value)) 2 else 1
    val gridState = rememberLazyGridState()
    Column(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
        Spacer(Modifier.height(headerHeight))
        Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier.fillMaxSize().verticalScrollbar(gridState),
            contentPadding = PaddingValues(
                start = dimens.contentHorizontalPadding,
                end = dimens.contentHorizontalPadding,
                top = dimens.awgListTopPadding,
                bottom = bottomClearance,
            ),
            horizontalArrangement = Arrangement.spacedBy(dimens.listGap),
        ) {
            item(key = "awg-hero", span = { GridItemSpan(maxLineSpan) }) {
                AwgHero(
                    profile = selected,
                    isUp = selected != null && selected.guid == activeGuid,
                    busy = busy,
                    failed = selected != null && selected.guid == failedGuid,
                    exitIp = if (selected?.guid == activeGuid) exitIp else "",
                    stats = if (selected?.guid == activeGuid) liveStats else null,
                    nowMillis = nowMillis,
                    ping = selected?.let { pingResults[it.guid] },
                    dark = dark,
                    onToggle = { if (selected == null) showAdd = true else toggleSelected() },
                    onDetails = { detailGuid = selected?.guid },
                )
            }
            item(key = "awg-filters", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier.fillMaxWidth().padding(top = dimens.serverRowGap),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    XrayFilterPill(stringResource(R.string.xray_all), filter == AwgFilter.All, dark, { filterOrdinal = AwgFilter.All.ordinal })
                    XrayFilterPill("WireGuard", filter == AwgFilter.WireGuard, dark, { filterOrdinal = AwgFilter.WireGuard.ordinal })
                    XrayFilterPill("AmneziaWG", filter == AwgFilter.AmneziaWG, dark, { filterOrdinal = AwgFilter.AmneziaWG.ordinal })
                    Spacer(Modifier.weight(1f))
                    XrayFilterPill(
                        stringResource(R.string.xray_ping_all), false, dark,
                        { AwgTunnelManager.testAllPing(context, filtered.map { it.guid }) },
                    )
                }
            }
            if (filtered.isNotEmpty()) {
                item(key = "awg-tunnels-header", span = { GridItemSpan(maxLineSpan) }) {
                    XrayServersHeader(stringResource(R.string.xray_tunnels), filtered.size, dark)
                }
                gridItems(filtered, key = { it.guid }, contentType = { "awg-row" }) { profile ->
                    val index = filtered.indexOf(profile)
                    Column(Modifier.padding(top = if (columns == 1) 0.dp else dimens.serverRowGap)) {
                        AwgTunnelListRow(
                            profile, profile.guid == selected?.guid, dark, pingResults[profile.guid],
                            unifiedIndex = if (columns == 1) index else -1,
                            lastIndex = filtered.lastIndex,
                            onSelect = { pickedGuid = profile.guid },
                        ) { detailGuid = profile.guid }
                    }
                }
            }
            if (filtered.isEmpty()) {
                item(key = "awg-empty", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = stringResource(
                            if (tunnels.isEmpty()) R.string.xray_no_tunnels_yet_tap_to
                            else R.string.xray_no_matching_tunnels_change_the,
                        ),
                        color = pal.muted,
                        fontSize = dimens.bodyTextSize,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = dimens.emptyStateVerticalPadding),
                    )
                }
            }
        }
        }
    }
    if (showAdd) AwgAddSheet(maxHeight = 480.dp, actions = actions) { showAdd = false }
    detailGuid?.let { guid ->
        tunnels.firstOrNull { it.guid == guid }?.let { profile ->
            AwgTunnelDetailSheet(
                profile, pingResults[guid], actions,
                stats = if (guid == activeGuid) liveStats else null, nowMillis = nowMillis,
                exitIp = if (guid == activeGuid) exitIp else "",
            ) { detailGuid = null }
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
private fun AwgTunnelListRow(profile: AwgTunnelProfile, isSelected: Boolean, dark: Boolean, ping: AwgTunnelManager.AwgPing?, unifiedIndex: Int = -1, lastIndex: Int = -1, onSelect: () -> Unit, onDetail: () -> Unit) {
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
        unifiedCorner = 18.dp,
        isFirstInList = unifiedIndex == 0,
        isLastInList = unifiedIndex >= 0 && unifiedIndex == lastIndex,
        fallbackIconRes = R.drawable.ic_lock_24dp,
        trailing = { AwgPingIndicator(profile, ping, dark) },
    )
}

/**
 * "+" sheet of the tab: Import from file (.conf) / Paste from clipboard / New tunnel / Scan QR code.
 * Same shape, container colour and row component as the Xray tab's import sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AwgAddSheet(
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
                        label = stringResource(R.string.xray_import_from_file_conf),
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = { onDismiss(); actions.onImportFile() },
                    )
                    GlassSheetActionTile(
                        painter = painterResource(R.drawable.ic_lg_content_paste_24dp),
                        label = stringResource(R.string.xray_paste_from_clipboard),
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = { onDismiss(); actions.onImportClipboard() },
                    )
                }
                Spacer(Modifier.height(12.dp))
                GlassSheetGroup {
                    SheetMenuItem(
                        R.drawable.ic_lg_add_circle_outline_24dp,
                        stringResource(R.string.xray_new_tunnel),
                    ) { onDismiss(); actions.onNew() }
                    GlassDivider()
                    SheetMenuItem(
                        R.drawable.ic_lg_qr_code_scanner_24dp,
                        stringResource(R.string.xray_scan_qr_code),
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
) {
    val pal = glassPalette(dark)
    val millis = ping?.millis ?: profile.lastPingMillis
    when {
        ping?.testing == true -> Text(
            "…", color = pal.muted, fontSize = 12.sp,
        )
        millis == null -> Unit
        millis < 0 -> Text(
            stringResource(R.string.xray_no_reply), color = pal.danger, fontSize = 11.sp,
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
    bytes < 1024 * 1024 -> "%.1f KB".format(java.util.Locale.US, bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(java.util.Locale.US, bytes / (1024.0 * 1024))
    else -> "%.2f GB".format(java.util.Locale.US, bytes / (1024.0 * 1024 * 1024))
}

private fun formatDuration(millis: Long): String {
    val totalSec = (millis / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val sec = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

@Composable
private fun formatAgo(epochMillis: Long, nowMillis: Long): String {
    if (epochMillis <= 0) return stringResource(R.string.xray_never)
    val sec = ((nowMillis - epochMillis) / 1000).coerceAtLeast(0)
    return when {
        sec < 5 -> stringResource(R.string.xray_just_now)
        sec < 60 -> stringResource(R.string.xray_seconds_ago, sec.toString())
        sec < 3600 -> stringResource(R.string.xray_minutes_ago, (sec / 60).toString())
        else -> stringResource(R.string.xray_hours_ago, (sec / 3600).toString())
    }
}

/** Previous-UI status card: state, tunnel, live stats and the connect button. */
@Composable
private fun AwgHero(
    profile: AwgTunnelProfile?,
    isUp: Boolean,
    busy: Boolean,
    failed: Boolean,
    exitIp: String,
    stats: AwgLiveStats?,
    nowMillis: Long,
    ping: AwgTunnelManager.AwgPing?,
    dark: Boolean,
    onToggle: () -> Unit,
    onDetails: () -> Unit,
) {
    val pal = glassPalette(dark)
    val glass = rememberLiquidGlassState()
    val connected = isUp && profile != null
    val ipInfo = remember(exitIp) { parseHeroIp(exitIp) }
    val noHandshake = connected && stats != null && stats.latestHandshakeEpochMillis <= 0L &&
        profile?.lastConnectedTime?.let { nowMillis - it >= 15_000L } == true
    val state = stringResource(
        when {
            busy -> if (isUp) R.string.xray_disconnecting else R.string.xray_connecting
            connected && noHandshake -> R.string.xray_no_handshake
            connected -> R.string.xray_connected
            failed -> R.string.xray_connection_failed
            else -> R.string.xray_not_connected
        },
    )
    val button = stringResource(
        when {
            busy && isUp -> R.string.xray_disconnecting_short
            busy -> R.string.xray_connecting_short
            isUp -> R.string.xray_disconnect
            else -> R.string.xray_connect
        },
    )
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(pal.card)
            .border(1.dp, pal.hairline, RoundedCornerShape(22.dp))
            .then(if (connected && !busy) Modifier.clickable { onDetails() } else Modifier)
            .padding(16.dp),
    ) {
        Text(state, color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(
            listOfNotNull(
                profile?.displayTitle(),
                profile?.displaySubtitle(),
                profile?.lastConnectedTime?.takeIf { isUp }?.let { formatDuration(nowMillis - it) },
                ipInfo.ip.takeIf { connected && it.isNotBlank() }?.let { "\u2066$it\u2069" },
                ping?.millis?.takeIf { it >= 0 }?.let { "\u2066$it ms\u2069" },
            ).joinToString(" · "),
            color = pal.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth()) {
            AwgStatCell(stringResource(R.string.xray_download), stats?.let { formatBytes(it.rxBytes) } ?: "—", dark, Modifier.weight(1f))
            AwgStatCell(stringResource(R.string.xray_upload), stats?.let { formatBytes(it.txBytes) } ?: "—", dark, Modifier.weight(1f))
            AwgStatCell(stringResource(R.string.xray_last_handshake), stats?.let { formatAgo(it.latestHandshakeEpochMillis, nowMillis) } ?: "—", dark, Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        HeroConnectButton(
            kind = when {
                busy && isUp -> HeroButtonKind.DISCONNECTING
                busy -> HeroButtonKind.CONNECTING
                isUp -> HeroButtonKind.DISCONNECT
                failed -> HeroButtonKind.RETRY
                else -> HeroButtonKind.CONNECT
            },
            label = button,
            onClick = { if (!busy) onToggle() },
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

/** True when the tunnel is the default route, so a public-IP lookup really shows its exit. */
private fun AwgTunnelProfile.routesAllTraffic(): Boolean =
    allowedIPs.split(',').any { it.trim() == "0.0.0.0/0" }

/** Tunnel details (chevron / long-press): the same sheet as the Xray tab. Rename and delete live in the editor. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AwgTunnelDetailSheet(
    profile: AwgTunnelProfile,
    ping: AwgTunnelManager.AwgPing?,
    actions: AwgTabActions,
    stats: AwgLiveStats?,
    nowMillis: Long,
    exitIp: String,
    onDismiss: () -> Unit,
) {
    val millis = ping?.millis ?: profile.lastPingMillis
    DetailsSheet(
        title = profile.displayTitle(),
        rows = listOf(
            (stringResource(R.string.xray_address)) to profile.endpoint.ifBlank { "\u2014" },
            (stringResource(R.string.xray_port)) to
                if (profile.endpoint.isBlank()) "\u2014" else profile.endpointPort.toString(),
            (stringResource(R.string.xray_protocol)) to profile.displaySubtitle(),
            (stringResource(R.string.xray_latency)) to when {
                millis == null -> "\u2014"
                millis < 0 -> stringResource(R.string.xray_no_reply_title)
                else -> "$millis ms"
            },
        ) + (if (exitIp.isBlank()) emptyList<Pair<String, String>>() else listOf(
            stringResource(R.string.xray_ip_address) to "\u2066${parseHeroIp(exitIp).ip}\u2069",
        )) + if (stats == null) emptyList() else listOf(
            stringResource(R.string.xray_download) to formatBytes(stats.rxBytes),
            stringResource(R.string.xray_upload) to formatBytes(stats.txBytes),
            stringResource(R.string.xray_last_handshake) to
                formatAgo(stats.latestHandshakeEpochMillis, nowMillis),
        ),
        onDismiss = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        onEdit = { onDismiss(); actions.onEdit(profile.guid) },
    )
}
