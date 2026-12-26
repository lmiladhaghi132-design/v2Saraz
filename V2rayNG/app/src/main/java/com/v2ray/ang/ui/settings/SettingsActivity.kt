package com.v2ray.ang.ui.settings

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.AppConfig.VPN
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager.rememberMmkvBool
import com.v2ray.ang.handler.MmkvManager.rememberMmkvString
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.root.RootManager
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.CollapsiblePreferenceGroupHeader
import com.v2ray.ang.ui.compose.GlassIconButton
import com.v2ray.ang.ui.compose.ProxyShareInfo
import com.v2ray.ang.ui.compose.SettingsEditItem
import com.v2ray.ang.ui.compose.SettingsGroup
import com.v2ray.ang.ui.compose.SettingsSegmentedItem
import com.v2ray.ang.ui.compose.SettingsListItem
import com.v2ray.ang.ui.compose.SettingsMenuItem
import com.v2ray.ang.ui.compose.SettingsSwitchItem
import com.v2ray.ang.ui.compose.ThemeManager
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.ui.glass.GlassTokens
import com.v2ray.ang.ui.xray.LocalXrayDimens
import com.v2ray.ang.ui.xray.LocalXrayLayoutMode
import com.v2ray.ang.ui.xray.XrayLayoutMode
import com.v2ray.ang.ui.xray.rememberXrayLayoutMode
import com.v2ray.ang.ui.xray.xrayDimensFor
import com.v2ray.ang.ui.xray.xrayIsWideLandscape
import com.v2ray.ang.ui.main.PREF_AUTO_TEST_AFTER_CONNECT
import com.v2ray.ang.util.Utils

class SettingsActivity : BaseComponentActivity() {

    private val viewModel: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    @Composable
    override fun ScreenContent() {
        SettingsScreen(
            viewModel = viewModel,
            onBackClick = { finish() },
            onModeHelpClicked = { Utils.openUri(this, AppConfig.APP_WIKI_MODE) }
        )
    }
}

/**
 * Hosting the settings page as a tab of the Xray screen: the host owns the glass header (title, search),
 * so no top bar / back button is drawn here. [topPadding] = status bar + header, [bottomClearance] = glass nav bar.
 */
class EmbeddedSettings(val query: String, val topPadding: Dp, val bottomClearance: Dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBackClick: () -> Unit,
    onModeHelpClicked: () -> Unit,
    embedded: EmbeddedSettings? = null,
) {
    val scrollState = rememberScrollState()
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val activeQuery = embedded?.query ?: searchQuery
    val filter = remember(activeQuery) { SettingsFilter(activeQuery) }
    // Embedded as a tab: compose the sections in 4 chunks instead of all at once. One big first composition
    // froze the nav bar's droplet animation for ~150 ms. Search shows everything immediately, and a restored
    // scroll position needs the full height, so both skip the staging. The standalone activity is not staged.
    val stagedCompose = embedded != null && scrollState.value == 0
    var stage by remember { mutableIntStateOf(if (stagedCompose) 0 else 3) }
    LaunchedEffect(Unit) {
        while (stage < 3) {
            delay(70)
            stage += 1
        }
    }
    val shownStage = if (filter.active) 3 else stage
    val persian = isPersianLocale()
    val layoutMode = rememberXrayLayoutMode()
    val dimens = remember(layoutMode) { xrayDimensFor(layoutMode) }
    val settingsWindowSize = LocalWindowInfo.current.containerSize
    val windowWidthDp = with(LocalDensity.current) { settingsWindowSize.width.toDp() }
    val windowHeightDp = with(LocalDensity.current) { settingsWindowSize.height.toDp() }
    val capSettingsWidth = xrayIsWideLandscape(windowWidthDp.value, windowHeightDp.value)
    val autoTestAfterConnectTitle =
        if (persian) "تست پینگ پس از اتصال" else "Test ping after connecting"
    val autoTestAfterConnectSummary =
        if (persian) "پس از برقراری اتصال، پینگ به‌صورت خودکار اندازه‌گیری شود"
        else "Automatically measure latency after the connection is established"
    val smartGroupEnabledTitle = if (persian) "خودکار" else "Auto"
    val smartGroupEnabledSummary =
        if (persian) "به‌صورت خودکار بهترین اتصال موجود را انتخاب می‌کند"
        else "Automatically selects the best available connection"
    val smartStrategyTitle = if (persian) "نوع استفاده در حالت خودکار" else "Auto profile"
    val smartStrategySummary =
        if (persian) "اولویت: متعادل، بازی، استریم یا دانلود"
        else "Priority: balanced, gaming, streaming or download"
    val autoEngineEnabledTitle = if (persian) "خروجی ثابت (فقط هنگام خرابی عوض شود)" else "Stable exit (switch only on failure)"
    val autoEngineEnabledSummary =
        if (persian) "فقط هنگام خرابی سرور عوض شود، نه برای پینگ بهتر"
        else "Switch servers only on failure, not for a better ping"
    val autoLiveLimitTitle = if (persian) "سرورهای فعال در حالت خودکار" else "Live servers in Auto"
    val autoLiveLimitSummary =
        if (persian) "محدود کردن تعداد سرورهای فعال برای کاهش مصرف حافظه در اشتراک‌های بزرگ"
        else "Limit how many servers stay active, to save memory with large subscriptions"
    val appearanceTitle = if (persian) "ظاهر" else "Appearance"
    val reduceEffectsTitle = if (persian) "کاهش جلوه‌ها" else "Reduce effects"
    val reduceEffectsSummary =
        if (persian) "سطوح تخت و نیمه‌شفاف، بدون محو یا افکت شیشه‌ای"
        else "Flat translucent surfaces, no blur or glass shaders"
    val hasSearchResults = settingsSearchHasResults(filter) ||
            (filter.active && filter.matches(appearanceTitle)) ||
            (filter.active && filter.matches(reduceEffectsTitle, reduceEffectsSummary)) ||
            (filter.active && filter.matches(autoTestAfterConnectTitle, autoTestAfterConnectSummary)) ||
            (filter.active && filter.matches(smartGroupEnabledTitle, smartGroupEnabledSummary)) ||
            (filter.active && filter.matches(smartStrategyTitle, smartStrategySummary)) ||
            (filter.active && filter.matches(autoEngineEnabledTitle, autoEngineEnabledSummary)) ||
            (filter.active && filter.matches(autoLiveLimitTitle, autoLiveLimitSummary))
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    var uiSettingsExpanded by rememberSaveable { mutableStateOf(layoutMode != XrayLayoutMode.Compact) }
    var autoSettingsExpanded by rememberSaveable { mutableStateOf(layoutMode != XrayLayoutMode.Compact) }
    var vpnSettingsExpanded by rememberSaveable { mutableStateOf(layoutMode != XrayLayoutMode.Compact) }
    var coreSettingsExpanded by rememberSaveable { mutableStateOf(layoutMode != XrayLayoutMode.Compact) }
    var uiSettingsExpansionTouched by rememberSaveable { mutableStateOf(false) }
    var autoSettingsExpansionTouched by rememberSaveable { mutableStateOf(false) }
    var vpnSettingsExpansionTouched by rememberSaveable { mutableStateOf(false) }
    var coreSettingsExpansionTouched by rememberSaveable { mutableStateOf(false) }
    var previousSettingsLayoutMode by rememberSaveable { mutableStateOf(layoutMode) }
    LaunchedEffect(layoutMode) {
        if (previousSettingsLayoutMode != XrayLayoutMode.Compact && layoutMode == XrayLayoutMode.Compact) {
            // Apply the Compact default only to groups the user has never explicitly changed.
            if (!uiSettingsExpansionTouched) uiSettingsExpanded = false
            if (!autoSettingsExpansionTouched) autoSettingsExpanded = false
            if (!vpnSettingsExpansionTouched) vpnSettingsExpanded = false
            if (!coreSettingsExpansionTouched) coreSettingsExpanded = false
        }
        previousSettingsLayoutMode = layoutMode
    }
    var muxSettingsExpanded by rememberSaveable { mutableStateOf(false) }
    var fragmentSettingsExpanded by rememberSaveable { mutableStateOf(false) }
    var observatorySettingsExpanded by rememberSaveable { mutableStateOf(false) }
    var advancedSettingsExpanded by rememberSaveable { mutableStateOf(false) }
    var modeSettingsExpanded by rememberSaveable { mutableStateOf(false) }

    var localDns by rememberMmkvBool(AppConfig.PREF_LOCAL_DNS_ENABLED, false)
    var fakeDns by rememberMmkvBool(AppConfig.PREF_FAKE_DNS_ENABLED, false)
    var appendHttpProxy by rememberMmkvBool(AppConfig.PREF_APPEND_HTTP_PROXY, false)
    var vpnDns by rememberMmkvString(AppConfig.PREF_VPN_DNS, "")
    var vpnBypassLan by rememberMmkvString(AppConfig.PREF_VPN_BYPASS_LAN, "0")
    var vpnInterfaceAddress by rememberMmkvString(AppConfig.PREF_VPN_INTERFACE_ADDRESS_CONFIG_INDEX, "0")
    var vpnMtu by rememberMmkvString(AppConfig.PREF_VPN_MTU, "")

    var mux by rememberMmkvBool(AppConfig.PREF_MUX_ENABLED, false)
    var muxConcurrency by rememberMmkvString(AppConfig.PREF_MUX_CONCURRENCY, "8")
    var muxXudpConcurrency by rememberMmkvString(AppConfig.PREF_MUX_XUDP_CONCURRENCY, "8")
    var muxXudpQuic by rememberMmkvString(AppConfig.PREF_MUX_XUDP_QUIC, "reject")

    var fragment by rememberMmkvBool(AppConfig.PREF_FRAGMENT_ENABLED, false)
    var fragmentPackets by rememberMmkvString(AppConfig.PREF_FRAGMENT_PACKETS, "tlshello")
    var fragmentLength by rememberMmkvString(AppConfig.PREF_FRAGMENT_LENGTH, "50-100")
    var fragmentInterval by rememberMmkvString(AppConfig.PREF_FRAGMENT_INTERVAL, "10-20")
    var fragmentMaxSplit by rememberMmkvString(AppConfig.PREF_FRAGMENT_MAXSPLIT, "10")
    var observatoryLeastPingInterval by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_PING_INTERVAL, AppConfig.OBSERVATORY_LEAST_PING_INTERVAL)
    var observatoryLeastLoadInterval by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_INTERVAL, AppConfig.OBSERVATORY_LEAST_LOAD_INTERVAL)
    var observatoryLeastLoadMethod by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_METHOD, AppConfig.OBSERVATORY_LEAST_LOAD_METHOD)
    var observatoryLeastLoadSampling by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_SAMPLING, AppConfig.OBSERVATORY_LEAST_LOAD_SAMPLING)
    var observatoryLeastLoadTimeout by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_TIMEOUT, AppConfig.OBSERVATORY_LEAST_LOAD_TIMEOUT)

    var mode by rememberMmkvString(AppConfig.PREF_MODE, VPN)
    var enableRootMode by rememberMmkvBool(AppConfig.PREF_ROOT_MODE_ENABLE, false)
    var lanSharing by rememberMmkvBool(AppConfig.PREF_ROOT_LAN_SHARING, false)

    var hevTunLogLevel by rememberMmkvString(AppConfig.PREF_HEV_TUNNEL_LOGLEVEL, "warning")
    var hevTunRwTimeout by rememberMmkvString(AppConfig.PREF_HEV_TUNNEL_RW_TIMEOUT, "")
    var useHevTun by rememberMmkvBool(AppConfig.PREF_USE_HEV_TUNNEL, true)

    var enableLocalProxy by rememberMmkvBool(AppConfig.PREF_ENABLE_LOCAL_PROXY, true)
    var socksPort by rememberMmkvString(AppConfig.PREF_SOCKS_PORT, "")
    var dynamicSocksPort by rememberMmkvBool(AppConfig.PREF_DYNAMIC_SOCKS_PORT, false)
    var socksUsername by rememberMmkvString(AppConfig.PREF_SOCKS_USERNAME, "")
    var socksPassword by rememberMmkvString(AppConfig.PREF_SOCKS_PASSWORD, "")
    var socksEnableUdp by rememberMmkvBool(AppConfig.PREF_SOCKS_ENABLE_UDP, false)
    var proxySharing by rememberMmkvBool(AppConfig.PREF_PROXY_SHARING, false)

    var speedEnabled by rememberMmkvBool(AppConfig.PREF_SPEED_ENABLED, false)
    var confirmRemove by rememberMmkvBool(AppConfig.PREF_CONFIRM_REMOVE, false)
    var doubleColumnDisplay by rememberMmkvBool(AppConfig.PREF_DOUBLE_COLUMN_DISPLAY, false)
    var groupAllDisplay by rememberMmkvBool(AppConfig.PREF_GROUP_ALL_DISPLAY, false)
    var showPingNumbers by rememberMmkvBool(AppConfig.PREF_SHOW_PING_NUMBERS, false)
    var language by rememberMmkvString(AppConfig.PREF_LANGUAGE, "auto")
    var uiModeNight by rememberMmkvString(AppConfig.PREF_UI_MODE_NIGHT, "0")
    var reduceEffects by rememberMmkvBool(AppConfig.PREF_REDUCE_EFFECTS, false)

    var ipv6Enabled by rememberMmkvBool(AppConfig.PREF_IPV6_ENABLED, false)
    var preferIpv6 by rememberMmkvBool(AppConfig.PREF_PREFER_IPV6, false)
    var sniffingEnabled by rememberMmkvBool(AppConfig.PREF_SNIFFING_ENABLED, true)
    var adBlockerEnabled by rememberMmkvBool(AppConfig.PREF_AD_BLOCKER_ENABLED, false)
    var routeOnlyEnabled by rememberMmkvBool(AppConfig.PREF_ROUTE_ONLY_ENABLED, false)
    var remoteDns by rememberMmkvString(AppConfig.PREF_REMOTE_DNS, "")
    var domesticDns by rememberMmkvString(AppConfig.PREF_DOMESTIC_DNS, "")
    var dnsHosts by rememberMmkvString(AppConfig.PREF_DNS_HOSTS, "")
    var coreLogLevel by rememberMmkvString(AppConfig.PREF_LOGLEVEL, "warning")
    var outboundResolveMethod by rememberMmkvString(AppConfig.PREF_OUTBOUND_DOMAIN_RESOLVE_METHOD, "0")

    var isBooted by rememberMmkvBool(AppConfig.PREF_IS_BOOTED, false)
    var autoTestAfterConnect by rememberMmkvBool(PREF_AUTO_TEST_AFTER_CONNECT, true)
    var smartGroupEnabled by rememberMmkvBool("pref_smart_group_enabled", true)
    var smartStrategy by rememberMmkvString(AppConfig.PREF_AUTO_STRATEGY, "balanced")
    var autoEngineEnabled by rememberMmkvBool(AppConfig.PREF_AUTO_STABLE_EXIT, false)
    // "0" = all servers live (default). Read once per connection, so changing it never restarts a running session.
    var autoLiveLimit by rememberMmkvString(AppConfig.PREF_AUTO_LIVE_LIMIT, "0")
    var autoLiveLimitSheetOpen by rememberSaveable { mutableStateOf(false) }
    var delayTestUrl by rememberMmkvString(AppConfig.PREF_DELAY_TEST_URL, "")
    var realPingConcurrency by rememberMmkvString(AppConfig.PREF_REAL_PING_CONCURRENCY, "16")
    var ipApiUrl by rememberMmkvString(AppConfig.PREF_IP_API_URL, "")

    val isVpn = mode == VPN
    val hevTunEnabled = isVpn && useHevTun
    val localProxyForced = hevTunEnabled
    val effectiveLocalProxy = enableLocalProxy || localProxyForced
    val muxXudpConcurrencyInt = muxXudpConcurrency.toIntOrNull() ?: 8

    val languageEntries = stringArrayResource(R.array.language_select).toList()
    val languageValues = stringArrayResource(R.array.language_select_value).toList()
    val uiModeNightEntries = stringArrayResource(R.array.ui_mode_night).toList()
    val uiModeNightValues = stringArrayResource(R.array.ui_mode_night_value).toList()
    val bypassLanEntries = stringArrayResource(R.array.vpn_bypass_lan).toList()
    val bypassLanValues = stringArrayResource(R.array.vpn_bypass_lan_value).toList()
    val interfaceAddrEntries = stringArrayResource(R.array.vpn_interface_address).toList()
    val interfaceAddrValues = stringArrayResource(R.array.vpn_interface_address_value).toList()
    val hevLogEntries = stringArrayResource(R.array.hev_tunnel_loglevel).toList()
    val hevLogValues = stringArrayResource(R.array.hev_tunnel_loglevel).toList()
    val coreLogLevelEntries = stringArrayResource(R.array.core_loglevel).toList()
    val coreLogLevelValues = stringArrayResource(R.array.core_loglevel).toList()
    val outboundResolveEntries = stringArrayResource(R.array.outbound_domain_resolve_method).toList()
    val outboundResolveValues = stringArrayResource(R.array.outbound_domain_resolve_method_value).toList()
    val xudpQuicEntries = stringArrayResource(R.array.mux_xudp_quic_entries).toList()
    val xudpQuicValues = stringArrayResource(R.array.mux_xudp_quic_value).toList()
    val fragmentPacketsEntries = stringArrayResource(R.array.fragment_packets).toList()
    val fragmentPacketsValues = stringArrayResource(R.array.fragment_packets).toList()
    val observatoryLeastLoadMethodEntries = stringArrayResource(R.array.observatory_least_load_method).toList()
    val observatoryLeastLoadMethodValues = stringArrayResource(R.array.observatory_least_load_method).toList()
    val modeEntries = stringArrayResource(R.array.mode_entries).toList()
    val modeValues = stringArrayResource(R.array.mode_value).toList()
    val smartStrategyEntries = listOf(
        if (persian) "متعادل" else "Balanced",
        if (persian) "بازی" else "Gaming",
        if (persian) "استریم" else "Streaming",
        if (persian) "دانلود" else "Download"
    )
    val smartStrategyValues = listOf("balanced", "gaming", "streaming", "download")

    val topBarContent: @Composable () -> Unit = {
            AppTopBar(
                title = stringResource(R.string.title_settings),
                onBackClick = onBackClick,
                isLoading = isLoading,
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
                        GlassIconButton(
                            painter = painterResource(R.drawable.ic_search_24dp),
                            contentDescription = stringResource(R.string.menu_item_search),
                            onClick = { showSearch = true },
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                }
            )
            }
    val settingsBody: @Composable (PaddingValues) -> Unit = { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = if (capSettingsWidth) dimens.settingsContentMaxWidth else Dp.Infinity)
                    .fillMaxSize()
                    .verticalScrollbar(scrollState)
                    .verticalScroll(scrollState)
            ) {
            if (!filter.active) {
                CollapsiblePreferenceGroupHeader(
                    title = stringResource(R.string.title_ui_settings),
                    expanded = uiSettingsExpanded,
                    onExpandedChange = { uiSettingsExpansionTouched = true; uiSettingsExpanded = it }
                )
            }
            if (uiSettingsExpanded || filter.active) {
                SettingsGroup {
                    SearchableSetting(filter, R.string.title_pref_speed_enabled, R.string.summary_pref_speed_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_speed_enabled),
                            summary = stringResource(R.string.summary_pref_speed_enabled),
                            checked = speedEnabled,
                            onCheckedChange = { speedEnabled = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_confirm_remove, R.string.summary_pref_confirm_remove) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_confirm_remove),
                            summary = stringResource(R.string.summary_pref_confirm_remove),
                            checked = confirmRemove,
                            onCheckedChange = { confirmRemove = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_double_column_display, R.string.summary_pref_double_column_display) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_double_column_display),
                            summary = stringResource(R.string.summary_pref_double_column_display),
                            checked = doubleColumnDisplay,
                            onCheckedChange = {
                                doubleColumnDisplay = it
                                SettingsChangeManager.makeSetupGroupTab()
                            }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_group_all_display, R.string.summary_pref_group_all_display) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_group_all_display),
                            summary = stringResource(R.string.summary_pref_group_all_display),
                            checked = groupAllDisplay,
                            onCheckedChange = {
                                groupAllDisplay = it
                                SettingsChangeManager.makeSetupGroupTab()
                            }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_show_ping_numbers, R.string.summary_pref_show_ping_numbers) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_show_ping_numbers),
                            summary = stringResource(R.string.summary_pref_show_ping_numbers),
                            checked = showPingNumbers,
                            onCheckedChange = { showPingNumbers = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_language) {
                        SettingsListItem(
                            title = stringResource(R.string.title_language),
                            entries = languageEntries,
                            values = languageValues,
                            selectedValue = language,
                            onSelected = { language = it }
                        )
                    }
                    if (!filter.active || filter.matches(appearanceTitle, stringResource(R.string.title_pref_ui_mode_night))) {
                        SettingsSegmentedItem(
                            title = appearanceTitle,
                            options = uiModeNightEntries,
                            selectedIndex = uiModeNightValues.indexOf(uiModeNight),
                            onSelected = { i ->
                                uiModeNightValues.getOrNull(i)?.let {
                                    uiModeNight = it
                                    ThemeManager.setThemeMode(it)
                                }
                            }
                        )
                    }
                    if (!filter.active || filter.matches(reduceEffectsTitle, reduceEffectsSummary)) {
                        SettingsSwitchItem(
                            title = reduceEffectsTitle,
                            summary = reduceEffectsSummary,
                            checked = reduceEffects,
                            onCheckedChange = {
                                reduceEffects = it
                                // Applies live: resolveGlassTier() reads this state and returns tier C.
                                GlassTokens.reduceEffects = it
                            }
                        )
                    }
                }
            }

            if (!filter.active) {
                CollapsiblePreferenceGroupHeader(
                    title = if (persian) "خودکار" else "Auto",
                    expanded = autoSettingsExpanded,
                    onExpandedChange = { autoSettingsExpansionTouched = true; autoSettingsExpanded = it }
                )
            }
            if (autoSettingsExpanded || filter.active) {
                SettingsGroup {
                    if (!filter.active || filter.matches(smartGroupEnabledTitle, smartGroupEnabledSummary)) {
                        SettingsSwitchItem(
                            title = smartGroupEnabledTitle,
                            summary = smartGroupEnabledSummary,
                            checked = smartGroupEnabled,
                            onCheckedChange = { smartGroupEnabled = it }
                        )
                    }
                    // Auto profile and Stable exit stay dependent on Auto, but the
                    // whole set lives in its own Settings section rather than Advanced.
                    if (smartGroupEnabled) {
                        if (!filter.active || filter.matches(smartStrategyTitle, smartStrategySummary)) {
                            SettingsListItem(
                                title = smartStrategyTitle,
                                entries = smartStrategyEntries,
                                values = smartStrategyValues,
                                selectedValue = smartStrategy,
                                onSelected = { smartStrategy = it }
                            )
                        }
                        if (!filter.active || filter.matches(autoEngineEnabledTitle, autoEngineEnabledSummary)) {
                            SettingsSwitchItem(
                                title = autoEngineEnabledTitle,
                                summary = autoEngineEnabledSummary,
                                checked = autoEngineEnabled,
                                onCheckedChange = { autoEngineEnabled = it }
                            )
                        }
                        if (!filter.active || filter.matches(autoLiveLimitTitle, autoLiveLimitSummary)) {
                            SettingsMenuItem(
                                title = autoLiveLimitTitle,
                                subtitle = autoLiveLimitValueText(autoLiveLimit, persian),
                                onClick = { autoLiveLimitSheetOpen = true }
                            )
                        }
                    }
                }
                if (autoLiveLimitSheetOpen) {
                    AutoLiveLimitSheet(
                        current = autoLiveLimit,
                        onSelect = { autoLiveLimit = it },
                        onDismiss = { autoLiveLimitSheetOpen = false }
                    )
                }
            }

            if (shownStage >= 1) {
            if (!filter.active) {
                CollapsiblePreferenceGroupHeader(
                    title = stringResource(R.string.title_vpn_settings),
                    expanded = vpnSettingsExpanded,
                    onExpandedChange = { vpnSettingsExpansionTouched = true; vpnSettingsExpanded = it }
                )
            }
            if (vpnSettingsExpanded || filter.active) {
                SettingsGroup {
                    SearchableSetting(filter, R.string.title_pref_ipv6_enabled, R.string.summary_pref_ipv6_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_ipv6_enabled),
                            summary = stringResource(R.string.summary_pref_ipv6_enabled),
                            checked = ipv6Enabled,
                            onCheckedChange = { ipv6Enabled = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_prefer_ipv6, R.string.summary_pref_prefer_ipv6) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_prefer_ipv6),
                            summary = stringResource(R.string.summary_pref_prefer_ipv6),
                            checked = preferIpv6,
                            onCheckedChange = { preferIpv6 = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_local_dns_enabled, R.string.summary_pref_local_dns_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_local_dns_enabled),
                            summary = stringResource(R.string.summary_pref_local_dns_enabled),
                            checked = localDns,
                            enabled = isVpn,
                            onCheckedChange = { localDns = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_fake_dns_enabled, R.string.summary_pref_fake_dns_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_fake_dns_enabled),
                            summary = stringResource(R.string.summary_pref_fake_dns_enabled),
                            checked = fakeDns,
                            enabled = isVpn && localDns,
                            onCheckedChange = { fakeDns = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_vpn_dns) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_vpn_dns),
                            value = vpnDns,
                            enabled = isVpn && !localDns,
                            onValueChanged = { vpnDns = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_append_http_proxy, R.string.summary_pref_append_http_proxy) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_append_http_proxy),
                            summary = stringResource(R.string.summary_pref_append_http_proxy),
                            checked = appendHttpProxy,
                            enabled = effectiveLocalProxy,
                            onCheckedChange = { appendHttpProxy = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_vpn_bypass_lan) {
                        SettingsListItem(
                            title = stringResource(R.string.title_pref_vpn_bypass_lan),
                            entries = bypassLanEntries,
                            values = bypassLanValues,
                            selectedValue = vpnBypassLan,
                            enabled = isVpn,
                            onSelected = { vpnBypassLan = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_vpn_interface_address) {
                        SettingsListItem(
                            title = stringResource(R.string.title_pref_vpn_interface_address),
                            entries = interfaceAddrEntries,
                            values = interfaceAddrValues,
                            selectedValue = vpnInterfaceAddress,
                            enabled = isVpn,
                            onSelected = { vpnInterfaceAddress = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_vpn_mtu) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_vpn_mtu),
                            value = vpnMtu,
                            enabled = isVpn,
                            keyboardNumber = true,
                            onValueChanged = { vpnMtu = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_use_hev_tunnel, R.string.summary_pref_use_hev_tunnel) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_use_hev_tunnel),
                            summary = stringResource(R.string.summary_pref_use_hev_tunnel),
                            checked = useHevTun,
                            enabled = isVpn,
                            onCheckedChange = {
                                useHevTun = it
                                if (it && !enableLocalProxy) {
                                    enableLocalProxy = true
                                }
                            }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_hev_tunnel_loglevel) {
                        SettingsListItem(
                            title = stringResource(R.string.title_pref_hev_tunnel_loglevel),
                            entries = hevLogEntries,
                            values = hevLogValues,
                            selectedValue = hevTunLogLevel,
                            enabled = hevTunEnabled,
                            onSelected = { hevTunLogLevel = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_hev_tunnel_rw_timeout) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_hev_tunnel_rw_timeout),
                            value = hevTunRwTimeout,
                            enabled = hevTunEnabled,
                            keyboardNumber = true,
                            onValueChanged = { hevTunRwTimeout = it }
                        )
                    }
                }
            }

            }

            if (shownStage >= 2) {
            if (!filter.active) {
                CollapsiblePreferenceGroupHeader(
                    title = stringResource(R.string.title_core_settings),
                    expanded = coreSettingsExpanded,
                    onExpandedChange = { coreSettingsExpansionTouched = true; coreSettingsExpanded = it }
                )
            }
            if (coreSettingsExpanded || filter.active) {
                SettingsGroup {
                    SearchableSetting(filter, R.string.title_pref_sniffing_enabled, R.string.summary_pref_sniffing_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_sniffing_enabled),
                            summary = stringResource(R.string.summary_pref_sniffing_enabled),
                            checked = sniffingEnabled,
                            onCheckedChange = { sniffingEnabled = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_ad_blocker_enabled, R.string.summary_pref_ad_blocker_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_ad_blocker_enabled),
                            summary = stringResource(R.string.summary_pref_ad_blocker_enabled),
                            checked = adBlockerEnabled,
                            onCheckedChange = { adBlockerEnabled = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_route_only_enabled, R.string.summary_pref_route_only_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_route_only_enabled),
                            summary = stringResource(R.string.summary_pref_route_only_enabled),
                            checked = routeOnlyEnabled,
                            onCheckedChange = { routeOnlyEnabled = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_enable_local_proxy, R.string.summary_pref_enable_local_proxy) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_enable_local_proxy),
                            summary = stringResource(R.string.summary_pref_enable_local_proxy),
                            checked = enableLocalProxy,
                            enabled = !localProxyForced,
                            onCheckedChange = {
                                if (!localProxyForced) {
                                    enableLocalProxy = it
                                    if (!it && appendHttpProxy) {
                                        appendHttpProxy = false
                                    }
                                }
                            }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_proxy_sharing_enabled, R.string.summary_pref_proxy_sharing_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_proxy_sharing_enabled),
                            summary = stringResource(R.string.summary_pref_proxy_sharing_enabled),
                            checked = proxySharing,
                            enabled = effectiveLocalProxy,
                            onCheckedChange = { proxySharing = it }
                        )
                    }
                    if (!filter.active && proxySharing && effectiveLocalProxy) {
                        ProxyShareInfo(
                            socksPort = if (dynamicSocksPort) SettingsManager.peekSocksPort()
                            else (socksPort.toIntOrNull() ?: AppConfig.PORT_SOCKS.toInt()),
                            username = socksUsername,
                            password = socksPassword
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_dynamic_socks_port, R.string.summary_pref_dynamic_socks_port) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_dynamic_socks_port),
                            summary = stringResource(R.string.summary_pref_dynamic_socks_port),
                            checked = dynamicSocksPort,
                            enabled = effectiveLocalProxy,
                            onCheckedChange = { dynamicSocksPort = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_socks_port) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_socks_port),
                            value = socksPort,
                            enabled = effectiveLocalProxy && !dynamicSocksPort,
                            keyboardNumber = true,
                            onValueChanged = { socksPort = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_socks_username) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_socks_username),
                            value = socksUsername,
                            enabled = effectiveLocalProxy,
                            onValueChanged = { socksUsername = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_socks_password) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_socks_password),
                            value = socksPassword,
                            enabled = effectiveLocalProxy,
                            isPassword = true,
                            onValueChanged = { socksPassword = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_socks_enable_udp, R.string.summary_pref_socks_enable_udp) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_socks_enable_udp),
                            summary = stringResource(R.string.summary_pref_socks_enable_udp),
                            checked = socksEnableUdp,
                            enabled = effectiveLocalProxy,
                            onCheckedChange = { socksEnableUdp = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_remote_dns) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_remote_dns),
                            value = remoteDns,
                            onValueChanged = { remoteDns = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_domestic_dns) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_domestic_dns),
                            value = domesticDns,
                            onValueChanged = { domesticDns = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_dns_hosts) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_dns_hosts),
                            value = dnsHosts,
                            onValueChanged = { dnsHosts = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_core_loglevel) {
                        SettingsListItem(
                            title = stringResource(R.string.title_core_loglevel),
                            entries = coreLogLevelEntries,
                            values = coreLogLevelValues,
                            selectedValue = coreLogLevel,
                            onSelected = { coreLogLevel = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_outbound_domain_resolve_method) {
                        SettingsListItem(
                            title = stringResource(R.string.title_outbound_domain_resolve_method),
                            entries = outboundResolveEntries,
                            values = outboundResolveValues,
                            selectedValue = outboundResolveMethod,
                            onSelected = { outboundResolveMethod = it }
                        )
                    }
                }
            }

            if (!filter.active) {
                CollapsiblePreferenceGroupHeader(
                    title = stringResource(R.string.title_mux_settings),
                    expanded = muxSettingsExpanded,
                    onExpandedChange = { muxSettingsExpanded = it }
                )
            }
            if (muxSettingsExpanded || filter.active) {
                SettingsGroup {
                    SearchableSetting(filter, R.string.title_pref_mux_enabled, R.string.summary_pref_mux_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_mux_enabled),
                            summary = stringResource(R.string.summary_pref_mux_enabled),
                            checked = mux,
                            onCheckedChange = { mux = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_mux_concurency) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_mux_concurency),
                            value = muxConcurrency,
                            enabled = mux,
                            keyboardNumber = true,
                            onValueChanged = { muxConcurrency = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_mux_xudp_concurency) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_mux_xudp_concurency),
                            value = muxXudpConcurrency,
                            enabled = mux,
                            keyboardNumber = true,
                            onValueChanged = { muxXudpConcurrency = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_mux_xudp_quic) {
                        SettingsListItem(
                            title = stringResource(R.string.title_pref_mux_xudp_quic),
                            entries = xudpQuicEntries,
                            values = xudpQuicValues,
                            selectedValue = muxXudpQuic,
                            enabled = mux && muxXudpConcurrencyInt >= 0,
                            onSelected = { muxXudpQuic = it }
                        )
                    }
                }
            }

            }

            if (shownStage >= 3) {
            if (!filter.active) {
                CollapsiblePreferenceGroupHeader(
                    title = stringResource(R.string.title_fragment_settings),
                    expanded = fragmentSettingsExpanded,
                    onExpandedChange = { fragmentSettingsExpanded = it }
                )
            }
            if (fragmentSettingsExpanded || filter.active) {
                SettingsGroup {
                    SearchableSetting(filter, R.string.title_pref_fragment_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_fragment_enabled),
                            checked = fragment,
                            onCheckedChange = { fragment = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_fragment_packets) {
                        SettingsListItem(
                            title = stringResource(R.string.title_pref_fragment_packets),
                            entries = fragmentPacketsEntries,
                            values = fragmentPacketsValues,
                            selectedValue = fragmentPackets,
                            enabled = fragment,
                            onSelected = { fragmentPackets = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_fragment_length) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_fragment_length),
                            value = fragmentLength,
                            enabled = fragment,
                            onValueChanged = { fragmentLength = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_fragment_interval) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_fragment_interval),
                            value = fragmentInterval,
                            enabled = fragment,
                            onValueChanged = { fragmentInterval = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_fragment_maxsplit) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_fragment_maxsplit),
                            value = fragmentMaxSplit,
                            enabled = fragment,
                            keyboardNumber = true,
                            onValueChanged = { fragmentMaxSplit = it }
                        )
                    }
                }
            }

            if (!filter.active) {
                CollapsiblePreferenceGroupHeader(
                    title = stringResource(R.string.title_observatory_settings),
                    expanded = observatorySettingsExpanded,
                    onExpandedChange = { observatorySettingsExpanded = it }
                )
            }
            if (observatorySettingsExpanded || filter.active) {
                SettingsGroup {
                    SearchableSetting(filter, R.string.title_pref_observatory_least_ping_interval) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_observatory_least_ping_interval),
                            value = observatoryLeastPingInterval,
                            onValueChanged = {
                                viewModel.validateObservatoryDuration(it)?.let { value ->
                                    observatoryLeastPingInterval = value
                                }
                            }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_observatory_least_load_interval) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_observatory_least_load_interval),
                            value = observatoryLeastLoadInterval,
                            onValueChanged = {
                                viewModel.validateObservatoryDuration(it)?.let { value ->
                                    observatoryLeastLoadInterval = value
                                }
                            }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_observatory_least_load_method) {
                        SettingsListItem(
                            title = stringResource(R.string.title_pref_observatory_least_load_method),
                            entries = observatoryLeastLoadMethodEntries,
                            values = observatoryLeastLoadMethodValues,
                            selectedValue = observatoryLeastLoadMethod,
                            onSelected = { observatoryLeastLoadMethod = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_observatory_least_load_sampling) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_observatory_least_load_sampling),
                            value = observatoryLeastLoadSampling,
                            keyboardNumber = true,
                            onValueChanged = {
                                viewModel.validateObservatorySampling(it)?.let { value ->
                                    observatoryLeastLoadSampling = value
                                }
                            }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_observatory_least_load_timeout) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_observatory_least_load_timeout),
                            value = observatoryLeastLoadTimeout,
                            onValueChanged = {
                                viewModel.validateObservatoryDuration(it)?.let { value ->
                                    observatoryLeastLoadTimeout = value
                                }
                            }
                        )
                    }
                }
            }

            if (!filter.active) {
                CollapsiblePreferenceGroupHeader(
                    title = stringResource(R.string.title_advanced),
                    expanded = advancedSettingsExpanded,
                    onExpandedChange = { advancedSettingsExpanded = it }
                )
            }
            if (advancedSettingsExpanded || filter.active) {
                SettingsGroup {
                    SearchableSetting(filter, R.string.title_pref_is_booted, R.string.summary_pref_is_booted) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_pref_is_booted),
                            summary = stringResource(R.string.summary_pref_is_booted),
                            checked = isBooted,
                            onCheckedChange = { isBooted = it }
                        )
                    }
                    if (!filter.active || filter.matches(autoTestAfterConnectTitle, autoTestAfterConnectSummary)) {
                        SettingsSwitchItem(
                            title = autoTestAfterConnectTitle,
                            summary = autoTestAfterConnectSummary,
                            checked = autoTestAfterConnect,
                            onCheckedChange = { autoTestAfterConnect = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_delay_test_url) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_delay_test_url),
                            value = delayTestUrl,
                            onValueChanged = { delayTestUrl = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_real_ping_concurrency) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_real_ping_concurrency),
                            value = realPingConcurrency,
                            keyboardNumber = true,
                            onValueChanged = { realPingConcurrency = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_pref_ip_api_url) {
                        SettingsEditItem(
                            title = stringResource(R.string.title_pref_ip_api_url),
                            value = ipApiUrl,
                            onValueChanged = { ipApiUrl = it }
                        )
                    }
                }
            }

            if (!filter.active) {
                CollapsiblePreferenceGroupHeader(
                    title = stringResource(R.string.title_mode_settings),
                    expanded = modeSettingsExpanded,
                    onExpandedChange = { modeSettingsExpanded = it }
                )
            }
            if (modeSettingsExpanded || filter.active) {
                SettingsGroup {
                    SearchableSetting(filter, R.string.title_mode) {
                        SettingsListItem(
                            title = stringResource(R.string.title_mode),
                            entries = modeEntries,
                            values = modeValues,
                            selectedValue = mode,
                            onSelected = { mode = it }
                        )
                    }
                    SearchableSetting(filter, R.string.title_mode_help) {
                        SettingsMenuItem(
                            title = stringResource(R.string.title_mode_help),
                            onClick = onModeHelpClicked
                        )
                    }
                    SearchableSetting(filter, R.string.title_root_mode_enabled, R.string.summary_root_mode_enabled) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_root_mode_enabled),
                            summary = stringResource(R.string.summary_root_mode_enabled),
                            checked = enableRootMode,
                            onCheckedChange = { newValue ->
                                if (newValue && !RootManager.cachedRoot()) {
                                    viewModel.checkAndRequestRoot {
                                        enableRootMode = true
                                    }
                                } else {
                                    enableRootMode = newValue
                                }
                            }
                        )
                    }
                    SearchableSetting(filter, R.string.title_root_lan_sharing, R.string.summary_root_lan_sharing) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.title_root_lan_sharing),
                            summary = stringResource(R.string.summary_root_lan_sharing),
                            checked = lanSharing,
                            onCheckedChange = { newValue ->
                                if (newValue && !RootManager.cachedRoot()) {
                                    viewModel.checkAndRequestRoot {
                                        lanSharing = true
                                    }
                                } else {
                                    lanSharing = newValue
                                }
                            }
                        )
                    }
                }
            }

            }

            if (filter.active && !hasSearchResults) {
                Text(
                    text = if (persian) "موردی با این عبارت پیدا نشد" else "No matching setting",
                    fontSize = 15.sp,
                    color = glassPalette(LocalDarkTheme.current).muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 64.dp)
                )
            }

            Spacer(modifier = Modifier.height(24.dp + (embedded?.bottomClearance ?: 0.dp)))
            }
        }
    }
    CompositionLocalProvider(
        LocalXrayLayoutMode provides layoutMode,
        LocalXrayDimens provides dimens,
    ) {
        if (embedded == null) {
            Scaffold(contentWindowInsets = ScaffoldDefaults.contentWindowInsets, topBar = topBarContent) { settingsBody(it) }
        } else {
            settingsBody(PaddingValues(top = embedded.topPadding))
        }
    }
}