package com.v2ray.ang.ui.awg

import android.content.Context
import androidx.compose.runtime.Stable
import com.v2ray.ang.R
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.fmt.AwgConfFmt
import com.v2ray.ang.handler.AwgTunnelManager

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

/** Parses a .conf text and stores it as a tunnel. Shared by the standalone activity and the tab. */
fun importAwgConf(context: Context, text: String) {
    val profile = AwgConfFmt.fromConf(text)
    if (profile == null) {
        context.toastError(R.string.toast_config_file_invalid)
        return
    }
    AwgTunnelManager.save(profile)
    context.toastSuccess(R.string.toast_success)
}
