package com.v2ray.ang.fmt

import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.JsonUtil

object CustomFmt : FmtBase() {
    /**
     * Parses a JSON string into a ProfileItem object.
     *
     * @param str the JSON string to parse
     * @return the parsed ProfileItem object, or null when the config contains a
     *         Hysteria / Hysteria2 outbound (this protocol is no longer supported)
     */
    fun parse(str: String): ProfileItem? {
        val fullConfig = JsonUtil.fromJson(str, V2rayConfig::class.java)
        if (containsHysteria(fullConfig)) return null

        val config = ProfileItem.create(EConfigType.CUSTOM)
        val outbound = fullConfig?.getProxyOutbound()

        config.remarks = fullConfig?.remarks ?: System.currentTimeMillis().toString()
        config.server = outbound?.getServerAddress()
        config.serverPort = outbound?.getServerPort()?.toString()

        return config
    }

    /** True when any outbound uses the hysteria / hysteria2 protocol or the hysteria transport. */
    private fun containsHysteria(config: V2rayConfig?): Boolean {
        val outbounds = config?.outbounds ?: return false
        return outbounds.any { outbound ->
            val protocol = outbound.protocol
            val network = outbound.streamSettings?.network
            protocol.equals("hysteria", ignoreCase = true) ||
                protocol.equals("hysteria2", ignoreCase = true) ||
                network.equals("hysteria", ignoreCase = true)
        }
    }
}
