package com.v2ray.ang.core.auto

data class StateChange(
    val guid: String,
    val from: NodeState,
    val to: NodeState,
    val atMs: Long,
    val reason: String,
)

/** Lifecycle + circuit breaker for one node. */
class NodeStateMachine(val guid: String, private val cfg: StateConfig = StateConfig()) {
    var state: NodeState = NodeState.UNKNOWN
        private set
    var since: Long = 0L
        private set
    var healthySince: Long = 0L
        private set
    var cooldownUntil: Long = 0L
        private set
    var backoffLevel: Int = 0
        private set

    private var checkingOk = 0
    private var checkingFail = 0
    val failedFirstChecks: Int get() = checkingFail

    fun markChecking(now: Long): StateChange? =
        if (state == NodeState.UNKNOWN) move(NodeState.CHECKING, now, "first probe issued") else null

    fun onEvidence(ok: Boolean, m: NodeMetrics, now: Long, suppressFailure: Boolean): StateChange? {
        if (!ok && suppressFailure) return null
        return when (state) {
            NodeState.UNKNOWN, NodeState.CHECKING -> {
                if (state == NodeState.UNKNOWN) move(NodeState.CHECKING, now, "first evidence")
                if (ok) {
                    checkingOk++
                    if (checkingOk >= cfg.checkingSuccessesToHealthy) becomeHealthy(now, "initial check passed") else null
                } else {
                    checkingFail++
                    if (checkingFail >= cfg.checkingFailuresToUnhealthy) trip(m, now, "unreachable during initial checks") else null
                }
            }
            NodeState.HEALTHY -> {
                if (ok) {
                    if (backoffLevel > 0 && healthySince > 0 && now - healthySince >= cfg.backoffResetAfterHealthyMs) backoffLevel = 0
                    null
                } else if (m.consecutiveFailures >= cfg.degradeAfterFailures) {
                    m.noteDrop(now)
                    move(NodeState.DEGRADED, now, "${m.consecutiveFailures} consecutive failures")
                } else if (lossBreach(m)) {
                    m.noteDrop(now)
                    move(NodeState.DEGRADED, now, "loss ${(m.lossRatio() * 100).toInt()}% over last ${m.outcomeCount()} probes")
                } else null
            }
            NodeState.DEGRADED -> {
                if (!ok) {
                    if (m.consecutiveFailures >= cfg.unhealthyAfterFailures) trip(m, now, "${m.consecutiveFailures} consecutive failures") else null
                } else if (m.consecutiveSuccesses >= cfg.degradedRecoverSuccesses && !lossBreach(m)) {
                    becomeHealthy(now, "${m.consecutiveSuccesses} consecutive successes")
                } else null
            }
            NodeState.UNHEALTHY -> null
            NodeState.COOLDOWN -> if (ok) move(NodeState.RECOVERING, now, "trial probe passed") else trip(m, now, "trial probe failed")
            NodeState.RECOVERING -> if (ok) {
                if (m.consecutiveSuccesses >= cfg.recoveringSuccesses) becomeHealthy(now, "recovered after ${m.consecutiveSuccesses} successful probes") else null
            } else {
                trip(m, now, "recovery probe failed")
            }
        }
    }

    fun onTick(now: Long): StateChange? {
        if (state == NodeState.UNHEALTHY && now >= cooldownUntil) {
            return move(NodeState.COOLDOWN, now, "back-off expired, trial probe due")
        }
        if (state == NodeState.HEALTHY && backoffLevel > 0 && healthySince > 0 && now - healthySince >= cfg.backoffResetAfterHealthyMs) {
            backoffLevel = 0
        }
        return null
    }

    /** Network changed: old state must not leak into the new network. */
    fun resetTransient(now: Long, reason: String): StateChange? {
        val change = if (state != NodeState.UNKNOWN) StateChange(guid, state, NodeState.UNKNOWN, now, reason) else null
        state = NodeState.UNKNOWN
        since = now
        healthySince = 0L
        cooldownUntil = 0L
        backoffLevel = 0
        checkingOk = 0
        checkingFail = 0
        return change
    }

    /** Network-wide degradation: preserve measured quality, only reset transient state. */
    fun resetForNetworkDegradation(now: Long, reason: String): StateChange? =
        resetTransient(now, reason)

    /** Core restart: same network, so metrics can remain, but no pre-restart state is trusted. */
    fun resetForCoreRestart(now: Long, reason: String): StateChange? =
        resetTransient(now, reason)

    fun isCircuitOpen(): Boolean = state == NodeState.UNHEALTHY

    private fun lossBreach(m: NodeMetrics) =
        m.outcomeCount() >= cfg.lossMinSamples && m.lossRatio() >= cfg.lossDegradeThreshold

    private fun becomeHealthy(now: Long, reason: String): StateChange? {
        val c = move(NodeState.HEALTHY, now, reason)
        healthySince = now
        return c
    }

    /**
     * Wait for trip number [level] (0-based). Levels inside [StateConfig.cooldownMs] are exactly the configured
     * list (unchanged first trips). Beyond the list the last entry keeps growing by cooldownExtendFactor per trip,
     * up to cooldownCapMs (never below the last list entry).
     */
    internal fun circuitOpenWaitMs(level: Int): Long {
        val list = cfg.cooldownMs
        val lastIndex = list.lastIndex
        if (lastIndex < 0) return 60_000L
        val lvl = level.coerceAtLeast(0)
        if (lvl <= lastIndex) return list[lvl]
        val last = list[lastIndex]
        val cap = maxOf(cfg.cooldownCapMs, last)
        var wait = last.toDouble()
        for (i in 0 until (lvl - lastIndex)) {
            wait *= cfg.cooldownExtendFactor
            if (wait >= cap) return cap
        }
        return wait.toLong().coerceAtMost(cap)
    }

    private fun trip(m: NodeMetrics, now: Long, reason: String): StateChange? {
        val wait = circuitOpenWaitMs(backoffLevel)
        backoffLevel = (backoffLevel + 1).coerceAtMost(MAX_BACKOFF_LEVEL)
        cooldownUntil = now + wait
        m.noteDrop(now)
        return move(NodeState.UNHEALTHY, now, "$reason; circuit open for ${wait}ms")
    }

    private fun move(to: NodeState, now: Long, reason: String): StateChange? {
        if (to == state) return null
        val change = StateChange(guid, state, to, now, reason)
        if (state == NodeState.HEALTHY) healthySince = 0L
        state = to
        since = now
        if (to == NodeState.CHECKING) { checkingOk = 0; checkingFail = 0 }
        return change
    }

    private companion object { const val MAX_BACKOFF_LEVEL = 64 }
}
