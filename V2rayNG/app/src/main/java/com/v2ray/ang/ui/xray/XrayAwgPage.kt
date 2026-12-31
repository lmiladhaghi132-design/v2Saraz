package com.v2ray.ang.ui.xray

import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.os.ConfigurationCompat
import com.v2ray.ang.handler.SpeedtestManager
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.Icons
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.TextButton
import com.v2ray.ang.ui.glass.rememberReducedMotion
import com.v2ray.ang.ui.glass.liquidGlassSource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
/**
 * AmneziaWG tab, laid out like the Xray tab: Dynamic Island, orb connect button, then one
 * collapsible group card per protocol. Tap a row to select, tap the island for details.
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
    var amneziaExpanded by rememberSaveable { mutableStateOf(true) }
    var wireGuardExpanded by rememberSaveable { mutableStateOf(true) }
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
    val (amnezia, wireGuard) = shown.partition { it.isAmneziaWg() }

    val dimens = LocalXrayDimens.current
    val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val columns = if (xrayWindowHasTwoColumns(windowWidthDp.value)) 2 else 1
    val gridState = rememberLazyGridState()
    Column(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
        Spacer(Modifier.height(headerHeight))
        SheetScrollFadeBox(
            gridState,
            modifier = Modifier.fillMaxSize(),
            fadeColor = pal.background,
            bottomInset = bottomClearance,
            alwaysShowBottomFade = true,
        ) {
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
            listOf(
                Triple("AmneziaWG", amnezia, amneziaExpanded),
                Triple("WireGuard", wireGuard, wireGuardExpanded),
            ).forEach { (title, list, userExpanded) ->
                if (list.isEmpty()) return@forEach
                // A search always shows its matches.
                val expanded = userExpanded || query.isNotEmpty()
                item(key = "awg-group-$title", span = { GridItemSpan(maxLineSpan) }) {
                    AwgGroupHeader(
                        title = title,
                        count = list.size,
                        expanded = expanded,
                        attached = expanded && columns == 1,
                        dark = dark,
                        onToggle = {
                            if (title == "AmneziaWG") amneziaExpanded = !amneziaExpanded
                            else wireGuardExpanded = !wireGuardExpanded
                        },
                        onPingAll = { AwgTunnelManager.testAllPing(context, list.map { it.guid }) },
                    )
                }
                if (expanded) {
                    gridItems(list, key = { it.guid }, contentType = { "awg-row" }) { profile ->
                        val index = list.indexOf(profile)
                        Column(Modifier.animateItem().padding(top = if (columns == 1) 0.dp else dimens.serverRowGap)) {
                            AwgTunnelListRow(
                                profile, profile.guid == selected?.guid, dark, pingResults[profile.guid],
                                // In one column the rows continue the header card.
                                unifiedIndex = if (columns == 1) index + 1 else -1,
                                lastIndex = list.size,
                                onSelect = { pickedGuid = profile.guid },
                            ) { detailGuid = profile.guid }
                        }
                    }
                }
            }
            if (shown.isEmpty()) {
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

/** Group card in the style of the Xray subscription cards. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AwgGroupHeader(
    title: String,
    count: Int,
    expanded: Boolean,
    attached: Boolean,
    dark: Boolean,
    onToggle: () -> Unit,
    onPingAll: () -> Unit,
) {
    val pal = glassPalette(dark)
    val corner = 18.dp
    val shape = if (attached) RoundedCornerShape(topStart = corner, topEnd = corner)
    else RoundedCornerShape(corner)
    var menu by remember { mutableStateOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(
        Modifier.padding(top = LocalXrayDimens.current.serverRowGap)
            .fillMaxWidth()
            .clip(shape)
            .background(pal.card)
            .border(1.dp, pal.hairline, shape),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(role = Role.Button, onClick = onToggle, onLongClick = { menu = true })
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.xray_tunnels) + " • " + count, color = pal.muted, fontSize = 11.sp)
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.MoreHoriz, stringResource(R.string.xray_more_actions), Modifier.size(21.dp), pal.muted)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.xray_ping_all)) },
                        onClick = { menu = false; onPingAll() },
                    )
                }
            }
            IconButton(onClick = onToggle, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Filled.KeyboardArrowRight,
                    stringResource(if (expanded) R.string.xray_collapse_servers else R.string.xray_expand_servers),
                    Modifier.size(30.dp)
                        .background(pal.ink.copy(alpha = 0.06f), RoundedCornerShape(15.dp))
                        .padding(4.dp)
                        .rotate(if (expanded) 90f else if (rtl) 180f else 0f),
                    pal.muted,
                )
            }
        }
        if (attached) {
            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp).height(1.dp).background(pal.hairline))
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

/** Same top block and island states as the Xray tab: Dynamic Island over the orb button. */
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
    val reduced = rememberReducedMotion()
    val glass = rememberLiquidGlassState()
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current).get(0) ?: Locale.US
    val connected = isUp && profile != null
    val ipInfo = remember(exitIp) { parseHeroIp(exitIp) }
    val maskedIp = maskIp(ipInfo.ip)
    val fullTunnel = profile?.routesAllTraffic() == true
    var ipUnavailable by remember { mutableStateOf(false) }
    LaunchedEffect(connected, maskedIp == null, profile?.guid) {
        ipUnavailable = false
        if (connected && maskedIp == null) {
            delay(IslandIpGiveUpMs)
            ipUnavailable = true
        }
    }
    val elapsed = profile?.lastConnectedTime?.let { ((nowMillis - it) / 1000).coerceAtLeast(0) } ?: 0L
    // The interface can be up while the server never answers.
    val noHandshake = connected && stats != null && stats.latestHandshakeEpochMillis <= 0L && elapsed >= 15
    val island = when {
        busy -> IslandContent(
            if (isUp) "disconnecting" else "connecting", null, null,
            stringResource(if (isUp) R.string.xray_disconnecting_short else R.string.xray_connecting_short),
            null, pal.amber, busy = true,
        )
        connected && profile != null -> {
            val pingBusy = ping?.testing == true
            val pingDead = !pingBusy && (ping?.millis ?: 0L) < 0L
            IslandContent(
                key = "connected",
                flagIso = ipInfo.countryCode,
                flagEmoji = ipInfo.flag.takeIf { it.isNotBlank() },
                primary = "\u2068" + (ipInfo.countryCode?.let { countryName(it, locale) ?: it }
                    ?: profile.displayTitle()) + "\u2069",
                secondary = when {
                    noHandshake -> stringResource(R.string.xray_no_handshake)
                    !fullTunnel -> stringResource(R.string.xray_split_tunnel)
                    maskedIp != null -> maskedIp
                    ipUnavailable -> stringResource(R.string.xray_ip_unavailable)
                    else -> stringResource(R.string.xray_checking_ip)
                },
                trailing = when {
                    pingBusy -> stringResource(R.string.xray_pinging)
                    pingDead -> stringResource(R.string.connection_pill_no_response)
                    else -> ping?.millis?.let { "\u2066$it ms\u2069" }
                },
                dot = if (pingDead || noHandshake) pal.amber else pal.navSelected,
                showTimer = true,
                warning = pingDead || noHandshake || (fullTunnel && maskedIp == null && ipUnavailable),
            )
        }
        failed -> IslandContent(
            "failed", null, null, stringResource(R.string.xray_connection_failed), null, pal.danger,
        )
        ping?.testing == true -> IslandContent(
            "testing", null, null, stringResource(R.string.xray_testing), null, pal.amber, busy = true,
        )
        else -> IslandContent(
            "idle", null, null, stringResource(R.string.xray_not_connected_title), null, pal.muted,
        )
    }
    val kind = when {
        busy && isUp -> HeroButtonKind.DISCONNECTING
        busy -> HeroButtonKind.CONNECTING
        isUp -> HeroButtonKind.DISCONNECT
        failed -> HeroButtonKind.RETRY
        else -> HeroButtonKind.CONNECT
    }
    val action = stringResource(if (isUp) R.string.xray_disconnect else R.string.xray_connect)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val glow = when {
            busy -> pal.amber
            isUp -> pal.accent
            failed -> pal.danger
            else -> pal.muted
        }
        Box(
            Modifier.matchParentSize().liquidGlassSource(glass).drawBehind {
                val radius = size.minDimension * 0.6f
                drawCircle(
                    Brush.radialGradient(
                        listOf(glow.copy(alpha = 0.16f), Color.Transparent),
                        center = center, radius = radius,
                    ),
                    radius = radius,
                )
            },
        )
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            DynamicIslandPill(
                island, { elapsed }, pal, reduced,
                onTap = if (connected && !busy) onDetails else null,
            )
            Spacer(Modifier.height(6.dp))
            HeroOrbButton(
                kind = kind, onClick = { if (!busy) onToggle() }, glass = glass, dark = dark,
                animate = !reduced, contentDescription = action, stateText = island.primary,
            )
        }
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
