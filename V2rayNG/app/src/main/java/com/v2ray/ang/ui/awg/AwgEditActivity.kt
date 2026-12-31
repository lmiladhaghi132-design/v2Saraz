package com.v2ray.ang.ui.awg

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.AwgTunnelProfile
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.fmt.AwgConfFmt
import com.v2ray.ang.handler.AwgTunnelManager
import com.v2ray.ang.ui.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.compose.AppTheme
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.compose.FormSwitchRow
import com.v2ray.ang.ui.compose.FormTextField
import com.v2ray.ang.ui.compose.GlassIconButton
import com.v2ray.ang.ui.compose.GlassSectionLabel
import com.v2ray.ang.ui.compose.currentGlassPalette
import com.v2ray.ang.util.Utils

class AwgEditActivity : HelperBaseComponentActivity() {

    companion object {
        const val EXTRA_GUID = "guid"
    }

    @Composable
    override fun ScreenContent() {
        val guid = intent.getStringExtra(EXTRA_GUID)
        val existing = guid?.let { AwgTunnelManager.get(it) }

        AppTheme {
            AwgEditScreen(
                initial = existing,
                onBack = { finish() },
                onSave = { profile ->
                    val error = AwgConfFmt.validate(profile)
                    if (error != null) {
                        toastError(error)
                    } else {
                        AwgTunnelManager.save(profile)
                        toastSuccess(R.string.toast_success)
                        finish()
                    }
                },
                onDelete = existing?.let {
                    {
                        AwgTunnelManager.delete(it.guid)
                        finish()
                    }
                },
                onShare = { profile ->
                    Utils.setClipboard(this, AwgConfFmt.toConf(profile))
                    toastSuccess(R.string.toast_success)
                },
                onPasteFromClipboard = {
                    val text = Utils.getClipboard(this)
                    if (text.isBlank()) {
                        toastError(R.string.toast_none_data_clipboard)
                        null
                    } else {
                        val parsed = AwgConfFmt.fromConf(text)
                        if (parsed == null) {
                            toastError(R.string.toast_config_file_invalid)
                        } else {
                            toastSuccess(R.string.toast_success)
                        }
                        parsed
                    }
                },
            )
        }
    }
}

@Composable
private fun AwgEditScreen(
    initial: AwgTunnelProfile?,
    onBack: () -> Unit,
    onSave: (AwgTunnelProfile) -> Unit,
    onDelete: (() -> Unit)?,
    onShare: (AwgTunnelProfile) -> Unit,
    onPasteFromClipboard: () -> AwgTunnelProfile?,
) {
    val pal = currentGlassPalette()
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var privateKey by rememberSaveable { mutableStateOf(initial?.privateKey.orEmpty()) }
    var address by rememberSaveable { mutableStateOf(initial?.address.orEmpty()) }
    var dns by rememberSaveable { mutableStateOf(initial?.dns.orEmpty()) }
    var mtu by rememberSaveable { mutableStateOf(initial?.mtu?.toString().orEmpty()) }

    var peerPublicKey by rememberSaveable { mutableStateOf(initial?.peerPublicKey.orEmpty()) }
    var preSharedKey by rememberSaveable { mutableStateOf(initial?.preSharedKey.orEmpty()) }
    var endpoint by rememberSaveable { mutableStateOf(initial?.endpoint.orEmpty()) }
    var endpointPort by rememberSaveable { mutableStateOf((initial?.endpointPort ?: 51820).toString()) }
    var allowedIPs by rememberSaveable { mutableStateOf(initial?.allowedIPs ?: "0.0.0.0/0,::/0") }
    var keepalive by rememberSaveable { mutableStateOf((initial?.persistentKeepalive ?: 25).toString()) }

    var amneziaEnabled by rememberSaveable { mutableStateOf(initial?.isAmneziaWg() ?: false) }
    var jc by rememberSaveable { mutableStateOf(initial?.junkPacketCount?.toString().orEmpty()) }
    var jmin by rememberSaveable { mutableStateOf(initial?.junkPacketMinSize?.toString().orEmpty()) }
    var jmax by rememberSaveable { mutableStateOf(initial?.junkPacketMaxSize?.toString().orEmpty()) }
    var s1 by rememberSaveable { mutableStateOf(initial?.initPacketJunkSize?.toString().orEmpty()) }
    var s2 by rememberSaveable { mutableStateOf(initial?.responsePacketJunkSize?.toString().orEmpty()) }
    var s3 by rememberSaveable { mutableStateOf(initial?.cookieReplyPacketJunkSize?.toString().orEmpty()) }
    var s4 by rememberSaveable { mutableStateOf(initial?.transportPacketJunkSize?.toString().orEmpty()) }
    // H1-H4 accept either a plain integer ("1234") or an AWG 2.0 range
    // ("120-999"), so they're kept as free-text fields, not numeric ones.
    var h1 by rememberSaveable { mutableStateOf(initial?.initPacketMagicHeader.orEmpty()) }
    var h2 by rememberSaveable { mutableStateOf(initial?.responsePacketMagicHeader.orEmpty()) }
    var h3 by rememberSaveable { mutableStateOf(initial?.underloadPacketMagicHeader.orEmpty()) }
    var h4 by rememberSaveable { mutableStateOf(initial?.transportPacketMagicHeader.orEmpty()) }
    var headerProtectionKey by rememberSaveable { mutableStateOf(initial?.headerProtectionKey.orEmpty()) }

    var i1 by rememberSaveable { mutableStateOf(initial?.specialJunk1.orEmpty()) }
    var i2 by rememberSaveable { mutableStateOf(initial?.specialJunk2.orEmpty()) }
    var i3 by rememberSaveable { mutableStateOf(initial?.specialJunk3.orEmpty()) }
    var i4 by rememberSaveable { mutableStateOf(initial?.specialJunk4.orEmpty()) }
    var i5 by rememberSaveable { mutableStateOf(initial?.specialJunk5.orEmpty()) }
    var contentPaddingAddition by rememberSaveable { mutableStateOf(initial?.contentPaddingAddition.orEmpty()) }
    var rekeyAfterTime by rememberSaveable { mutableStateOf(initial?.rekeyAfterTime.orEmpty()) }
    var rekeyTimeout by rememberSaveable { mutableStateOf(initial?.rekeyTimeout.orEmpty()) }
    var rejectAfterTime by rememberSaveable { mutableStateOf(initial?.rejectAfterTime.orEmpty()) }
    var keepaliveTimeout by rememberSaveable { mutableStateOf(initial?.keepaliveTimeout.orEmpty()) }
    var maxHandshakeAttempts by rememberSaveable { mutableStateOf(initial?.maxHandshakeAttempts.orEmpty()) }
    var randomTrailers by rememberSaveable { mutableStateOf(initial?.randomTrailers ?: false) }
    var disableCookies by rememberSaveable { mutableStateOf(initial?.disableCookies ?: false) }

    fun buildProfile(): AwgTunnelProfile {
        val base = initial ?: AwgTunnelProfile()
        return base.copy(
            name = name,
            privateKey = privateKey.trim(),
            address = address.trim(),
            dns = dns.trim(),
            mtu = mtu.toIntOrNull(),
            peerPublicKey = peerPublicKey.trim(),
            preSharedKey = preSharedKey.trim().ifBlank { null },
            endpoint = endpoint.trim(),
            endpointPort = endpointPort.toIntOrNull() ?: 51820,
            allowedIPs = allowedIPs.trim().ifBlank { "0.0.0.0/0,::/0" },
            persistentKeepalive = keepalive.toIntOrNull() ?: 0,
            junkPacketCount = if (amneziaEnabled) jc.toIntOrNull() else null,
            junkPacketMinSize = if (amneziaEnabled) jmin.toIntOrNull() else null,
            junkPacketMaxSize = if (amneziaEnabled) jmax.toIntOrNull() else null,
            initPacketJunkSize = if (amneziaEnabled) s1.toIntOrNull() else null,
            responsePacketJunkSize = if (amneziaEnabled) s2.toIntOrNull() else null,
            cookieReplyPacketJunkSize = if (amneziaEnabled) s3.toIntOrNull() else null,
            transportPacketJunkSize = if (amneziaEnabled) s4.toIntOrNull() else null,
            initPacketMagicHeader = if (amneziaEnabled) h1.trim().ifBlank { null } else null,
            responsePacketMagicHeader = if (amneziaEnabled) h2.trim().ifBlank { null } else null,
            underloadPacketMagicHeader = if (amneziaEnabled) h3.trim().ifBlank { null } else null,
            transportPacketMagicHeader = if (amneziaEnabled) h4.trim().ifBlank { null } else null,
            headerProtectionKey = if (amneziaEnabled) headerProtectionKey.trim().ifBlank { null } else null,
            specialJunk1 = if (amneziaEnabled) i1.trim().ifBlank { null } else null,
            specialJunk2 = if (amneziaEnabled) i2.trim().ifBlank { null } else null,
            specialJunk3 = if (amneziaEnabled) i3.trim().ifBlank { null } else null,
            specialJunk4 = if (amneziaEnabled) i4.trim().ifBlank { null } else null,
            specialJunk5 = if (amneziaEnabled) i5.trim().ifBlank { null } else null,
            contentPaddingAddition = if (amneziaEnabled) contentPaddingAddition.trim().ifBlank { null } else null,
            rekeyAfterTime = if (amneziaEnabled) rekeyAfterTime.trim().ifBlank { null } else null,
            rekeyTimeout = if (amneziaEnabled) rekeyTimeout.trim().ifBlank { null } else null,
            rejectAfterTime = if (amneziaEnabled) rejectAfterTime.trim().ifBlank { null } else null,
            keepaliveTimeout = if (amneziaEnabled) keepaliveTimeout.trim().ifBlank { null } else null,
            maxHandshakeAttempts = if (amneziaEnabled) maxHandshakeAttempts.trim().ifBlank { null } else null,
            randomTrailers = if (amneziaEnabled && randomTrailers) true else null,
            disableCookies = if (amneziaEnabled && disableCookies) true else null,
        )
    }

    fun applyParsed(p: AwgTunnelProfile) {
        if (name.isBlank()) name = p.name
        privateKey = p.privateKey
        address = p.address
        dns = p.dns
        mtu = p.mtu?.toString().orEmpty()
        peerPublicKey = p.peerPublicKey
        preSharedKey = p.preSharedKey.orEmpty()
        endpoint = p.endpoint
        endpointPort = p.endpointPort.toString()
        allowedIPs = p.allowedIPs
        keepalive = p.persistentKeepalive.toString()
        amneziaEnabled = p.isAmneziaWg()
        jc = p.junkPacketCount?.toString().orEmpty()
        jmin = p.junkPacketMinSize?.toString().orEmpty()
        jmax = p.junkPacketMaxSize?.toString().orEmpty()
        s1 = p.initPacketJunkSize?.toString().orEmpty()
        s2 = p.responsePacketJunkSize?.toString().orEmpty()
        s3 = p.cookieReplyPacketJunkSize?.toString().orEmpty()
        s4 = p.transportPacketJunkSize?.toString().orEmpty()
        h1 = p.initPacketMagicHeader.orEmpty()
        h2 = p.responsePacketMagicHeader.orEmpty()
        h3 = p.underloadPacketMagicHeader.orEmpty()
        h4 = p.transportPacketMagicHeader.orEmpty()
        headerProtectionKey = p.headerProtectionKey.orEmpty()
        i1 = p.specialJunk1.orEmpty()
        i2 = p.specialJunk2.orEmpty()
        i3 = p.specialJunk3.orEmpty()
        i4 = p.specialJunk4.orEmpty()
        i5 = p.specialJunk5.orEmpty()
        contentPaddingAddition = p.contentPaddingAddition.orEmpty()
        rekeyAfterTime = p.rekeyAfterTime.orEmpty()
        rekeyTimeout = p.rekeyTimeout.orEmpty()
        rejectAfterTime = p.rejectAfterTime.orEmpty()
        keepaliveTimeout = p.keepaliveTimeout.orEmpty()
        maxHandshakeAttempts = p.maxHandshakeAttempts.orEmpty()
        randomTrailers = p.randomTrailers ?: false
        disableCookies = p.disableCookies ?: false
    }

    if (showDeleteDialog && onDelete != null) {
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_tunnel),
            onConfirm = {
                showDeleteDialog = false
                onDelete()
            },
            onDismiss = { showDeleteDialog = false }
        )
    }

    Scaffold(
        containerColor = pal.background,
        topBar = {
            AppTopBar(
                title = if (initial == null) stringResource(R.string.ui_new_tunnel) else stringResource(R.string.ui_edit_tunnel),
                onBackClick = onBack,
                actions = {
                    GlassIconButton(
                        painter = painterResource(R.drawable.ic_lg_content_paste_24dp),
                        contentDescription = stringResource(R.string.ui_paste_from_clipboard),
                        onClick = { onPasteFromClipboard()?.let { applyParsed(it) } },
                        modifier = Modifier.padding(end = if (onDelete != null) 4.dp else 8.dp)
                    )
                    if (onDelete != null) {
                        GlassIconButton(
                            painter = painterResource(R.drawable.ic_delete_24dp),
                            contentDescription = stringResource(R.string.ui_delete),
                            onClick = { showDeleteDialog = true },
                            tint = pal.danger,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item { SectionHeader(stringResource(R.string.ui_interface)) }
            item { FormTextField(stringResource(R.string.ui_name), name, { name = it }) }
            item { FormTextField(stringResource(R.string.ui_private_key), privateKey, { privateKey = it }) }
            item { FormTextField("Address (CIDR, comma-separated)", address, { address = it }, placeholder = "10.0.0.2/32") }
            item { FormTextField("DNS", dns, { dns = it }, placeholder = "1.1.1.1") }
            item { FormTextField("MTU", mtu, { mtu = it }, keyboardType = KeyboardType.Number) }

            item { SectionHeader(stringResource(R.string.ui_peer)) }
            item { FormTextField(stringResource(R.string.ui_peer_public_key), peerPublicKey, { peerPublicKey = it }) }
            item { FormTextField(stringResource(R.string.ui_pre_shared_key_optional), preSharedKey, { preSharedKey = it }) }
            item { FormTextField(stringResource(R.string.ui_endpoint_host), endpoint, { endpoint = it }) }
            item { FormTextField(stringResource(R.string.ui_endpoint_port), endpointPort, { endpointPort = it }, keyboardType = KeyboardType.Number) }
            item { FormTextField("Allowed IPs", allowedIPs, { allowedIPs = it }) }
            item { FormTextField("Persistent keepalive (s)", keepalive, { keepalive = it }, keyboardType = KeyboardType.Number) }

            item { SectionHeader(stringResource(R.string.ui_amneziawg_obfuscation)) }
            item {
                FormSwitchRow(
                    stringResource(R.string.ui_enable_wireguard_obfuscation),
                    amneziaEnabled,
                    { enabled ->
                        amneziaEnabled = enabled
                        if (enabled) {
                            // Prefill the client-side junk defaults (same as the
                            // import checkbox) so enabling actually obfuscates
                            // instead of saving an all-empty parameter set.
                            if (jc.isBlank()) jc = AwgConfFmt.DEFAULT_JUNK_PACKET_COUNT.toString()
                            if (jmin.isBlank()) jmin = AwgConfFmt.DEFAULT_JUNK_PACKET_MIN_SIZE.toString()
                            if (jmax.isBlank()) jmax = AwgConfFmt.DEFAULT_JUNK_PACKET_MAX_SIZE.toString()
                        }
                    }
                )
            }
            if (amneziaEnabled) {
                item { FormTextField("Jc — junk packet count", jc, { jc = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("Jmin — junk min size", jmin, { jmin = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("Jmax — junk max size", jmax, { jmax = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("S1 — init packet junk size", s1, { s1 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("S2 — response packet junk size", s2, { s2 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("S3 — cookie reply junk size", s3, { s3 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("S4 — transport packet junk size", s4, { s4 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("H1 — init magic header (int or min-max)", h1, { h1 = it }, placeholder = "1234567891 or 337018993-373784123") }
                item { FormTextField("H2 — response magic header (int or min-max)", h2, { h2 = it }) }
                item { FormTextField("H3 — underload magic header (int or min-max)", h3, { h3 = it }) }
                item { FormTextField("H4 — transport magic header (int or min-max)", h4, { h4 = it }) }
                item { FormTextField("Header protection key (AWG 3.1, optional)", headerProtectionKey, { headerProtectionKey = it }) }

                item { SectionHeader("AWG 2.0 — special junk (I1-I5)") }
                item { FormTextField("I1", i1, { i1 = it }, placeholder = "<b 0x...> or <r 34>") }
                item { FormTextField("I2 (optional)", i2, { i2 = it }) }
                item { FormTextField("I3 (optional)", i3, { i3 = it }) }
                item { FormTextField("I4 (optional)", i4, { i4 = it }) }
                item { FormTextField("I5 (optional)", i5, { i5 = it }) }

                item { SectionHeader("AWG 2.0 — timing & padding") }
                item { FormTextField("ContentPaddingAddition (int or min-max)", contentPaddingAddition, { contentPaddingAddition = it }) }
                item { FormTextField("RekeyAfterTime (int or min-max)", rekeyAfterTime, { rekeyAfterTime = it }) }
                item { FormTextField("RekeyTimeout (int or min-max)", rekeyTimeout, { rekeyTimeout = it }) }
                item { FormTextField("RejectAfterTime (int or min-max)", rejectAfterTime, { rejectAfterTime = it }) }
                item { FormTextField("KeepaliveTimeout (int or min-max)", keepaliveTimeout, { keepaliveTimeout = it }) }
                item { FormTextField("MaxHandshakeAttempts (int or min-max)", maxHandshakeAttempts, { maxHandshakeAttempts = it }) }
                item { FormSwitchRow("RandomTrailers", randomTrailers, { randomTrailers = it }) }
                item { FormSwitchRow("DisableCookies", disableCookies, { disableCookies = it }) }
            }

            item { Spacer(Modifier.height(12.dp)) }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(
                        onClick = { onShare(buildProfile()) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.ui_copy_conf), color = pal.muted, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(
                        onClick = { onSave(buildProfile()) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.ui_save), color = pal.navSelected, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    GlassSectionLabel(text = text)
}
