package com.v2ray.ang.ui.awg

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.dto.entities.AwgTunnelProfile
import com.v2ray.ang.fmt.AwgConfFmt
import com.v2ray.ang.handler.AwgTunnelManager
import com.v2ray.ang.ui.compose.currentGlassPalette

/**
 * Everything the AmneziaWG tab needs from the hosting Activity (launchers, permission prompts,
 * file/QR pickers, clipboard). Same callbacks the standalone AwgListActivity used to wire up,
 * so MainActivity can host the tab without the UI knowing about Activity APIs.
 */
@Stable
class AwgTabActions(
    /** "New tunnel": opens the editor with no guid. */
    val onNew: () -> Unit,
    /** Opens the editor for an existing tunnel. */
    val onEdit: (guid: String) -> Unit,
    val onImportClipboard: () -> Unit,
    val onImportFile: () -> Unit,
    val onImportQr: () -> Unit,
    /** Runs [onGranted] now if VPN permission is held, otherwise asks for it first. */
    val onEnsureVpnPermission: (onGranted: () -> Unit) -> Unit,
    /** Tells the host whether the AWG page is currently showing (drives the "return to AWG" lock). */
    val onPageActive: (Boolean) -> Unit,
)

/**
 * Parses a .conf text; toasts and returns null when it is not a valid tunnel config.
 * [name] is the tunnel name to use (the file name on file import); blank lets
 * [AwgConfFmt] fall back to the endpoint host. The name is made unique against
 * the stored tunnels ("WARP4005445", then "WARP4005445 (2)", ...) so repeated
 * imports stay tellable apart.
 */
fun parseAwgConf(context: Context, text: String, name: String = ""): AwgTunnelProfile? {
    val profile = AwgConfFmt.fromConf(text, name)
    if (profile == null) {
        context.toastError(R.string.toast_config_file_invalid)
        return null
    }
    return profile.copy(name = uniqueAwgName(profile.name))
}

private fun uniqueAwgName(base: String): String {
    val taken = AwgTunnelManager.list().map { it.name }.toSet()
    if (base !in taken) return base
    var n = 2
    while ("$base ($n)" in taken) n++
    return "$base ($n)"
}

/** Tunnel name for a picked .conf file: its display name without the extension. */
fun awgImportNameFromUri(context: Context, uri: Uri): String {
    val displayName = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
    return displayName.substringAfterLast('/')
        .removeSuffix(".conf").removeSuffix(".CONF").removeSuffix(".txt")
        .trim()
}

/** Stores [profile], optionally adding client-side WireGuard obfuscation first. */
fun saveAwgProfile(context: Context, profile: AwgTunnelProfile, obfuscate: Boolean = false) {
    val toSave = if (obfuscate) AwgConfFmt.applyWireGuardObfuscation(profile) else profile
    AwgTunnelManager.save(toSave)
    context.toastSuccess(R.string.toast_success)
}

/** Parses a .conf text and stores it as a tunnel. Shared by the standalone activity and the tab. */
fun importAwgConf(context: Context, text: String, obfuscate: Boolean = false, name: String = "") {
    val profile = parseAwgConf(context, text, name) ?: return
    saveAwgProfile(context, profile, obfuscate)
}

/**
 * Shown before importing a plain WireGuard profile, mirroring AmneziaVPN's
 * "Enable WireGuard obfuscation" checkbox on its New connection screen.
 * Profiles that already carry AmneziaWG parameters never see this dialog.
 */
@Composable
fun AwgImportObfuscationDialog(
    profile: AwgTunnelProfile,
    onDismiss: () -> Unit,
    onImport: (obfuscate: Boolean) -> Unit,
) {
    val pal = currentGlassPalette()
    var obfuscate by remember(profile.guid) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.awg_import_title),
                color = pal.ink,
                fontSize = 17.sp,
            )
        },
        text = {
            Column {
                Text(
                    text = profile.name,
                    color = pal.muted,
                    fontSize = 13.sp,
                    maxLines = 2,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { obfuscate = !obfuscate }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = obfuscate,
                        onCheckedChange = { obfuscate = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = pal.navSelected,
                            uncheckedColor = pal.muted,
                            checkmarkColor = pal.card,
                        ),
                    )
                    Text(
                        text = stringResource(R.string.awg_obfuscation_enable),
                        color = pal.ink,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.awg_obfuscation_description),
                    color = pal.muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 48.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onImport(obfuscate) }) {
                Text(stringResource(R.string.awg_import_action), color = pal.navSelected)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel), color = pal.muted)
            }
        },
        containerColor = pal.card,
        titleContentColor = pal.ink,
        textContentColor = pal.muted,
    )
}
