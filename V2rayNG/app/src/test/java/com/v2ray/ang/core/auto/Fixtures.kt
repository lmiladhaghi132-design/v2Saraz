package com.v2ray.ang.core.auto

/** Builders for scheduler-level tests (no AutoCore): nodes in a chosen state with roles assigned by a real CandidatePool. */
object Fixtures {
    const val T0 = 1_000L

    fun unknown(guid: String) = AutoNode(guid, NodeMetrics(guid), NodeStateMachine(guid, StateConfig()))

    fun healthy(guid: String, rttMs: Long, now: Long = T0): AutoNode {
        val m = NodeMetrics(guid)
        val sm = NodeStateMachine(guid, StateConfig())
        repeat(3) { m.recordSuccess(rttMs, now + it) }
        sm.onEvidence(true, m, now, false)
        check(sm.state == NodeState.HEALTHY) { "fixture: $guid not healthy" }
        return AutoNode(guid, m, sm)
    }

    /** HEALTHY -> three failures -> DEGRADED. */
    fun degraded(guid: String, now: Long = T0): AutoNode {
        val n = healthy(guid, 100, now)
        repeat(3) { i ->
            n.metrics.recordFailure(FailureKind.TIMEOUT, now + 10 + i)
            n.machine.onEvidence(false, n.metrics, now + 10 + i, false)
        }
        check(n.state == NodeState.DEGRADED) { "fixture: $guid not degraded (${n.state})" }
        return n
    }

    /** CHECKING failures -> UNHEALTHY (circuit open). */
    fun unhealthy(guid: String, now: Long = T0): AutoNode {
        val n = unknown(guid)
        repeat(3) { i ->
            n.metrics.recordFailure(FailureKind.TIMEOUT, now + i)
            n.machine.onEvidence(false, n.metrics, now + i, false)
        }
        check(n.state == NodeState.UNHEALTHY) { "fixture: $guid not unhealthy (${n.state})" }
        return n
    }

    /** UNHEALTHY and the back-off has expired -> COOLDOWN (trial probe due). */
    fun cooldown(guid: String, now: Long = T0): AutoNode {
        val n = unhealthy(guid, now)
        n.machine.onTick(n.machine.cooldownUntil)
        check(n.state == NodeState.COOLDOWN) { "fixture: $guid not in cooldown (${n.state})" }
        return n
    }

    /** COOLDOWN -> trial probe passed -> RECOVERING. */
    fun recovering(guid: String, now: Long = T0): AutoNode {
        val n = cooldown(guid, now)
        n.metrics.recordSuccess(100, now + 5_000)
        n.machine.onEvidence(true, n.metrics, now + 5_000, false)
        check(n.state == NodeState.RECOVERING) { "fixture: $guid not recovering (${n.state})" }
        return n
    }

    fun poolOf(nodes: List<AutoNode>, best: String?, now: Long = T0 + 60_000, standbyCount: Int = 1): CandidatePool {
        val p = CandidatePool()
        p.rebuild(nodes, ScoringEngine(), StrategyType.BALANCED, best, standbyCount, now)
        return p
    }

    fun ctx(
        factor: Double = 1.0,
        screenOn: Boolean = true,
        carrying: Set<String> = emptySet(),
        powerSave: Boolean = false,
        degraded: Boolean = false,
        offline: Boolean = false,
    ) = ProbeContext(factor, screenOn, carrying, offline, powerSave, degraded)
}
