package com.v2ray.ang.core

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig.OutboundBean
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.NetworkType
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils

/**
 * Centralizes ProfileItem -> OutboundBean conversion.
 * Most protocol builders mirror the previous *Fmt.toOutbound behavior.
 */
object CoreOutboundBuilder {

    /** Dispatches a profile to protocol-specific outbound builder. */
    fun convert(profileItem: ProfileItem): OutboundBean? {
        val outbound = when (profileItem.configType) {
            EConfigType.VMESS -> toOutboundVmess(profileItem)
            EConfigType.SHADOWSOCKS -> toOutboundShadowsocks(profileItem)
            EConfigType.SOCKS -> toOutboundSocks(profileItem)
            EConfigType.VLESS -> toOutboundVless(profileItem)
            EConfigType.TROJAN -> toOutboundTrojan(profileItem)
            EConfigType.WIREGUARD -> toOutboundWireguard(profileItem)
            EConfigType.HTTP -> toOutboundHttp(profileItem)
            EConfigType.CUSTOM -> toOutboundCustom(profileItem)
            else -> null
        }

        outbound ?: return null
        val ret = updateOutboundWithGlobalSettings(outbound, profileItem)
        if (!ret) return null
        return outbound
    }

    /**
     * Builds an outbound from a CUSTOM (imported full-config / "Custom Tag")
     * profile so it can be used as a normal member wherever any other
     * protocol's outbound is used — e.g. as a policy-group/Auto member.
     *
     * A CUSTOM profile has no per-field settings of its own; its identity is
     * the raw JSON config the user imported. We locate that raw config the
     * same way the rest of the app already addresses servers by remarks
     * (routing outboundTag, policyGroupFallbackTag, proxyChainProfiles all
     * do this), pull out its single proxy-type outbound — exactly what
     * [com.v2ray.ang.dto.V2rayConfig.getProxyOutbound] already does for
     * display purposes in CustomFmt — and use that as this member's
     * outbound. This works for any valid custom tag/protocol generically,
     * since it defers entirely to xray-core's own outbound schema instead
     * of re-implementing per-protocol parsing here.
     */
    private fun toOutboundCustom(profileItem: ProfileItem): OutboundBean? {
        return try {
            val fullConfig = loadCustomFullConfig(profileItem) ?: return null
            val proxyOutbound = fullConfig.getProxyOutbound() ?: run {
                LogUtil.w(AppConfig.TAG, "Custom profile '${profileItem.remarks}' has no proxy-type outbound, skipping")
                return null
            }
            // Round-trip through JSON so the returned bean is an independent copy;
            // the caller renames .tag on it and that must never mutate anything cached.
            JsonUtil.fromJsonSafe(JsonUtil.toJson(proxyOutbound), OutboundBean::class.java)
        } catch (e: Exception) {
            // One malformed Custom Tag member must not take down the whole
            // group/config build — same "skip and keep going" contract every
            // other resolver in this pipeline follows.
            LogUtil.e(AppConfig.TAG, "Failed to build outbound for custom profile '${profileItem.remarks}'", e)
            null
        }
    }

    /**
     * Expands a CUSTOM ("Custom Tag") profile into EVERY proxy-type outbound
     * its raw config declares, instead of just the first one.
     *
     * Why this exists: a Custom Tag config can itself be a self-contained
     * multi-node "auto select" bundle (its own several vless/vmess
     * outbounds plus its own internal balancer/burstObservatory, exactly like
     * the ones users import as "🤖 Auto-select ..."). [toOutboundCustom] /
     * [convert] intentionally keep returning only the FIRST such outbound
     * ([com.v2ray.ang.dto.V2rayConfig.getProxyOutbound]) because that is the
     * correct, unchanged behavior for every other call site (routing/fallback
     * targets, proxy-chain hops, and the profile picker) — those need exactly
     * one concrete outbound per tag.
     *
     * A policy-group/Auto member is different: the outer group already has a
     * balancer whose entire job is to test several candidates and route
     * around a dead one. Silently collapsing a multi-node Custom Tag down to
     * its first node throws that redundancy away — the outer balancer then
     * "selects" this member and has no way to know the one hardcoded node it
     * points at is unreachable, so a profile that tested fine (its OWN
     * internal fallback logic ran during the speedtest, see
     * [com.v2ray.ang.core.CoreConfigManager.buildV2rayCustomConfig]) can
     * still end up wired to a dead node at runtime. Exposing every internal
     * proxy outbound as its own independent candidate to the SAME outer
     * balancer selector fixes that generically, for any valid Custom Tag,
     * without re-implementing per-protocol parsing or hardcoding any tag.
     *
     * Returns an empty list (never throws) if the profile can't be loaded or
     * has no usable outbound — callers already treat "no member outbounds
     * produced" as a normal, loggable skip case.
     */
    fun convertCustomProfileToAllOutbounds(profileItem: ProfileItem): List<OutboundBean> {
        return try {
            val fullConfig = loadCustomFullConfig(profileItem) ?: return emptyList()
            val proxyOutbounds = fullConfig.getAllProxyOutbound()
            if (proxyOutbounds.isEmpty()) {
                LogUtil.w(AppConfig.TAG, "Custom profile '${profileItem.remarks}' has no proxy-type outbound, skipping")
                return emptyList()
            }
            proxyOutbounds.mapNotNull { proxyOutbound ->
                // Independent copy per node (see toOutboundCustom) + the same
                // global settings (mux etc.) every other protocol gets via convert().
                val outbound = JsonUtil.fromJsonSafe(JsonUtil.toJson(proxyOutbound), OutboundBean::class.java)
                    ?: return@mapNotNull null
                if (!updateOutboundWithGlobalSettings(outbound, profileItem)) return@mapNotNull null
                outbound
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to expand outbounds for custom profile '${profileItem.remarks}'", e)
            emptyList()
        }
    }

    /** Shared raw-config lookup/parse used by both single- and all-outbound Custom Tag conversion. */
    private fun loadCustomFullConfig(profileItem: ProfileItem): com.v2ray.ang.dto.V2rayConfig? {
        val guid = SettingsManager.getServerGuidViaRemarks(profileItem.remarks) ?: run {
            LogUtil.w(AppConfig.TAG, "Custom profile '${profileItem.remarks}' has no matching guid, skipping")
            return null
        }
        val raw = MmkvManager.decodeServerRaw(guid) ?: run {
            LogUtil.w(AppConfig.TAG, "Custom profile '${profileItem.remarks}' has no raw config, skipping")
            return null
        }
        return JsonUtil.fromJsonSafe(raw, com.v2ray.ang.dto.V2rayConfig::class.java) ?: run {
            LogUtil.w(AppConfig.TAG, "Custom profile '${profileItem.remarks}' raw config is not valid JSON, skipping")
            null
        }
    }

    /**
     * Applies per-profile outbound options (Mux, protocol-specific tweaks, etc.).
     *
     * Mux is per-profile now (VLESS/VMess only, never on xhttp). Profiles saved
     * before that (muxEnabled == null) inherit the legacy global Mux preferences
     * so existing users do not silently lose Mux; saving such a profile in the
     * editor writes an explicit per-profile value and ends the fallback.
     */
    private fun updateOutboundWithGlobalSettings(outbound: OutboundBean, profileItem: ProfileItem): Boolean {
        try {
            val legacyMux = profileItem.muxEnabled == null
                && MmkvManager.decodeSettingsBool(AppConfig.PREF_MUX_ENABLED, false)
            var muxEnabled = profileItem.muxEnabled == true || legacyMux
            val protocol = outbound.protocol
            if (!(protocol.equals(EConfigType.VLESS.name, true)
                || protocol.equals(EConfigType.VMESS.name, true))
            ) {
                muxEnabled = false
            } else if (outbound.streamSettings?.network == NetworkType.XHTTP.type) {
                muxEnabled = false
            }

            // Custom profiles carry their raw xhttpSettings.extra through the JSON
            // round-trip (as a Map), bypassing populateTransportSettings; normalize
            // it here too so a string-typed numeric field can't kill the core.
            outbound.streamSettings?.xhttpSettings?.let { xhttp ->
                val extra = xhttp.extra
                if (extra != null && extra !is JsonObject) {
                    xhttp.extra = JsonUtil.parseString(JsonUtil.toJson(extra))?.also(::normalizeXhttpExtra)
                } else if (extra is JsonObject) {
                    normalizeXhttpExtra(extra)
                }
            }

            // Never emit the legacy top-level mux object for generated configs.
            outbound.mux = null
            if (muxEnabled) {
                // XTLS Vision owns the TCP stream, so only the XUDP pool can be multiplexed.
                val xtlsFlow = protocol.equals(EConfigType.VLESS.name, true)
                    && !outbound.settings?.flow.isNullOrEmpty()
                val legacyMaxInnerConns = if (legacyMux) {
                    MmkvManager.decodeSettingsString(AppConfig.PREF_MUX_CONCURRENCY, AppConfig.DEFAULT_MUX_MAX_INNER_CONNS)?.toIntOrNull()
                } else null
                val legacyXudpMaxInnerConns = if (legacyMux) {
                    MmkvManager.decodeSettingsString(AppConfig.PREF_MUX_XUDP_CONCURRENCY, AppConfig.DEFAULT_MUX_XUDP_MAX_INNER_CONNS)?.toIntOrNull()
                } else null
                val legacyXudpProxyUDP443 = if (legacyMux) {
                    MmkvManager.decodeSettingsString(AppConfig.PREF_MUX_XUDP_QUIC, "reject")
                } else null
                outbound.settings = outbound.settings ?: OutboundBean.OutSettingsBean()
                outbound.settings!!.multiplex = OutboundBean.OutSettingsBean.MuxBean(
                    maxInnerConns = if (xtlsFlow) null else {
                        (profileItem.muxMaxInnerConns ?: legacyMaxInnerConns)?.takeIf { it > 0 }
                            ?: AppConfig.DEFAULT_MUX_MAX_INNER_CONNS.toInt()
                    },
                    xudpMaxInnerConns = (profileItem.muxXudpMaxInnerConns ?: legacyXudpMaxInnerConns)
                        ?.takeIf { it >= 0 }
                        ?: AppConfig.DEFAULT_MUX_XUDP_MAX_INNER_CONNS.toInt(),
                    xudpProxyUDP443 = (profileItem.muxXudpProxyUDP443 ?: legacyXudpProxyUDP443)
                        ?.takeIf { it == "reject" || it == "allow" || it == "skip" },
                    maxReuseTimes = if (xtlsFlow) null else profileItem.muxMaxReuseTimes?.takeIf { it >= 0 },
                    xudpMaxReuseTimes = profileItem.muxXudpMaxReuseTimes?.takeIf { it >= 0 },
                )
            } else if (profileItem.configType != EConfigType.CUSTOM) {
                outbound.settings?.multiplex = null
            }
            // CUSTOM with Mux not enabled: keep whatever settings.multiplex the
            // user's raw config declares instead of stripping it.

        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to update outbound with global settings", e)
            return false
        }
        return true
    }

    /** Creates an initial outbound template for a protocol type. */
    fun createInitOutbound(configType: EConfigType): OutboundBean? {
        return when (configType) {
            EConfigType.VMESS,
            EConfigType.VLESS,
            EConfigType.SHADOWSOCKS,
            EConfigType.SOCKS,
            EConfigType.HTTP,
            EConfigType.TROJAN -> OutboundBean(
                protocol = configType.name.lowercase(),
                settings = OutboundBean.OutSettingsBean(),
                streamSettings = OutboundBean.StreamSettingsBean()
            )

            EConfigType.WIREGUARD -> OutboundBean(
                protocol = configType.name.lowercase(),
                settings = OutboundBean.OutSettingsBean(
                    secretKey = "",
                    peers = listOf(OutboundBean.OutSettingsBean.WireGuardBean())
                )
            )

            else -> null
        }
    }

    // ── Per-protocol builders — implementations are identical to each *Fmt.toOutbound ──

    private fun toOutboundVmess(profileItem: ProfileItem): OutboundBean? {
        val outboundBean = createInitOutbound(EConfigType.VMESS)

        outboundBean?.settings?.let { settings ->
            settings.address = getServerAddress(profileItem)
            settings.port = profileItem.serverPort.orEmpty().toInt()
            settings.id = profileItem.password.orEmpty()
            settings.security = profileItem.method
            settings.level = AppConfig.DEFAULT_LEVEL
        }

        val sni = outboundBean?.streamSettings?.let {
            populateTransportSettings(it, profileItem)
        }

        outboundBean?.streamSettings?.let {
            populateTlsSettings(it, profileItem, sni)
        }

        return outboundBean
    }

    private fun toOutboundVless(profileItem: ProfileItem): OutboundBean? {
        val outboundBean = createInitOutbound(EConfigType.VLESS)

        outboundBean?.settings?.let { settings ->
            settings.address = getServerAddress(profileItem)
            settings.port = profileItem.serverPort.orEmpty().toInt()
            settings.id = profileItem.password.orEmpty()
            settings.encryption = profileItem.method
            settings.flow = profileItem.flow
            settings.level = AppConfig.DEFAULT_LEVEL
        }

        val sni = outboundBean?.streamSettings?.let {
            populateTransportSettings(it, profileItem)
        }

        outboundBean?.streamSettings?.let {
            populateTlsSettings(it, profileItem, sni)
        }

        return outboundBean
    }

    private fun toOutboundShadowsocks(profileItem: ProfileItem): OutboundBean? {
        val outboundBean = createInitOutbound(EConfigType.SHADOWSOCKS)

        outboundBean?.settings?.let { settings ->
            settings.address = getServerAddress(profileItem)
            settings.port = profileItem.serverPort.orEmpty().toInt()
            settings.password = profileItem.password
            settings.method = profileItem.method
            settings.level = AppConfig.DEFAULT_LEVEL
        }

        val sni = outboundBean?.streamSettings?.let {
            populateTransportSettings(it, profileItem)
        }

        outboundBean?.streamSettings?.let {
            populateTlsSettings(it, profileItem, sni)
        }

        return outboundBean
    }

    private fun toOutboundTrojan(profileItem: ProfileItem): OutboundBean? {
        val outboundBean = createInitOutbound(EConfigType.TROJAN)

        outboundBean?.settings?.let { settings ->
            settings.address = getServerAddress(profileItem)
            settings.port = profileItem.serverPort.orEmpty().toInt()
            settings.password = profileItem.password
            settings.flow = profileItem.flow
            settings.level = AppConfig.DEFAULT_LEVEL
        }

        val sni = outboundBean?.streamSettings?.let {
            populateTransportSettings(it, profileItem)
        }

        outboundBean?.streamSettings?.let {
            populateTlsSettings(it, profileItem, sni)
        }

        return outboundBean
    }

    private fun toOutboundSocks(profileItem: ProfileItem): OutboundBean? {
        val outboundBean = createInitOutbound(EConfigType.SOCKS)

        outboundBean?.settings?.let { settings ->
            settings.address = getServerAddress(profileItem)
            settings.port = profileItem.serverPort.orEmpty().toInt()
            settings.level = AppConfig.DEFAULT_LEVEL
            if (profileItem.username.isNotNullEmpty()) {
                settings.user = profileItem.username.orEmpty()
                settings.pass = profileItem.password.orEmpty()
            }
        }

        return outboundBean
    }

    private fun toOutboundHttp(profileItem: ProfileItem): OutboundBean? {
        val outboundBean = createInitOutbound(EConfigType.HTTP)

        outboundBean?.settings?.let { settings ->
            settings.address = getServerAddress(profileItem)
            settings.port = profileItem.serverPort.orEmpty().toInt()
            settings.level = AppConfig.DEFAULT_LEVEL
            if (profileItem.username.isNotNullEmpty()) {
                settings.user = profileItem.username.orEmpty()
                settings.pass = profileItem.password.orEmpty()
            }
        }

        return outboundBean
    }

    private fun toOutboundWireguard(profileItem: ProfileItem): OutboundBean? {
        val outboundBean = createInitOutbound(EConfigType.WIREGUARD)

        val rawAddresses = profileItem.localAddress
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.ifEmpty { null }
            ?: listOf(AppConfig.WIREGUARD_LOCAL_ADDRESS_V4)

        val addresses = if (MmkvManager.decodeSettingsBool(AppConfig.PREF_IPV6_ENABLED)) {
            rawAddresses
        } else {
            val ipv4Addresses = rawAddresses.filter { !it.contains(":") }
            ipv4Addresses.ifEmpty { listOf(AppConfig.WIREGUARD_LOCAL_ADDRESS_V4) }
        }

        outboundBean?.settings?.let { wireguard ->
            wireguard.secretKey = profileItem.secretKey
            wireguard.address = addresses
            wireguard.peers?.firstOrNull()?.let { peer ->
                peer.publicKey = profileItem.publicKey.orEmpty()
                peer.preSharedKey = profileItem.preSharedKey?.nullIfBlank()
                peer.endpoint = Utils.getIpv6Address(profileItem.server) + ":${profileItem.serverPort}"
            }
            wireguard.mtu = profileItem.mtu
            wireguard.reserved = profileItem.reserved?.takeIf { it.isNotBlank() }?.split(",")?.filter { it.isNotBlank() }?.map { it.trim().toInt() }
        }

        if (!profileItem.finalMask.isNullOrBlank()) {
            outboundBean?.streamSettings = OutboundBean.StreamSettingsBean()
            outboundBean?.streamSettings?.let {
                updateOutboundFinalMask(it, profileItem)
                it.network = null
            }
        }
        return outboundBean
    }

    private fun createTcpHttpRequest(
        host: String?,
        path: String?
    ): OutboundBean.StreamSettingsBean.TcpSettingsBean.HeaderBean.RequestBean {
        val requestString =
            """{"version":"1.1","method":"GET","headers":{"User-Agent":["Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.6478.122 Mobile Safari/537.36"],"Accept-Encoding":["gzip, deflate"],"Connection":["keep-alive"],"Pragma":"no-cache"}}"""
        val request = JsonUtil.fromJson(
            requestString,
            OutboundBean.StreamSettingsBean.TcpSettingsBean.HeaderBean.RequestBean::class.java
        ) ?: OutboundBean.StreamSettingsBean.TcpSettingsBean.HeaderBean.RequestBean()

        val parsedHost = host.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
        request.headers.Host = parsedHost.ifEmpty { null }
        request.path = path.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("/") }
        return request
    }


    /**
     * Normalizes an XHTTP `extra` object in place to the types current Xray-core
     * unmarshals. Subscription/share-link generators often emit every value as a
     * string (e.g. `"scMaxBufferedPosts": "30"`), and the core rejects the whole
     * config with `cannot unmarshal string into Go struct field
     * SplitHTTPConfig.scMaxBufferedPosts of type int64` — one such node used to
     * fail the entire Auto group. Numeric/boolean strings are converted, values
     * that cannot be converted are dropped (core default applies), headers are
     * stringified, and nested xmux/downloadSettings are handled recursively.
     * Range fields (xPaddingBytes, scMaxEachPostBytes, xmux ranges, ...) accept
     * strings in the core and are left untouched.
     */
    private fun normalizeXhttpExtra(extra: JsonObject) {
        for (key in listOf("scMaxBufferedPosts", "serverMaxHeaderBytes")) {
            coerceIntField(extra, key)
        }
        for (key in listOf("xPaddingObfsMode", "noGRPCHeader", "noSSEHeader")) {
            coerceBoolField(extra, key)
        }
        extra.get("headers")?.takeIf { it.isJsonObject }?.asJsonObject?.let { headers ->
            for ((key, value) in headers.entrySet().toList()) {
                when {
                    value.isJsonNull -> headers.remove(key)
                    value.isJsonPrimitive && !value.asJsonPrimitive.isString ->
                        headers.addProperty(key, value.asJsonPrimitive.toString().trim('"'))
                    !value.isJsonPrimitive -> headers.remove(key)
                }
            }
        }
        extra.get("xmux")?.takeIf { it.isJsonObject }?.asJsonObject?.let { xmux ->
            coerceIntField(xmux, "hKeepAlivePeriod")
        }
        extra.get("downloadSettings")?.takeIf { it.isJsonObject }?.asJsonObject?.let { download ->
            coerceIntField(download, "port")
            for (tlsKey in listOf("tlsSettings", "realitySettings")) {
                download.get(tlsKey)?.takeIf { it.isJsonObject }?.asJsonObject?.let { tls ->
                    // Removed in current core; true rejects the whole config.
                    tls.remove("allowInsecure")
                }
            }
            download.get("xhttpSettings")?.takeIf { it.isJsonObject }?.asJsonObject?.let { nested ->
                normalizeXhttpExtra(nested)
                nested.get("extra")?.takeIf { it.isJsonObject }?.asJsonObject?.let(::normalizeXhttpExtra)
            }
            download.get("extra")?.takeIf { it.isJsonObject }?.asJsonObject?.let(::normalizeXhttpExtra)
        }
    }

    /** Converts a string-typed integer field to a JSON number; drops it if unconvertible. */
    private fun coerceIntField(obj: JsonObject, key: String) {
        val value = obj.get(key) ?: return
        when {
            value.isJsonNull -> obj.remove(key)
            value.isJsonPrimitive && value.asJsonPrimitive.isNumber -> Unit
            value.isJsonPrimitive && value.asJsonPrimitive.isString -> {
                val text = value.asString.trim()
                val parsed = text.toLongOrNull() ?: text.toDoubleOrNull()?.toLong()
                if (parsed != null) obj.add(key, JsonPrimitive(parsed)) else obj.remove(key)
            }
            else -> obj.remove(key)
        }
    }

    /** Converts a string-typed boolean field to a JSON boolean; drops it if unconvertible. */
    private fun coerceBoolField(obj: JsonObject, key: String) {
        val value = obj.get(key) ?: return
        when {
            value.isJsonNull -> obj.remove(key)
            value.isJsonPrimitive && value.asJsonPrimitive.isBoolean -> Unit
            value.isJsonPrimitive && value.asJsonPrimitive.isString -> {
                when (value.asString.trim().lowercase()) {
                    "true", "1" -> obj.add(key, JsonPrimitive(true))
                    "false", "0" -> obj.add(key, JsonPrimitive(false))
                    else -> obj.remove(key)
                }
            }
            else -> obj.remove(key)
        }
    }

    /**
     * Configures transport settings for an outbound connection.
     *
     * Sets up protocol-specific transport options based on the profile settings.
     *
     * @param streamSettings The stream settings to configure
     * @param profileItem The profile containing transport configuration
     * @return The Server Name Indication (SNI) value to use, or null if not applicable
     */
    fun populateTransportSettings(streamSettings: OutboundBean.StreamSettingsBean, profileItem: ProfileItem): String? {
        val transport = profileItem.network.orEmpty()
        val headerType = profileItem.headerType
        val host = profileItem.host
        val path = profileItem.path
        val seed = profileItem.seed
//        val quicSecurity = profileItem.quicSecurity
//        val key = profileItem.quicKey
        val mode = profileItem.mode
        val serviceName = profileItem.serviceName
        val authority = profileItem.authority
        val xhttpMode = profileItem.xhttpMode
        val xhttpExtra = profileItem.xhttpExtra
        val finalMask = profileItem.finalMask
        var sni: String? = null
        streamSettings.network = transport.ifEmpty { NetworkType.TCP.type }
        when (streamSettings.network) {
            NetworkType.TCP.type -> {
                val tcpSetting = OutboundBean.StreamSettingsBean.TcpSettingsBean()
                if (headerType == AppConfig.HEADER_TYPE_HTTP) {
                    tcpSetting.header.type = AppConfig.HEADER_TYPE_HTTP
                    val requestObj = createTcpHttpRequest(host, path)
                    tcpSetting.header.request = requestObj
                    sni = requestObj.headers.Host?.getOrNull(0)
                } else {
                    tcpSetting.header.type = "none"
                    sni = host
                }
                streamSettings.tcpSettings = tcpSetting
            }

            NetworkType.KCP.type -> {
                val kcpSetting = OutboundBean.StreamSettingsBean.KcpSettingsBean()
                profileItem.kcpMtu?.let { kcpSetting.mtu = it }
                profileItem.kcpTti?.let { kcpSetting.tti = it }
                streamSettings.kcpSettings = kcpSetting
                val udpMaskList =
                    mutableListOf<OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean>()
                if (!headerType.isNullOrEmpty() && headerType != "none") {
                    val kcpHeaderType = when {
                        headerType == "wechat-video" -> "wechat"
                        else -> headerType
                    }
                    udpMaskList.add(
                        OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean(
                            type = "mkcp-legacy",
                            settings =
                                OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean.MaskSettingsBean(
                                    header = kcpHeaderType,
                                    value = if (headerType == "dns" && !host.isNullOrEmpty()) {
                                        host
                                    } else {
                                        null
                                    }
                                )
                        )
                    )
                }
                if (seed.isNullOrEmpty()) {
                    udpMaskList.add(
                        OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean(
                            type = "mkcp-legacy"
                        )
                    )
                } else {
                    udpMaskList.add(
                        OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean(
                            type = "mkcp-legacy",
                            settings = OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean.MaskSettingsBean(
                                value = seed
                            )
                        )
                    )
                }
                streamSettings.finalmask = OutboundBean.StreamSettingsBean.FinalMaskBean(
                    udp = udpMaskList.toList()
                )
            }

            NetworkType.WS.type -> {
                val wssetting = OutboundBean.StreamSettingsBean.WsSettingsBean()
                wssetting.host = host.orEmpty()
                sni = host
                wssetting.path = path ?: "/"
                streamSettings.wsSettings = wssetting
            }

            NetworkType.HTTP_UPGRADE.type -> {
                val httpupgradeSetting = OutboundBean.StreamSettingsBean.HttpupgradeSettingsBean()
                httpupgradeSetting.host = host.orEmpty()
                sni = host
                httpupgradeSetting.path = path ?: "/"
                streamSettings.httpupgradeSettings = httpupgradeSetting
            }

            NetworkType.XHTTP.type -> {
                val xhttpSetting = OutboundBean.StreamSettingsBean.XhttpSettingsBean()
                xhttpSetting.host = host.orEmpty()
                sni = host
                xhttpSetting.path = path ?: "/"
                xhttpSetting.mode = xhttpMode
                xhttpSetting.extra = JsonUtil.parseString(xhttpExtra)?.also(::normalizeXhttpExtra)
                streamSettings.xhttpSettings = xhttpSetting
            }

            NetworkType.H2.type, NetworkType.HTTP.type -> {
                streamSettings.network = NetworkType.H2.type
                val h2Setting = OutboundBean.StreamSettingsBean.HttpSettingsBean()
                h2Setting.host = host.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
                sni = h2Setting.host.getOrNull(0)
                h2Setting.path = path ?: "/"
                streamSettings.httpSettings = h2Setting
            }

//                    "quic" -> {
//                        val quicsetting = QuicSettingBean()
//                        quicsetting.security = quicSecurity ?: "none"
//                        quicsetting.key = key.orEmpty()
//                        quicsetting.header.type = headerType ?: "none"
//                        quicSettings = quicsetting
//                    }

            NetworkType.GRPC.type -> {
                val grpcSetting = OutboundBean.StreamSettingsBean.GrpcSettingsBean()
                grpcSetting.multiMode = mode == "multi"
                grpcSetting.serviceName = serviceName.orEmpty()
                grpcSetting.authority = authority.orEmpty()
                grpcSetting.idle_timeout = 60
                grpcSetting.health_check_timeout = 20
                sni = authority
                streamSettings.grpcSettings = grpcSetting
            }
        }
        finalMask?.let {
            val parsedFinalMask = JsonUtil.parseString(finalMask)
            if (parsedFinalMask != null) {
                streamSettings.finalmask = parsedFinalMask
            } else {
                LogUtil.w("V2rayConfigManager", "Invalid finalMask JSON, keeping previously generated finalmask")
            }
        }
        return sni
    }

    /**
     * Configures TLS or REALITY security settings for an outbound connection.
     *
     * Sets up security-related parameters like certificates, fingerprints, and SNI.
     *
     * @param streamSettings The stream settings to configure
     * @param profileItem The profile containing security configuration
     * @param sniExt An external SNI value to use if the profile doesn't specify one
     */
    fun populateTlsSettings(streamSettings: OutboundBean.StreamSettingsBean, profileItem: ProfileItem, sniExt: String?) {
        val streamSecurity = profileItem.security.orEmpty()
        // Current Xray-core removed allowInsecure and rejects the whole config when it
        // is true, so never emit it: an "insecure" profile connects with normal cert
        // verification (pinnedPeerCertSha256 / verifyPeerCertByName still apply).
        val allowInsecure = false
        val sni = if (profileItem.sni.isNullOrEmpty()) {
            when {
                sniExt.isNotNullEmpty() && Utils.isDomainName(sniExt) -> sniExt
                profileItem.server.isNotNullEmpty() && Utils.isDomainName(profileItem.server) -> profileItem.server
                else -> sniExt
            }
        } else {
            profileItem.sni
        }

        streamSettings.security = streamSecurity.nullIfBlank()
        if (streamSettings.security == null) return
        val tlsSetting = OutboundBean.StreamSettingsBean.TlsSettingsBean(
            allowInsecure = allowInsecure,
            serverName = sni.nullIfBlank(),
            fingerprint = profileItem.fingerPrint.nullIfBlank(),
            alpn = profileItem.alpn?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.takeIf { !it.isNullOrEmpty() },
            echConfigList = profileItem.echConfigList.nullIfBlank(),
            verifyPeerCertByName = profileItem.verifyPeerCertByName.nullIfBlank(),
            pinnedPeerCertSha256 = profileItem.pinnedCA256.nullIfBlank(),
            publicKey = profileItem.publicKey.nullIfBlank(),
            shortId = profileItem.shortId.nullIfBlank(),
            spiderX = profileItem.spiderX.nullIfBlank(),
            mldsa65Verify = profileItem.mldsa65Verify.nullIfBlank(),
        )
        if (streamSettings.security == AppConfig.TLS) {
            streamSettings.tlsSettings = tlsSetting
            streamSettings.realitySettings = null
        } else if (streamSettings.security == AppConfig.REALITY) {
            streamSettings.tlsSettings = null
            streamSettings.realitySettings = tlsSetting
        }

        if (profileItem.finalMask.isNullOrEmpty()) {
            updateOutboundFragment(streamSettings)
        }
    }

    /**
     * Updates the outbound with fragment settings for traffic optimization.
     *
     * Configures packet fragmentation for TLS and REALITY protocols if enabled.
     *
     * @param streamSettings The streamSettings object to be modified
     * @return true if fragment configuration was successful, false otherwise
     */
    private fun updateOutboundFragment(streamSettings: OutboundBean.StreamSettingsBean): Boolean {
        try {
            if (!MmkvManager.decodeSettingsBool(AppConfig.PREF_FRAGMENT_ENABLED, false)) {
                return true
            }
            if (streamSettings.security != AppConfig.TLS
                && streamSettings.security != AppConfig.REALITY
            ) {
                return true
            }
            if (streamSettings.sockopt?.dialerProxy.isNotNullEmpty()) {
                return true
            }

            var packets =
                MmkvManager.decodeSettingsString(AppConfig.PREF_FRAGMENT_PACKETS) ?: "tlshello"
            if (streamSettings.security == AppConfig.REALITY
                && packets == "tlshello"
            ) {
                packets = "1-3"
            }

            val fragmentMask = OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean(
                type = AppConfig.TAG_FRAGMENT,
                settings = OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean.MaskSettingsBean(
                    packets = packets,
                    length = MmkvManager.decodeSettingsString(AppConfig.PREF_FRAGMENT_LENGTH)
                        ?: "50-100",
                    delay = MmkvManager.decodeSettingsString(AppConfig.PREF_FRAGMENT_INTERVAL)
                        ?: "10-20",
                    maxSplit = MmkvManager.decodeSettingsString(AppConfig.PREF_FRAGMENT_MAXSPLIT)
                        ?: "10"
                )
            )
            val noiseMask = OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean(
                type = "noise",
                settings = OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean.MaskSettingsBean(
                    noise = listOf(
                        OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean.MaskSettingsBean.NoiseMaskBean(
                            rand = "10-20",
                            delay = "10-16",
                        )
                    )
                )
            )

            val finalMaskObj = streamSettings.finalmask?.let { existingFinalMask ->
                JsonUtil.parseString(JsonUtil.toJson(existingFinalMask))
            } ?: JsonObject()

            // finalmask.tcp / finalmask.udp are arrays; prepend mask at index 0.
            fun prependMask(scope: String, mask: OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean) {
                val current = finalMaskObj.get(scope)
                if (current != null && current.isJsonArray && current.asJsonArray.size() > 0) {
                    return
                }

                val newArray = JsonArray()
                newArray.add(JsonUtil.parseString(JsonUtil.toJson(mask)))

                if (current != null && current.isJsonArray) {
                    current.asJsonArray.forEach { newArray.add(it) }
                }
                finalMaskObj.add(scope, newArray)
            }

            prependMask("tcp", fragmentMask)
            prependMask("udp", noiseMask)
            streamSettings.finalmask = finalMaskObj
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to update outbound fragment", e)
            return false
        }
        return true
    }

    private fun getServerAddress(profileItem: ProfileItem): String {
        if (Utils.isPureIpAddress(profileItem.server.orEmpty())) {
            return profileItem.server.orEmpty()
        }

        val domain = HttpUtil.toIdnDomain(profileItem.server.orEmpty())
        if (MmkvManager.decodeSettingsString(AppConfig.PREF_OUTBOUND_DOMAIN_RESOLVE_METHOD, AppConfig.DEFAULT_OUTBOUND_DOMAIN_RESOLVE_METHOD) != "2") {
            return domain
        }
        //Resolve and replace domain
        val resolvedIps = HttpUtil.resolveHostToIP(domain, MmkvManager.decodeSettingsBool(AppConfig.PREF_PREFER_IPV6))
        if (resolvedIps.isNullOrEmpty()) {
            return domain
        }
        return resolvedIps.first()
    }

    fun updateOutboundFinalMask(streamSettings: OutboundBean.StreamSettingsBean, profileItem: ProfileItem) {
        val finalMask = profileItem.finalMask
        finalMask?.let {
            val parsedFinalMask = JsonUtil.parseString(profileItem.finalMask)
            if (parsedFinalMask != null) {
                streamSettings.finalmask = parsedFinalMask
            } else {
                LogUtil.w("V2rayConfigManager", "Invalid finalMask JSON, keeping previously generated finalmask")
            }
        }
    }
}