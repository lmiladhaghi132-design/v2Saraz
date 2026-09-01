package com.v2ray.ang.ui.main

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.ui.compose.GlassSheetTitle
import com.v2ray.ang.ui.compose.colorFabActive
import com.v2ray.ang.ui.compose.glassInkSoft
import com.v2ray.ang.ui.compose.glassSurface
import com.v2ray.ang.ui.compose.isPersianLocale
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Concept-driven replacement for the old [GroupTabBar] row: a single box that
 * shows the active subscription/group and opens a bottom sheet to switch
 * between them, sitting in the same row as compact Sort/Ping/Update icons.
 *
 * The sheet also shows each subscription's quota/expiry row (the box that
 * used to sit on the main screen), so picking a subscription shows its
 * remaining traffic at a glance.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupSelectorBar(
    groups: List<GroupMapItem>,
    selectedIndex: Int,
    mainViewModel: MainViewModel,
    onSelectGroup: (Int) -> Unit,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier,
    isTesting: Boolean = false,
    subscriptionInfoByGroup: Map<String, SubscriptionInfoUi> = emptyMap(),
    // True on short/landscape screens: trims padding/sizes so the row takes
    // less vertical space, same contract as the other compact bars.
    compact: Boolean = false
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val persian = isPersianLocale()
    var sheetVisible by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Same sizing/shape/color pattern as MainTopBar's +/⋮ ModalBottomSheets,
    // so every sheet in the app reaches the bottom of the screen the same way.
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    val screenHeightDp = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val maxSheetHeight =
        (screenHeightDp - statusBarHeight - navBarHeight - 20.dp) * 0.72f
    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val sheetContainerColor = if (isLight) Color.White.copy(alpha = 0.97f) else Color(0xFF1B1F27).copy(alpha = 0.97f)
    val sheetShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    val safeIndex = selectedIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
    val selectedGroup = groups.getOrNull(safeIndex)
    if (compact) {
        // Landscape / short screens: CircleActionButton renders as a wider
        // icon+label pill here (showLabel = compact), so box + all three
        // buttons can exceed the available width. weight() doesn't work
        // inside a scrollable Row (unbounded width), so the box gets a
        // bounded width instead and the whole bar scrolls horizontally
        // when it doesn't fit, rather than squishing or clipping.
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GroupSelectorBox(
                group = selectedGroup,
                serverFlowProvider = selectedGroup?.let { g -> { mainViewModel.serversForGroup(g.id) } },
                placeholder = if (persian) "انتخاب سابسکریپشن" else "Select subscription",
                onClick = { sheetVisible = true },
                compact = true,
                modifier = Modifier.widthIn(min = 130.dp, max = 220.dp)
            )
            GroupSelectorBarButtons(
                persian = persian,
                isTesting = isTesting,
                onAction = onAction,
                showLabel = true
            )
        }
    } else {
        // Normal portrait: plain icon-only circles at a fixed small size, so
        // the box (weight = 1f) always has enough room left over and just
        // truncates its text with an ellipsis -- this never overflows, so no
        // scroll needed.
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GroupSelectorBox(
                group = selectedGroup,
                serverFlowProvider = selectedGroup?.let { g -> { mainViewModel.serversForGroup(g.id) } },
                placeholder = if (persian) "انتخاب سابسکریپشن" else "Select subscription",
                onClick = { sheetVisible = true },
                compact = false,
                modifier = Modifier.weight(1f)
            )
            GroupSelectorBarButtons(
                persian = persian,
                isTesting = isTesting,
                onAction = onAction,
                showLabel = false
            )
        }
    }
    if (sheetVisible) {
        ModalBottomSheet(
            onDismissRequest = { sheetVisible = false },
            sheetState = sheetState,
            shape = sheetShape,
            containerColor = sheetContainerColor,
            tonalElevation = 0.dp
        ) {
            Box(
                Modifier
                    .heightIn(max = maxSheetHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp)
            ) {
                Column {
                    GlassSheetTitle(text = if (persian) "انتخاب سابسکریپشن" else "Select subscription")
                    groups.forEachIndexed { index, group ->
                        GroupSelectorSheetRow(
                            group = group,
                            selected = index == safeIndex,
                            serverFlowProvider = { mainViewModel.serversForGroup(group.id) },
                            info = subscriptionInfoByGroup[group.id],
                            onClick = {
                                onSelectGroup(index)
                                sheetVisible = false
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                createOrUpdateSmartPolicyGroup(
                                    context = context,
                                    subscriptionId = group.id,
                                    subRemarks = group.remarks,
                                    onComplete = { mainViewModel.onAction(MainAction.RefreshGroups) }
                                )
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

/** The Sort/Ping/Update buttons shared by both the scrollable (compact) and
 * weight-based (normal portrait) layouts of [GroupSelectorBar]. */
@Composable
private fun GroupSelectorBarButtons(
    persian: Boolean,
    isTesting: Boolean,
    onAction: (MainAction) -> Unit,
    showLabel: Boolean
) {
    CircleActionButton(
        icon = painterResource(R.drawable.ic_lg_sort_standard_24dp),
        label = if (persian) "مرتب‌سازی" else "Sort",
        contentDescription = if (persian) "مرتب‌سازی" else "Sort",
        onClick = { onAction(MainAction.SortByTestResults) },
        showLabel = showLabel
    )
    CircleActionButton(
        icon = painterResource(R.drawable.ic_lg_speed_24dp),
        label = if (isTesting) (if (persian) "توقف" else "Stop") else (if (persian) "پینگ" else "Ping"),
        contentDescription = if (isTesting) (if (persian) "توقف تست" else "Stop test") else (if (persian) "پینگ" else "Ping"),
        onClick = { onAction(if (isTesting) MainAction.CancelTesting else MainAction.TestRealAllServers) },
        isSpinning = isTesting,
        showStop = isTesting,
        showLabel = showLabel
    )
    CircleActionButton(
        icon = painterResource(R.drawable.ic_lg_sync_standard_24dp),
        label = if (persian) "به‌روزرسانی" else "Update",
        contentDescription = if (persian) "به‌روزرسانی" else "Update",
        onClick = { onAction(MainAction.UpdateSubscriptions) },
        showLabel = showLabel
    )
}

@Composable
private fun GroupSelectorBox(
    group: GroupMapItem?,
    serverFlowProvider: (() -> StateFlow<List<ServersCache>>)?,
    placeholder: String,
    onClick: () -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val servers: List<ServersCache> = if (serverFlowProvider != null) {
        val flow = remember(group?.id) { serverFlowProvider() }
        flow.collectAsStateWithLifecycle().value
    } else {
        emptyList()
    }
    Row(
        modifier = modifier
            .height(if (compact) 34.dp else 44.dp)
            .glassSurface(shape = RoundedCornerShape(14.dp), elevated = false, strength = 0.72f)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 10.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 8.dp else 9.dp)
                .clip(CircleShape)
                .background(colorFabActive)
        )
        Text(
            text = group?.remarks?.takeIf { it.isNotEmpty() } ?: placeholder,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = if (compact) 13.sp else 14.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (group != null && group.id.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colorFabActive.copy(alpha = 0.14f))
                    .padding(horizontal = 7.dp, vertical = 1.dp)
            ) {
                Text(
                    text = servers.size.toString(),
                    color = colorFabActive,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
        Icon(
            painter = painterResource(R.drawable.ic_expand_more_24dp),
            contentDescription = null,
            modifier = Modifier.size(if (compact) 16.dp else 18.dp),
            tint = glassInkSoft()
        )
    }
}

/**
 * One subscription row inside the "Select subscription" sheet: dot + remarks +
 * config count, and -- when the subscription carries quota/expiry metadata --
 * the same quota bar + expiry line that used to live on the main screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupSelectorSheetRow(
    group: GroupMapItem,
    selected: Boolean,
    serverFlowProvider: () -> StateFlow<List<ServersCache>>,
    info: SubscriptionInfoUi?,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val serverFlow = remember(group.id) { serverFlowProvider() }
    val servers by serverFlow.collectAsStateWithLifecycle()
    val accent = colorFabActive
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) accent.copy(alpha = 0.14f) else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = if (group.id.isEmpty()) null else onLongClick
            )
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (selected) accent else glassInkSoft().copy(alpha = 0.35f))
            )
            Text(
                text = group.remarks,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (group.id.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = servers.size.toString(),
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
        if (info != null) {
            Spacer(Modifier.height(8.dp))
            SubscriptionQuotaRow(info = info)
        }
    }
}

/**
 * Quota/expiry summary shown under a subscription row in the "Select
 * subscription" sheet -- the thin usage bar plus expiry line that used to
 * live on the main screen, now folded into the group picker itself.
 */
@Composable
private fun SubscriptionQuotaRow(info: SubscriptionInfoUi) {
    val persian = isPersianLocale()
    val accent = colorFabActive
    val hasUpload = info.uploadBytes >= 0L
    val hasDownload = info.downloadBytes >= 0L
    // Only sum the parts the provider actually sent; a missing (-1) field
    // shouldn't silently read as "0 used".
    val usedBytes = (if (hasUpload) info.uploadBytes else 0L) + (if (hasDownload) info.downloadBytes else 0L)
    val hasUsedData = hasUpload || hasDownload
    val hasQuota = info.totalBytes > 0L
    // usedPercent = (usedTraffic / totalTraffic) * 100, clamped to [0, 100].
    val usedPercent = if (hasQuota) {
        ((usedBytes.toFloat() / info.totalBytes.toFloat()) * 100f).coerceIn(0f, 100f)
    } else {
        0f
    }
    val usageFraction = usedPercent / 100f
    val nearLimit = hasQuota && usageFraction >= 0.9f
    val barColor = if (nearLimit) Color(0xFFD1534A) else accent
    val labelFontSize = 11.5.sp
    var wroteFirstLine = false

    Column(modifier = Modifier.fillMaxWidth()) {
        if (hasQuota) {
            // Full case: real used + total bytes are both known -> bar + "X/Y" + "P% Used".
            LinearProgressIndicator(
                progress = { usageFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(50)),
                color = barColor,
                trackColor = glassInkSoft().copy(alpha = 0.14f),
                // Material3 1.3+ draws a stop-indicator dot at the track's end
                // by default (the M3 Expressive spec). The small gap before it
                // looks fine here; only the floating end dot needs switching
                // off, since this is a plain usage bar, not a stepper.
                drawStopIndicator = {}
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${usedBytes.toTrafficString()} / ${info.totalBytes.toTrafficString()} " +
                    "\u2022 ${formatPercent(usedPercent)}% " + (if (persian) "مصرف‌شده" else "Used"),
                color = glassInkSoft(),
                fontSize = labelFontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            wroteFirstLine = true
        } else if (hasUsedData) {
            // Provider only tells us usage, not a cap -- show what's real,
            // don't invent a percentage or a fake total.
            Text(
                text = (if (persian) "مصرف: " else "Used: ") + usedBytes.toTrafficString(),
                color = glassInkSoft(),
                fontSize = labelFontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            wroteFirstLine = true
        }
        if (info.expireEpochSeconds > 0L) {
            if (wroteFirstLine) Spacer(Modifier.height(2.dp))
            val expiryText = remember(info.expireEpochSeconds) {
                SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(info.expireEpochSeconds * 1000L))
            }
            Text(
                text = (if (persian) "انقضا: " else "Expires: ") + expiryText,
                color = glassInkSoft(),
                fontSize = labelFontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Renders a 0-100 percent as a compact integer string ("35"), never showing decimals. */
private fun formatPercent(percent: Float): String = percent.toInt().toString()

/**
 * Sort/Ping/Update action button. Renders as a plain icon-only circle normally
 * (the concept's small round buttons), or -- when [showLabel] is true, used in
 * landscape where there's width to spare -- as an icon+label pill instead.
 */
@Composable
private fun CircleActionButton(
    icon: androidx.compose.ui.graphics.painter.Painter,
    contentDescription: String,
    onClick: () -> Unit,
    isSpinning: Boolean = false,
    // While the ring spins, draw a fixed red stop glyph in its center so a
    // running test reads as "tap to stop" instead of a passive spinner.
    showStop: Boolean = false,
    label: String = "",
    showLabel: Boolean = false
) {
    val iconSize = 18.dp
    @Composable
    fun ButtonIcon() {
        if (isSpinning) {
            val infiniteSpin = rememberInfiniteTransition(label = "groupSelectorPillSpin")
            val spin by infiniteSpin.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 800, easing = LinearEasing),
                ),
                label = "groupSelectorPillSpinProgress"
            )
            Box(modifier = Modifier.size(iconSize)) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = spin }
                ) {
                    val stroke = 2.2.dp.toPx()
                    drawCircle(
                        color = Color(0xFF2FB26A).copy(alpha = 0.3f),
                        radius = (size.minDimension - stroke) / 2f,
                        style = Stroke(width = stroke)
                    )
                    drawArc(
                        color = Color(0xFF2FB26A),
                        startAngle = -90f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
                if (showStop) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(7.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0xFFD1534A))
                    )
                }
            }
        } else {
            Icon(
                painter = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
            )
        }
    }
    if (showLabel) {
        Row(
            modifier = Modifier
                .height(34.dp)
                .glassSurface(shape = RoundedCornerShape(17.dp), elevated = false, strength = 0.55f)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ButtonIcon()
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(44.dp)
                .glassSurface(shape = CircleShape, elevated = false, strength = 0.55f)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            ButtonIcon()
        }
    }
}