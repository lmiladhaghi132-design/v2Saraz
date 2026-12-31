package com.v2ray.ang.ui.xray

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import com.v2ray.ang.ui.glass.glassClickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.glass.GlassPalette
import com.v2ray.ang.ui.glass.GlassSpinner
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.rememberGlassIndication
import com.v2ray.ang.ui.glass.rememberReducedMotion
import com.v2ray.ang.ui.glass.GlassTokens
import androidx.compose.ui.graphics.Brush
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val RowShape = RoundedCornerShape(22.dp)
internal val RowHeight = 56.dp

/**
 * Swipe feel, tuned on the emulator: the old values (24dp dead zone + 80% follow +
 * 55% open threshold) needed ~150dp of finger travel just to keep the tray open,
 * which felt stiff. Now the row starts moving after a short dead zone (still enough
 * that a brush while scrolling never opens it), follows the finger almost 1:1, and
 * a moderate drag or a quick flick settles it open; closing is equally easy.
 */
private val SwipeLockSlop = 6.dp           // horizontal travel that locks the swipe (below system touch slop)
private const val SwipeResistance = 1f     // row follows the finger 1:1, no drag weight
private const val SwipeOpenFraction = 0.22f  // from rest: release past 22% of the tray to keep it open
private const val SwipeCloseFraction = 0.78f // from open: release below 78% of the tray to close it
private const val SwipeFlingVelocityPx = 400f // logical px/s: a flick this fast opens/closes regardless of position


/** Ping colors, same thresholds as the old badge (300 / 800 / 1500 ms), mapped onto the design palette. */
private fun pingColor(pal: GlassPalette, millis: Long, failed: Boolean): Color = when {
    failed -> pal.danger
    millis == 0L -> pal.muted
    millis < 300L -> pal.accent
    millis < 1500L -> pal.amber   // 300-799 and 800-1499 share amber (the palette has no orange)
    else -> pal.danger
}

/**
 * Colored dot, NO pill behind it. The numeric value is hidden by default
 * ([AppConfig.PREF_SHOW_PING_NUMBERS] off): the dot color carries the quality and the
 * exact number lives in the detail sheet. Screen readers always get the value.
 */
@Composable
private fun PingIndicator(
    testResult: String,
    testDelayMillis: Long,
    isTesting: Boolean,
    pal: GlassPalette,
    reduced: Boolean,
) {
    // Never tested: emit nothing, so the row's spacing does not reserve a slot.
    if (!isTesting && testResult.isBlank() && testDelayMillis == 0L) return
    Crossfade(
        targetState = Triple(isTesting, testResult, testDelayMillis),
        animationSpec = if (reduced) snap() else tween(220),
        label = "rowPing",
    ) { (testing, result, millis) ->
        PingContent(result, millis, testing, pal, reduced)
    }
}

@Composable
private fun PingContent(
    testResult: String,
    testDelayMillis: Long,
    isTesting: Boolean,
    pal: GlassPalette,
    reduced: Boolean,
) {
    if (isTesting) {
        GlassSpinner(pal.muted, reduced, 14.dp, 2f)
        return
    }
    val trimmed = testResult.trim()
    val failed = testDelayMillis < 0L || trimmed == "-1ms" || trimmed == "-1 ms"
    if (trimmed.isEmpty() && testDelayMillis == 0L) return // never tested: show nothing
    val label = if (failed) "\u2715" else trimmed
    if (label.isEmpty()) return
    val color = pingColor(pal, testDelayMillis, failed)
    // Read on every recomposition (not remembered): returning from Settings refreshes
    // the list via SettingsChangeManager, so the toggle applies without a restart.
    val showNumbers = MmkvManager.decodeSettingsBool(AppConfig.PREF_SHOW_PING_NUMBERS, false)
    val description = when {
        failed -> "Ping failed"
        testDelayMillis > 0L -> "Ping $testDelayMillis ms"
        else -> "Ping $label"
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Box(Modifier.size(if (showNumbers) 7.dp else 8.dp).background(color, CircleShape))
        if (showNumbers) {
            Spacer(Modifier.width(6.dp))
            Text(label, color = color, fontSize = LocalXrayDimens.current.serverRowSubtitleSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/**
 * One swipe action: FLAT cell (no saturated block). Label in ink, icon in [iconTint]; [fill] is
 * Transparent except for the destructive action. Min touch height = the row height (64 dp).
 */
@Composable
private fun SwipeAction(
    label: String,
    iconRes: Int,
    iconTint: Color,
    fill: Color,
    pal: GlassPalette,
    modifier: Modifier,
    /** 0..1 reveal progress of this cell as the tray opens (staggered by the caller). */
    reveal: Float = 1f,
    reduced: Boolean = false,
    /** Direction the cell slides in from, in px at reveal=0 (sign = physical side). */
    slideFromPx: Float = 0f,
    onClick: () -> Unit,
) {
    val r = reveal.coerceIn(0f, 1f)
    Box(
        modifier.fillMaxHeight().background(fill)
            .graphicsLayer {
                // Tray opening animation, driven by the swipe offset itself so it
                // tracks the finger and settles with the row spring. Reduced
                // motion: plain fade, no scale/slide/stagger.
                alpha = r
                if (!reduced) {
                    val scale = 0.88f + 0.12f * r
                    scaleX = scale
                    scaleY = scale
                    translationX = slideFromPx * (1f - r)
                }
            }
            .glassClickable(androidx.compose.ui.graphics.RectangleShape, pal.dark, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(iconRes), contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(3.dp))
            Text(
                label, color = pal.ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

@Composable
private fun SwipeDivider(pal: GlassPalette, reveal: Float = 1f) {
    Box(Modifier.width(1.dp).fillMaxHeight()
        .graphicsLayer { alpha = reveal.coerceIn(0f, 1f) }
        .background(pal.hairline))
}

/** Staggered per-cell reveal: cell [index] starts a little after the previous one. */
private fun staggeredReveal(progress: Float, index: Int, reduced: Boolean): Float {
    if (reduced) return progress.coerceIn(0f, 1f)
    val start = index * 0.12f
    return ((progress - start) / (1f - start)).coerceIn(0f, 1f)
}

/**
 * One row of the server list (flat card, 64dp, radius 22). Keeps every behavior of the old row:
 * tap = select, swipe right = Pin / Test / Share (Auto: Share only), swipe left = Delete, chevron = info,
 * pinned marker. The Auto row never expands: its live details live on the hero card.
 * Long-press drag-reorder is applied by the caller (ReorderableListItem), same as before.
 *
 * @param compactCell two-column portrait cell: no tile and no ping, like the old layout.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun XrayServerRow(
    remarks: String,
    /** Second line under the name: the protocol (e.g. "VLESS / XHTTP / Reality"), not the address. */
    subtitle: String,
    testResult: String,
    testDelayMillis: Long,
    isSelected: Boolean,
    isPinned: Boolean,
    isTesting: Boolean,
    isAutoGroup: Boolean,
    subscriptionRemarks: String,
    dark: Boolean,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onRemove: () -> Unit,
    onInfo: () -> Unit,
    onPing: () -> Unit,
    onPin: () -> Unit,
    modifier: Modifier = Modifier,
    swipeEnabled: Boolean = true,
    compactCell: Boolean = false,
    /** Compact single-pane in a narrow window: smaller tile and paddings, no second line, 2-line name. */
    narrow: Boolean = false,
    /** With [narrow]: very narrow window, drop the flag tile of server rows (the name needs the room). */
    hideFlag: Boolean = false,
    autoTitle: String = "Auto",
    autoSubtitle: String = "Automatically selects the best available connection",
    /** Replaces the ping indicator (e.g. the AmneziaWG connect toggle). Null = unchanged behavior. */
    trailing: (@Composable () -> Unit)? = null,
    /** false = no trailing chevron (rows whose tap already opens the details). */
    showInfo: Boolean = true,
    /** Glyph for the neutral tile when the name has no flag. */
    fallbackIconRes: Int = R.drawable.ic_lg_language_24dp,
    /** This row's id for "one open row at a time". Null = this row does not take part (no coordination). */
    swipeKey: String? = null,
    /** Id of the row that currently owns the open swipe tray; every other row closes itself. */
    openSwipeKey: String? = null,
    /** Called once per drag, the moment this row starts to reveal its actions. */
    onSwipeOpen: () -> Unit = {},
    /** Unified single-surface list: rows share one container, hairline dividers between them. */
    unified: Boolean = false,
    isFirstInList: Boolean = false,
    isLastInList: Boolean = false,
    /** Next row is selected: hide this row's divider so no line touches the selected tint. */
    nextIsSelected: Boolean = false,
    nextIsSwiping: Boolean = false,
    /** Long-press action (e.g. tunnel details); null = plain click only. */
    onLongClick: (() -> Unit)? = null,
    /** Happ-style sectioned-list row: rectangular flag, larger title, faint chevron, 54dp. */
    happStyle: Boolean = false,
    /** Corner radius of the unified container this row belongs to. */
    unifiedCorner: androidx.compose.ui.unit.Dp = 22.dp,
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val dimens = LocalXrayDimens.current
    val infoTouchSize = if (narrow) 40.dp else 48.dp

    val leftActionsWidth = if (isAutoGroup) 72.dp else 186.dp   // Auto: Share only; else Pin | Test | Share
    val rightActionsWidth = if (isAutoGroup) 0.dp else 72.dp   // Delete (never for Auto)
    val leftLimitPx = with(density) { leftActionsWidth.toPx() }
    val rightLimitPx = with(density) { rightActionsWidth.toPx() }
    // LOGICAL offset: positive always reveals Pin/Test/Share, whichever physical side that is.
    val offsetX = remember { Animatable(0f) }
    val actionsRevealed = remember { derivedStateOf { offsetX.value != 0f } }.value
    val deleteSide = remember { derivedStateOf { offsetX.value < 0f } }.value
    fun settleTo(target: Float) {
        // Softer than the old 380 stiffness: settles naturally without a hard snap,
        // damping 0.88 keeps overshoot to a barely-visible ease (no bounce glitch).
        scope.launch { offsetX.animateTo(target, spring(dampingRatio = 0.92f, stiffness = 220f)) }
    }

    // Another row took over (or the list scrolled and cleared the owner): close this one.
    LaunchedEffect(openSwipeKey) {
        if (swipeKey != null && openSwipeKey != swipeKey && offsetX.value != 0f) settleTo(0f)
    }

    val interaction = remember { MutableInteractionSource() }
    // Selection: the tint fades and the bar grows from the middle with a soft spring.
    val selection = animateFloatAsState(
        if (isSelected) 1f else 0f,
        if (reduced) snap() else spring(dampingRatio = 0.7f, stiffness = 380f),
        label = "rowSelection",
    )
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = animateFloatAsState(
        if (pressed && !reduced) 0.975f else 1f,
        spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "rowPress",
    )
    // Unified list: only the outer corners of the whole container are rounded
    // (first row top, last row bottom); middle rows are plain rectangles so the
    // rows read as one surface instead of separate cards.
    val rowShape = if (!unified) RowShape else RoundedCornerShape(
        topStart = if (isFirstInList) unifiedCorner else 0.dp,
        topEnd = if (isFirstInList) unifiedCorner else 0.dp,
        bottomStart = if (isLastInList) unifiedCorner else 0.dp,
        bottomEnd = if (isLastInList) unifiedCorner else 0.dp,
    )
    val indication = rememberGlassIndication(rowShape, dark, reduced)
    val parsed = remember(remarks) { parseRemarks(remarks) }


    Box(modifier.fillMaxWidth().clip(rowShape)) {
        // Swipe actions are built only while the row is actually swiped (no overdraw at rest).
        if (swipeEnabled && actionsRevealed) {
            // Flat tray: faint ink tint + the same hairline outline as the row. No colored blocks.
            // Reveal progress per side, from the live swipe offset: the tray
            // cells fade/scale/slide in staggered as the row follows the
            // finger, and settle with the same spring on release.
            val leftProgress = if (leftLimitPx > 0f) (offsetX.value / leftLimitPx).coerceIn(0f, 1f) else 0f
            val rightProgress = if (rightLimitPx > 0f) (-offsetX.value / rightLimitPx).coerceIn(0f, 1f) else 0f
            val slidePx = with(density) { 14.dp.toPx() }
            Row(
                Modifier.matchParentSize()
                    // Whole tray takes the danger tint on the Delete side, so the card's rounded corners
                    // reveal red (not grey) behind them.
                    .background(if (deleteSide) pal.danger.copy(alpha = 0.12f) else pal.ink.copy(alpha = 0.05f), rowShape)
                    .then(if (unified) Modifier else Modifier.border(1.dp, pal.hairline, rowShape))
            ) {
                Row(Modifier.fillMaxHeight().width(leftActionsWidth)) {
                    // Auto is permanently pinned and has no single-config test: Share is its only action.
                    if (!isAutoGroup) {
                        SwipeAction(
                            if (isPinned) stringResource(R.string.xray_unpin) else stringResource(R.string.xray_pin),
                            R.drawable.ic_lg_push_pin_24dp, pal.ink, Color.Transparent, pal, Modifier.weight(1f),
                            reveal = staggeredReveal(leftProgress, 2, reduced), reduced = reduced, slideFromPx = -slidePx,
                        ) { settleTo(0f); onPin() }
                        SwipeDivider(pal, leftProgress)
                        SwipeAction(stringResource(R.string.xray_test), R.drawable.ic_flash_on_24dp, pal.ink, Color.Transparent, pal,
                            Modifier.weight(1f),
                            reveal = staggeredReveal(leftProgress, 1, reduced), reduced = reduced, slideFromPx = -slidePx,
                        ) { settleTo(0f); onPing() }
                        SwipeDivider(pal, leftProgress)
                    }
                    SwipeAction(stringResource(R.string.xray_share), R.drawable.ic_share_24dp, pal.ink, Color.Transparent, pal,
                        Modifier.weight(1f),
                        reveal = staggeredReveal(leftProgress, 0, reduced), reduced = reduced, slideFromPx = -slidePx,
                    ) { settleTo(0f); onShare() }
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxHeight().width(rightActionsWidth)) {
                    // The only tinted action: destructive. The tray behind carries the red; label stays ink (contrast), icon is danger.
                    SwipeAction(stringResource(R.string.xray_delete), R.drawable.ic_delete_24dp, pal.danger,
                        Color.Transparent, pal, Modifier.weight(1f),
                        reveal = staggeredReveal(rightProgress, 0, reduced), reduced = reduced, slideFromPx = slidePx,
                    ) { settleTo(0f); onRemove() }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    if (swipeEnabled) Modifier
                        .absoluteOffset {
                            val physical = if (isRtl) -offsetX.value else offsetX.value
                            IntOffset(physical.roundToInt(), 0)
                        }
                        .pointerInput(isRtl) {
                            var startOffset = 0f
                            var travelled = 0f
                            var announced = false
                            // Recent logical velocity (px/s) for flick detection: a quick
                            // flick settles open/closed even from a short travel.
                            var lastMoveTimeMs = 0L
                            var velocityPxPerSec = 0f
                            // Low-slop direction-locked swipe: the stock horizontal-drag detector
                            // waits for the full system touch slop, then the old dead zone ate
                            // more travel, so the tray felt hard to open. Here 6dp of mostly
                            // horizontal travel locks the swipe and the row then follows the
                            // finger 1:1 (travel included); mostly-vertical movement is left
                            // unconsumed so list scroll / spring overscroll keep it.
                            awaitPointerEventScope {
                                while (true) {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    startOffset = offsetX.value; travelled = 0f; announced = false
                                    lastMoveTimeMs = 0L; velocityPxPerSec = 0f
                                    var totalX = 0f
                                    var totalY = 0f
                                    var locked = false
                                    val lockSlopPx = SwipeLockSlop.toPx()
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            if (locked) {
                                                val v = offsetX.value
                                                val keep = if (startOffset != 0f) SwipeCloseFraction else SwipeOpenFraction
                                                settleTo(when {
                                                    // Flicking back from an open tray closes it (never
                                                    // flings straight through to the opposite side).
                                                    startOffset > 0f && velocityPxPerSec < -SwipeFlingVelocityPx -> 0f
                                                    startOffset < 0f && velocityPxPerSec > SwipeFlingVelocityPx -> 0f
                                                    velocityPxPerSec > SwipeFlingVelocityPx && leftLimitPx > 0f -> leftLimitPx
                                                    velocityPxPerSec < -SwipeFlingVelocityPx && rightLimitPx > 0f -> -rightLimitPx
                                                    v > leftLimitPx * keep -> leftLimitPx
                                                    v < -rightLimitPx * keep -> -rightLimitPx
                                                    else -> 0f
                                                })
                                            }
                                            break
                                        }
                                        val delta = change.positionChange()
                                        totalX += delta.x
                                        totalY += delta.y
                                        if (!locked) {
                                            when {
                                                kotlin.math.abs(totalX) > lockSlopPx &&
                                                    kotlin.math.abs(totalX) > kotlin.math.abs(totalY) -> {
                                                    locked = true
                                                    travelled = if (isRtl) -totalX else totalX
                                                }
                                                kotlin.math.abs(totalY) > lockSlopPx &&
                                                    kotlin.math.abs(totalY) >= kotlin.math.abs(totalX) -> break
                                                else -> continue
                                            }
                                        } else {
                                            travelled += if (isRtl) -delta.x else delta.x
                                        }
                                        change.consume()
                                        val nowMs = change.uptimeMillis
                                        val logicalDelta = if (isRtl) -delta.x else delta.x
                                        if (lastMoveTimeMs != 0L && nowMs > lastMoveTimeMs) {
                                            val instant = logicalDelta * 1000f / (nowMs - lastMoveTimeMs)
                                            // Smooth so one jittery event cannot fake a flick.
                                            velocityPxPerSec = velocityPxPerSec * 0.6f + instant * 0.4f
                                        }
                                        lastMoveTimeMs = nowMs
                                        val v = (startOffset + travelled * SwipeResistance)
                                            .coerceIn(-rightLimitPx, leftLimitPx)
                                        if (!announced && v != 0f) { announced = true; onSwipeOpen() }
                                        scope.launch { offsetX.snapTo(v) }
                                    }
                                }
                            }
                        }
                    else Modifier
                )
                // Background AFTER the offset so the card slides and reveals the actions behind it.
                .background(pal.card, rowShape)
                .drawBehind {
                    val a = selection.value.coerceIn(0f, 1f)
                    if (a > 0f) drawRect(pal.accent.copy(alpha = 0.08f * a))
                }
                .then(
                    when {
                        // No full accent border around the selected row: the soft
                        // green tint (above), the start-side accent bar (below)
                        // and ping state mark the selection.
                        // Unified rows draw only the container outline (sides +
                        // outer top/bottom) as hairlines, selected or not, so
                        // there is no per-row card border or double line.
                        unified -> Modifier.drawBehind {
                            val sw = 1.dp.toPx()
                            // Fade the container outline out while this row is
                            // swiping so its lines don't slide ugly over the tray.
                            val fade = 1f - (kotlin.math.abs(offsetX.value) / 48.dp.toPx()).coerceIn(0f, 1f)
                            val c = pal.hairline.copy(alpha = pal.hairline.alpha * fade)
                            // One rounded outline; edges that continue into a neighbour row
                            // are pushed outside this row, where the row clip removes them.
                            val r = unifiedCorner.toPx()
                            val top = if (isFirstInList) sw / 2 else -r * 2
                            val bottom = if (isLastInList) size.height - sw / 2 else size.height + r * 2
                            drawRoundRect(
                                c,
                                topLeft = Offset(sw / 2, top),
                                size = androidx.compose.ui.geometry.Size(size.width - sw, bottom - top),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(sw),
                            )
                        }
                        else -> Modifier.border(1.dp, pal.hairline, rowShape)
                    }
                )
                // Selected accent bar on the START side only: left in LTR,
                // right in RTL. Drawn inside the offset column, so it moves
                // with the row while swiping and never glitches over the tray.
                // Color is the palette's active green: bright accent on dark,
                // deeper green on light (navSelected), readable on the tint.
                .then(
                    Modifier.drawBehind {
                        val grow = selection.value
                        if (grow > 0.01f) {
                            val barWidth = (if (happStyle) 4.dp else 3.dp).toPx()
                            val x = if (isRtl) size.width - barWidth / 2 else barWidth / 2
                            val half = size.height / 2 * grow.coerceAtMost(1f)
                            drawLine(pal.navSelected, Offset(x, size.height / 2 - half), Offset(x, size.height / 2 + half), barWidth)
                        }
                    }
                )
                .then(
                    if (onLongClick != null) Modifier.combinedClickable(
                        interactionSource = interaction, indication = indication, role = Role.Button,
                        onLongClick = onLongClick,
                    ) {
                        when {
                            offsetX.value != 0f -> settleTo(0f)
                            else -> onClick()
                        }
                    } else Modifier.clickable(interactionSource = interaction, indication = indication, role = Role.Button) {
                        when {
                            offsetX.value != 0f -> settleTo(0f)
                            else -> onClick()
                        }
                    }
                )
                .semantics { selected = isSelected }
        ) {
            val flagSize = if (narrow) dimens.serverRowNarrowFlagSize else dimens.serverFlagSize
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = if (happStyle) 54.dp else RowHeight)
                    // Only the content shrinks on press, so the shared list surface never shows gaps.
                    .graphicsLayer { scaleX = pressScale.value; scaleY = pressScale.value }
                    .padding(
                        horizontal = if (narrow) dimens.serverRowNarrowHorizontalPadding else 12.dp,
                        vertical = if (happStyle) 7.dp else if (narrow) dimens.serverRowNarrowVerticalPadding else dimens.serverRowVerticalPadding,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (narrow) dimens.serverRowNarrowGap else 12.dp),
            ) {
                if (isAutoGroup) {
                    val autoTile = if (narrow && hideFlag) dimens.serverRowTinyTileSize else flagSize
                    if (happStyle && !narrow) {
                        NeutralTile(
                            R.drawable.ic_lg_auto_awesome_24dp, pal,
                            Modifier.size(width = 30.dp, height = 22.dp), size = 22.dp,
                            width = 30.dp, height = 22.dp, corner = 6.dp,
                        )
                    } else {
                        NeutralTile(R.drawable.ic_lg_auto_awesome_24dp, pal, Modifier.size(autoTile), size = autoTile)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(autoTitle, color = pal.ink, fontSize = if (happStyle) 15.sp else dimens.serverRowTitleSize, fontWeight = if (happStyle) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
                        if (!narrow) Text(autoSubtitle, color = pal.muted, fontSize = if (happStyle) 12.5.sp else dimens.serverRowSubtitleSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    if (!compactCell && !(narrow && hideFlag)) {
                        if (happStyle && !narrow) {
                            FlagTile(parsed.iso, parsed.emoji, pal, size = 22.dp, corner = 6.dp, width = 30.dp, height = 22.dp, fallbackIconRes = fallbackIconRes)
                        } else {
                            FlagTile(parsed.iso, parsed.emoji, pal, size = flagSize, fallbackIconRes = fallbackIconRes)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isPinned) {
                                Icon(painterResource(R.drawable.ic_lg_push_pin_24dp), contentDescription = "Pinned",
                                    tint = pal.muted, modifier = Modifier.padding(end = 4.dp).size(13.dp))
                            }
                            if (narrow) {
                                NarrowServerName(parsed.title, pal.ink, dimens)
                            } else {
                                Text(parsed.title, color = pal.ink, fontSize = if (happStyle) 15.sp else dimens.serverRowTitleSize, fontWeight = if (happStyle) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        val sub = if (subscriptionRemarks.isNotEmpty()) "$subtitle \u00B7 $subscriptionRemarks" else subtitle
                        if (!narrow) Text(sub, color = pal.muted, fontSize = if (happStyle) 12.5.sp else dimens.serverRowSubtitleSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // Narrow: the ping result moves to the line where the subtitle is hidden, so the name
                        // keeps the width the trailing indicator used to take (it showed only "GB-2-" / "NB-...").
                        if (trailing == null && (narrow || compactCell)) {
                            PingIndicator(testResult, testDelayMillis, isTesting, pal, reduced)
                        }
                    }
                    if (trailing != null) trailing()
                    else if (!compactCell && !narrow) PingIndicator(testResult, testDelayMillis, isTesting, pal, reduced)
                    if (showInfo) {
                        Box(
                            Modifier.size(infoTouchSize).clip(CircleShape).glassClickable(CircleShape, pal.dark, role = Role.Button, onClick = onInfo),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Outlined.Info,
                                contentDescription = stringResource(R.string.xray_server_details),
                                tint = pal.muted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            // Hairline divider between unified rows (inset past the tile, RTL-aware
            // via start padding); the last row closes the container instead.
            // The divider is ALWAYS laid out (its 1dp is reserved, so rows never
            // shift by a pixel) and simply fades out next to the selected row or
            // while this/next row is swiping, where lines touching the green tint
            // or sliding over the tray looked broken.
            if (unified && !isLastInList) {
                // Frame-synced alpha, NO animateFloatAsState: the old 160ms
                // tween only started once the swipe spring had fully settled
                // to exactly 0 (a long tail at stiffness 220), so borders
                // visibly lagged behind the row closing. Alpha now follows
                // the live swipe offset inside graphicsLayer (layer-only
                // update, no recomposition): gone by 48dp of travel, back
                // the same frame the row returns. Selected adjacency hides
                // it instantly. nextIsSwiping is intentionally not used:
                // that divider is static above the swiping row, and the
                // boolean stayed set after the tray closed, hiding the
                // border indefinitely.
                val dividerFadePx = with(density) { 48.dp.toPx() }
                Box(
                    Modifier.fillMaxWidth()
                        .padding(start = if (narrow) 52.dp else if (happStyle) 54.dp else dimens.serverFlagSize + 24.dp, end = 12.dp)
                        .height(1.dp)
                        .graphicsLayer {
                            alpha = if (isSelected || nextIsSelected) 0f
                            else 1f - (kotlin.math.abs(offsetX.value) / dividerFadePx).coerceIn(0f, 1f)
                        }
                        .background(pal.hairline)
                )
            }
        }
    }
}

/**
 * Narrow rows: prefer ONE line (13sp, then 12sp). Only if the name still does not fit, wrap to two lines
 * (12sp) with an ellipsis. Avoids names broken mid-word at the larger size.
 */
@Composable
private fun NarrowServerName(text: String, color: Color, d: XrayDimens) {
    BoxWithConstraints {
        val measurer = rememberTextMeasurer()
        val availablePx = with(LocalDensity.current) { maxWidth.roundToPx() }
        val inherited = LocalTextStyle.current
        fun fits(size: TextUnit): Boolean = measurer.measure(
            text = text,
            style = inherited.merge(TextStyle(fontSize = size, fontWeight = FontWeight.SemiBold)),
            maxLines = 1, softWrap = false,
        ).size.width <= availablePx
        val size = if (fits(d.serverRowNarrowNameSize)) d.serverRowNarrowNameSize else d.serverRowNarrowNameMinSize
        Text(
            text, color = color, fontSize = size, fontWeight = FontWeight.SemiBold,
            maxLines = if (fits(size)) 1 else 2, overflow = TextOverflow.Ellipsis,
        )
    }
}
