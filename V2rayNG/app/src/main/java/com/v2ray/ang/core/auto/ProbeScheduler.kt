package com.v2ray.ang.core.auto

import kotlin.random.Random

data class ProbeContext(
    val factor: Double,
    val screenOn: Boolean,
    val carrying: Set<String>,
    val offline: Boolean,
    val powerSave: Boolean = false,
    val degraded: Boolean = false,
    /** Step 4c: nodes whose real traffic RATE over the configured window reaches the threshold (only filled with the screen off and the flag on). */
    val rateCarrying: Set<String> = emptySet(),
)

/** Interval tier of a node (see ProbeScheduler.tierOf). COOLDOWN nodes are always due. */
enum class ProbeTier { ACTIVE, STANDBY, WARM, COLD, CHECKING, COOLDOWN }

object AdaptiveProbing {
    /** The "unstable" factor (recent failures / instability within 30 s). Named so the scheduler can tell it from the 0.5 change-grace factor. */
    const val UNSTABLE_FACTOR = 0.75

    fun factor(
        globalDegraded: Boolean,
        inChangeGrace: Boolean,
        recentFailureRatio: Double,
        sinceLastInstabilityMs: Long,
    ): Double = when {
        globalDegraded -> 2.5
        inChangeGrace -> 0.5
        recentFailureRatio >= 0.15 || sinceLastInstabilityMs < 30_000 -> UNSTABLE_FACTOR
        sinceLastInstabilityMs >= 600_000 -> 3.0
        sinceLastInstabilityMs >= 180_000 -> 2.0
        sinceLastInstabilityMs >= 60_000 -> 1.5
        else -> 1.0
    }
}

/**
 * Event-driven probe scheduler. It never wakes the Auto actor at a fixed 100ms/2s polling rate.
 * The runtime sleeps until the next actual deadline or an external event arrives.
 */
class ProbeScheduler(private val cfg: HealthCheckConfig, random: Random = Random.Default) {
    private val lastDoneAt = HashMap<String, Long>()
    private val inFlight = LinkedHashSet<String>()
    private val priority = LinkedHashMap<String, Long>()
    private val jitterSeed = HashMap<String, Double>()
    private val rnd = random

    // Global budget for warm/cold/unproven probes. Its size does not depend on the pool size.
    private var tokens = cfg.coldBurst.toDouble()
    private var tokensAt = Long.MIN_VALUE

    /** Guids that drew a budget token in the most recent pollDue() call (diagnostics only; reused set). */
    private val tokenDrawn = HashSet<String>()
    fun drewTokenInLastPoll(guid: String): Boolean = guid in tokenDrawn

    private fun refill(now: Long, ctx: ProbeContext) {
        if (tokensAt == Long.MIN_VALUE) { tokensAt = now; return }
        val dt = (now - tokensAt).coerceAtLeast(0L)
        tokensAt = now
        var perMin = if (ctx.screenOn) cfg.coldBudgetPerMin else cfg.coldBudgetScreenOffPerMin
        if (ctx.powerSave) perMin *= 0.5
        if (ctx.factor >= 2.0) perMin *= 0.5
        tokens = (tokens + perMin * dt / 60_000.0).coerceAtMost(cfg.coldBurst.toDouble())
    }

    private fun budgetPerMin(ctx: ProbeContext): Double {
        var perMin = if (ctx.screenOn) cfg.coldBudgetPerMin else cfg.coldBudgetScreenOffPerMin
        if (ctx.powerSave) perMin *= 0.5
        if (ctx.factor >= 2.0) perMin *= 0.5
        return perMin
    }

    /** Milliseconds until one budget token is available (0 when one is available now). */
    private fun tokenWaitMs(now: Long, ctx: ProbeContext): Long {
        val elapsed = if (tokensAt == Long.MIN_VALUE) 0L else (now - tokensAt).coerceAtLeast(0L)
        val perMin = budgetPerMin(ctx)
        val have = tokens + perMin * elapsed / 60_000.0
        if (have >= 1.0) return 0L
        if (perMin <= 0.0) return Long.MAX_VALUE / 8
        return ((1.0 - have) / perMin * 60_000.0).toLong() + 1L
    }

    /** True when probing this node draws from the shared budget (it is not on the critical path). */
    private fun budgeted(n: AutoNode, pool: CandidatePool, ctx: ProbeContext): Boolean {
        // Step 2c(iii): with the screen on a COOLDOWN trial stays outside the budget (as before); with the screen off it draws a token.
        if (n.state == NodeState.COOLDOWN) return !ctx.screenOn
        return when (pool.roleOf(n.guid)) {
            NodeRole.PRIMARY, NodeRole.HOT_STANDBY -> false
            else -> true
        }
    }

    fun inFlightCount(): Int = inFlight.size
    fun isInFlight(guid: String): Boolean = guid in inFlight

    fun requestPriority(guid: String, now: Long = 0L) {
        if (guid !in inFlight) priority[guid] = now
    }

    fun onIssued(guid: String) {
        inFlight.add(guid)
        priority.remove(guid)
    }

    fun onCompleted(guid: String, now: Long) {
        inFlight.remove(guid)
        lastDoneAt[guid] = now
    }

    /** A new network / session deserves one fresh discovery burst. */
    fun refillBurst() { tokens = cfg.coldBurst.toDouble() }

    /** Called whenever the Auto generation changes; all outstanding work is stale. */
    fun resetForGeneration() {
        lastDoneAt.clear()
        inFlight.clear()
        priority.clear()
    }

    fun pollDue(
        now: Long,
        nodes: Collection<AutoNode>,
        pool: CandidatePool,
        ctx: ProbeContext,
        slots: Int,
    ): List<Pair<String, Boolean>> {
        tokenDrawn.clear()
        if (ctx.offline || slots <= 0) return emptyList()
        val nodeMap = nodes.associateBy { it.guid }
        val out = ArrayList<Pair<String, Boolean>>()
        val priorityCapacity = minOf(slots, 1)

        val priorityCandidates = priority.entries
            .sortedBy { it.value }
            .mapNotNull { (g, requestedAt) ->
                val n = nodeMap[g]
                if (n == null || n.machine.isCircuitOpen() || now - requestedAt > 15_000L) {
                    priority.remove(g)
                    null
                } else g
            }
        for (g in priorityCandidates.take(priorityCapacity)) {
            if (g !in inFlight) out.add(g to true)
        }
        if (out.size >= slots) return out

        val due = nodes.asSequence()
            .filter { it.guid !in inFlight && out.none { o -> o.first == it.guid } }
            .filter { !it.machine.isCircuitOpen() }
            .mapNotNull { n ->
                val last = lastDoneAt[n.guid]
                val dueAt = if (last == null) now else last + intervalFor(n, pool, ctx)
                if (dueAt <= now) Triple(n.guid, rank(pool.roleOf(n.guid), n.state, ctx), now - dueAt) else null
            }
            .sortedWith(compareBy<Triple<String, Int, Long>> { it.second }.thenByDescending { it.third })
            .toList()

        refill(now, ctx)
        var free = slots - out.size
        for ((g, _, _) in due) {
            if (free <= 0) break
            val node = nodeMap[g] ?: continue
            if (budgeted(node, pool, ctx)) {
                if (tokens < 1.0) continue
                tokens -= 1.0
                tokenDrawn.add(g)
            }
            out.add(g to false)
            free--
        }
        return out
    }

    private companion object { const val SLOT_BUSY_RECHECK_MS = 1_000L }

    fun nextDueInMs(now: Long, nodes: Collection<AutoNode>, pool: CandidatePool, ctx: ProbeContext): Long {
        if (ctx.offline) return Long.MAX_VALUE / 4
        // Every slot busy: nothing can be dispatched until a probe finishes. The runtime is woken by
        // that probe's result, so returning 0 here would only make it spin without ever reading it.
        if (inFlight.size >= cfg.maxConcurrentProbes) return SLOT_BUSY_RECHECK_MS
        val ids = HashSet<String>(nodes.size * 2)
        for (n in nodes) ids.add(n.guid)
        if (priority.keys.any { it in ids && it !in inFlight }) return 0L
        var best = Long.MAX_VALUE
        for (n in nodes) {
            if (n.guid in inFlight || n.machine.isCircuitOpen()) continue
            val last = lastDoneAt[n.guid]
            var wait = (if (last == null) now else last + intervalFor(n, pool, ctx)) - now
            if (wait <= 0L && budgeted(n, pool, ctx)) wait = maxOf(wait, tokenWaitMs(now, ctx))
            best = minOf(best, wait)
        }
        return best.coerceAtLeast(0L)
    }

    /** Which interval tier a node is in right now. Single source of truth for intervalFor() and the counters. */
    fun tierOf(n: AutoNode, pool: CandidatePool, ctx: ProbeContext): ProbeTier {
        val role = pool.roleOf(n.guid)
        val carrying = n.guid in ctx.carrying
        return when (n.state) {
            NodeState.COOLDOWN -> ProbeTier.COOLDOWN
            NodeState.UNKNOWN, NodeState.CHECKING -> ProbeTier.CHECKING
            NodeState.RECOVERING -> ProbeTier.STANDBY
            else -> when (role) {
                NodeRole.PRIMARY -> ProbeTier.ACTIVE
                NodeRole.HOT_STANDBY -> ProbeTier.STANDBY
                NodeRole.WARM_STANDBY -> ProbeTier.WARM
                NodeRole.COLD, NodeRole.EXCLUDED -> if (n.state == NodeState.DEGRADED || (carrying && role != NodeRole.PRIMARY)) ProbeTier.STANDBY else ProbeTier.COLD
            }
        }
    }

    /**
     * Step 2c(ii): a COOLDOWN trial is due as soon as its circuit-open wait is over (0) while the screen is on or the
     * node carries traffic. With the screen off and the node idle it is deferred by the cold-tier screen-off stretch
     * (coldIntervalMs x screenOffMultiplier, jitter and cold min/max applied), counted from the node's last probe.
     */
    private fun cooldownIntervalFor(n: AutoNode, ctx: ProbeContext, carrying: Boolean): Long {
        if (ctx.screenOn || carrying) return 0L
        val seed = jitterSeed.getOrPut(n.guid) { rnd.nextDouble() }
        val v = cfg.coldIntervalMs * cfg.screenOffMultiplier * (1.0 + (seed - 0.5) * 2.0 * cfg.jitterFraction)
        return v.toLong().coerceIn(cfg.minColdMs, cfg.maxColdMs)
    }

    fun intervalFor(n: AutoNode, pool: CandidatePool, ctx: ProbeContext): Long {
        val carrying = n.guid in ctx.carrying
        val tier = tierOf(n, pool, ctx)
        if (tier == ProbeTier.COOLDOWN) return cooldownIntervalFor(n, ctx, carrying)
        val base = when (tier) {
            ProbeTier.ACTIVE -> cfg.activeIntervalMs
            ProbeTier.STANDBY -> cfg.standbyIntervalMs
            ProbeTier.WARM -> cfg.warmIntervalMs
            ProbeTier.COLD -> cfg.coldIntervalMs
            ProbeTier.CHECKING -> cfg.checkingIntervalMs
            ProbeTier.COOLDOWN -> return 0L
        }
        val calm = ctx.factor >= 1.0
        var f = ctx.factor.coerceAtLeast(0.25)
        // Nodes never measured yet are not slowed down just because the network was quiet before.
        if (tier == ProbeTier.CHECKING && !ctx.degraded) f = minOf(f, 1.0)
        var value: Double
        if (tier == ProbeTier.ACTIVE) {
            // Step 4c: with the screen off, "carrying" for this interval needs a real traffic RATE, not just any byte in the last 15 s.
            val carrying = carrying && (ctx.screenOn || !cfg.screenOffCarryingByRateEnabled || n.guid in ctx.rateCarrying)
            // The node in use stays on a fairly tight leash while the user can feel it; the
            // slow-down for long stability is capped so a dead node is noticed in seconds.
            if (calm && !ctx.degraded) {
                f = minOf(f, if (ctx.screenOn) (if (carrying) cfg.activeStableCap else 2.0) else 3.0)
            }
            // Step 2a: "unstable" (0.75, not the 0.5 change-grace) must not make a node nobody is using, on a dark
            // screen, get probed faster than its base interval. Screen on / carrying traffic keeps the tight interval.
            val unstableIdleDark = !calm && ctx.factor >= AdaptiveProbing.UNSTABLE_FACTOR && !ctx.screenOn && !carrying
            if (unstableIdleDark) f = f.coerceAtLeast(1.0)
            value = base * f
            if (calm) {
                value *= when {
                    !ctx.screenOn && !carrying -> cfg.screenOffIdleActiveMultiplier
                    !ctx.screenOn -> cfg.screenOffActiveMultiplier
                    !carrying -> cfg.idleActiveMultiplier
                    else -> cfg.carryingActiveMultiplier
                }
            } else if (unstableIdleDark) {
                value *= cfg.screenOffIdleUnstableActiveMultiplier
            }
        } else {
            value = base * f
            if (!ctx.screenOn && calm) value *= cfg.screenOffMultiplier
        }
        if (ctx.powerSave && calm) value *= cfg.powerSaveMultiplier
        val (lo, hi) = when (tier) {
            ProbeTier.ACTIVE -> cfg.minActiveMs to cfg.maxActiveMs
            ProbeTier.STANDBY -> cfg.minStandbyMs to cfg.maxStandbyMs
            ProbeTier.WARM -> cfg.minWarmMs to cfg.maxWarmMs
            ProbeTier.COLD -> cfg.minColdMs to cfg.maxColdMs
            ProbeTier.CHECKING -> cfg.minActiveMs to cfg.maxStandbyMs
            ProbeTier.COOLDOWN -> return 0L
        }
        val seed = jitterSeed.getOrPut(n.guid) { rnd.nextDouble() }
        value *= 1.0 + (seed - 0.5) * 2.0 * cfg.jitterFraction
        return value.toLong().coerceIn(lo, hi)
    }

    private fun rank(role: NodeRole, state: NodeState, ctx: ProbeContext): Int = when {
        // Screen on: trial probes first, as before. Screen off they share the budget, so they go last and
        // can never starve the discovery of unproven / cold nodes.
        state == NodeState.COOLDOWN -> if (ctx.screenOn) 0 else 6
        role == NodeRole.PRIMARY -> 1
        role == NodeRole.HOT_STANDBY -> 2
        state == NodeState.UNKNOWN || state == NodeState.CHECKING -> 3
        role == NodeRole.WARM_STANDBY -> 4
        else -> 5
    }
}
