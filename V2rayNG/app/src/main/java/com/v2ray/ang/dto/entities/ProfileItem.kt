package com.v2ray.ang.dto.entities

import com.v2ray.ang.AppConfig
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.Utils

data class ProfileItem(
    val configVersion: Int = 4,
    val configType: EConfigType,
    var subscriptionId: String = "",
    var addedTime: Long = System.currentTimeMillis(),

    var remarks: String = "",
    var description: String? = null,
    var server: String? = null,
    var serverPort: String? = null,

    var password: String? = null,
    var method: String? = null,
    var flow: String? = null,
    var username: String? = null,

    var network: String? = null,
    var headerType: String? = null,
    var host: String? = null,
    var path: String? = null,
    var seed: String? = null,
    var kcpMtu: Int? = null,
    var kcpTti: Int? = null,

    var quicSecurity: String? = null,
    var quicKey: String? = null,
    var mode: String? = null,
    var serviceName: String? = null,
    var authority: String? = null,
    var xhttpMode: String? = null,
    var xhttpExtra: String? = null,
    var finalMask: String? = null,

    var security: String? = null,
    var sni: String? = null,
    var alpn: String? = null,
    var fingerPrint: String? = null,
    var insecure: Boolean? = null,
    var echConfigList: String? = null,
    var verifyPeerCertByName: String? = null,
    var pinnedCA256: String? = null,

    var publicKey: String? = null,
    var shortId: String? = null,
    var spiderX: String? = null,
    var mldsa65Verify: String? = null,

    var secretKey: String? = null,
    var preSharedKey: String? = null,
    var localAddress: String? = null,
    var reserved: String? = null,
    var mtu: Int? = null,

    @Deprecated("Use pinnedCA256")
    var pinSHA256: String? = null,

    var policyGroupType: String? = null,
    var policyGroupSubscriptionId: String? = null,
    var policyGroupFilter: String? = null,
    var policyGroupTestOutbounds: Boolean? = null,
    var policyGroupFallbackTag: String? = null,
    /** Comma-separated server GUIDs. For ordinary policy groups, when null/blank the
     *  membership is every server under [policyGroupSubscriptionId] matching
     *  [policyGroupFilter]. For an Auto group (see [autoManaged]) this is the ordered
     *  live member set: the FIRST entry is the node new connections start on and the
     *  Auto runtime keeps the list best-first. */
    var policyGroupMemberGuids: String? = null,
    /** True for the group owned by the Auto system (core.auto). Groups saved by the
     *  previous SMART implementation (remarks "SMART" + subscription) are adopted too. */
    var autoManaged: Boolean? = null,
    var proxyChainProfiles: String? = null,

    var browserDialerMode: String? = null,

    // Per-profile Mux (VLESS/VMess only). Null muxEnabled = profile saved before
    // per-profile Mux existed; config generation then falls back to the legacy
    // global Mux preferences so existing users do not silently lose Mux.
    var muxEnabled: Boolean? = null,
    var muxMaxInnerConns: Int? = null,
    var muxXudpMaxInnerConns: Int? = null,
    var muxXudpProxyUDP443: String? = null,
    var muxMaxReuseTimes: Int? = null,
    var muxXudpMaxReuseTimes: Int? = null,
) {

    companion object {
        fun create(configType: EConfigType): ProfileItem =
            ProfileItem(configType = configType)
    }

    fun getServerAddressAndPort(): String {
        if (server.isNullOrEmpty() && configType == EConfigType.CUSTOM) {
            return "${AppConfig.LOOPBACK}:${AppConfig.PORT_SOCKS}"
        }
        return "${Utils.getIpv6Address(server)}:$serverPort"
    }

    /**
     * Dedicated identity for "remove duplicate configurations".
     *
     * Ignores metadata that does not affect connection:
     * - configVersion
     * - subscriptionId
     * - addedTime
     * - remarks
     * - description
     *
     * All other fields, including configType, are included in the comparison.
     *
     * Returns a copy; the caller must not modify it further.
     */
    fun duplicateIdentity(): ProfileItem =
        copy(
            configVersion = 0,
            subscriptionId = "",
            addedTime = 0L,
            remarks = "",
            description = null
        )
}
