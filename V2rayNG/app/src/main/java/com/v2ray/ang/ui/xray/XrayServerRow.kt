package com.v2ray.ang.ui.xray

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.v2ray.ang.ui.glass.glassClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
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
import com.v2ray.ang.R
import com.v2ray.ang.ui.glass.GlassPalette
import com.v2ray.ang.ui.glass.GlassSpinner
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.rememberGlassIndication
import com.v2ray.ang.ui.glass.rememberReducedMotion
import com.v2ray.ang.ui.glass.GlassTokens
import com.v2ray.ang.ui.compose.isPersianLocale
import androidx.compose.ui.graphics.Brush
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val RowShape = RoundedCornerShape(22.dp)
internal val RowHeight = 64.dp

/** Swipe feel: a deliberate gesture is needed, so a brush while scrolling never opens the actions. */
private val SwipeDeadZone = 24.dp          // finger travel ignored before the row starts to move
private const val SwipeResistance = 0.8f   // row follows the finger at 80% (needs more travel)
private const val SwipeOpenFraction = 0.55f  // from rest: release past 55% of the tray to keep it open
private const val SwipeCloseFraction = 0.85f // from open: release below 85% of the tray to close it


/** Ping colors, same thresholds as the old badge (300 / 800 / 1500 ms), mapped onto the design palette. */
private fun pingColor(pal: GlassPalette, millis: Long, failed: Boolean): Color = when {
    failed -> pal.danger
    millis == 0L -> pal.muted
    millis < 300L -> pal.accent
    millis < 1500L -> pal.amber   // 300-799 and 800-1499 share amber (the palette has no orange)
    else -> pal.danger
}

/** Small colored dot + colored text, NO pill behind it. */
@Composable
private fun PingIndicator(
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
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(label, color = color, fontSize = LocalXrayDimens.current.heroSmallSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** The Auto radio: ring, with a filled dot when active. Ink color, readable on both themes. */
@Composable
private fun RadioMark(active: Boolean, pal: GlassPalette) {
    Box(Modifier.size(22.dp).border(2.dp, if (active) pal.ink else pal.muted, CircleShape),
        contentAlignment = Alignment.Center) {
        if (active) Box(Modifier.size(10.dp).background(pal.ink, CircleShape))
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
    onClick: () -> Unit,
) {
    Box(
        modifier.fillMaxHeight().background(fill)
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
private fun SwipeDivider(pal: GlassPalette) {
    Box(Modifier.width(1.dp).fillMaxHeight().background(pal.hairline))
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
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val persian = isPersianLocale()
    val dimens = LocalXrayDimens.current
    val infoTouchSize = if (narrow) 40.dp else if (dimens.serverRowVerticalPadding < 12.dp) 44.dp else 32.dp
    fun t(en: String, fa: String) = if (persian) fa else en

    val leftActionsWidth = if (isAutoGroup) 72.dp else 186.dp   // Auto: Share only; else Pin | Test | Share
    val rightActionsWidth = if (isAutoGroup) 0.dp else 72.dp   // Delete (never for Auto)
    val leftLimitPx = with(density) { leftActionsWidth.toPx() }
    val rightLimitPx = with(density) { rightActionsWidth.toPx() }
    // LOGICAL offset: positive always reveals Pin/Test/Share, whichever physical side that is.
    val offsetX = remember { Animatable(0f) }
    val actionsRevealed = remember { derivedStateOf { offsetX.value != 0f } }.value
    val deleteSide = remember { derivedStateOf { offsetX.value < 0f } }.value
    fun settleTo(target: Float) {
        scope.launch { offsetX.animateTo(target, spring(dampingRatio = 0.85f, stiffness = 380f)) }
    }

    // Another row took over (or the list scrolled and cleared the owner): close this one.
    LaunchedEffect(openSwipeKey) {
        if (swipeKey != null && openSwipeKey != swipeKey && offsetX.value != 0f) settleTo(0f)
    }

    val interaction = remember { MutableInteractionSource() }
    val indication = rememberGlassIndication(RowShape, dark, reduced)
    val parsed = remember(remarks) { parseRemarks(remarks) }

    val borderColor = if (isSelected) pal.accent else pal.hairline
    val borderWidth = if (isSelected) 1.5.dp else 1.dp

    Box(modifier.fillMaxWidth().clip(RowShape)) {
        // Swipe actions are built only while the row is actually swiped (no overdraw at rest).
        if (swipeEnabled && !compactCell && actionsRevealed) {
            // Flat tray: faint ink tint + the same hairline outline as the row. No colored blocks.
            Row(
                Modifier.matchParentSize()
                    // Whole tray takes the danger tint on the Delete side, so the card's rounded corners
                    // reveal red (not grey) behind them.
                    .background(if (deleteSide) pal.danger.copy(alpha = 0.12f) else pal.ink.copy(alpha = 0.05f), RowShape)
                    .border(1.dp, pal.hairline, RowShape)
            ) {
                Row(Modifier.fillMaxHeight().width(leftActionsWidth)) {
                    // Auto is permanently pinned and has no single-config test: Share is its only action.
                    if (!isAutoGroup) {
                        SwipeAction(
                            if (isPinned) t("Unpin", "حذف سنجاق") else t("Pin", "سنجاق"),
                            R.drawable.ic_lg_push_pin_24dp, pal.ink, Color.Transparent, pal, Modifier.weight(1f),
                        ) { settleTo(0f); onPin() }
                        SwipeDivider(pal)
                        SwipeAction(t("Test", "تست"), R.drawable.ic_flash_on_24dp, pal.ink, Color.Transparent, pal,
                            Modifier.weight(1f)) { settleTo(0f); onPing() }
                        SwipeDivider(pal)
                    }
                    SwipeAction(t("Share", "اشتراک"), R.drawable.ic_share_24dp, pal.ink, Color.Transparent, pal,
                        Modifier.weight(1f)) { settleTo(0f); onShare() }
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxHeight().width(rightActionsWidth)) {
                    // The only tinted action: destructive. The tray behind carries the red; label stays ink (contrast), icon is danger.
                    SwipeAction(t("Delete", "حذف"), R.drawable.ic_delete_24dp, pal.danger,
                        Color.Transparent, pal, Modifier.weight(1f)) { settleTo(0f); onRemove() }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    if (swipeEnabled && !compactCell) Modifier
                        .absoluteOffset {
                            val physical = if (isRtl) -offsetX.value else offsetX.value
                            IntOffset(physical.roundToInt(), 0)
                        }
                        .pointerInput(isRtl) {
                            val deadZonePx = SwipeDeadZone.toPx()
                            var startOffset = 0f
                            var travelled = 0f
                            var announced = false
                            detectHorizontalDragGestures(
                                onDragStart = { startOffset = offsetX.value; travelled = 0f; announced = false },
                                onDragEnd = {
                                    val v = offsetX.value
                                    val keep = if (startOffset != 0f) SwipeCloseFraction else SwipeOpenFraction
                                    settleTo(when {
                                        v > leftLimitPx * keep -> leftLimitPx
                                        v < -rightLimitPx * keep -> -rightLimitPx
                                        else -> 0f
                                    })
                                },
                                onDragCancel = { settleTo(0f) },
                            ) { change, dragAmount ->
                                change.consume()
                                travelled += if (isRtl) -dragAmount else dragAmount
                                // From rest, ignore the first few dp; once open, follow the finger right away.
                                val effective = if (startOffset != 0f) travelled else when {
                                    travelled > deadZonePx -> travelled - deadZonePx
                                    travelled < -deadZonePx -> travelled + deadZonePx
                                    else -> 0f
                                }
                                val v = (startOffset + effective * SwipeResistance).coerceIn(-rightLimitPx, leftLimitPx)
                                if (!announced && v != 0f) { announced = true; onSwipeOpen() }
                                scope.launch { offsetX.snapTo(v) }
                            }
                        }
                    else Modifier
                )
                // Background AFTER the offset so the card slides and reveals the actions behind it.
                .background(pal.card, RowShape)
                .then(if (isSelected) Modifier.background(pal.accent.copy(alpha = 0.06f), RowShape) else Modifier)
                .border(borderWidth, borderColor, RowShape)
                .clickable(interactionSource = interaction, indication = indication, role = Role.Button) {
                    when {
                        offsetX.value != 0f -> settleTo(0f)
                        else -> onClick()
                    }
                }
                .semantics { selected = isSelected }
        ) {
            val flagSize = if (narrow) dimens.serverRowNarrowFlagSize else dimens.serverFlagSize
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = RowHeight)
                    .padding(
                        horizontal = if (narrow) dimens.serverRowNarrowHorizontalPadding else 12.dp,
                        vertical = if (narrow) dimens.serverRowNarrowVerticalPadding else dimens.serverRowVerticalPadding,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (narrow) dimens.serverRowNarrowGap else 12.dp),
            ) {
                if (isAutoGroup) {
                    val autoTile = if (narrow && hideFlag) dimens.serverRowTinyTileSize else flagSize
                    NeutralTile(R.drawable.ic_lg_auto_awesome_24dp, pal, Modifier.size(autoTile), size = autoTile)
                    Column(Modifier.weight(1f)) {
                        Text(autoTitle, color = pal.ink, fontSize = dimens.bodyTextSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        if (!narrow) Text(autoSubtitle, color = pal.muted, fontSize = dimens.heroSmallSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    RadioMark(isSelected, pal)
                } else {
                    if (!compactCell && !(narrow && hideFlag)) FlagTile(parsed.iso, parsed.emoji, pal, size = flagSize, fallbackIconRes = fallbackIconRes)
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isPinned) {
                                Icon(painterResource(R.drawable.ic_lg_push_pin_24dp), contentDescription = "Pinned",
                                    tint = pal.amber, modifier = Modifier.padding(end = 4.dp).size(13.dp))
                            }
                            if (narrow) {
                                NarrowServerName(parsed.title, pal.ink, dimens)
                            } else {
                                Text(parsed.title, color = pal.ink, fontSize = dimens.bodyTextSize, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        val sub = if (subscriptionRemarks.isNotEmpty()) "$subtitle \u00B7 $subscriptionRemarks" else subtitle
                        if (!narrow) Text(sub, color = pal.muted, fontSize = dimens.heroSmallSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // Narrow: the ping result moves to the line where the subtitle is hidden, so the name
                        // keeps the width the trailing indicator used to take (it showed only "GB-2-" / "NB-...").
                        if (narrow && trailing == null && !compactCell) {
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
                            Text("\u203A", color = pal.muted, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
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
