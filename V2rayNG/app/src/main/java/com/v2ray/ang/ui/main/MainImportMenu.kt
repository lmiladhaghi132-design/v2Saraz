package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.glass.SheetBoundedScroll
import com.v2ray.ang.ui.glass.SHEET_MAX_HEIGHT_FRACTION
import com.v2ray.ang.ui.glass.GlassSheet
import com.v2ray.ang.ui.glass.SheetScrollFadeBox
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.compose.LocalDarkTheme
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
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
import com.v2ray.ang.ui.compose.GlassDivider
import com.v2ray.ang.ui.compose.GlassSheetActionTile
import com.v2ray.ang.ui.compose.GlassSheetGroup
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetItem
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.GlassSheetTitle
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
 * Row used inside Add bottom sheets (same metrics as GlassSheetItem): 40 dp rounded-14
 * icon chip + SemiBold label inside a GlassSheetGroup card, GlassDivider between rows.
 * Danger = red chip, red icon + red label.
 */
@Composable
internal fun SheetMenuItem(
    @DrawableRes iconRes: Int,
    text: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .glassClickable(RoundedCornerShape(0.dp), dark, role = Role.Button, onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (danger) pal.danger.copy(alpha = 0.12f)
                    else pal.ink.copy(alpha = 0.07f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = if (danger) pal.danger else pal.ink,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (danger) pal.danger else pal.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun ImportMenuContent(
    onAction: (MainAction) -> Unit
) {
    // Old three-dot sheet language: the three quick imports as large action tiles on top,
    // then grouped cards of chip rows with hairline dividers, section gap between groups.
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GlassSheetActionTile(
                painter = painterResource(R.drawable.ic_lg_qr_code_scanner_24dp),
                label = stringResource(R.string.menu_item_import_config_qrcode),
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onAction(MainAction.ImportQRcode) }
            )
            GlassSheetActionTile(
                painter = painterResource(R.drawable.ic_lg_content_paste_24dp),
                label = stringResource(R.string.menu_item_import_config_clipboard),
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onAction(MainAction.ImportClipboard) }
            )
            GlassSheetActionTile(
                painter = painterResource(R.drawable.ic_lg_folder_open_24dp),
                label = stringResource(R.string.menu_item_import_config_local),
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onAction(MainAction.ImportConfigLocal) }
            )
        }
        Spacer(Modifier.height(12.dp))
        GlassSheetGroup {
            SheetMenuItem(R.drawable.ic_lg_account_tree_24dp, stringResource(R.string.menu_item_import_config_policy_group)) { onAction(MainAction.ImportManually(EConfigType.POLICYGROUP.value)) }
            GlassDivider()
            SheetMenuItem(R.drawable.ic_lg_link_24dp, stringResource(R.string.menu_item_import_config_proxy_chain)) { onAction(MainAction.ImportManually(EConfigType.PROXYCHAIN.value)) }
        }
        Spacer(Modifier.height(12.dp))
        GlassSheetGroup {
            SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_vmess)) { onAction(MainAction.ImportManually(EConfigType.VMESS.value)) }
            GlassDivider()
            SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_vless)) { onAction(MainAction.ImportManually(EConfigType.VLESS.value)) }
            GlassDivider()
            SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_ss)) { onAction(MainAction.ImportManually(EConfigType.SHADOWSOCKS.value)) }
            GlassDivider()
            SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_socks)) { onAction(MainAction.ImportManually(EConfigType.SOCKS.value)) }
            GlassDivider()
            SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_http)) { onAction(MainAction.ImportManually(EConfigType.HTTP.value)) }
            GlassDivider()
            SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_trojan)) { onAction(MainAction.ImportManually(EConfigType.TROJAN.value)) }
            GlassDivider()
            SheetMenuItem(R.drawable.ic_lg_add_circle_outline_24dp, stringResource(R.string.menu_item_import_config_manually_wireguard)) { onAction(MainAction.ImportManually(EConfigType.WIREGUARD.value)) }
        }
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
    // a title, grouped card of icon-chip rows and a red destructive row — not a dialog.
    GlassSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = GlassSheetShape,
        containerColor = glassSheetContainerColor(),
        tonalElevation = 0.dp,
        dragHandle = { GlassSheetHandle() }
    ) {
        // Content wraps its height; GlassSheet already adds its own bottom inset.
        SheetBoundedScroll {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                if (profile.remarks.isNotBlank()) {
                    GlassSheetTitle(text = profile.remarks)
                }
                GlassSheetGroup {
                    menuActions.forEachIndexed { index, action ->
                        if (index > 0) GlassDivider()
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
    }
}

/** Read-only snapshot of a config row passed to [ConfigInfoSheet]. */
data class ConfigInfoData(
    val guid: String,
    val profile: ProfileItem,
    val testResult: String,
    val testDelayMillis: Long
)

/** Action pill at the bottom of the config info sheet: filled = accent + onAccent, otherwise flat card + hairline. */
@Composable
private fun InfoSheetAction(
    label: String,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (filled) pal.accent else pal.card)
            .then(if (filled) Modifier else Modifier.border(1.dp, pal.hairline, shape))
            .glassClickable(shape, dark, role = Role.Button, onClick = onClick),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = if (filled) pal.onAccent else pal.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val pal = glassPalette(LocalDarkTheme.current)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 10.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            fontSize = 13.sp,
            color = pal.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = pal.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InfoDivider() {
    // Already inset by the card's 16 dp content padding.
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(glassPalette(LocalDarkTheme.current).hairline)
    )
}

/**
 * Read-only config details sheet, opened from the row's chevron:
 * Address / Port / Protocol / Latency. (Traffic / Expires were removed:
 * per-server quota data is never available, so they only showed infinity.)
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
    // Same descriptor as the row subtitle, so casing matches everywhere:
    // "VLESS / TCP / Reality", "Shadowsocks" (not SHADOWSOCKS / tcp / reality).
    val protocol = remember(profile) { getProtocolDescription(profile) }
    DetailsSheet(
        title = profile.remarks,
        rows = listOf(
            stringResource(R.string.ui_address) to (profile.server?.takeIf { it.isNotBlank() } ?: "\u2014"),
            stringResource(R.string.ui_port) to (profile.serverPort?.takeIf { it.isNotBlank() } ?: "\u2014"),
            stringResource(R.string.ui_protocol) to protocol.ifBlank { "\u2014" },
            stringResource(R.string.ui_latency) to data.testResult.trim().ifEmpty { "\u2014" },
        ),
        onDismiss = onDismiss, sheetState = sheetState, onEdit = onEdit,
    )
}

/** Title, a card of label/value rows, Edit and Cancel. Shared by the Xray and AmneziaWG tabs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsSheet(
    title: String,
    rows: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    sheetState: SheetState,
    onEdit: () -> Unit,
) {
    val pal = glassPalette(LocalDarkTheme.current)
    val density = LocalDensity.current
    val windowHeightDp = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val safeTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val safeBottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val availableSheetHeight = (windowHeightDp - safeTop - safeBottom - 20.dp).coerceAtLeast(0.dp)
    val maxSheetHeight = minOf(availableSheetHeight, availableSheetHeight * SHEET_MAX_HEIGHT_FRACTION)

    GlassSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = GlassSheetShape,
        containerColor = glassSheetContainerColor(),
        tonalElevation = 0.dp,
        dragHandle = { GlassSheetHandle() }
    ) {
        val infoScrollState = rememberScrollState()
        SheetScrollFadeBox(infoScrollState) {
        Column(
            Modifier
                .heightIn(max = maxSheetHeight)
                .verticalScroll(infoScrollState)
                .padding(horizontal = 20.dp, vertical = 4.dp),
        ) {
            Text(
                title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = pal.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            val cardShape = RoundedCornerShape(24.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(pal.card)
                    .background(pal.ink.copy(alpha = if (pal.dark) 0.03f else 0.02f))
                    .border(1.dp, pal.hairline, cardShape)
                    .padding(horizontal = 16.dp)
            ) {
                rows.forEachIndexed { index, (label, value) ->
                    if (index > 0) InfoDivider()
                    InfoRow(label, value)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
            ) {
                InfoSheetAction(
                    label = stringResource(R.string.action_edit),
                    filled = true,
                    onClick = onEdit,
                    modifier = Modifier.weight(1f)
                )
                InfoSheetAction(
                    label = stringResource(android.R.string.cancel),
                    filled = false,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(24.dp))
        }
        }
    }
}
