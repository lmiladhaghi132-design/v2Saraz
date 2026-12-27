package com.v2ray.ang.ui.awg

import android.content.Intent
import android.net.VpnService
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.OnBackPressedCallback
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.FlatFab
import com.v2ray.ang.ui.compose.Glass
import com.v2ray.ang.ui.compose.GlassSheetBody
import com.v2ray.ang.ui.compose.GlassSheetGroup
import com.v2ray.ang.ui.compose.GlassDivider
import com.v2ray.ang.ui.compose.GlassSheetItem
import com.v2ray.ang.ui.compose.GlassSheetTitle
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.currentGlassPalette
import com.v2ray.ang.ui.compose.glassSwitchColors
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.compose.rowSelectedFill
import com.v2ray.ang.ui.glass.GlassSheet
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.glass.glassPalette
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
import com.v2ray.ang.extension.toastSuccess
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

    private fun exitAwgPage() {
        getSharedPreferences("navigation_state", MODE_PRIVATE)
            .edit()
            .putBoolean(com.v2ray.ang.ui.main.MainActivity.KEY_AWG_PAGE_LOCKED, false)
            .apply()
        finish()
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                exitAwgPage()
            }
        })
    }

    private val requestVpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    private val editLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    @Composable
    override fun ScreenContent() {
        var pendingImport by remember { mutableStateOf<AwgTunnelProfile?>(null) }
        fun importConf(text: String, name: String = "") {
            val profile = parseAwgConf(this, text, name) ?: return
            if (profile.isAmneziaWg()) {
                saveAwgProfile(this, profile)
            } else {
                pendingImport = profile
            }
        }
        AppTheme {
            AwgListScreen(
                onBack = { exitAwgPage() },
                onAdd = { openEditor(null) },
                onEdit = { guid -> openEditor(guid) },
                onImportFile = {
                    launchFileChooser("*/*") { uri ->
                        uri ?: return@launchFileChooser
                        runCatching {
                            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        }.getOrNull()?.let { text -> importConf(text, awgImportNameFromUri(this, uri)) }
                    }
                },
                onImportQr = {
                    launchQRCodeScanner { result -> result?.let { importConf(it) } }
                },
                onImportClipboard = {
                    val text = com.v2ray.ang.util.Utils.getClipboard(this)
                    if (text.isBlank()) {
                        toastError(com.v2ray.ang.R.string.toast_none_data_clipboard)
                    } else {
                        importConf(text)
                    }
                },
                onEnsureVpnPermission = { onGranted ->
                    val intent = VpnService.prepare(this)
                    if (intent == null) onGranted() else requestVpnPermission.launch(intent)
                },
            )
            pendingImport?.let { profile ->
                AwgImportObfuscationDialog(
                    profile = profile,
                    onDismiss = { pendingImport = null },
                    onImport = { obfuscate ->
                        pendingImport = null
                        saveAwgProfile(this, profile, obfuscate)
                    },
                )
            }
        }
    }

    private fun openEditor(guid: String?) {
        val intent = Intent(this, AwgEditActivity::class.java)
        guid?.let { intent.putExtra(AwgEditActivity.EXTRA_GUID, it) }
        editLauncher.launch(intent)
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
    onImportClipboard: () -> Unit,
    onEnsureVpnPermission: (onGranted: () -> Unit) -> Unit,
) {
    val persian = isPersianLocale()
    fun t(en: String, fa: String) = if (persian) fa else en
    val pal = currentGlassPalette()
    val tunnels by AwgTunnelManager.tunnels.collectAsState(initial = AwgTunnelManager.list())
    var addMenuOpen by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = pal.background,
        topBar = {
            AppTopBar(title = "WireGuard / AmneziaWG", onBackClick = onBack)
        },
        floatingActionButton = {
            FlatFab(
                painter = painterResource(R.drawable.ic_add_24dp),
                contentDescription = t("Add tunnel", "افزودن تونل"),
                onClick = { addMenuOpen = true }
            )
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
                Text(
                    text = t("No tunnels yet — tap + to add one", "هنوز تونلی وجود ندارد — برای افزودن + را بزنید"),
                    color = pal.muted,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
            ) {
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

    if (addMenuOpen) {
        GlassSheet(onDismissRequest = { addMenuOpen = false }) {
            GlassSheetBody(title = t("Add tunnel", "افزودن تونل")) {
                GlassSheetGroup {
                    GlassSheetItem(
                        title = t("Import from file (.conf)", "وارد کردن از فایل (.conf)"),
                        icon = painterResource(R.drawable.ic_lg_folder_open_24dp),
                        onClick = { addMenuOpen = false; onImportFile() }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = t("Paste from clipboard", "چسباندن از کلیپ‌بورد"),
                        icon = painterResource(R.drawable.ic_lg_content_paste_24dp),
                        onClick = { addMenuOpen = false; onImportClipboard() }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = t("New tunnel", "تونل جدید"),
                        icon = painterResource(R.drawable.ic_lg_add_circle_outline_24dp),
                        onClick = { addMenuOpen = false; onAdd() }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = t("Scan QR code", "اسکن کد QR"),
                        icon = painterResource(R.drawable.ic_lg_qr_code_scanner_24dp),
                        onClick = { addMenuOpen = false; onImportQr() }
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
    val persian = isPersianLocale()
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    val state by AwgTunnelManager.stateFlow(profile).collectAsState()
    val isUp = state == Tunnel.State.UP
    // This library version's Tunnel.State only has DOWN/UP (no TOGGLE), so
    // "busy while connecting/disconnecting" is tracked locally instead.
    var isBusy by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Glass.RadiusCard)

    // Flat card row: card fill + hairline (accent border + 6% fill while the tunnel is up).
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(shape)
            .then(if (isUp) Modifier.background(pal.card).background(pal.rowSelectedFill()) else Modifier.background(pal.card))
            .border(if (isUp) 1.5.dp else 1.dp, if (isUp) pal.accent else pal.hairline, shape)
            .glassClickable(shape, dark, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = profile.name.ifBlank { if (persian) "(بدون نام)" else "(unnamed)" },
                color = pal.ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = profile.displaySubtitle(),
                color = pal.muted,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = isUp,
            enabled = !isBusy,
            colors = glassSwitchColors(),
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
