package com.v2ray.ang.ui.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.v2ray.ang.R

/**
 * Search support for the Settings screen.
 *
 * While a query is active the collapsible group headers are hidden and every
 * group is forced open, so the user sees one flat list of matching rows.
 */

/**
 * Folds a string into a shape that compares well across Persian keyboards.
 *
 * Arabic Yeh/Kaf are mapped onto their Persian counterparts, Hamza carriers
 * onto bare Alef, Persian and Arabic-Indic digits onto ASCII, and the zero
 * width non-joiner plus the bidi marks are dropped entirely, so typing
 * "ی" finds a title written with "ي" and "۱۰" finds "10".
 */
internal fun normalizeForSearch(input: String): String {
    val builder = StringBuilder(input.length)
    for (raw in input.lowercase()) {
        when (raw) {
            '\u200c', '\u200d', '\u200e', '\u200f', '\u064b', '\u064c', '\u064d',
            '\u064e', '\u064f', '\u0650', '\u0651', '\u0652' -> Unit
            '\u064a', '\u0649' -> builder.append('\u06cc')
            '\u0643' -> builder.append('\u06a9')
            '\u0629' -> builder.append('\u0647')
            '\u0622', '\u0623', '\u0625' -> builder.append('\u0627')
            in '\u06f0'..'\u06f9' -> builder.append('0' + (raw - '\u06f0'))
            in '\u0660'..'\u0669' -> builder.append('0' + (raw - '\u0660'))
            else -> builder.append(raw)
        }
    }
    return builder.toString()
}

/** The active Settings query, pre-normalised once per keystroke. */
@Immutable
internal class SettingsFilter(rawQuery: String) {
    private val needle: String = normalizeForSearch(rawQuery.trim())

    /** True while the user is actually searching for something. */
    val active: Boolean = needle.isNotEmpty()

    /** An idle filter matches everything, which keeps the call sites simple. */
    fun matches(vararg texts: String?): Boolean {
        if (!active) return true
        return texts.any { it != null && normalizeForSearch(it).contains(needle) }
    }
}

/**
 * Renders [content] when its title or summary matches the current query.
 * Outside of a search it is a straight pass-through with no extra layout.
 */
@Composable
internal fun SearchableSetting(
    filter: SettingsFilter,
    @StringRes titleRes: Int,
    @StringRes summaryRes: Int = 0,
    content: @Composable () -> Unit
) {
    if (!filter.active) {
        content()
        return
    }
    val title = stringResource(titleRes)
    val summary = if (summaryRes != 0) stringResource(summaryRes) else null
    if (filter.matches(title, summary)) {
        content()
    }
}

/**
 * Every searchable row on the Settings screen, as {title} or {title, summary}.
 * Generated from SettingsActivity so the empty state can be resolved before
 * the list itself is composed.
 */
internal val SettingsSearchIndex: List<IntArray> = listOf(
    intArrayOf(R.string.title_pref_speed_enabled, R.string.summary_pref_speed_enabled),
    intArrayOf(R.string.title_pref_confirm_remove, R.string.summary_pref_confirm_remove),
    intArrayOf(R.string.title_pref_double_column_display, R.string.summary_pref_double_column_display),
    intArrayOf(R.string.title_pref_group_all_display, R.string.summary_pref_group_all_display),
    intArrayOf(R.string.title_pref_show_ping_numbers, R.string.summary_pref_show_ping_numbers),
    intArrayOf(R.string.title_language),
    intArrayOf(R.string.title_pref_ui_mode_night),
    intArrayOf(R.string.title_pref_ipv6_enabled, R.string.summary_pref_ipv6_enabled),
    intArrayOf(R.string.title_pref_prefer_ipv6, R.string.summary_pref_prefer_ipv6),
    intArrayOf(R.string.title_pref_local_dns_enabled, R.string.summary_pref_local_dns_enabled),
    intArrayOf(R.string.title_pref_fake_dns_enabled, R.string.summary_pref_fake_dns_enabled),
    intArrayOf(R.string.title_pref_vpn_dns),
    intArrayOf(R.string.title_pref_append_http_proxy, R.string.summary_pref_append_http_proxy),
    intArrayOf(R.string.title_pref_vpn_bypass_lan),
    intArrayOf(R.string.title_pref_vpn_interface_address),
    intArrayOf(R.string.title_pref_vpn_mtu),
    intArrayOf(R.string.title_pref_use_hev_tunnel, R.string.summary_pref_use_hev_tunnel),
    intArrayOf(R.string.title_pref_hev_tunnel_loglevel),
    intArrayOf(R.string.title_pref_hev_tunnel_rw_timeout),
    intArrayOf(R.string.title_system_vpn_settings, R.string.summary_system_vpn_settings),
    intArrayOf(R.string.title_pref_sniffing_enabled, R.string.summary_pref_sniffing_enabled),
    intArrayOf(R.string.title_pref_route_only_enabled, R.string.summary_pref_route_only_enabled),
    intArrayOf(R.string.title_pref_enable_local_proxy, R.string.summary_pref_enable_local_proxy),
    intArrayOf(R.string.title_pref_proxy_sharing_enabled, R.string.summary_pref_proxy_sharing_enabled),
    intArrayOf(R.string.title_pref_dynamic_socks_port, R.string.summary_pref_dynamic_socks_port),
    intArrayOf(R.string.title_pref_socks_port),
    intArrayOf(R.string.title_pref_socks_username),
    intArrayOf(R.string.title_pref_socks_password),
    intArrayOf(R.string.title_pref_socks_enable_udp, R.string.summary_pref_socks_enable_udp),
    intArrayOf(R.string.title_pref_remote_dns),
    intArrayOf(R.string.title_pref_domestic_dns),
    intArrayOf(R.string.title_pref_dns_validate_region, R.string.summary_pref_dns_validate_region),
    intArrayOf(R.string.title_dns_parallel_query, R.string.summary_dns_parallel_query),
    intArrayOf(R.string.title_dns_serve_stale, R.string.summary_dns_serve_stale),
    intArrayOf(R.string.title_pref_dns_hosts),
    intArrayOf(R.string.title_core_loglevel),
    intArrayOf(R.string.title_outbound_domain_resolve_method),
    intArrayOf(R.string.title_pref_fragment_enabled),
    intArrayOf(R.string.title_pref_fragment_packets),
    intArrayOf(R.string.title_pref_fragment_length),
    intArrayOf(R.string.title_pref_fragment_interval),
    intArrayOf(R.string.title_pref_fragment_maxsplit),
    intArrayOf(R.string.title_pref_observatory_least_ping_interval),
    intArrayOf(R.string.title_pref_observatory_least_load_interval),
    intArrayOf(R.string.title_pref_observatory_least_load_method),
    intArrayOf(R.string.title_pref_observatory_least_load_sampling),
    intArrayOf(R.string.title_pref_observatory_least_load_timeout),
    intArrayOf(R.string.title_pref_is_booted, R.string.summary_pref_is_booted),
    intArrayOf(R.string.title_pref_delay_test_url),
    intArrayOf(R.string.title_pref_real_ping_concurrency),
    intArrayOf(R.string.title_pref_ip_api_url),
    intArrayOf(R.string.title_mode),
    intArrayOf(R.string.title_mode_help),
    intArrayOf(R.string.title_root_mode_enabled, R.string.summary_root_mode_enabled),
    intArrayOf(R.string.title_root_lan_sharing, R.string.summary_root_lan_sharing),
)

/** False only when a live query matches none of the rows. */
@Composable
internal fun settingsSearchHasResults(filter: SettingsFilter): Boolean {
    if (!filter.active) return true
    val context = LocalContext.current
    return SettingsSearchIndex.any { row ->
        row.any { filter.matches(context.getString(it)) }
    }
}
