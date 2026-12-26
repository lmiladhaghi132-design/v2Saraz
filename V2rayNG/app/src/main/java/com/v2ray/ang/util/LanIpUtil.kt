package com.v2ray.ang.util

import java.net.Inet4Address
import java.net.NetworkInterface

/** One IPv4 address of this device on a local network (Wi-Fi, hotspot, USB tethering, Ethernet). */
data class LanAddress(val iface: String, val ip: String)

object LanIpUtil {

    // Interfaces that are never a LAN a client could reach us on (mobile data, tunnels, loopback).
    private val ignoredPrefixes = listOf("lo", "tun", "tap", "ppp", "dummy", "rmnet", "ccmni", "v4-", "clat", "ipsec", "wg", "awg")

    /**
     * Returns the device's private IPv4 addresses, hotspot/Wi-Fi/Ethernet first.
     * Never throws: returns an empty list when nothing is found.
     */
    fun getLanAddresses(): List<LanAddress> {
        return try {
            val result = mutableListOf<LanAddress>()
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (ni in ifaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name ?: continue
                if (ignoredPrefixes.any { name.startsWith(it, ignoreCase = true) }) continue
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress && addr.isSiteLocalAddress) {
                        result.add(LanAddress(name, addr.hostAddress ?: continue))
                    }
                }
            }
            result.sortedBy { if (it.iface.startsWith("wlan") || it.iface.startsWith("ap") || it.iface.startsWith("swlan")) 0 else 1 }
        } catch (e: Exception) {
            LogUtil.e(AppConfig_TAG, "getLanAddresses failed", e)
            emptyList()
        }
    }

    private const val AppConfig_TAG = "LanIpUtil"
}
