package com.v2ray.ang.awg

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.amnezia.awg.backend.Tunnel

/**
 * One instance per stored [com.v2ray.ang.dto.entities.AwgTunnelProfile],
 * kept alive for as long as the process is, so the backend always has a
 * stable [Tunnel] object to report state changes against — GoBackend keys
 * its internal bookkeeping off tunnel identity, not just the name string.
 */
class AwgTunnelHandle(val guid: String, name: String) : Tunnel {

    private val _state = MutableStateFlow(Tunnel.State.DOWN)
    val state: StateFlow<Tunnel.State> = _state

    var tunnelName: String = name
        private set

    fun rename(newName: String) {
        tunnelName = newName
    }

    override fun getName(): String = tunnelName

    override fun onStateChange(newState: Tunnel.State) {
        _state.value = newState
    }

    // Neither is currently exposed in the tunnel's edit UI; default to the
    // library's own conservative defaults (don't prefer IPv4, don't assume metered).
    override fun isIpv4ResolutionPreferred(): Boolean = false

    override fun isMetered(): Boolean = false
}
