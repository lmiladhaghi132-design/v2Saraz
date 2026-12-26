package com.v2ray.ang.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.geometry.RoundRect
import com.v2ray.ang.ui.glass.glassClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.xray.LocalXrayDimens

/**
 * true inside a [SettingsGroup]: the Settings* item rows render flat (no per-row card, full-length
 * description, green switch). Everywhere else (Routing, Backup, About ...) they keep the old look.
 */
val LocalSettingsGrouped = compositionLocalOf { false }

private val SeparatorInset = 16.dp

/**
 * One flat card holding many settings rows, with a hairline between consecutive rows.
 *
 * Rows are conditionally emitted (search hides some), so separators are placed by measuring what was
 * actually emitted: a row that measures 0 high (hidden, or a Dialog host) gets no separator, and a
 * group in which every row is hidden collapses to nothing (no empty card).
 */
@Composable
fun SettingsGroup(content: @Composable () -> Unit) {
    val pal = glassPalette(LocalDarkTheme.current)
    val dimens = LocalXrayDimens.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val marginH = with(density) { dimens.settingsGroupMarginHorizontal.roundToPx() }
    val marginV = with(density) { dimens.settingsGroupMarginVertical.roundToPx() }
    val inset = with(density) { SeparatorInset.roundToPx() }
    val corner = with(density) { dimens.settingsGroupCorner.toPx() }
    val hairlineH = with(density) { 1.dp.roundToPx().coerceAtLeast(1) }

    SubcomposeLayout(
        Modifier.drawBehind {
            // Skip when collapsed (nothing emitted): no stray border.
            if (size.height <= 2 * marginV) return@drawBehind
            val topLeft = Offset(marginH.toFloat(), marginV.toFloat())
            val sz = Size(size.width - 2 * marginH, size.height - 2 * marginV)
            drawRoundRect(pal.card, topLeft, sz, CornerRadius(corner))
            drawRoundRect(pal.hairline, topLeft, sz, CornerRadius(corner), style = Stroke(width = 1.dp.toPx()))
        }.clip(
            // Press / hover overlays of the first and last row follow the card's rounded corners.
            GenericShape { size, _ ->
                addRoundRect(RoundRect(marginH.toFloat(), marginV.toFloat(), size.width - marginH, size.height - marginV,
                    androidx.compose.ui.geometry.CornerRadius(corner)))
            },
        ),
    ) { constraints ->
        val innerW = (constraints.maxWidth - 2 * marginH).coerceAtLeast(0)
        val c = Constraints(minWidth = innerW, maxWidth = innerW, minHeight = 0, maxHeight = Constraints.Infinity)
        val rows = subcompose("rows") {
            CompositionLocalProvider(LocalSettingsGrouped provides true, content)
        }.map { it.measure(c) }
        val visible = rows.count { it.height > 0 }
        val dividers = (1 until visible).map { i ->
            subcompose("hair$i") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(pal.hairline),
                )
            }.first().measure(Constraints.fixed(innerW - inset, hairlineH))
        }
        val rowsH = rows.sumOf { it.height } + dividers.sumOf { it.height }
        val total = if (visible == 0) 0 else rowsH + 2 * marginV
        layout(constraints.maxWidth, total) {
            var y = marginV
            var shown = 0
            rows.forEach { p ->
                if (p.height > 0 && shown > 0) {
                    dividers[shown - 1].placeRelative(marginH + inset, y)
                    y += dividers[shown - 1].height
                }
                p.placeRelative(marginH, y)
                if (p.height > 0) shown++
                y += p.height
            }
        }
    }
}

/**
 * Title on top, a full-width segmented control underneath (e.g. Appearance: System / Light / Dark).
 * [selectedIndex] is clamped; [onSelected] gets the tapped index.
 */
@Composable
fun SettingsSegmentedItem(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pal = glassPalette(LocalDarkTheme.current)
    val dimens = LocalXrayDimens.current
    val sel = selectedIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = pal.ink, fontSize = dimens.settingsItemTitleSize, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(
            Modifier
                .padding(top = 10.dp)
                .fillMaxWidth()
                .height(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(pal.ink.copy(alpha = 0.07f))
                .padding(3.dp),
        ) {
            options.forEachIndexed { i, label ->
                val on = i == sel
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (on) pal.accent else androidx.compose.ui.graphics.Color.Transparent)
                        .semantics { selected = on }
                        .glassClickable(RoundedCornerShape(9.dp), LocalDarkTheme.current, role = Role.RadioButton) { if (!on) onSelected(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (on) pal.onAccent else pal.ink,
                        fontSize = 13.5.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }
        }
    }
}