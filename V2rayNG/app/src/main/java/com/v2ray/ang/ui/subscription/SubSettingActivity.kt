package com.v2ray.ang.ui.subscription

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.MmkvManager.rememberMmkvBool
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.compose.GlassCard
import com.v2ray.ang.ui.compose.GlassDivider
import com.v2ray.ang.ui.compose.GlassIconButton
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetItem
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.GlassSheetTitle
import com.v2ray.ang.ui.compose.QRCodeDialog
import com.v2ray.ang.ui.compose.ReorderableListItem
import com.v2ray.ang.ui.compose.SettingsSwitchItem
import com.v2ray.ang.ui.compose.glassInkFaint
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.ui.settings.SettingsFilter
import com.v2ray.ang.util.QRCodeDecoder
import com.v2ray.ang.util.Utils
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private val AccentGreen = Color(0xFF2FB26A)
private val AccentPurple = Color(0xFF6B63D6)
private val AccentRed = Color(0xFFD1534A)

class SubSettingActivity : BaseComponentActivity() {
    private val viewModel: SubscriptionsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    @Composable
    override fun ScreenContent() {
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        SubSettingScreen(
            viewModel = viewModel,
            isLoading = isLoading,
            onBackClick = { finish() },
            onAddClick = { startActivity(Intent(this, SubEditActivity::class.java)) },
            onSubUpdate = { viewModel.updateSubscriptions() },
            onEditSub = { subId ->
                startActivity(Intent(this, SubEditActivity::class.java).putExtra("subId", subId))
            },
            onRemoveSub = { subId -> removeSub(subId) },
            onShareQRCode = { url -> QRCodeDecoder.createQRCode(url) },
            onShareClipboard = { url ->
                Utils.setClipboard(this, url)
                toast(getString(R.string.toast_success))
            },
            shareSubMethodEntries = resources.getStringArray(R.array.share_sub_method).toList()
        )
    }

    override fun onResume() {
        super.onResume()
        viewModel.reload()
    }

    private fun removeSub(subId: String) {
        viewModel.remove(subId)
    }
}

/**
 * Subscription groups, rebuilt on the liquid-glass concept: gradient page,
 * frosted bubbles in the top bar, one glass card per group holding the name,
 * url and timestamp with an enable switch, and a tinted action strip below.
 * The share picker and the update options are glass bottom sheets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubSettingScreen(
    viewModel: SubscriptionsViewModel,
    isLoading: Boolean,
    onBackClick: () -> Unit,
    onAddClick: () -> Unit,
    onSubUpdate: () -> Unit,
    onEditSub: (String) -> Unit,
    onRemoveSub: (String) -> Unit,
    onShareQRCode: (String) -> Bitmap?,
    onShareClipboard: (String) -> Unit,
    shareSubMethodEntries: List<String>
) {
    val subscriptions by viewModel.subsFlow.collectAsStateWithLifecycle()
    var showUpdateDialog by remember { mutableStateOf(false) }
    var removeTarget by remember { mutableStateOf<String?>(null) }
    val confirmRemove = MmkvManager.decodeSettingsBool(AppConfig.PREF_CONFIRM_REMOVE, false)

    var shareTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showQRCodeBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var showSearch by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val filter = remember(searchQuery) { SettingsFilter(searchQuery) }
    val filteredSubscriptions = remember(subscriptions, filter) {
        if (!filter.active) subscriptions
        else subscriptions.filter { filter.matches(it.subscription.remarks, it.subscription.url) }
    }

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIndex = subscriptions.indexOfFirst { it.guid == from.key }
        val toIndex = subscriptions.indexOfFirst { it.guid == to.key }
        viewModel.move(fromIndex, toIndex)
    }
    val shareSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val updateSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val pageBrush = Brush.verticalGradient(
        if (isLight) {
            listOf(Color(0xFFF5F7FB), Color(0xFFEBEEF4))
        } else {
            listOf(Color(0xFF15171B), Color(0xFF1B1E24))
        }
    )

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBrush),
        containerColor = Color.Transparent,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.title_sub_setting),
                onBackClick = onBackClick,
                isLoading = isLoading,
                containerColor = Color.Transparent,
                isSearchActive = showSearch,
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                onSearchClose = {
                    searchQuery = ""
                    showSearch = false
                },
                searchPlaceholder = stringResource(R.string.menu_item_search),
                actions = {
                    if (!showSearch) {
                        Box(Modifier.padding(end = 6.dp)) {
                            GlassIconButton(
                                painter = painterResource(R.drawable.ic_search_24dp),
                                contentDescription = stringResource(R.string.menu_item_search),
                                onClick = { showSearch = true }
                            )
                        }
                        Box(Modifier.padding(end = 6.dp)) {
                            GlassIconButton(
                                painter = painterResource(R.drawable.ic_add_24dp),
                                contentDescription = stringResource(R.string.menu_item_add_config),
                                onClick = onAddClick
                            )
                        }
                        Box(Modifier.padding(end = 10.dp)) {
                            GlassIconButton(
                                painter = painterResource(R.drawable.ic_restore_24dp),
                                contentDescription = stringResource(R.string.title_sub_update),
                                onClick = { showUpdateDialog = true }
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScrollbar(lazyListState),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(
                items = filteredSubscriptions,
                key = { _, item -> item.guid },
                contentType = { _, _ -> "subscription-row" }
            ) { _, subCache ->
                ReorderableItem(reorderableState, key = subCache.guid) { isDragging ->
                    ReorderableListItem(
                        scope = this,
                        isDragging = isDragging
                    ) {
                        SubscriptionCard(
                            remarks = subCache.subscription.remarks,
                            url = subCache.subscription.url,
                            lastUpdated = Utils.formatTimestamp(subCache.subscription.lastUpdated),
                            enabled = subCache.subscription.enabled,
                            isDragging = isDragging,
                            onEnabledChange = { checked ->
                                val updated = subCache.subscription.copy()
                                updated.enabled = checked
                                viewModel.update(subCache.guid, updated)
                            },
                            onShare = {
                                shareTarget = Pair(subCache.guid, subCache.subscription.url)
                            },
                            onEdit = { onEditSub(subCache.guid) },
                            onDelete = {
                                if (confirmRemove) removeTarget = subCache.guid
                                else onRemoveSub(subCache.guid)
                            }
                        )
                    }
                }
            }

            if (filter.active && filteredSubscriptions.isEmpty()) {
                item(key = "no_search_results") {
                    Text(
                        text = if (isPersianLocale()) "موردی با این عبارت پیدا نشد" else "No matching subscription",
                        fontSize = 15.sp,
                        color = glassInkFaint(),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 64.dp)
                    )
                }
            }
        }
    }

    if (shareTarget != null) {
        val (_, url) = shareTarget!!
        ModalBottomSheet(
            onDismissRequest = { shareTarget = null },
            sheetState = shareSheetState,
            shape = GlassSheetShape,
            containerColor = glassSheetContainerColor(),
            tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }
        ) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 28.dp)) {
                GlassSheetTitle(text = stringResource(R.string.title_sub_setting))
                shareSubMethodEntries.forEachIndexed { index, label ->
                    GlassSheetItem(
                        title = label,
                        glyph = if (index == 0) "\u25A4" else "\u29C9",
                        onClick = {
                            shareTarget = null
                            when (index) {
                                0 -> showQRCodeBitmap = onShareQRCode(url)
                                1 -> onShareClipboard(url)
                            }
                        }
                    )
                }
            }
        }
    }

    // QR Code Dialog
    if (showQRCodeBitmap != null) {
        QRCodeDialog(
            bitmap = showQRCodeBitmap,
            onDismiss = { showQRCodeBitmap = null }
        )
    }

    if (removeTarget != null) {
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_subscription_group),
            onConfirm = {
                onRemoveSub(removeTarget!!)
                removeTarget = null
            },
            onDismiss = { removeTarget = null }
        )
    }

    if (showUpdateDialog) {

        var updateSubscription by rememberMmkvBool(AppConfig.PREF_UPDATE_SUBSCRIPTION, false)
        var autoTestAfterUpdateSubscription by rememberMmkvBool(AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION, false)
        var autoRemoveInvalidAfterTest by rememberMmkvBool(AppConfig.PREF_AUTO_REMOVE_INVALID_AFTER_TEST, false)
        var autoSortAfterTest by rememberMmkvBool(AppConfig.PREF_AUTO_SORT_AFTER_TEST, false)

        ModalBottomSheet(
            onDismissRequest = { showUpdateDialog = false },
            sheetState = updateSheetState,
            shape = GlassSheetShape,
            containerColor = glassSheetContainerColor(),
            tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }
        ) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 24.dp)) {
                GlassSheetTitle(text = stringResource(R.string.title_sub_update))
                SettingsSwitchItem(
                    title = stringResource(R.string.title_sub_update),
                    checked = updateSubscription,
                    onCheckedChange = { updateSubscription = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_auto_test_after_update_subscription),
                    summary = stringResource(R.string.summary_pref_auto_test_after_update_subscription),
                    checked = autoTestAfterUpdateSubscription,
                    onCheckedChange = { autoTestAfterUpdateSubscription = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_auto_remove_invalid_after_test),
                    summary = stringResource(R.string.summary_pref_auto_remove_invalid_after_test),
                    checked = autoRemoveInvalidAfterTest,
                    enabled = autoTestAfterUpdateSubscription,
                    onCheckedChange = { autoRemoveInvalidAfterTest = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_auto_sort_after_test),
                    summary = stringResource(R.string.summary_pref_auto_sort_after_test),
                    checked = autoSortAfterTest,
                    enabled = autoTestAfterUpdateSubscription,
                    onCheckedChange = { autoSortAfterTest = it }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { showUpdateDialog = false }) {
                        Text(text = stringResource(android.R.string.cancel))
                    }
                    TextButton(onClick = {
                        showUpdateDialog = false
                        onSubUpdate()
                    }) {
                        Text(
                            text = stringResource(android.R.string.ok),
                            color = AccentGreen,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/** Concept `.row-wrap` for a subscription group. */
@Composable
private fun SubscriptionCard(
    remarks: String,
    url: String,
    lastUpdated: String,
    enabled: Boolean,
    isDragging: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        elevated = true,
        strength = if (isDragging) 1.15f else 1f
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 15.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = remarks,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (url.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = url,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = lastUpdated,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onEnabledChange,
                modifier = Modifier.scale(0.8f),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AccentGreen
                )
            )
        }

        GlassDivider(modifier = Modifier.padding(horizontal = 16.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (url.isNotEmpty()) {
                SubActionChip(
                    painter = painterResource(R.drawable.ic_share_24dp),
                    label = "Share",
                    accent = AccentPurple,
                    onClick = onShare,
                    modifier = Modifier.weight(1f)
                )
            }
            SubActionChip(
                painter = painterResource(R.drawable.ic_edit_24dp),
                label = "Edit",
                accent = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onEdit,
                modifier = Modifier.weight(1f)
            )
            SubActionChip(
                painter = painterResource(R.drawable.ic_delete_24dp),
                label = "Delete",
                accent = AccentRed,
                onClick = onDelete,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** Flat text action used inside a subscription card (no nested surface). */
@Composable
private fun SubActionChip(
    painter: Painter,
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painter,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.size(6.dp))
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1
        )
    }
}
