package com.v2ray.ang.ui.userasset

import com.v2ray.ang.ui.glass.GlassSheet
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.AssetUrlCache
import com.v2ray.ang.dto.entities.AssetUrlItem
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.compose.GlassCard
import com.v2ray.ang.ui.compose.GlassIconButton
import com.v2ray.ang.ui.compose.GlassSectionLabel
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetBody
import com.v2ray.ang.ui.compose.GlassSheetGroup
import com.v2ray.ang.ui.compose.GlassDivider
import com.v2ray.ang.ui.compose.GlassSheetItem
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.GlassSheetTitle
import com.v2ray.ang.ui.compose.SelectListDialog
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.currentGlassPalette
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.glass.glassPalette
import androidx.compose.ui.semantics.Role
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

private val AssetRowShape = RoundedCornerShape(18.dp)

class UserAssetActivity : HelperBaseComponentActivity() {

    private val viewModel: UserAssetViewModel by viewModels()
    val extDir by lazy { File(Utils.userAssetPath(this)) }
    private val isLoadingState = MutableStateFlow(false)
    private val geoFilesSourceState = MutableStateFlow("")
    private val refreshTrigger = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        geoFilesSourceState.value = getGeoFilesSources()
    }

    @Composable
    override fun ScreenContent() {
        UserAssetScreen(
            viewModel = viewModel,
            extDir = extDir,
            isLoadingState = isLoadingState,
            geoFilesSourceState = geoFilesSourceState,
            refreshTrigger = refreshTrigger,
            geoFilesSourcesList = AppConfig.GEO_FILES_SOURCES.toList(),
            onBackClick = { finish() },
            onGeoSourceSelected = { value ->
                MmkvManager.encodeSettings(AppConfig.PREF_GEO_FILES_SOURCES, value)
                geoFilesSourceState.value = value
                refreshData()
            },
            onAddFileClick = { showFileChooser() },
            onAddUrlClick = { startActivity(Intent(this, UserAssetUrlActivity::class.java)) },
            onAddQrcodeClick = { importAssetFromQRcode() },
            onDownloadClick = { downloadGeoFiles() },
            onEditAsset = { guid ->
                startActivity(Intent(this, UserAssetUrlActivity::class.java).putExtra("assetId", guid))
            },
            onRemoveAsset = { guid ->
                val asset = viewModel.getAssets().find { it.guid == guid }
                if (asset != null) {
                    extDir.listFiles()?.find { it.name == asset.assetUrl.remarks }?.delete()
                    MmkvManager.removeAssetUrl(guid)
                    initAssets()
                }
            }
        )
    }

    override fun onResume() {
        super.onResume()
        refreshData()
    }

    private fun getGeoFilesSources(): String {
        return MmkvManager.decodeSettingsString(AppConfig.PREF_GEO_FILES_SOURCES) ?: AppConfig.GEO_FILES_SOURCES.first()
    }

    private fun showFileChooser() {
        launchFileChooser { uri ->
            if (uri == null) {
                return@launchFileChooser
            }

            val assetId = Utils.getUuid()
            runCatching {
                val assetItem = AssetUrlItem(
                    getCursorName(uri) ?: uri.toString(),
                    "file"
                )

                val assetList = MmkvManager.decodeAssetUrls()
                if (assetList.any { it.assetUrl.remarks == assetItem.remarks && it.guid != assetId }) {
                    toast(R.string.msg_remark_is_duplicate)
                } else {
                    MmkvManager.encodeAsset(assetId, assetItem)
                    copyFile(uri)
                }
            }.onFailure {
                toastError(R.string.toast_asset_copy_failed)
                MmkvManager.removeAssetUrl(assetId)
            }
        }
    }

    private fun copyFile(uri: Uri): String {
        val targetFile = File(extDir, getCursorName(uri) ?: uri.toString())
        contentResolver.openInputStream(uri).use { inputStream ->
            targetFile.outputStream().use { fileOut ->
                inputStream?.copyTo(fileOut)
                toastSuccess(R.string.toast_success)
                refreshData()
            }
        }
        return targetFile.path
    }

    private fun getCursorName(uri: Uri): String? = try {
        contentResolver.query(uri, null, null, null, null)?.let { cursor ->
            cursor.run {
                if (moveToFirst()) getString(getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                else null
            }.also { cursor.close() }
        }
    } catch (e: Exception) {
        LogUtil.e(AppConfig.TAG, "Failed to get cursor name", e)
        null
    }

    private fun importAssetFromQRcode(): Boolean {
        launchQRCodeScanner { scanResult ->
            if (scanResult != null) {
                importAsset(scanResult)
            }
        }
        return true
    }

    private fun importAsset(url: String?): Boolean {
        try {
            if (!Utils.isValidUrl(url)) {
                toast(R.string.toast_invalid_url)
                return false
            }
            startActivity(
                Intent(this, UserAssetUrlActivity::class.java)
                    .putExtra(UserAssetUrlActivity.ASSET_URL_QRCODE, url)
            )
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to import asset from URL", e)
            return false
        }
        return true
    }

    private fun downloadGeoFiles() {
        refreshData()
        isLoadingState.value = true
        toast(R.string.msg_downloading_content)

        val proxyUsername = SettingsManager.getSocksUsername()
        val proxyPassword = SettingsManager.getSocksPassword()
        val httpPort = SettingsManager.getHttpPort()
        lifecycleScope.launch(Dispatchers.IO) {
            val result = viewModel.downloadGeoFiles(extDir, httpPort, proxyUsername, proxyPassword)
            withContext(Dispatchers.Main) {
                if (result.successCount > 0) {
                    toast(getString(R.string.title_update_config_count, result.successCount))
                } else {
                    toast(getString(R.string.toast_failure))
                }
                refreshData()
                isLoadingState.value = false
            }
        }
    }

    fun initAssets() {
        lifecycleScope.launch(Dispatchers.Default) {
            SettingsManager.initAssets(this@UserAssetActivity, assets)
            withContext(Dispatchers.Main) {
                refreshData()
            }
        }
    }

    fun refreshData() {
        viewModel.reload(getGeoFilesSources())
        refreshTrigger.value++
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserAssetScreen(
    viewModel: UserAssetViewModel,
    extDir: File,
    isLoadingState: MutableStateFlow<Boolean>,
    geoFilesSourceState: MutableStateFlow<String>,
    refreshTrigger: MutableStateFlow<Int>,
    geoFilesSourcesList: List<String>,
    onBackClick: () -> Unit,
    onGeoSourceSelected: (String) -> Unit,
    onAddFileClick: () -> Unit,
    onAddUrlClick: () -> Unit,
    onAddQrcodeClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onEditAsset: (String) -> Unit,
    onRemoveAsset: (String) -> Unit
) {
    val isLoading by isLoadingState.collectAsState()
    val geoFilesSource by geoFilesSourceState.collectAsState()
    val assets by viewModel.assetsFlow.collectAsStateWithLifecycle()
    val trigger by refreshTrigger.collectAsState()

    var showAddMenu by remember { mutableStateOf(false) }
    var deleteTargetGuid by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val persian = isPersianLocale()
    val pal = currentGlassPalette()

    Scaffold(
        containerColor = pal.background,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.title_user_asset_setting),
                onBackClick = onBackClick,
                isLoading = isLoading,
                containerColor = Color.Transparent,
                actions = {
                    Box(modifier = Modifier.padding(end = 6.dp)) {
                        GlassIconButton(
                            painter = painterResource(R.drawable.ic_add_24dp),
                            contentDescription = stringResource(R.string.menu_item_add_asset),
                            onClick = { showAddMenu = true }
                        )
                    }
                    Box(modifier = Modifier.padding(end = 10.dp)) {
                        GlassIconButton(
                            painter = painterResource(R.drawable.ic_cloud_download_24dp),
                            contentDescription = stringResource(R.string.menu_item_download_file),
                            onClick = onDownloadClick,
                            tint = pal.navSelected
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScrollbar(listState),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 28.dp)
        ) {
            item(key = "geo_source_$trigger") {
                GlassSectionLabel(
                    text = if (persian) "\u0645\u0646\u0628\u0639 \u0641\u0627\u06CC\u0644\u200C\u0647\u0627" else "Source"
                )
                GeoSourceCard(
                    title = stringResource(R.string.asset_geo_files_sources),
                    value = geoFilesSource,
                    options = geoFilesSourcesList,
                    onSelected = { onGeoSourceSelected(it) }
                )
            }
            item(key = "asset_header") {
                GlassSectionLabel(
                    text = stringResource(R.string.title_user_asset_setting)
                )
            }
            itemsIndexed(
                items = assets,
                key = { _, item -> "${item.guid}_$trigger" },
                contentType = { _, _ -> "asset-row" }
            ) { _, item ->
                UserAssetItem(
                    item = item,
                    extDir = extDir,
                    onEdit = { onEditAsset(item.guid) },
                    onDeleteClick = { deleteTargetGuid = item.guid }
                )
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    if (showAddMenu) {
        GlassSheet(
            onDismissRequest = { showAddMenu = false },
            shape = GlassSheetShape,
            containerColor = glassSheetContainerColor(),
            tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }
        ) {
            GlassSheetBody(title = stringResource(R.string.menu_item_add_asset)) {
                GlassSheetGroup {
                    GlassSheetItem(
                        title = stringResource(R.string.menu_item_add_file),
                        onClick = { showAddMenu = false; onAddFileClick() },
                        icon = painterResource(R.drawable.ic_add_24dp)
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.menu_item_add_url),
                        onClick = { showAddMenu = false; onAddUrlClick() },
                        icon = painterResource(R.drawable.ic_cloud_download_24dp)
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.menu_item_scan_qrcode),
                        onClick = { showAddMenu = false; onAddQrcodeClick() },
                        icon = painterResource(R.drawable.ic_lg_qr_code_scanner_24dp)
                    )
                }
            }
        }
    }

    if (deleteTargetGuid != null) {
        val guid = deleteTargetGuid!!
        val assetName = assets.find { it.guid == guid }?.assetUrl?.remarks ?: ""
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_asset_file, assetName),
            onConfirm = { onRemoveAsset(guid) },
            onDismiss = { deleteTargetGuid = null }
        )
    }
}

@Composable
private fun UserAssetItem(
    item: AssetUrlCache,
    extDir: File,
    onEdit: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val file = remember(item.guid, item.assetUrl.remarks) {
        extDir.listFiles()?.find { it.name == item.assetUrl.remarks }
    }
    val missing = file == null
    val propertiesText = if (file != null) {
        val dateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
        "${file.length().toTrafficString()}  \u2022  ${dateFormat.format(Date(file.lastModified()))}"
    } else {
        stringResource(R.string.msg_file_not_found)
    }
    val showEditButton = item.assetUrl.locked != true && item.assetUrl.url != "file"
    val pal = currentGlassPalette()
    // A missing file is the one state worth shouting about on this screen, so the
    // accent strip turns red instead of green.
    val stripColor = if (missing) pal.danger else pal.accent

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = AssetRowShape
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(30.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(stripColor.copy(alpha = if (missing) 0.85f else 0.55f))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.assetUrl.remarks,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = pal.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = propertiesText,
                    fontSize = 12.sp,
                    color = if (missing) pal.ink else pal.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showEditButton) {
                AssetActionButton(
                    iconRes = R.drawable.ic_edit_24dp,
                    contentDescription = stringResource(R.string.menu_item_edit_config),
                    tint = pal.muted,
                    onClick = onEdit
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            AssetActionButton(
                iconRes = R.drawable.ic_delete_24dp,
                contentDescription = stringResource(R.string.menu_item_del_config),
                tint = pal.danger,
                onClick = onDeleteClick
            )
        }
    }
}

/** Flat icon chip (ink 6% fill) with a 48 dp touch target, sized to sit inside a list row. */
@Composable
private fun AssetActionButton(
    iconRes: Int,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(shape)
            .glassClickable(shape, dark, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(pal.ink.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun GeoSourceCard(
    title: String,
    value: String,
    options: List<String>,
    onSelected: (String) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    val pal = currentGlassPalette()

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = AssetRowShape
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showDialog = true }
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = pal.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = value,
                    fontSize = 12.sp,
                    color = pal.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (showDialog) {
        SelectListDialog(
            title = title,
            options = options,
            selectedOption = value,
            onSelected = { index, _ ->
                showDialog = false
                options.getOrNull(index)?.let(onSelected)
            },
            onDismiss = { showDialog = false },
            showRadio = true
        )
    }
}
