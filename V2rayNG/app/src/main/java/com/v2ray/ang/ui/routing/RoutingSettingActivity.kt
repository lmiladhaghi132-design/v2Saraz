package com.v2ray.ang.ui.routing

import com.v2ray.ang.ui.glass.GlassSheet
import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.currentGlassPalette
import com.v2ray.ang.ui.compose.glassSwitchColors
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.glass.glassPalette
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.MmkvManager.rememberMmkvString
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.GlassCard
import com.v2ray.ang.ui.compose.GlassIconButton
import com.v2ray.ang.ui.compose.GlassSectionLabel
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetBody
import com.v2ray.ang.ui.compose.GlassSheetGroup
import com.v2ray.ang.ui.compose.GlassSheetIcons
import com.v2ray.ang.ui.compose.GlassDivider
import com.v2ray.ang.ui.compose.GlassSheetItem
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.GlassSheetTitle
import com.v2ray.ang.ui.compose.ReorderableListItem
import com.v2ray.ang.ui.compose.SelectListDialog
import com.v2ray.ang.ui.compose.SettingsListItem
import com.v2ray.ang.ui.settings.SettingsFilter
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private val RuleRowShape = RoundedCornerShape(22.dp)

/** Index of the most recently imported predefined ruleset. */
private const val PREF_SELECTED_PREDEFINED_RULESET = "pref_selected_predefined_ruleset"

/** Fresh installs start with Iran Whitelist (index 3 in R.array.preset_rulesets). */
private const val DEFAULT_PREDEFINED_RULESET_INDEX = "3"

class RoutingSettingActivity : HelperBaseComponentActivity() {
    private val viewModel: RoutingSettingsViewModel by viewModels()
    private val domainStrategyState = MutableStateFlow("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        domainStrategyState.value = getDomainStrategy()
    }

    @Composable
    override fun ScreenContent() {
        RoutingSettingScreen(
            viewModel = viewModel,
            domainStrategyState = domainStrategyState,
            onBackClick = { finish() },
            onAddRule = { startActivity(Intent(this, RoutingEditActivity::class.java)) },
            onEditRule = { position ->
                startActivity(Intent(this, RoutingEditActivity::class.java).putExtra("position", position))
            },
            onDomainStrategySelected = { value ->
                MmkvManager.encodeSettings(AppConfig.PREF_ROUTING_DOMAIN_STRATEGY, value)
                domainStrategyState.value = value
            },
            onImportPredefined = { index -> importPredefined(index) },
            onImportClipboard = { importFromClipboard() },
            onImportQRcode = { importQRcode() },
            onExportClipboard = { export2Clipboard() }
        )
    }

    override fun onResume() {
        super.onResume()
        viewModel.reload()
    }

    private fun getDomainStrategy(): String {
        val strategies = resources.getStringArray(R.array.routing_domain_strategy)
        return MmkvManager.decodeSettingsString(AppConfig.PREF_ROUTING_DOMAIN_STRATEGY) ?: strategies.first()
    }

    private fun importPredefined(index: Int) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                SettingsManager.resetRoutingRulesetsFromPresets(this@RoutingSettingActivity, index)
                launch(Dispatchers.Main) {
                    viewModel.reload()
                    toastSuccess(R.string.toast_success)
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to import predefined ruleset", e)
            }
        }
    }

    private fun importFromClipboard() {
        val clipboard = try {
            Utils.getClipboard(this)
        } catch (e: Exception) {
            toastError(R.string.toast_failure)
            return
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val result = SettingsManager.resetRoutingRulesets(clipboard)
            withContext(Dispatchers.Main) {
                if (result) {
                    viewModel.reload()
                    toastSuccess(R.string.toast_success)
                } else {
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun importQRcode() {
        launchQRCodeScanner { scanResult ->
            if (scanResult != null) {
                lifecycleScope.launch(Dispatchers.IO) {
                    val result = SettingsManager.resetRoutingRulesets(scanResult)
                    withContext(Dispatchers.Main) {
                        if (result) {
                            viewModel.reload()
                            toastSuccess(R.string.toast_success)
                        } else {
                            toastError(R.string.toast_failure)
                        }
                    }
                }
            }
        }
    }

    private fun export2Clipboard() {
        val rulesetList = MmkvManager.decodeRoutingRulesets()
        if (rulesetList.isNullOrEmpty()) {
            toastError(R.string.toast_failure)
        } else {
            Utils.setClipboard(this, JsonUtil.toJson(rulesetList))
            toastSuccess(R.string.toast_success)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutingSettingScreen(
    viewModel: RoutingSettingsViewModel,
    domainStrategyState: MutableStateFlow<String>,
    onBackClick: () -> Unit,
    onAddRule: () -> Unit,
    onEditRule: (Int) -> Unit,
    onDomainStrategySelected: (String) -> Unit,
    onImportPredefined: (Int) -> Unit,
    onImportClipboard: () -> Unit,
    onImportQRcode: () -> Unit,
    onExportClipboard: () -> Unit
) {
    val rulesets by viewModel.rulesetsFlow.collectAsStateWithLifecycle()
    val domainStrategy by domainStrategyState.collectAsState()
    var showMenu by remember { mutableStateOf(false) }
    var showPresetDialog by remember { mutableStateOf(false) }
    var selectedPresetIndex by rememberMmkvString(
        PREF_SELECTED_PREDEFINED_RULESET,
        DEFAULT_PREDEFINED_RULESET_INDEX
    )
    val persian = isPersianLocale()
    val pal = currentGlassPalette()

    var showSearch by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val filter = remember(searchQuery) { SettingsFilter(searchQuery) }
    val filteredRulesets = remember(rulesets, filter) {
        if (!filter.active) rulesets else rulesets.filter { filter.matches(it.remarks) }
    }

    val domainStrategies = stringArrayResource(R.array.routing_domain_strategy).toList()
    val presetRulesets = stringArrayResource(R.array.preset_rulesets).toList()

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        // Lazy list indices include the preceding non-rule content, so resolve the stable rule keys.
        val fromIndex = rulesets.indexOfFirst { it.id == from.key }
        val toIndex = rulesets.indexOfFirst { it.id == to.key }
        viewModel.move(fromIndex, toIndex)
    }

    Scaffold(
        containerColor = pal.background,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.routing_settings_title),
                onBackClick = onBackClick,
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
                                contentDescription = stringResource(R.string.routing_settings_add_rule),
                                onClick = onAddRule
                            )
                        }
                        Box(Modifier.padding(end = 10.dp)) {
                            GlassIconButton(
                                painter = painterResource(R.drawable.ic_more_vert_24dp),
                                contentDescription = null,
                                onClick = { showMenu = true }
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
            contentPadding = PaddingValues(start = 0.dp, top = 0.dp, end = 0.dp, bottom = 28.dp)
        ) {
            if (!filter.active) {
                item(key = "domain_strategy") {
                    GlassSectionLabel(
                        text = if (persian) "\u0631\u0627\u0647\u0628\u0631\u062F \u062F\u0627\u0645\u0646\u0647" else "Domain strategy"
                    )
                    SettingsListItem(
                        title = stringResource(R.string.routing_settings_domain_strategy),
                        entries = domainStrategies,
                        values = domainStrategies,
                        selectedValue = domainStrategy,
                        onSelected = { onDomainStrategySelected(it) },
                        titleWeight = FontWeight.SemiBold
                    )
                }
                item(key = "rules_header") {
                    GlassSectionLabel(text = stringResource(R.string.routing_settings_rule_title))
                }
            }

            itemsIndexed(
                items = filteredRulesets,
                key = { _, ruleset -> ruleset.id },
                contentType = { _, _ -> "ruleset-row" }
            ) { _, ruleset ->
                ReorderableItem(reorderableState, key = ruleset.id) { isDragging ->
                    ReorderableListItem(
                        scope = this,
                        isDragging = isDragging
                    ) {
                        Box(Modifier.padding(start = 14.dp, top = 0.dp, end = 14.dp, bottom = 8.dp)) {
                            RoutingRulesetItem(
                                ruleset = ruleset,
                                onEdit = {
                                    val realIndex = rulesets.indexOfFirst { it.id == ruleset.id }
                                    onEditRule(realIndex)
                                },
                                onEnabledChange = { checked ->
                                    val realIndex = rulesets.indexOfFirst { it.id == ruleset.id }
                                    val updated = ruleset.copy(enabled = checked)
                                    viewModel.update(realIndex, updated)
                                }
                            )
                        }
                    }
                }
            }

            if (filter.active && filteredRulesets.isEmpty()) {
                item(key = "no_search_results") {
                    Text(
                        text = if (persian) "\u0645\u0648\u0631\u062F\u06CC \u0628\u0627 \u0627\u06CC\u0646 \u0639\u0628\u0627\u0631\u062A \u067E\u06CC\u062F\u0627 \u0646\u0634\u062F" else "No matching rule",
                        fontSize = 15.sp,
                        color = pal.muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 64.dp)
                    )
                }
            }
        }
    }

    if (showMenu) {
        GlassSheet(
            onDismissRequest = { showMenu = false },
            shape = GlassSheetShape,
            containerColor = glassSheetContainerColor(),
            tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }
        ) {
            GlassSheetBody(
                title = if (persian) "\u0645\u062F\u06CC\u0631\u06CC\u062A \u0642\u0648\u0627\u0646\u06CC\u0646" else "Manage rules"
            ) {
                GlassSheetGroup {
                    GlassSheetItem(
                        title = stringResource(R.string.routing_settings_import_predefined_rulesets),
                        icon = GlassSheetIcons.settings(),
                        onClick = {
                            showMenu = false
                            showPresetDialog = true
                        }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.routing_settings_import_rulesets_from_clipboard),
                        icon = GlassSheetIcons.paste(),
                        onClick = {
                            showMenu = false
                            onImportClipboard()
                        }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.routing_settings_import_rulesets_from_qrcode),
                        icon = painterResource(R.drawable.ic_lg_qr_code_scanner_24dp),
                        onClick = {
                            showMenu = false
                            onImportQRcode()
                        }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.routing_settings_export_rulesets_to_clipboard),
                        icon = GlassSheetIcons.copy(),
                        onClick = {
                            showMenu = false
                            onExportClipboard()
                        }
                    )
                }
            }
        }
    }

    if (showPresetDialog) {
        SelectListDialog(
            title = stringResource(R.string.routing_settings_import_predefined_rulesets),
            options = presetRulesets,
            selectedOption = selectedPresetIndex.toIntOrNull()
                ?.let(presetRulesets::getOrNull)
                .orEmpty(),
            showRadio = true,
            onSelected = { index, _ ->
                // Persist the stable index (not the translated label), so the
                // selection remains correct if the app language changes.
                selectedPresetIndex = index.toString()
                showPresetDialog = false
                onImportPredefined(index)
            },
            onDismiss = { showPresetDialog = false }
        )
    }
}

@Composable
private fun RoutingRulesetItem(
    ruleset: RulesetItem,
    onEdit: () -> Unit,
    onEnabledChange: (Boolean) -> Unit
) {
    val isEnabled = ruleset.enabled ?: false
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    val persian = isPersianLocale()
    // A disabled rule still occupies a slot in the ordered chain, so it must stay
    // readable rather than being hidden. Dimming the text and draining the accent
    // strip communicates "inactive" without making the row hard to scan.
    val stripeColor = if (isEnabled) pal.accent else pal.muted.copy(alpha = 0.35f)
    val titleAlpha = if (isEnabled) 1f else 0.55f

    GlassCard(shape = RuleRowShape) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RuleRowShape)
                .glassClickable(RuleRowShape, dark, role = Role.Button, onClick = onEdit)
                .heightIn(min = 56.dp)
                .padding(start = 0.dp, top = 0.dp, end = 12.dp, bottom = 0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Order matters in routing, so the row reads as a link in a chain.
            Box(
                Modifier
                    .width(4.dp)
                    .height(46.dp)
                    .background(stripeColor)
            )
            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 0.dp, top = 12.dp, end = 0.dp, bottom = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = ruleset.remarks ?: "",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = pal.ink.copy(alpha = titleAlpha),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (ruleset.locked == true) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            painter = painterResource(R.drawable.ic_lock_24dp),
                            contentDescription = if (persian) "قفل‌شده" else "Locked",
                            modifier = Modifier.size(14.dp),
                            tint = pal.muted
                        )
                    }
                }

                val domainIpInfo = (ruleset.domain ?: ruleset.ip ?: ruleset.process ?: ruleset.port)?.toString() ?: ""
                if (domainIpInfo.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = domainIpInfo,
                        fontSize = 12.sp,
                        color = pal.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!ruleset.outboundTag.isNullOrEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    // The outbound tag is the actual decision this rule makes, so it
                    // gets a chip instead of another line of grey text.
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(pal.ink.copy(alpha = 0.06f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = ruleset.outboundTag,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = pal.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Switch(
                checked = isEnabled,
                onCheckedChange = onEnabledChange,
                modifier = Modifier.scale(0.8f),
                colors = glassSwitchColors()
            )
        }
    }
}
