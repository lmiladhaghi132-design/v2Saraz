package com.v2ray.ang.handler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.awg.AwgBackendManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.AwgTunnelProfile
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import org.amnezia.awg.backend.Tunnel

/**
 * Storage and lifecycle coordination for standalone WireGuard/AmneziaWG
 * tunnels. Deliberately kept in its own MMKV instance
 * (`AWG_TUNNELS`) so it can never collide with keys used by the existing
 * Xray-profile storage in [MmkvManager].
 */
object AwgTunnelManager {

    private const val ID_AWG = "AWG_TUNNELS"
    private const val KEY_ORDER = "AWG_TUNNEL_ORDER"

    private val storage by lazy { MMKV.mmkvWithID(ID_AWG, MMKV.MULTI_PROCESS_MODE) }

    private val _tunnels = MutableStateFlow<List<AwgTunnelProfile>>(emptyList())
    val tunnels: StateFlow<List<AwgTunnelProfile>> = _tunnels

    /** Guid of the tunnel currently up, for the connected hero card. */
    private val _activeGuid = MutableStateFlow<String?>(null)
    val activeGuid: StateFlow<String?> = _activeGuid

    /** Per-tunnel ping state (guid -> result); millis -1 = failed. */
    data class AwgPing(val millis: Long = -1L, val testing: Boolean = false)

    private val _pingResults = MutableStateFlow<Map<String, AwgPing>>(emptyMap())
    val pingResults: StateFlow<Map<String, AwgPing>> = _pingResults

    /** Re-derive the active tunnel from backend state (e.g. after process restart). */
    fun refreshActive() {
        _activeGuid.value = list().firstOrNull { AwgBackendManager.isUp(it) }?.guid
    }

    private var loaded = false

    private val tunnelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var notificationReceiverRegistered = false

    /**
     * Handles the Stop/Restart actions on the AWG notification
     * ([AwgNotificationManager]). Registered lazily (once) the first time a
     * tunnel is connected, since that's the earliest point the notification
     * — and therefore its actions — can be shown.
     */
    private val notificationActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(receivedContext: Context?, intent: Intent?) {
            val appContext = receivedContext?.applicationContext ?: return
            val guid = intent?.getStringExtra("guid") ?: return
            when (intent.getIntExtra("key", 0)) {
                AppConfig.MSG_AWG_STOP -> tunnelScope.launch {
                    disconnect(appContext, guid)
                }

                AppConfig.MSG_AWG_RESTART -> tunnelScope.launch {
                    disconnect(appContext, guid)
                    connect(appContext, guid)
                }
            }
        }
    }

    @Synchronized
    private fun ensureNotificationReceiverRegistered(context: Context) {
        if (notificationReceiverRegistered) return
        try {
            ContextCompat.registerReceiver(
                context.applicationContext,
                notificationActionReceiver,
                IntentFilter(AppConfig.BROADCAST_ACTION_AWG_SERVICE),
                Utils.receiverFlags()
            )
            notificationReceiverRegistered = true
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to register AWG notification receiver", e)
        }
    }

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        val order = storage.decodeStringSet(KEY_ORDER)?.toList().orEmpty()
        val list = order.mapNotNull { guid ->
            storage.decodeString(guid)?.let { JsonUtil.fromJsonSafe(it, AwgTunnelProfile::class.java) }
        }
        _tunnels.value = list
        loaded = true
    }

    fun list(): List<AwgTunnelProfile> {
        ensureLoaded()
        return _tunnels.value
    }

    fun get(guid: String): AwgTunnelProfile? = list().firstOrNull { it.guid == guid }

    @Synchronized
    fun save(profile: AwgTunnelProfile) {
        ensureLoaded()
        storage.encode(profile.guid, JsonUtil.toJson(profile))
        val current = _tunnels.value.toMutableList()
        val idx = current.indexOfFirst { it.guid == profile.guid }
        if (idx >= 0) current[idx] = profile else current.add(profile)
        _tunnels.value = current
        persistOrder(current)
    }

    @Synchronized
    fun delete(guid: String) {
        ensureLoaded()
        storage.remove(guid)
        val current = _tunnels.value.filterNot { it.guid == guid }
        _tunnels.value = current
        persistOrder(current)
    }

    private fun persistOrder(list: List<AwgTunnelProfile>) {
        storage.encode(KEY_ORDER, list.map { it.guid }.toSet())
    }

    fun stateFlow(profile: AwgTunnelProfile) = AwgBackendManager.stateFlow(profile)

    /**
     * Brings a tunnel up. Only one AmneziaWG/WireGuard tunnel — and, per
     * Android's VpnService contract, only one VPN interface app-wide — can
     * be active at a time, so this stops any other running AWG tunnel and
     * asks the Xray VpnService to stop first for a clean UI state (the
     * platform would tear down whichever VPN interface loses regardless).
     */
    suspend fun connect(context: Context, guid: String): String? {
        ensureNotificationReceiverRegistered(context)
        val profile = get(guid) ?: return "Tunnel not found"
        var stoppedOtherTunnel = false
        list().filter { it.guid != guid }.forEach { other ->
            if (AwgBackendManager.stateFlow(other).value == Tunnel.State.UP) {
                AwgBackendManager.stop(context, other)
                stoppedOtherTunnel = true
            }
        }
        if (stoppedOtherTunnel) AwgNotificationManager.cancel(context)
        LauncherManager.stopService(context)
        val error = AwgBackendManager.start(context, profile)
        if (error == null) {
            _activeGuid.value = guid
            val connectedProfile = profile.copy(lastConnectedTime = System.currentTimeMillis())
            save(connectedProfile)
            AwgNotificationManager.show(context, connectedProfile)
        }
        return error
    }

    suspend fun disconnect(context: Context, guid: String): String? {
        val profile = get(guid) ?: return "Tunnel not found"
        val error = AwgBackendManager.stop(context, profile)
        if (error == null && _activeGuid.value == guid) _activeGuid.value = null
        if (error == null && !AwgBackendManager.isAnyTunnelUp()) {
            AwgNotificationManager.cancel(context)
        }
        return error
    }

    /**
     * Ping one tunnel, honestly labelled by what is actually measured:
     * - tunnel UP: a real through-tunnel TCP connect to its DNS server
     *   (port 53), i.e. latency inside the tunnel;
     * - tunnel DOWN: endpoint reachability (ICMP echo with the platform
     *   fallback). A WireGuard server never answers unauthenticated UDP,
     *   so a true handshake ping without bringing the VPN up is impossible;
     *   this measures whether the endpoint host answers at all.
     * Result is kept in [pingResults] and persisted on the profile.
     */
    suspend fun testPing(context: Context, guid: String): Long {
        val profile = get(guid) ?: return -1L
        _pingResults.value = _pingResults.value + (guid to AwgPing(testing = true))
        val millis = withContext(Dispatchers.IO) {
            runCatching {
                if (AwgBackendManager.isUp(profile)) {
                    val dnsHost = profile.dns.split(',').firstOrNull()?.trim()
                        ?.takeIf { it.isNotEmpty() } ?: "1.1.1.1"
                    val start = System.nanoTime()
                    Socket().use { it.connect(InetSocketAddress(dnsHost, 53), 3000) }
                    (System.nanoTime() - start) / 1_000_000
                } else {
                    val address = InetAddress.getByName(profile.endpoint)
                    val start = System.nanoTime()
                    val reachable = address.isReachable(2500)
                    if (reachable) (System.nanoTime() - start) / 1_000_000 else -1L
                }
            }.getOrDefault(-1L)
        }
        _pingResults.value = _pingResults.value + (guid to AwgPing(millis = millis))
        get(guid)?.let { save(it.copy(lastPingMillis = millis, lastPingTime = System.currentTimeMillis())) }
        return millis
    }

    /** Ping every given tunnel in parallel (small packets, no tunnel is brought up). */
    fun testAllPing(context: Context, guids: List<String>) {
        tunnelScope.launch {
            coroutineScope {
                guids.map { guid -> async { testPing(context, guid) } }.awaitAll()
            }
        }
    }

    suspend fun liveStats(context: Context, guid: String) =
        get(guid)?.let { AwgBackendManager.liveStats(context, it) }
}
