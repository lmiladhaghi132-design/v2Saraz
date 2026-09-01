package com.v2ray.ang.ui.awg

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.AwgTunnelProfile
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.fmt.AwgConfFmt
import com.v2ray.ang.handler.AwgTunnelManager
import com.v2ray.ang.ui.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.compose.AppTheme
import com.v2ray.ang.ui.compose.FormTextField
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
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AwgEditScreen(
    initial: AwgTunnelProfile?,
    onBack: () -> Unit,
    onSave: (AwgTunnelProfile) -> Unit,
    onDelete: (() -> Unit)?,
    onShare: (AwgTunnelProfile) -> Unit,
) {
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
    var h1 by rememberSaveable { mutableStateOf(initial?.initPacketMagicHeader?.toString().orEmpty()) }
    var h2 by rememberSaveable { mutableStateOf(initial?.responsePacketMagicHeader?.toString().orEmpty()) }
    var h3 by rememberSaveable { mutableStateOf(initial?.underloadPacketMagicHeader?.toString().orEmpty()) }
    var h4 by rememberSaveable { mutableStateOf(initial?.transportPacketMagicHeader?.toString().orEmpty()) }
    var headerProtectionKey by rememberSaveable { mutableStateOf(initial?.headerProtectionKey.orEmpty()) }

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
            initPacketMagicHeader = if (amneziaEnabled) h1.toLongOrNull() else null,
            responsePacketMagicHeader = if (amneziaEnabled) h2.toLongOrNull() else null,
            underloadPacketMagicHeader = if (amneziaEnabled) h3.toLongOrNull() else null,
            transportPacketMagicHeader = if (amneziaEnabled) h4.toLongOrNull() else null,
            headerProtectionKey = if (amneziaEnabled) headerProtectionKey.trim().ifBlank { null } else null,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (initial == null) "New tunnel" else "Edit tunnel") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = null) }
                },
                actions = {
                    if (onDelete != null) {
                        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = null) }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            item { SectionHeader("Interface") }
            item { FormTextField("Name", name, { name = it }) }
            item { FormTextField("Private key", privateKey, { privateKey = it }) }
            item { FormTextField("Address (CIDR, comma-separated)", address, { address = it }, placeholder = "10.0.0.2/32") }
            item { FormTextField("DNS", dns, { dns = it }, placeholder = "1.1.1.1") }
            item { FormTextField("MTU", mtu, { mtu = it }, keyboardType = KeyboardType.Number) }

            item { SectionHeader("Peer") }
            item { FormTextField("Peer public key", peerPublicKey, { peerPublicKey = it }) }
            item { FormTextField("Pre-shared key (optional)", preSharedKey, { preSharedKey = it }) }
            item { FormTextField("Endpoint host", endpoint, { endpoint = it }) }
            item { FormTextField("Endpoint port", endpointPort, { endpointPort = it }, keyboardType = KeyboardType.Number) }
            item { FormTextField("Allowed IPs", allowedIPs, { allowedIPs = it }) }
            item { FormTextField("Persistent keepalive (s)", keepalive, { keepalive = it }, keyboardType = KeyboardType.Number) }

            item { SectionHeader("AmneziaWG obfuscation") }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Enable AmneziaWG parameters", style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = amneziaEnabled, onCheckedChange = { amneziaEnabled = it })
                }
            }
            if (amneziaEnabled) {
                item { FormTextField("Jc — junk packet count", jc, { jc = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("Jmin — junk min size", jmin, { jmin = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("Jmax — junk max size", jmax, { jmax = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("S1 — init packet junk size", s1, { s1 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("S2 — response packet junk size", s2, { s2 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("S3 — cookie reply junk size", s3, { s3 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("S4 — transport packet junk size", s4, { s4 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("H1 — init magic header", h1, { h1 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("H2 — response magic header", h2, { h2 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("H3 — underload magic header", h3, { h3 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("H4 — transport magic header", h4, { h4 = it }, keyboardType = KeyboardType.Number) }
                item { FormTextField("Header protection key (AWG 3.1, optional)", headerProtectionKey, { headerProtectionKey = it }) }
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp)) }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { onShare(buildProfile()) }) { Text("Copy .conf") }
                    TextButton(onClick = { onSave(buildProfile()) }) { Text("Save") }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}
