package com.v2ray.ang.ui.main

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.AwgTunnelProfile
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.AboutActivity
import com.v2ray.ang.ui.backup.BackupActivity
import com.v2ray.ang.ui.awg.AwgEditActivity
import com.v2ray.ang.ui.awg.AwgTabActions
import com.v2ray.ang.ui.awg.AwgImportObfuscationDialog
import com.v2ray.ang.ui.awg.awgImportNameFromUri
import com.v2ray.ang.ui.awg.parseAwgConf
import com.v2ray.ang.ui.awg.saveAwgProfile
import com.v2ray.ang.ui.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.checkupdate.CheckUpdateActivity
import com.v2ray.ang.ui.logcat.LogcatActivity
import com.v2ray.ang.ui.perappproxy.PerAppProxyActivity
import com.v2ray.ang.ui.routing.RoutingSettingActivity
import com.v2ray.ang.ui.server.ProfileEditorResult
import com.v2ray.ang.ui.server.ServerCustomConfigActivity
import com.v2ray.ang.ui.server.ServerGroupActivity
import com.v2ray.ang.ui.server.ServerHttpActivity
import com.v2ray.ang.ui.server.ServerProxyChainActivity
import com.v2ray.ang.ui.server.ServerShadowsocksActivity
import com.v2ray.ang.ui.server.ServerSocksActivity
import com.v2ray.ang.ui.server.ServerTrojanActivity
import com.v2ray.ang.ui.server.ServerVlessActivity
import com.v2ray.ang.ui.server.ServerVmessActivity
import com.v2ray.ang.ui.server.ServerWireguardActivity
import com.v2ray.ang.ui.settings.SettingsActivity
import com.v2ray.ang.ui.settings.SettingsViewModel
import com.v2ray.ang.ui.subscription.SubSettingActivity
import com.v2ray.ang.ui.userasset.UserAssetActivity
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

class MainActivity : HelperBaseComponentActivity() {

    companion object {
        private const val NAVIGATION_PREFS = "navigation_state"
        private const val USE_XRAY_SCREEN = true
        const val KEY_AWG_PAGE_LOCKED = "awg_page_locked"
    }

    private val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application, MainRepository(application as AngApplication))
    }

    /** True after the user cancels a connect that is still waiting on VPN permission. */
    private var connectCancelled = false

    private val requestVpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK && !connectCancelled) startV2Ray()
            else if (it.resultCode != RESULT_OK) onVpnPermissionDenied()
            connectCancelled = false
        }

    private val profileEditorLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val action = data.getStringExtra(ProfileEditorResult.EXTRA_ACTION)
                ?: return@registerForActivityResult
            if (action != ProfileEditorResult.ACTION_SAVED &&
                action != ProfileEditorResult.ACTION_DELETED
            ) return@registerForActivityResult
            val restartService = data.getBooleanExtra(
                ProfileEditorResult.EXTRA_RESTART_SERVICE, false
            )
            mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService && mainViewModel.uiState.value.isRunning) {
                restartV2Ray()
            }
        }

    private val settingsViewModel: SettingsViewModel by viewModels()

    /** Applies what the settings changed (service restart, group refresh). Runs when a settings screen is left. */
    private fun applySettingsChanges() {
        val restartService = SettingsChangeManager.consumeRestartService()
        val refreshGroups = SettingsChangeManager.consumeSetupGroupTab()
        mainViewModel.refreshUiSettings()
        if (refreshGroups) mainViewModel.onAction(MainAction.RefreshGroups)
        if (restartService && mainViewModel.uiState.value.isRunning) restartV2Ray()
    }

    private val settingsActivityLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { applySettingsChanges() }

    // ---- AmneziaWG tab (hosted in XrayScreen). Same launchers the standalone AwgListActivity used. ----
    private val awgVpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val onGranted = pendingAwgConnect
            pendingAwgConnect = null
            if (it.resultCode == RESULT_OK) onGranted?.invoke() else onVpnPermissionDenied()
        }

    /** The AmneziaWG connect waiting on the VPN permission dialog. */
    private var pendingAwgConnect: (() -> Unit)? = null

    private var permissionDeniedCount by mutableStateOf(0)

    private fun onVpnPermissionDenied() {
        permissionDeniedCount++
        toast(R.string.xray_vpn_permission_denied)
    }

    private val awgEditLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    /** Plain WireGuard profile waiting on the obfuscation choice before import. */
    private var pendingAwgImport by mutableStateOf<AwgTunnelProfile?>(null)

    private fun handleAwgImport(text: String, name: String = "") {
        val profile = parseAwgConf(this, text, name) ?: return
        if (profile.isAmneziaWg()) {
            // Already obfuscated: import as-is, never overwrite its parameters.
            saveAwgProfile(this, profile)
        } else {
            pendingAwgImport = profile
        }
    }

    private val awgActions = AwgTabActions(
        onNew = { openAwgEditor(null) },
        onEdit = { guid -> openAwgEditor(guid) },
        onImportClipboard = {
            val text = Utils.getClipboard(this)
            if (text.isBlank()) toastError(R.string.toast_none_data_clipboard) else handleAwgImport(text)
        },
        onImportFile = {
            launchFileChooser("*/*") { uri ->
                uri ?: return@launchFileChooser
                runCatching {
                    contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()?.let { text -> handleAwgImport(text, awgImportNameFromUri(this, uri)) }
            }
        },
        onImportQr = {
            launchQRCodeScanner { result -> result?.let { handleAwgImport(it) } }
        },
        onEnsureVpnPermission = { onGranted ->
            val intent = VpnService.prepare(this)
            if (intent == null) {
                onGranted()
            } else {
                pendingAwgConnect = onGranted
                awgVpnPermissionLauncher.launch(intent)
            }
        },
        onPageActive = { active -> setAwgPageLocked(active) },
    )

    private fun openAwgEditor(guid: String?) {
        val intent = Intent(this, AwgEditActivity::class.java)
        guid?.let { intent.putExtra(AwgEditActivity.EXTRA_GUID, it) }
        awgEditLauncher.launch(intent)
    }

    private fun setAwgPageLocked(locked: Boolean) {
        getSharedPreferences(NAVIGATION_PREFS, MODE_PRIVATE).edit {
            putBoolean(KEY_AWG_PAGE_LOCKED, locked)
        }
    }

    @Suppress("SimplifyBooleanWithConstants")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, backgroundOnBackCallback)

        // With the Xray screen the AWG page is an in-page tab (XrayScreen opens on it when locked),
        // so only the legacy screen still jumps to the standalone AwgListActivity.
        if (!USE_XRAY_SCREEN && shouldReturnToAwg()) {
            openLockedAwg()
            return
        }

        mainViewModel.onAction(MainAction.Initialize)

        checkAndRequestPermission(PermissionType.POST_NOTIFICATIONS) {}
    }

    @Suppress("SimplifyBooleanWithConstants")
    override fun onResume() {
        super.onResume()
        // Start-success/failure broadcasts can be missed while the app is in the background; ask the
        // service for its real state so the connect card never stays on a stale "failed".
        mainViewModel.refreshServiceState()
        if (!USE_XRAY_SCREEN && !isFinishing && shouldReturnToAwg()) {
            openLockedAwg()
        }
    }

    private fun shouldReturnToAwg(): Boolean =
        getSharedPreferences(NAVIGATION_PREFS, MODE_PRIVATE)
            .getBoolean(KEY_AWG_PAGE_LOCKED, false)

    private fun openLockedAwg() {
        startActivity(
            Intent(this, com.v2ray.ang.ui.awg.AwgListActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
        )
    }

    @Composable
    override fun ScreenContent() {
        val onAction: (MainAction) -> Unit = { action ->
            when (action) {
                MainAction.ToggleService -> handleFabAction()
                MainAction.CancelConnecting -> cancelConnecting()
                is MainAction.TestCurrentServer -> handleLayoutTestClick(action.requestId)
                MainAction.CheckIpCurrentServer -> mainViewModel.onAction(action)
                MainAction.ImportQRcode -> importQRcode()
                MainAction.ImportClipboard -> importClipboard()
                MainAction.ImportConfigLocal -> importConfigLocal()
                is MainAction.ImportManually -> importManually(action.type)
                MainAction.RestartService -> restartV2Ray()
                MainAction.LocateSelectedServer -> mainViewModel.triggerLocateSelectedServer()
                is MainAction.SelectServer -> setSelectServer(action.guid)
                is MainAction.EditServer -> editServer(action.guid, action.profile)
                is MainAction.ShareClipboard -> shareToClipboard(action.guid)
                is MainAction.ShareFullContent -> shareFullContentAsync(action.guid)
                else -> mainViewModel.onAction(action)
            }
        }
        pendingAwgImport?.let { profile ->
            AwgImportObfuscationDialog(
                profile = profile,
                onDismiss = { pendingAwgImport = null },
                onImport = { obfuscate ->
                    pendingAwgImport = null
                    saveAwgProfile(this, profile, obfuscate)
                },
            )
        }
        // Stage 2A: flip to false to get the old screen back (connect pill included).
        if (USE_XRAY_SCREEN) {
            com.v2ray.ang.ui.xray.XrayScreen(
                permissionDeniedCount = permissionDeniedCount,
                mainViewModel = mainViewModel,
                onAction = onAction,
                onNavigate = { route -> navigateTo(route) },
                awg = awgActions,
                settingsViewModel = settingsViewModel,
                onModeHelp = { Utils.openUri(this, AppConfig.APP_WIKI_MODE) },
                onSettingsLeft = { applySettingsChanges() },
                startOnAwg = shouldReturnToAwg(),
            )
        } else {
            MainScreen(
                mainViewModel = mainViewModel,
                onAction = onAction,
                onNavigate = { route -> navigateTo(route) },
            )
        }
    }

    private fun shareToClipboard(guid: String): Boolean =
        AngConfigManager.share2Clipboard(this, guid) == 0

    private fun shareFullContentAsync(guid: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            val result = AngConfigManager.shareFullContent2Clipboard(this@MainActivity, guid)
            withContext(Dispatchers.Main) {
                if (result == 0) toastSuccess(R.string.toast_success)
                else toastError(R.string.toast_failure)
            }
        }
    }

    private fun navigateTo(destination: String) {
        val intent = when (destination) {
            "sub_setting" -> Intent(this, SubSettingActivity::class.java)
            "per_app_proxy" -> Intent(this, PerAppProxyActivity::class.java)
            "routing_setting" -> Intent(this, RoutingSettingActivity::class.java)
            "awg_tunnels" -> {
                getSharedPreferences(NAVIGATION_PREFS, MODE_PRIVATE).edit {
                    putBoolean(KEY_AWG_PAGE_LOCKED, true)
                }
                startActivity(Intent(this, com.v2ray.ang.ui.awg.AwgListActivity::class.java))
                return
            }
            "user_asset" -> Intent(this, UserAssetActivity::class.java)
            "settings" -> Intent(this, SettingsActivity::class.java)
            "logcat" -> Intent(this, LogcatActivity::class.java)
            "check_update" -> Intent(this, CheckUpdateActivity::class.java)
            "backup_restore" -> Intent(this, BackupActivity::class.java)
            "about" -> Intent(this, AboutActivity::class.java)

            else -> return
        }
        settingsActivityLauncher.launch(intent)
    }

    /**
     * Cancel an in-flight connect: abandon a start still waiting on the VPN
     * permission dialog, and stop the service unconditionally (it may be starting
     * or already up but unverified). Stopping when nothing runs is a no-op, and a
     * core that confirms running just after this still receives the stop.
     */
    private fun cancelConnecting() {
        connectCancelled = true
        LauncherManager.stopService(this)
    }

    private fun handleFabAction() {
        connectCancelled = false
        if (mainViewModel.uiState.value.isRunning) {
            LauncherManager.stopService(this)
        } else if (SettingsManager.isVpnMode()) {
            val intent = VpnService.prepare(this)
            if (intent == null) startV2Ray() else requestVpnPermission.launch(intent)
        } else {
            startV2Ray()
        }
    }

    private fun handleLayoutTestClick(requestId: Long) {
        if (mainViewModel.uiState.value.isRunning) {
            mainViewModel.testCurrentServerRealPing(requestId)
        }
    }

    private fun startV2Ray() {
        if (mainViewModel.uiState.value.selectedGuid.isNullOrEmpty()) {
            toast(R.string.title_file_chooser)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
            MmkvManager.decodeSettingsBool(AppConfig.PREF_PROXY_SHARING)
        ) {
            checkAndRequestPermission(PermissionType.ACCESS_LOCAL_NETWORK) {}
        }
        LauncherManager.startService(this)
    }

    private fun restartV2Ray() {
        // Restart only restarts: it never connects a tunnel that is off.
        if (!mainViewModel.uiState.value.isRunning) return
        LauncherManager.stopService(this)
        connectCancelled = false
        lifecycleScope.launch {
            delay(500.milliseconds)
            val permission = if (SettingsManager.isVpnMode()) VpnService.prepare(this@MainActivity) else null
            if (permission == null) startV2Ray() else requestVpnPermission.launch(permission)
        }
    }

    private fun importManually(createConfigType: Int) {
        val intent = when (createConfigType) {
            EConfigType.POLICYGROUP.value -> Intent(this, ServerGroupActivity::class.java)
            EConfigType.PROXYCHAIN.value -> Intent(this, ServerProxyChainActivity::class.java)
            EConfigType.VMESS.value -> Intent(this, ServerVmessActivity::class.java)
            EConfigType.VLESS.value -> Intent(this, ServerVlessActivity::class.java)
            EConfigType.SHADOWSOCKS.value -> Intent(this, ServerShadowsocksActivity::class.java)
            EConfigType.SOCKS.value -> Intent(this, ServerSocksActivity::class.java)
            EConfigType.HTTP.value -> Intent(this, ServerHttpActivity::class.java)
            EConfigType.TROJAN.value -> Intent(this, ServerTrojanActivity::class.java)
            EConfigType.WIREGUARD.value -> Intent(this, ServerWireguardActivity::class.java)
            else -> Intent(this, ServerHttpActivity::class.java).apply {
                putExtra("createConfigType", createConfigType)
            }
        }.apply {
            // Manually created configs belong to the Default group, like imported ones.
            putExtra("subscriptionId", AppConfig.DEFAULT_SUBSCRIPTION_ID)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun importQRcode() {
        launchQRCodeScanner { scanResult ->
            if (scanResult != null) {
                mainViewModel.onAction(MainAction.ImportBatchConfig(scanResult))
            }
        }
    }

    private fun importClipboard() {
        try {
            val text = Utils.getClipboard(this)
            mainViewModel.onAction(MainAction.ImportBatchConfig(text))
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to import config from clipboard", e)
        }
    }

    private fun importConfigLocal() {
        launchFileChooser { uri ->
            if (uri == null) return@launchFileChooser
            try {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    mainViewModel.onAction(MainAction.ImportBatchConfig(reader.readText()))
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to read content from URI", e)
            }
        }
    }

    private fun editServer(guid: String, profile: ProfileItem) {
        val activityClass = when (profile.configType) {
            EConfigType.CUSTOM -> ServerCustomConfigActivity::class.java
            EConfigType.POLICYGROUP -> ServerGroupActivity::class.java
            EConfigType.PROXYCHAIN -> ServerProxyChainActivity::class.java
            EConfigType.VMESS -> ServerVmessActivity::class.java
            EConfigType.VLESS -> ServerVlessActivity::class.java
            EConfigType.SHADOWSOCKS -> ServerShadowsocksActivity::class.java
            EConfigType.SOCKS -> ServerSocksActivity::class.java
            EConfigType.HTTP -> ServerHttpActivity::class.java
            EConfigType.TROJAN -> ServerTrojanActivity::class.java
            EConfigType.WIREGUARD -> ServerWireguardActivity::class.java
        }
        val intent = Intent(this, activityClass).apply {
            putExtra("guid", guid)
            putExtra("isRunning", mainViewModel.uiState.value.isRunning)
            putExtra("createConfigType", profile.configType.value)
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun setSelectServer(guid: String) {
        val selected = mainViewModel.uiState.value.selectedGuid
        if (guid != selected) {
            mainViewModel.updateSelectedGuid(guid)
            if (mainViewModel.uiState.value.isRunning) restartV2Ray()
        }
    }

    // Back backgrounds the app only when nothing else handles it: sheets and
    // dialogs register their own OnBackPressedCallback (via BackHandler) and
    // run first because they were added later. The previous onKeyDown
    // override intercepted hardware back before the dispatcher, so an open
    // sheet could not be dismissed with the back button.
    private val backgroundOnBackCallback = object : androidx.activity.OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            moveTaskToBack(false)
        }
    }

}