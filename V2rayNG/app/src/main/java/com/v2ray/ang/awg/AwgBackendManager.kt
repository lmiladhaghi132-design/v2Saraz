package com.v2ray.ang.awg

import android.content.Context
import com.v2ray.ang.dto.entities.AwgTunnelProfile
import com.v2ray.ang.fmt.AwgConfFmt
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.amnezia.awg.backend.Backend
import org.amnezia.awg.backend.BackendException
import org.amnezia.awg.backend.GoBackend
import org.amnezia.awg.backend.Statistics
import org.amnezia.awg.backend.Tunnel
import org.amnezia.awg.config.Config

/**
 * Thin, app-wide singleton around the AmneziaWG userspace backend
 * (`org.amnezia.awg.backend.GoBackend`, published as the
 * `com.zaneschepke:amneziawg-android` tunnel library on Maven Central).
 *
 * This runs a real OS-level VPN interface, entirely independent of the
 * Xray-core VpnService (`CoreVpnService`) already used for the app's
 * proxy profiles — the two never run at the same time by design (Android
 * only allows one active VpnService per app), which [AwgTunnelManager]
 * enforces by stopping the Xray core before bringing a tunnel up and vice
 * versa.
 *
 * Config objects are built by round-tripping through the wg-quick text
 * format ([AwgConfFmt.toConf] → [Config.parse]) rather than by calling the
 * library's builder API field-by-field. `Config.parse` is the most stable
 * entry point across library versions/forks and is guaranteed to accept
 * every key the bundled AmneziaWG parser understands (Jc/Jmin/Jmax/S1-S4/
 * H1-H4/HeaderProtectionKey included), so this keeps us from hard-coding
 * builder method names that can change between releases.
 */
/** Live counters of one running tunnel, flattened from the backend [Statistics]. */
data class AwgLiveStats(val rxBytes: Long, val txBytes: Long, val latestHandshakeEpochMillis: Long)

object AwgBackendManager {

    private const val TAG = "AwgBackend"

    private var backend: Backend? = null
    private val handles = mutableMapOf<String, AwgTunnelHandle>()

    @Synchronized
    private fun backendFor(context: Context): Backend {
        return backend ?: GoBackend(context.applicationContext).also { backend = it }
    }

    @Synchronized
    private fun handleFor(profile: AwgTunnelProfile): AwgTunnelHandle {
        val existing = handles[profile.guid]
        if (existing != null) {
            existing.rename(profile.name)
            return existing
        }
        val created = AwgTunnelHandle(profile.guid, profile.name)
        handles[profile.guid] = created
        return created
    }

    fun stateFlow(profile: AwgTunnelProfile) = handleFor(profile).state

    /** Brings the given tunnel up. Returns null on success, or an error message. */
    suspend fun start(context: Context, profile: AwgTunnelProfile): String? =
        withContext(Dispatchers.IO) {
            AwgConfFmt.validate(profile)?.let { return@withContext it }
            try {
                val config: Config = AwgConfFmt.toConf(profile).byteInputStream().use {
                    Config.parse(it)
                }
                val handle = handleFor(profile)
                backendFor(context).setState(handle, Tunnel.State.UP, config)
                null
            } catch (e: BackendException) {
                LogUtil.e(TAG, "Failed to start tunnel ${profile.name}", e)
                e.message ?: "Failed to start tunnel"
            } catch (e: Exception) {
                LogUtil.e(TAG, "Failed to start tunnel ${profile.name}", e)
                e.message ?: "Failed to start tunnel"
            }
        }

    suspend fun stop(context: Context, profile: AwgTunnelProfile): String? =
        withContext(Dispatchers.IO) {
            try {
                val handle = handleFor(profile)
                backendFor(context).setState(handle, Tunnel.State.DOWN, null)
                null
            } catch (e: Exception) {
                LogUtil.e(TAG, "Failed to stop tunnel ${profile.name}", e)
                e.message ?: "Failed to stop tunnel"
            }
        }

    suspend fun stopAll(context: Context) = withContext(Dispatchers.IO) {
        handles.values.toList().forEach { handle ->
            if (handle.state.value == Tunnel.State.UP) {
                try {
                    backendFor(context).setState(handle, Tunnel.State.DOWN, null)
                } catch (e: Exception) {
                    LogUtil.e(TAG, "Failed to stop tunnel ${handle.tunnelName}", e)
                }
            }
        }
    }

    fun isAnyTunnelUp(): Boolean = handles.values.any { it.state.value == Tunnel.State.UP }

    suspend fun statistics(context: Context, profile: AwgTunnelProfile): Statistics? =
        withContext(Dispatchers.IO) {
            try {
                backendFor(context).getStatistics(handleFor(profile))
            } catch (e: Exception) {
                LogUtil.e(TAG, "Failed to read stats for ${profile.name}", e)
                null
            }
        }

    /** Flattened live stats (traffic + last handshake) for the UI; null when unavailable. */
    suspend fun liveStats(context: Context, profile: AwgTunnelProfile): AwgLiveStats? {
        val stats = statistics(context, profile) ?: return null
        val handshake = stats.peers().firstOrNull()
            ?.let { stats.peer(it)?.latestHandshakeEpochMillis() } ?: 0L
        return AwgLiveStats(stats.totalRx(), stats.totalTx(), handshake)
    }

    fun isUp(profile: AwgTunnelProfile): Boolean =
        handles[profile.guid]?.state?.value == Tunnel.State.UP
}
