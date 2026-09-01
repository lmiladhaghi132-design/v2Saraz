package com.v2ray.ang.ui.awg

import android.content.Intent
import android.net.VpnService
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.v2ray.ang.dto.entities.AwgTunnelProfile
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.fmt.AwgConfFmt
import com.v2ray.ang.handler.AwgTunnelManager
import com.v2ray.ang.ui.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.compose.AppTheme
import kotlinx.coroutines.launch
import org.amnezia.awg.backend.Tunnel

/**
 * Entry point for the standalone WireGuard/AmneziaWG tunnels feature.
 * Registered separately from the Xray server list; reachable from the
 * navigation drawer ("awg_tunnels" route added in MainDrawer.kt).
 */
class AwgListActivity : HelperBaseComponentActivity() {

    private val requestVpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    private val editLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    @Composable
    override fun ScreenContent() {
        AppTheme {
            AwgListScreen(
                onBack = { finish() },
                onAdd = { openEditor(null) },
                onEdit = { guid -> openEditor(guid) },
                onImportFile = {
                    launchFileChooser("*/*") { uri ->
                        uri ?: return@launchFileChooser
                        runCatching {
                            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        }.getOrNull()?.let { text -> importConf(text) }
                    }
                },
                onImportQr = {
                    launchQRCodeScanner { result -> result?.let { importConf(it) } }
                },
                onEnsureVpnPermission = { onGranted ->
                    val intent = VpnService.prepare(this)
                    if (intent == null) onGranted() else requestVpnPermission.launch(intent)
                },
            )
        }
    }

    private fun openEditor(guid: String?) {
        val intent = Intent(this, AwgEditActivity::class.java)
        guid?.let { intent.putExtra(AwgEditActivity.EXTRA_GUID, it) }
        editLauncher.launch(intent)
    }

    private fun importConf(text: String) {
        val profile = AwgConfFmt.fromConf(text)
        if (profile == null) {
            toastError(com.v2ray.ang.R.string.toast_config_file_invalid)
            return
        }
        AwgTunnelManager.save(profile)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AwgListScreen(
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onImportFile: () -> Unit,
    onImportQr: () -> Unit,
    onEnsureVpnPermission: (onGranted: () -> Unit) -> Unit,
) {
    val tunnels by AwgTunnelManager.tunnels.collectAsState(initial = AwgTunnelManager.list())
    var addMenuOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("WireGuard / AmneziaWG") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = null)
                    }
                }
            )
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End) {
                FloatingActionButton(onClick = { addMenuOpen = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                }
                DropdownMenu(expanded = addMenuOpen, onDismissRequest = { addMenuOpen = false }) {
                    DropdownMenuItem(text = { Text("New tunnel") }, onClick = { addMenuOpen = false; onAdd() })
                    DropdownMenuItem(text = { Text("Import from file (.conf)") }, onClick = { addMenuOpen = false; onImportFile() })
                    DropdownMenuItem(text = { Text("Scan QR code") }, onClick = { addMenuOpen = false; onImportQr() })
                }
            }
        }
    ) { padding ->
        if (tunnels.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("No tunnels yet — tap + to add one")
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                items(tunnels, key = { it.guid }) { profile ->
                    AwgTunnelRow(
                        profile = profile,
                        onClick = { onEdit(profile.guid) },
                        onEnsureVpnPermission = onEnsureVpnPermission,
                    )
                }
            }
        }
    }
}

@Composable
private fun AwgTunnelRow(
    profile: AwgTunnelProfile,
    onClick: () -> Unit,
    onEnsureVpnPermission: (onGranted: () -> Unit) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val state by AwgTunnelManager.stateFlow(profile).collectAsState()
    val isUp = state == Tunnel.State.UP
    // This library version's Tunnel.State only has DOWN/UP (no TOGGLE), so
    // "busy while connecting/disconnecting" is tracked locally instead.
    var isBusy by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(profile.name.ifBlank { "(unnamed)" }, style = MaterialTheme.typography.titleMedium)
                Text(profile.displaySubtitle(), style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = isUp,
                enabled = !isBusy,
                onCheckedChange = { checked ->
                    if (checked) {
                        onEnsureVpnPermission {
                            scope.launch {
                                isBusy = true
                                try {
                                    val err = AwgTunnelManager.connect(context, profile.guid)
                                    if (err != null) context.toastError(err)
                                } finally {
                                    isBusy = false
                                }
                            }
                        }
                    } else {
                        scope.launch {
                            isBusy = true
                            try {
                                AwgTunnelManager.disconnect(context, profile.guid)
                            } finally {
                                isBusy = false
                            }
                        }
                    }
                }
            )
        }
    }
}
