package com.v2ray.ang.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetItem
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.GlassSheetTitle
import com.v2ray.ang.ui.compose.colorPingRed
import com.v2ray.ang.ui.compose.glassSheetContainerColor

internal enum class ServerMenuAction(
    @StringRes val labelRes: Int,
    val isShareAction: Boolean,
    val supportsComplexProfiles: Boolean,
) {
    ShareQRCode(R.string.share_method_qrcode, isShareAction = true, supportsComplexProfiles = false),
    ShareClipboard(R.string.share_method_clipboard, isShareAction = true, supportsComplexProfiles = false),
    ShareFullContent(R.string.share_method_full_content, isShareAction = true, supportsComplexProfiles = true),
    Edit(R.string.action_edit, isShareAction = false, supportsComplexProfiles = true),
    Delete(R.string.action_delete, isShareAction = false, supportsComplexProfiles = true),
}

internal fun serverMenuActions(
    isComplexProfile: Boolean,
    includeManagementActions: Boolean,
): List<ServerMenuAction> = ServerMenuAction.entries.filter { action ->
    (includeManagementActions || action.isShareAction) && (!isComplexProfile || action.supportsComplexProfiles)
}

/**
 * Row used inside the Add/More bottom sheets: a small glyph badge plus a
 * label, matching the concept's `.sheet-item` (icon + text, red for
 * destructive actions).
 */
@Composable
private fun SheetMenuItem(
    @DrawableRes iconRes: Int,
    text: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val contentColor = if (danger) colorPingRed else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = text,
            fontSize = 14.5.sp,
            fontWeight = if (danger) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Thin separator between sheet-item groups, matching `.sheet-divider`. */
@Composable
private fun SheetDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    )
}

@Composable
fun ImportMenuContent(
    onAction: (MainAction) -> Unit
) {
    Column {
        SheetMenuItem(R.drawable.ic_lg_qr_code_scanner_24dp, stringResource(R.string.menu_item_import_config_qrcode)) { onAction(MainAction.ImportQRcode) }
        SheetMenuItem(R.drawable.ic_lg_content_paste_24dp, stringResource(R.string.menu_item_import_config_clipboard)) { onAction(MainAction.ImportClipboard) }
        SheetMenuItem(R.drawable.ic_lg_folder_open_24dp, stringResource(R.string.menu_item_import_config_local)) { onAction(MainAction.ImportConfigLocal) }
        SheetDivider()
        SheetMenuItem(R.drawable.ic_lg_account_tree_24dp, stringResource(R.string.menu_item_import_config_policy_group)) { onAction(MainAction.ImportManually(EConfigType.POLICYGROUP.value)) }
        SheetMenuItem(R.drawable.ic_lg_link_24dp, stringResource(R.string.menu_item_import_config_proxy_chain)) { onAction(MainAction.ImportManually(EConfigType.PROXYCHAIN.value)) }
        SheetDivider()
        SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_vmess)) { onAction(MainAction.ImportManually(EConfigType.VMESS.value)) }
        SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_vless)) { onAction(MainAction.ImportManually(EConfigType.VLESS.value)) }
        SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_ss)) { onAction(MainAction.ImportManually(EConfigType.SHADOWSOCKS.value)) }
        SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_socks)) { onAction(MainAction.ImportManually(EConfigType.SOCKS.value)) }
        SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_http)) { onAction(MainAction.ImportManually(EConfigType.HTTP.value)) }
        SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_trojan)) { onAction(MainAction.ImportManually(EConfigType.TROJAN.value)) }
        SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_wireguard)) { onAction(MainAction.ImportManually(EConfigType.WIREGUARD.value)) }
        SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_hysteria2)) { onAction(MainAction.ImportManually(EConfigType.HYSTERIA2.value)) }
    }
}

@Composable
fun MoreMenuContent(
    onAction: (MainAction) -> Unit,
    onDelAllConfig: () -> Unit,
    onDelDuplicateConfig: () -> Unit,
    onDelInvalidConfig: () -> Unit
) {
    Column {
        SheetMenuItem(R.drawable.ic_lg_restart_alt_24dp, stringResource(R.string.title_service_restart)) { onAction(MainAction.RestartService) }
        SheetMenuItem(R.drawable.ic_delete_24dp, stringResource(R.string.title_del_all_config), danger = true, onClick = onDelAllConfig)
        SheetMenuItem(R.drawable.ic_delete_24dp, stringResource(R.string.title_del_duplicate_config), danger = true, onClick = onDelDuplicateConfig)
        SheetMenuItem(R.drawable.ic_delete_24dp, stringResource(R.string.title_del_invalid_config), danger = true, onClick = onDelInvalidConfig)
        SheetDivider()
        SheetMenuItem(R.drawable.ic_lg_content_copy_standard_24dp, stringResource(R.string.title_export_all)) { onAction(MainAction.ExportAll) }
        SheetMenuItem(R.drawable.ic_lg_my_location_24dp, stringResource(R.string.title_locate_selected_config)) { onAction(MainAction.LocateSelectedServer) }
        SheetMenuItem(R.drawable.ic_lg_sort_standard_24dp, stringResource(R.string.title_sort_by_test_results)) { onAction(MainAction.SortByTestResults) }
        SheetMenuItem(R.drawable.ic_flash_on_24dp, stringResource(R.string.title_ping_all_server)) { onAction(MainAction.TestAllServers) }
        SheetMenuItem(R.drawable.ic_lg_speed_24dp, stringResource(R.string.title_real_ping_all_server)) { onAction(MainAction.TestRealAllServers) }
        SheetMenuItem(R.drawable.ic_lg_sync_standard_24dp, stringResource(R.string.title_sub_update)) { onAction(MainAction.UpdateSubscriptions) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareMethodDialog(
    guid: String,
    profile: ProfileItem,
    more: Boolean,
    onDismiss: () -> Unit,
    onAction: (MainAction) -> Unit,
    onRemove: (String) -> Unit,
) {
    val menuActions = serverMenuActions(
        isComplexProfile = profile.configType.isComplexType(),
        includeManagementActions = more,
    )
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Concept `.sheet`: rounded glass panel from the bottom with a grab handle,
    // a title, glyph + label rows and a red destructive row — not a dialog.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = GlassSheetShape,
        containerColor = glassSheetContainerColor(),
        tonalElevation = 0.dp,
        dragHandle = { GlassSheetHandle() }
    ) {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 28.dp)) {
            if (profile.remarks.isNotBlank()) {
                GlassSheetTitle(text = profile.remarks)
            }
            menuActions.forEach { action ->
                if (action == ServerMenuAction.Edit) {
                    SheetDivider()
                }
                GlassSheetItem(
                    title = stringResource(action.labelRes),
                    icon = painterResource(
                        when (action) {
                            ServerMenuAction.ShareQRCode -> R.drawable.ic_lg_qr_code_scanner_24dp
                            ServerMenuAction.ShareClipboard -> R.drawable.ic_lg_content_copy_standard_24dp
                            ServerMenuAction.ShareFullContent -> R.drawable.ic_lg_description_standard_24dp
                            ServerMenuAction.Edit -> R.drawable.ic_lg_edit_standard_24dp
                            ServerMenuAction.Delete -> R.drawable.ic_delete_24dp
                        }
                    ),
                    danger = action == ServerMenuAction.Delete,
                    onClick = {
                        onDismiss()
                        when (action) {
                            ServerMenuAction.ShareQRCode -> onAction(MainAction.ShareQRCode(guid))
                            ServerMenuAction.ShareClipboard -> onAction(MainAction.ShareClipboard(guid))
                            ServerMenuAction.ShareFullContent -> onAction(MainAction.ShareFullContent(guid))
                            ServerMenuAction.Edit -> onAction(MainAction.EditServer(guid, profile))
                            ServerMenuAction.Delete -> onRemove(guid)
                        }
                    }
                )
            }
        }
    }
}

/** Read-only snapshot of a config row passed to [ConfigInfoSheet]. */
data class ConfigInfoData(
    val guid: String,
    val profile: ProfileItem,
    val testResult: String,
    val testDelayMillis: Long
)

/** Concept action pill used at the bottom of the config info sheet. */
@Composable
private fun InfoSheetAction(
    label: String,
    accent: androidx.compose.ui.graphics.Color,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(23.dp))
            .background(if (filled) accent else accent.copy(alpha = 0.10f))
            .clickable(onClick = onClick),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = if (filled) androidx.compose.ui.graphics.Color.White else accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Read-only config details sheet, opened from the row's chevron. Matches the
 * concept: Address / Port / Protocol / Latency / Traffic / Expires, no
 * actions here (edit and pin were dropped from the row entirely).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigInfoSheet(
    data: ConfigInfoData,
    onDismiss: () -> Unit,
    sheetState: SheetState,
    onEdit: () -> Unit = {}
) {
    val profile = data.profile
    val latency = data.testResult.trim().ifEmpty { "\u2014" }
    val protocol = remember(profile) {
        if (profile.configType.isComplexType()) {
            profile.configType.name
        } else {
            listOfNotNull(
                profile.configType.name,
                profile.network?.takeIf { it.isNotBlank() },
                profile.security?.takeIf { it.isNotBlank() }
            ).joinToString(" / ")
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = GlassSheetShape,
        containerColor = glassSheetContainerColor(),
        tonalElevation = 0.dp,
        dragHandle = { GlassSheetHandle() }
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text(
                profile.remarks,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            InfoRow("Address", profile.server?.takeIf { it.isNotBlank() } ?: "\u2014")
            HorizontalDivider()
            InfoRow("Port", profile.serverPort?.takeIf { it.isNotBlank() } ?: "\u2014")
            HorizontalDivider()
            InfoRow("Protocol", protocol.ifBlank { "\u2014" })
            HorizontalDivider()
            InfoRow("Latency", latency)
            HorizontalDivider()
            InfoRow("Traffic", "\u2014 / \u221e")
            HorizontalDivider()
            InfoRow("Expires", "\u221e")
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
            ) {
                InfoSheetAction(
                    label = stringResource(R.string.action_edit),
                    accent = androidx.compose.ui.graphics.Color(0xFF2FB26A),
                    filled = true,
                    onClick = onEdit,
                    modifier = Modifier.weight(1f)
                )
                InfoSheetAction(
                    label = stringResource(android.R.string.cancel),
                    accent = MaterialTheme.colorScheme.onSurfaceVariant,
                    filled = false,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
