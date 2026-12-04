package com.v2ray.ang.core.auto

/** Everything the core tracks about one server. */
class AutoNode(val guid: String, val metrics: NodeMetrics, val machine: NodeStateMachine) {
    val state: NodeState get() = machine.state

    /**
     * Step 4b: the node was HEALTHY when a network-wide degradation hit and was kept as is. Its pre-event samples must not be
     * trusted: it ranks with lastSampleAt = 0 (never "fresh" for failover, no policy confirmations) until a new probe result arrives.
     */
    var needsRevalidation: Boolean = false
}

/** A node as seen by the ranking / policy / failover logic. */
data class RankedNode(
    val guid: String,
    val score: Double,
    val effLatencyMs: Double,
    val state: NodeState,
    val healthyForMs: Long,
    val samples: Int,
    val lastSampleAt: Long,
    val lastOutcomeOk: Boolean,
    val failedFirstChecks: Int = 0,
    /** Samples taken this session (seeded history excluded); defaults to [samples] for callers that do not distinguish. */
    val liveSamples: Int = samples,
)

/**
 * Ranked view of the pool with roles (section 11):
 *
 *   PRIMARY       what new connections use right now
 *   HOT_STANDBY   best alternatives, first failover targets, probed at standby rate
 *   WARM_STANDBY  next two
 *   COLD          everything else that is usable or still unproven
 *   EXCLUDED      open circuit / recovering: not selectable
 */
class CandidatePool {

    var healthyRanked: List<RankedNode> = emptyList()
        private set
    var unprovenRanked: List<RankedNode> = emptyList()
        private set
    private var roles: Map<String, NodeRole> = emptyMap()

    fun roleOf(guid: String): NodeRole = roles[guid] ?: NodeRole.COLD

    fun rebuild(
        nodes: Collection<AutoNode>,
        scoring: ScoringEngine,
        strategy: StrategyType,
        best: String?,
        standbyCount: Int,
        now: Long,
        liveGates: Boolean = false,
    ) {
        val ranked = nodes.map { n ->
            val s = scoring.score(n.metrics, n.state, now, strategy)
            RankedNode(
                guid = n.guid,
                score = s.total,
                effLatencyMs = s.effectiveLatencyMs,
                state = n.state,
                healthyForMs = if (n.machine.healthySince > 0) now - n.machine.healthySince else 0L,
                samples = n.metrics.sampleCount,
                lastSampleAt = if (n.needsRevalidation) 0L else n.metrics.lastSampleAt,
                lastOutcomeOk = n.metrics.lastOutcomeOk,
                failedFirstChecks = n.machine.failedFirstChecks,
                liveSamples = if (liveGates) n.metrics.liveSampleCount else n.metrics.sampleCount,
            )
        }
        val order = compareByDescending<RankedNode> { it.score }
            .thenBy { if (it.effLatencyMs.isNaN()) Double.MAX_VALUE else it.effLatencyMs }
            .thenBy { it.guid }

        healthyRanked = ranked.filter { it.state == NodeState.HEALTHY }.sortedWith(order)
        unprovenRanked = ranked.filter { it.state == NodeState.UNKNOWN || it.state == NodeState.CHECKING }.sortedWith(order)

        val r = HashMap<String, NodeRole>()
        val standbys = healthyRanked.filter { it.guid != best }
        val hot = standbyCount.coerceAtLeast(0)
        standbys.forEachIndexed { i, n ->
            r[n.guid] = when {
                i < hot -> NodeRole.HOT_STANDBY
                i < hot + 2 -> NodeRole.WARM_STANDBY
                else -> NodeRole.COLD
            }
        }
        for (n in ranked) {
            if (n.guid in r) continue
            r[n.guid] = when (n.state) {
                NodeState.UNHEALTHY, NodeState.COOLDOWN, NodeState.RECOVERING -> NodeRole.EXCLUDED
                else -> NodeRole.COLD
            }
        }
        if (best != null) r[best] = NodeRole.PRIMARY
        roles = r
    }

    fun healthyCount(): Int = healthyRanked.size
}
