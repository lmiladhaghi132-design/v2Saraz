package com.v2ray.ang.ui.xray

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.TextButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.glass.GlassPalette
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.main.ActionRow
import com.v2ray.ang.ui.main.ActionTile
import com.v2ray.ang.ui.main.MoreCardShape
import com.v2ray.ang.ui.main.RestartPill
import com.v2ray.ang.ui.main.RowDivider

/**
 * The menu of one subscription group: restart pill, test / sort tiles, a card of group actions and
 * the red danger card. Group actions apply to this group only; restart is app-wide.
 * A null callback hides its row. The delete callbacks only ask; the caller confirms.
 */
@Composable
internal fun XrayGroupMenuContent(
    title: String,
    subtitle: String,
    isRunning: Boolean,
    isTesting: Boolean,
    onRestart: () -> Unit,
    onTcping: () -> Unit,
    onRealDelay: () -> Unit,
    onStopTest: () -> Unit,
    onSort: () -> Unit,
    onUpdate: (() -> Unit)?,
    onRename: (() -> Unit)?,
    onCopyLink: (() -> Unit)?,
    onExport: () -> Unit,
    onDeleteAll: () -> Unit,
    onDeleteDuplicate: () -> Unit,
    onDeleteInvalid: () -> Unit,
    onDeleteSubscription: (() -> Unit)? = null,
) {
    val pal = glassPalette(LocalDarkTheme.current)
    val border = BorderStroke(1.dp, pal.hairline)
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                title, color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(subtitle, color = pal.muted, fontSize = 13.sp)
        }

        RestartPill(pal, stringResource(R.string.title_service_restart), enabled = isRunning, onClick = onRestart)

        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val tile = Modifier.weight(1f).fillMaxHeight()
            if (isTesting) {
                ActionTile(
                    pal, pal.card, border, R.drawable.ic_lg_speed_24dp,
                    stringResource(R.string.xray_stop_test), tile, onStopTest,
                )
            } else {
                ActionTile(
                    pal, pal.card, border, R.drawable.ic_flash_on_24dp,
                    stringResource(R.string.xray_menu_tcping), tile, onTcping,
                )
                ActionTile(
                    pal, pal.card, border, R.drawable.ic_lg_speed_24dp,
                    stringResource(R.string.xray_menu_real_delay), tile, onRealDelay,
                )
            }
            ActionTile(
                pal, pal.card, border, R.drawable.ic_lg_sort_standard_24dp,
                stringResource(R.string.xray_sort_by_ping), tile, onSort,
            )
        }

        MenuCard(pal, border) {
            val rows = listOfNotNull(
                onUpdate?.let { Triple(R.drawable.ic_lg_sync_standard_24dp, R.string.xray_update_subscription, it) },
                onRename?.let { Triple(R.drawable.ic_lg_edit_standard_24dp, R.string.xray_rename, it) },
                onCopyLink?.let {
                    Triple(R.drawable.ic_lg_content_copy_standard_24dp, R.string.xray_copy_subscription_link, it)
                },
                Triple(R.drawable.ic_lg_description_standard_24dp, R.string.xray_menu_export, onExport),
            )
            rows.forEachIndexed { index, (icon, label, action) ->
                if (index > 0) RowDivider(pal.hairline)
                ActionRow(pal, icon, stringResource(label), tint = pal.ink, onClick = action)
            }
        }

        MenuCard(pal, border) {
            val rows = listOf(
                R.string.xray_menu_delete_all to onDeleteAll,
                R.string.xray_menu_delete_duplicate to onDeleteDuplicate,
                R.string.xray_menu_delete_invalid to onDeleteInvalid,
            )
            rows.forEachIndexed { index, (label, action) ->
                if (index > 0) RowDivider(pal.hairline)
                ActionRow(
                    pal, R.drawable.ic_delete_24dp, stringResource(label),
                    tint = pal.danger, danger = true, onClick = action,
                )
            }
        }
        onDeleteSubscription?.let { delete ->
            TextButton(onClick = delete, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.xray_delete_subscription), color = pal.danger, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun MenuCard(pal: GlassPalette, border: BorderStroke, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MoreCardShape)
            .background(pal.card)
            .background(pal.ink.copy(alpha = if (pal.dark) 0.03f else 0.02f))
            .border(border, MoreCardShape),
        content = content,
    )
}
