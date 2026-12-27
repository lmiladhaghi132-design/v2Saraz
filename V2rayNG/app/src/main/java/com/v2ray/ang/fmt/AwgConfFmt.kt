package com.v2ray.ang.fmt

import com.v2ray.ang.dto.entities.AwgTunnelProfile
import com.v2ray.ang.extension.nullIfBlank

/**
 * Converts between [AwgTunnelProfile] and the standard wg-quick `.conf`
 * text format, extended with the AmneziaWG obfuscation keys (Jc, Jmin,
 * Jmax, S1-S4, H1-H4, HeaderProtectionKey). This is the same text format
 * amnezia-client, the official AmneziaWG app, and `awg-quick` all read and
 * write, so tunnels exported here import cleanly into those clients too.
 */
object AwgConfFmt {

    /** Builds the `.conf` text for a tunnel, ready to export/share/QR-encode. */
    fun toConf(p: AwgTunnelProfile): String {
        val sb = StringBuilder()
        sb.appendLine("[Interface]")
        sb.appendLine("PrivateKey = ${p.privateKey}")
        if (p.address.isNotBlank()) sb.appendLine("Address = ${p.address}")
        if (p.dns.isNotBlank()) sb.appendLine("DNS = ${p.dns}")
        p.mtu?.let { sb.appendLine("MTU = $it") }
        p.listenPort?.let { sb.appendLine("ListenPort = $it") }

        p.junkPacketCount?.let { sb.appendLine("Jc = $it") }
        p.junkPacketMinSize?.let { sb.appendLine("Jmin = $it") }
        p.junkPacketMaxSize?.let { sb.appendLine("Jmax = $it") }
        p.initPacketJunkSize?.let { sb.appendLine("S1 = $it") }
        p.responsePacketJunkSize?.let { sb.appendLine("S2 = $it") }
        p.cookieReplyPacketJunkSize?.let { sb.appendLine("S3 = $it") }
        p.transportPacketJunkSize?.let { sb.appendLine("S4 = $it") }
        p.initPacketMagicHeader?.nullIfBlank()?.let { sb.appendLine("H1 = $it") }
        p.responsePacketMagicHeader?.nullIfBlank()?.let { sb.appendLine("H2 = $it") }
        p.underloadPacketMagicHeader?.nullIfBlank()?.let { sb.appendLine("H3 = $it") }
        p.transportPacketMagicHeader?.nullIfBlank()?.let { sb.appendLine("H4 = $it") }
        p.specialJunk1?.nullIfBlank()?.let { sb.appendLine("I1 = $it") }
        p.specialJunk2?.nullIfBlank()?.let { sb.appendLine("I2 = $it") }
        p.specialJunk3?.nullIfBlank()?.let { sb.appendLine("I3 = $it") }
        p.specialJunk4?.nullIfBlank()?.let { sb.appendLine("I4 = $it") }
        p.specialJunk5?.nullIfBlank()?.let { sb.appendLine("I5 = $it") }
        p.headerProtectionKey?.nullIfBlank()?.let { sb.appendLine("HeaderProtectionKey = $it") }
        p.contentPaddingAddition?.nullIfBlank()?.let { sb.appendLine("ContentPaddingAddition = $it") }
        p.rekeyAfterTime?.nullIfBlank()?.let { sb.appendLine("RekeyAfterTime = $it") }
        p.rekeyTimeout?.nullIfBlank()?.let { sb.appendLine("RekeyTimeout = $it") }
        p.rejectAfterTime?.nullIfBlank()?.let { sb.appendLine("RejectAfterTime = $it") }
        p.keepaliveTimeout?.nullIfBlank()?.let { sb.appendLine("KeepaliveTimeout = $it") }
        p.maxHandshakeAttempts?.nullIfBlank()?.let { sb.appendLine("MaxHandshakeAttempts = $it") }
        p.randomTrailers?.let { sb.appendLine("RandomTrailers = ${if (it) "on" else "off"}") }
        p.disableCookies?.let { sb.appendLine("DisableCookies = ${if (it) "on" else "off"}") }

        sb.appendLine()
        sb.appendLine("[Peer]")
        sb.appendLine("PublicKey = ${p.peerPublicKey}")
        p.preSharedKey?.nullIfBlank()?.let { sb.appendLine("PresharedKey = $it") }
        sb.appendLine("Endpoint = ${p.endpoint}:${p.endpointPort}")
        sb.appendLine("AllowedIPs = ${p.allowedIPs}")
        if (p.persistentKeepalive > 0) sb.appendLine("PersistentKeepalive = ${p.persistentKeepalive}")
        return sb.toString()
    }

    /**
     * Parses wg-quick / AmneziaWG `.conf` text into a tunnel profile.
     * Returns null if the mandatory [Interface]/[Peer] fields are missing.
     */
    fun fromConf(text: String, name: String = ""): AwgTunnelProfile? {
        val iface = mutableMapOf<String, String>()
        val peer = mutableMapOf<String, String>()
        var section: String? = null

        text.lines().forEach { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            when {
                line.equals("[Interface]", ignoreCase = true) -> section = "iface"
                line.equals("[Peer]", ignoreCase = true) -> section = "peer"
                else -> {
                    val idx = line.indexOf('=')
                    if (idx <= 0) return@forEach
                    val key = line.substring(0, idx).trim().lowercase()
                    val value = line.substring(idx + 1).trim()
                    when (section) {
                        "iface" -> iface[key] = value
                        "peer" -> peer[key] = value
                        else -> {}
                    }
                }
            }
        }

        val privateKey = iface["privatekey"] ?: return null
        val publicKey = peer["publickey"] ?: return null
        val endpointRaw = peer["endpoint"] ?: ""
        val (host, port) = splitEndpoint(endpointRaw)

        return AwgTunnelProfile(
            // No explicit name (clipboard/QR import): the endpoint host is the
            // most recognisable label; fall back to protocol + date. File
            // imports pass the file name in, so they never land here.
            name = name.ifBlank {
                host.removeSurrounding("[", "]").ifBlank {
                    val protocol = if (iface.keys.any { it in AWG_KEYS }) "AmneziaWG" else "WireGuard"
                    "$protocol ${java.time.LocalDate.now()}"
                }
            },
            privateKey = privateKey,
            address = iface["address"].orEmpty(),
            dns = iface["dns"].orEmpty(),
            mtu = iface["mtu"]?.toIntOrNull(),
            listenPort = iface["listenport"]?.toIntOrNull(),
            peerPublicKey = publicKey,
            preSharedKey = peer["presharedkey"]?.nullIfBlank(),
            endpoint = host,
            endpointPort = port,
            allowedIPs = peer["allowedips"] ?: "0.0.0.0/0,::/0",
            persistentKeepalive = peer["persistentkeepalive"]?.toIntOrNull() ?: 0,
            junkPacketCount = iface["jc"]?.toIntOrNull(),
            junkPacketMinSize = iface["jmin"]?.toIntOrNull(),
            junkPacketMaxSize = iface["jmax"]?.toIntOrNull(),
            initPacketJunkSize = iface["s1"]?.toIntOrNull(),
            responsePacketJunkSize = iface["s2"]?.toIntOrNull(),
            cookieReplyPacketJunkSize = iface["s3"]?.toIntOrNull(),
            transportPacketJunkSize = iface["s4"]?.toIntOrNull(),
            // Kept as raw strings: AWG 2.0 servers commonly emit ranges like
            // "337018993-373784123" here, which is not a valid Long and was
            // previously dropped on the floor by toLongOrNull().
            initPacketMagicHeader = iface["h1"]?.nullIfBlank(),
            responsePacketMagicHeader = iface["h2"]?.nullIfBlank(),
            underloadPacketMagicHeader = iface["h3"]?.nullIfBlank(),
            transportPacketMagicHeader = iface["h4"]?.nullIfBlank(),
            specialJunk1 = iface["i1"]?.nullIfBlank(),
            specialJunk2 = iface["i2"]?.nullIfBlank(),
            specialJunk3 = iface["i3"]?.nullIfBlank(),
            specialJunk4 = iface["i4"]?.nullIfBlank(),
            specialJunk5 = iface["i5"]?.nullIfBlank(),
            headerProtectionKey = iface["headerprotectionkey"]?.nullIfBlank(),
            contentPaddingAddition = iface["contentpaddingaddition"]?.nullIfBlank(),
            rekeyAfterTime = iface["rekeyaftertime"]?.nullIfBlank(),
            rekeyTimeout = iface["rekeytimeout"]?.nullIfBlank(),
            rejectAfterTime = iface["rejectaftertime"]?.nullIfBlank(),
            keepaliveTimeout = iface["keepalivetimeout"]?.nullIfBlank(),
            maxHandshakeAttempts = iface["maxhandshakeattempts"]?.nullIfBlank(),
            randomTrailers = iface["randomtrailers"]?.trim()?.lowercase()?.let { it == "on" || it == "true" || it == "1" },
            disableCookies = iface["disablecookies"]?.trim()?.lowercase()?.let { it == "on" || it == "true" || it == "1" },
        )
    }

    /**
     * Client-side WireGuard obfuscation, the same trick AmneziaVPN offers
     * when importing a plain WireGuard .conf: junk packets (Jc/Jmin/Jmax)
     * are sent before the handshake so DPI cannot fingerprint the fixed
     * WireGuard handshake size. A plain WireGuard server simply drops the
     * junk, so this works without any server change.
     *
     * S1/S2 and H1-H4 are deliberately NOT set here: those change the
     * handshake itself and must match the server exactly, so adding them
     * to a plain WireGuard profile would break the connection. Profiles
     * that already carry AmneziaWG parameters are returned untouched.
     */
    fun applyWireGuardObfuscation(p: AwgTunnelProfile): AwgTunnelProfile {
        if (p.isAmneziaWg()) return p
        return p.copy(
            junkPacketCount = DEFAULT_JUNK_PACKET_COUNT,
            junkPacketMinSize = DEFAULT_JUNK_PACKET_MIN_SIZE,
            junkPacketMaxSize = DEFAULT_JUNK_PACKET_MAX_SIZE,
        )
    }

    private val AWG_KEYS = setOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4")

    const val DEFAULT_JUNK_PACKET_COUNT = 4
    const val DEFAULT_JUNK_PACKET_MIN_SIZE = 40
    const val DEFAULT_JUNK_PACKET_MAX_SIZE = 70

    private fun splitEndpoint(endpoint: String): Pair<String, Int> {
        if (endpoint.isBlank()) return "" to 51820
        val lastColon = endpoint.lastIndexOf(':')
        if (lastColon <= 0) return endpoint to 51820
        val host = endpoint.substring(0, lastColon)
        val port = endpoint.substring(lastColon + 1).toIntOrNull() ?: 51820
        return host to port
    }

    /**
     * Basic structural validation shared by the editor UI and the manager
     * before a tunnel is persisted or brought up.
     */
    fun validate(p: AwgTunnelProfile): String? {
        if (p.privateKey.isBlank()) return "PrivateKey is required"
        if (p.peerPublicKey.isBlank()) return "Peer PublicKey is required"
        if (p.endpoint.isBlank()) return "Endpoint host is required"
        if (p.address.isBlank()) return "Interface Address is required"
        val jmin = p.junkPacketMinSize
        val jmax = p.junkPacketMaxSize
        if (jmin != null && jmax != null && jmin > jmax) {
            return "Jmin must be <= Jmax"
        }
        if (p.junkPacketCount != null && p.junkPacketCount !in 0..128) {
            return "Jc must be between 0 and 128"
        }
        if (jmin != null && jmin !in 0..1280) return "Jmin must be between 0 and 1280"
        if (jmax != null && jmax !in 0..1280) return "Jmax must be between 0 and 1280"
        return null
    }
}
