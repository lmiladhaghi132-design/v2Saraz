package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.glass.SHEET_MAX_HEIGHT_FRACTION
import com.v2ray.ang.ui.glass.GlassSheet
import com.v2ray.ang.ui.glass.SheetScrollFadeBox
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetSectionLabel
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.glass.GlassPalette
import com.v2ray.ang.ui.glass.glassPalette

/** Large top radius for the three-dots sheet (the shared GlassSheetShape is 26dp). */
private val MoreSheetShape = RoundedCornerShape(topStart = 0.dp, topEnd = 32.dp)
internal val MoreCardShape = RoundedCornerShape(24.dp)

/**
 * Three-dots actions as a glass bottom sheet:
 *
 *  1. "Service restart" pill
 *  2. three tiles: Tcping, Real delay, Sort by test results
 *  3. grouped card: Update subscription, Locate selected config, Export configs
 *  4. separate red-tinted "Danger zone" card: the three delete actions
 *
 * The delete rows only call [onDelAllConfig] / [onDelDuplicateConfig] /
 * [onDelInvalidConfig]; the caller still opens its existing confirmation
 * dialog, so nothing is deleted from this sheet directly.
 *
 * Every tap dismisses the sheet first, then runs the action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreActionsSheet(
    onDismiss: () -> Unit,
    onAction: (MainAction) -> Unit,
    onDelAllConfig: () -> Unit,
    onDelDuplicateConfig: () -> Unit,
    onDelInvalidConfig: () -> Unit,
) {
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    // Glass tier ignores containerColor; it only styles the flat fallback sheet (API < 33).
    val sheetColor = glassSheetContainerColor()
    val cardFill = pal.card
    val cardBorder = BorderStroke(1.dp, pal.hairline)
    val density = LocalDensity.current
    val windowHeightDp = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val statusBarHeight = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val navBarHeight = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val availableSheetHeight = (windowHeightDp - statusBarHeight - navBarHeight - 20.dp).coerceAtLeast(0.dp)
    val maxSheetHeight = minOf(availableSheetHeight, availableSheetHeight * SHEET_MAX_HEIGHT_FRACTION)

    val dismissThen: (() -> Unit) -> Unit = { block -> onDismiss(); block() }

    GlassSheet(
        onDismissRequest = onDismiss,
        shape = MoreSheetShape,
        containerColor = sheetColor,
        tonalElevation = 0.dp,
        dragHandle = { GlassSheetHandle() },
    ) {
        val moreScrollState = rememberScrollState()
        SheetScrollFadeBox(moreScrollState) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .verticalScroll(moreScrollState)
                .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Service restart pill
            RestartPill(
                pal = pal,
                label = stringResource(R.string.title_service_restart),
                onClick = { dismissThen { onAction(MainAction.RestartService) } },
            )

            // 2. Test / sort tiles
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ActionTile(
                    pal, cardFill, cardBorder, R.drawable.ic_flash_on_24dp,
                    stringResource(R.string.title_ping_all_server),
                    Modifier.weight(1f).fillMaxHeight(),
                ) { dismissThen { onAction(MainAction.TestAllServers) } }
                ActionTile(
                    pal, cardFill, cardBorder, R.drawable.ic_lg_speed_24dp,
                    stringResource(R.string.title_real_ping_all_server),
                    Modifier.weight(1f).fillMaxHeight(),
                ) { dismissThen { onAction(MainAction.TestRealAllServers) } }
                ActionTile(
                    pal, cardFill, cardBorder, R.drawable.ic_lg_sort_standard_24dp,
                    stringResource(R.string.title_sort_by_test_results),
                    Modifier.weight(1f).fillMaxHeight(),
                ) { dismissThen { onAction(MainAction.SortByTestResults) } }
            }

            // 3. Grouped card
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(MoreCardShape)
                    .background(cardFill)
                    .background(pal.ink.copy(alpha = if (pal.dark) 0.03f else 0.02f))
                    .border(cardBorder, MoreCardShape),
            ) {
                ActionRow(
                    pal, R.drawable.ic_lg_sync_standard_24dp,
                    stringResource(R.string.title_sub_update),
                    tint = pal.ink,
                ) { dismissThen { onAction(MainAction.UpdateSubscriptions) } }
                RowDivider(pal.hairline)
                ActionRow(
                    pal, R.drawable.ic_lg_my_location_24dp,
                    stringResource(R.string.title_locate_selected_config),
                    tint = pal.ink,
                ) { dismissThen { onAction(MainAction.LocateSelectedServer) } }
                RowDivider(pal.hairline)
                ActionRow(
                    pal, R.drawable.ic_lg_content_copy_standard_24dp,
                    stringResource(R.string.title_export_all),
                    tint = pal.ink,
                ) { dismissThen { onAction(MainAction.ExportAll) } }
            }

            // 4. Danger zone
            val dangerShape = MoreCardShape
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(dangerShape)
                    .background(cardFill)
                    .background(pal.ink.copy(alpha = if (pal.dark) 0.03f else 0.02f))
                    .border(cardBorder, dangerShape),
            ) {
                GlassSheetSectionLabel(text = stringResource(R.string.title_danger_zone))
                ActionRow(
                    pal, R.drawable.ic_delete_24dp,
                    stringResource(R.string.title_del_all_config),
                    tint = pal.danger, danger = true,
                    onClick = { dismissThen(onDelAllConfig) },
                )
                RowDivider(pal.hairline)
                ActionRow(
                    pal, R.drawable.ic_delete_24dp,
                    stringResource(R.string.title_del_duplicate_config),
                    tint = pal.danger, danger = true,
                    onClick = { dismissThen(onDelDuplicateConfig) },
                )
                RowDivider(pal.hairline)
                ActionRow(
                    pal, R.drawable.ic_delete_24dp,
                    stringResource(R.string.title_del_invalid_config),
                    tint = pal.danger, danger = true,
                    onClick = { dismissThen(onDelInvalidConfig) },
                )
            }
        }
        }
    }
}

@Composable
internal fun RestartPill(pal: GlassPalette, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    // Primary action of the sheet: solid accent capsule, centered icon + label (palette colours only).
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(pal.accent)
            .then(
                if (enabled) Modifier.glassClickable(shape, pal.dark, role = Role.Button, onClick = onClick)
                else Modifier.semantics { disabled() }
            )
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_lg_restart_alt_24dp),
            contentDescription = null,
            tint = pal.onAccent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            color = pal.onAccent,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ActionTile(
    pal: GlassPalette,
    fill: Color,
    border: BorderStroke,
    @DrawableRes iconRes: Int,
    label: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(border, shape)
            .glassClickable(shape, pal.dark, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 6.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(pal.ink.copy(alpha = 0.07f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = pal.ink,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            color = pal.ink,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ActionRow(
    pal: GlassPalette,
    @DrawableRes iconRes: Int,
    label: String,
    tint: Color,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    // Chip row metrics (same as GlassSheetItem): 40 dp rounded-14 icon chip, SemiBold label.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .glassClickable(RoundedCornerShape(0.dp), pal.dark, role = Role.Button, onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (danger) pal.danger.copy(alpha = 0.12f)
                    else pal.ink.copy(alpha = 0.07f)
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            color = if (danger) pal.danger else pal.ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Hairline inset 68 dp from the start edge, aligning under the label text past the icon chip. */
@Composable
internal fun RowDivider(color: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 68.dp)
            .height(1.dp)
            .background(color),
    )
}
