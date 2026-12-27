package com.v2ray.ang.dto.entities

import java.util.UUID

/**
 * A standalone WireGuard / AmneziaWG tunnel profile.
 *
 * Unlike [ProfileItem] (which describes an Xray-core outbound member), a
 * tunnel described here is brought up as a real OS-level VPN interface via
 * the AmneziaWG userspace backend (org.amnezia.awg.backend.GoBackend),
 * completely independent of the Xray/V2Ray core and its own VpnService.
 *
 * Setting any of the obfuscation fields ([junkPacketCount] and friends)
 * makes this an AmneziaWG tunnel; leaving them all null/zero produces a
 * config that is byte-for-byte plain WireGuard, so the same model and the
 * same backend serve both protocols.
 */
data class AwgTunnelProfile(
    val guid: String = UUID.randomUUID().toString(),
    var name: String = "",
    var addedTime: Long = System.currentTimeMillis(),

    // ── [Interface] ──────────────────────────────────────────────
    var privateKey: String = "",
    /** Comma-separated CIDR addresses, e.g. "10.0.0.2/32,fd00::2/128" */
    var address: String = "",
    var dns: String = "",
    var mtu: Int? = null,
    var listenPort: Int? = null,

    // ── [Peer] (single peer is the common case; kept flat for simplicity) ──
    var peerPublicKey: String = "",
    var preSharedKey: String? = null,
    var endpoint: String = "",
    var endpointPort: Int = 51820,
    /** Comma-separated CIDR list, e.g. "0.0.0.0/0,::/0" */
    var allowedIPs: String = "0.0.0.0/0,::/0",
    var persistentKeepalive: Int = 25,

    // ── AmneziaWG obfuscation parameters (null/0 ⇒ plain WireGuard) ──
    var junkPacketCount: Int? = null,           // Jc
    var junkPacketMinSize: Int? = null,         // Jmin
    var junkPacketMaxSize: Int? = null,         // Jmax
    var initPacketJunkSize: Int? = null,        // S1
    var responsePacketJunkSize: Int? = null,    // S2
    var cookieReplyPacketJunkSize: Int? = null, // S3  (AWG 2.0+)
    var transportPacketJunkSize: Int? = null,   // S4  (AWG 2.0+)
    // H1-H4 are stored as raw strings (not Long) because AWG 2.0 allows
    // either a single integer ("1234") or a "min-max" range ("120-999").
    // Parsing them as Long silently discarded every range-style config.
    var initPacketMagicHeader: String? = null,    // H1
    var responsePacketMagicHeader: String? = null,// H2
    var underloadPacketMagicHeader: String? = null,// H3
    var transportPacketMagicHeader: String? = null,// H4
    var headerProtectionKey: String? = null,    // AWG 3.1 header protection

    // ── AWG 2.0 "special junk" / CPS packet-content fields (I1-I5) ──
    // Free-form strings holding the literal value from the .conf, e.g.
    // "<b 0x4c...>" or "<r 34>" — the backend's own parser interprets them.
    var specialJunk1: String? = null, // I1
    var specialJunk2: String? = null, // I2
    var specialJunk3: String? = null, // I3
    var specialJunk4: String? = null, // I4
    var specialJunk5: String? = null, // I5

    // ── AWG 2.0 timing / padding tunables (single int or "min-max" range) ──
    var contentPaddingAddition: String? = null, // ContentPaddingAddition
    var rekeyAfterTime: String? = null,         // RekeyAfterTime
    var rekeyTimeout: String? = null,           // RekeyTimeout
    var rejectAfterTime: String? = null,        // RejectAfterTime
    var keepaliveTimeout: String? = null,       // KeepaliveTimeout
    var maxHandshakeAttempts: String? = null,   // MaxHandshakeAttempts
    var randomTrailers: Boolean? = null,        // RandomTrailers (on/off)
    var disableCookies: Boolean? = null,        // DisableCookies (on/off)

    // ── Local app state (not part of the exported config) ──
    var lastConnectedTime: Long? = null,
    /** Last endpoint/through-tunnel ping result in ms; -1 = failed, null = never tested. */
    var lastPingMillis: Long? = null,
    var lastPingTime: Long? = null,
) {
    /** True when any Amnezia-specific field is populated. */
    fun isAmneziaWg(): Boolean =
        listOfNotNull(
            junkPacketCount, junkPacketMinSize, junkPacketMaxSize,
            initPacketJunkSize, responsePacketJunkSize,
            cookieReplyPacketJunkSize, transportPacketJunkSize,
        ).isNotEmpty() ||
            listOfNotNull(
                initPacketMagicHeader, responsePacketMagicHeader,
                underloadPacketMagicHeader, transportPacketMagicHeader,
                headerProtectionKey,
                specialJunk1, specialJunk2, specialJunk3, specialJunk4, specialJunk5,
                contentPaddingAddition, rekeyAfterTime, rekeyTimeout,
                rejectAfterTime, keepaliveTimeout, maxHandshakeAttempts,
            ).any { !it.isNullOrBlank() } ||
            randomTrailers != null || disableCookies != null

    /** Protocol only, matching the Xray server rows (no endpoint address under the name). */
    fun displaySubtitle(): String =
        if (isAmneziaWg()) "AmneziaWG" else "WireGuard"
}
