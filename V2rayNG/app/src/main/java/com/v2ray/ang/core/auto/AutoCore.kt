package com.v2ray.ang.core.auto

import kotlin.random.Random

/** Pure decision engine for Auto. Android/Xray I/O is performed by AutoRuntime. */
/** A priority request older than this is not attributed to its cause (matches the scheduler's priority expiry). */
private const val PRIORITY_CAUSE_EXPIRY_MS = 15_000L

class AutoCore(
    val config: AutoConfig,
    random: Random = Random.Default,
) {
    private val nodes = LinkedHashMap<String, AutoNode>()
    private val scoring = ScoringEngine(config.scoring, config.customWeights)
    private val pool = CandidatePool()
    private val scheduler = ProbeScheduler(config.health, random)
    private val conn = ConnectionManager()
    private val passive = PassiveMonitor()
    private val probeTraffic = ProbeTrafficFilter(config.health)

    /** Observability: the runtime sets this to the Auto logcat line writer. Never used for decisions. */
    var logSink: ((String) -> Unit)? = null
    private fun log(msg: String) { logSink?.invoke(msg) }

    /** Numbers behind the pending ApplyBest (both nodes at decision time); logged when the switch is applied. */
    private var pendingTrace: String = ""
    private val policy = PolicyEngine(config.switching)
    private val failover = FailoverManager(config.failover)
    private val net = NetworkConditionDetector(config.network)

    /** Debug counters (in-memory, not persisted). Read from the runtime's 30 s log and the debug dump. */
    val counters = AutoCounters(config.health.estimatedProbeBytes)

    /** guid -> why (and when) a priority probe was requested; consumed when that probe is issued. Diagnostics only. */
    private class PendingCause(var cause: PriorityCause, var at: Long)
    private val pendingCause = HashMap<String, PendingCause>()

    /** WARM: nodes that already got their one immediate follow-up probe after a first cold sample (per session; cleared on start / network change). */
    private val warmFollowUpDone = HashSet<String>()

    /**
     * WARM only: the active node has a cold sample but no warm one yet, so the card has nothing to show. Ask for ONE immediate
     * priority probe (the prober makes it warm); reuses the existing priority mechanism, no schedule/budget/failover change.
     */
    private fun requestWarmFollowUp(guid: String, now: Long) {
        if (!warmGates || guid != conn.bestNode) return
        val m = nodes[guid]?.metrics ?: return
        if (!m.hasCold() || m.hasWarmSamples() || !warmFollowUpDone.add(guid)) return
        requestPriority(guid, PriorityCause.WAKE_ON_USE, now)
    }

    /** Same as scheduler.requestPriority, plus the cause bookkeeping for the counters. Behavior is identical. */
    private fun requestPriority(guid: String, cause: PriorityCause, now: Long) {
        scheduler.requestPriority(guid, now)
        counters.onPriorityRequested(now, cause)
        val p = pendingCause[guid]
        if (p == null) pendingCause[guid] = PendingCause(cause, now)
        else if (now - p.at > PRIORITY_CAUSE_EXPIRY_MS || cause == PriorityCause.FAILOVER_VERIFY) { p.cause = cause; p.at = now }
    }

    /**
     * Step 2b: nodes that were network witnesses (active / healthy HOT / healthy WARM) when a network-wide degradation
     * was handled. The handler resets them to UNKNOWN (roles are lost), but they were healthy before, so while they are
     * UNKNOWN/CHECKING their probes still count as evidence about the network. Without this a sustained outage could not
     * be re-detected after the reset, nodes would climb the back-off ladder and recovery after the outage would be slow.
     * A node leaves the set when it is healthy again or its circuit opens. Dead servers are never in it.
     */
    private val signalMemory = HashSet<String>()

    var phase: AutoPhase = AutoPhase.IDLE
        private set
    private var screenOn = true
    private var powerSave = false
    private var disruptive = false
    private var pendingApply: AutoAction.ApplyBest? = null
    private var applyBackoffUntil = 0L
    private var failoverCount = 0
    private var lastSwitch: SwitchEvent? = null
    private val events = ArrayDeque<SwitchEvent>()
    private val probeOutcomes = ArrayDeque<Pair<Long, Boolean>>()
    private var lastInstabilityAt = Long.MIN_VALUE / 4
    private val stateLog = ArrayDeque<StateChange>()
    private var generation = 0L

    val bestNode: String? get() = conn.bestNode

    /** Step 4c diagnostics: nodes whose real traffic RATE over the configured window reaches the threshold. */
    fun rateCarryingNodes(now: Long): Set<String> = conn.rateCarrying(now, config.health.screenOffCarryingWindowMs, config.health.screenOffCarryingMinBytesPerSec)

    /** Nodes whose real traffic was seen within [withinMs] (probe-only ticks do not count). Diagnostics / tests. */
    fun carryingNodes(now: Long, withinMs: Long = 15_000): Set<String> = conn.carrying(now, withinMs)
    fun isIdle(now: Long): Boolean = conn.isIdle(now)
    fun currentGeneration(): Long = generation
    fun inFlightProbes(): Int = scheduler.inFlightCount()
    fun stateOf(guid: String): NodeState? = nodes[guid]?.state
    fun recentStateChanges(): List<StateChange> = stateLog.toList()
    fun metricsOf(guid: String): NodeMetrics? = nodes[guid]?.metrics
    fun nodeIds(): Set<String> = nodes.keys
    fun isGloballyDegraded(): Boolean = net.degraded
    fun isOffline(): Boolean = net.offline

    fun start(
        guids: List<String>,
        initialBest: String?,
        snapshots: Map<String, NodeSnapshot>,
        now: Long,
        wallNowMs: Long = now,
    ): List<AutoAction> {
        counters.begin(now)
        signalMemory.clear()
        probeTraffic.clear()
        generation++
        phase = AutoPhase.DISCOVERING
        pendingCause.clear()
        warmFollowUpDone.clear()
        screenOn = true
        powerSave = false
        disruptive = false
        nodes.clear()
        events.clear()
        stateLog.clear()
        failoverCount = 0
        lastSwitch = null
        pendingApply = null
        applyBackoffUntil = 0L
        lastInstabilityAt = Long.MIN_VALUE / 4
        probeOutcomes.clear()
        lastInstabilityAt = now
        conn.reset(null, now)
        policy.reset()
        failover.cancel()
        scheduler.resetForGeneration()
        scheduler.refillBurst()
        net.reset()
        for (g in guids.distinct()) {
            val m = NodeMetrics(g, config.scoring)
            snapshots[g]?.let { m.seed(it, wallNowMs) }
            nodes[g] = AutoNode(g, m, NodeStateMachine(g, config.state))
        }
        if (initialBest != null && initialBest in nodes) conn.setBest(initialBest, now)
        policy.startWarmup(now)
        phase = AutoPhase.PROBING
        return drive(now)
    }

    fun setScreenOn(on: Boolean, now: Long): List<AutoAction> {
        val wasOn = screenOn
        screenOn = on
        // While the screen was off almost nothing was verified. The moment the user is back,
        // re-verify the node in use right away instead of waiting out a stretched interval.
        if (on && !wasOn && !net.offline) conn.bestNode?.let { requestPriority(it, PriorityCause.SCREEN_ON, now) }
        return drive(now)
    }

    fun setPowerSave(on: Boolean, now: Long): List<AutoAction> {
        powerSave = on
        return drive(now)
    }

    fun setDisruptiveSwitching(value: Boolean) { disruptive = value }

    fun setOffline(offline: Boolean, now: Long): List<AutoAction> {
        if (net.offline == offline) return drive(now)
        generation++
        scheduler.resetForGeneration()
        net.setOffline(offline, now)
        if (offline) {
            failover.cancel()
            pendingApply = null
            phase = AutoPhase.DEGRADED
        } else {
            policy.reset()
            policy.startWarmup(now)
            scheduler.refillBurst()
            phase = AutoPhase.REVALIDATE
        }
        return drive(now)
    }

    fun onNetworkChanged(now: Long): List<AutoAction> {
        generation++
        phase = AutoPhase.NETWORK_CHANGED
        net.onNetworkChanged(now)
        scheduler.resetForGeneration()
        scheduler.refillBurst()
        passive.reset()
        warmFollowUpDone.clear()
        probeOutcomes.clear()
        lastInstabilityAt = now
        policy.reset()
        policy.startWarmup(now)
        failover.cancel()
        pendingApply = null
        for (n in nodes.values) {
            n.metrics.resetTransient()
            record(n.machine.resetTransient(now, "network changed"), n.metrics)
        }
        phase = AutoPhase.REVALIDATE
        return drive(now)
    }

    /**
     * Members left the group while the session runs (a node was deleted, or a restarted Core no longer has it): forget
     * every tracked node that is not in [liveGuids]. If the active node was one of them there is no best any more, so
     * the normal "no best yet" selection (INITIAL switch to the best healthy member) takes over; nothing is kept
     * waiting for a probe that can never answer. Members are never added here: the running Core only has the old set.
     * Returns the actions of the next decision step.
     */
    fun onMembersChanged(liveGuids: Collection<String>, now: Long): List<AutoAction> {
        reconcileMembers(liveGuids, now)
        return drive(now)
    }

    /** Same as [onMembersChanged] without the decision step (used while a Core restart is handled). @return true when the active node was removed. */
    fun reconcileMembers(liveGuids: Collection<String>, now: Long): Boolean {
        val keep = liveGuids.toSet()
        val gone = nodes.keys.filter { it !in keep }
        if (gone.isEmpty()) return false
        for (g in gone) {
            nodes.remove(g)
            pendingCause.remove(g)
            signalMemory.remove(g)
        }
        val bestGone = conn.bestNode?.let { it in gone } == true
        if (pendingApply?.guid?.let { it in gone } == true) pendingApply = null
        if (bestGone) {
            conn.clearBest()
            failover.cancel()
            policy.reset()
            policy.startWarmup(now)
            if (phase != AutoPhase.IDLE) phase = AutoPhase.PROBING
        }
        log("members removed: ${gone.size} node(s)${if (bestGone) ", the active node was among them -> re-selecting" else ""}")
        return bestGone
    }

    /** Core restarted without a network change: keep measured quality but invalidate all in-flight work. */
    fun onCoreRestarted(now: Long): List<AutoAction> {
        generation++
        scheduler.resetForGeneration()
        passive.reset()
        probeOutcomes.clear()
        lastInstabilityAt = now
        conn.clearActivity()
        failover.cancel()
        pendingApply = null
        policy.reset()
        for (n in nodes.values) record(n.machine.resetForCoreRestart(now, "core restarted"), n.metrics)
        policy.startWarmup(now)
        phase = AutoPhase.REVALIDATE
        return drive(now)
    }

    // ---------------------------------------------------------------- evidence

    /**
     * Releases a scheduler slot when the Android runtime could not actually launch the probe
     * action because an older generation job for the same node is still unwinding. The action's
     * slot was reserved by drive(); without this hook that slot could remain permanently stuck.
     */
    fun onProbeDispatchSkipped(guid: String, actionGeneration: Long, now: Long) {
        counters.onDispatchSkipped(now)
        probeTraffic.onCompleted(guid, now)       // the probe never ran: its span must not claim bytes
        if (actionGeneration == generation) scheduler.onCompleted(guid, now)
    }

    fun onProbeResult(r: ProbeResult): List<AutoAction> {
        // Physical bytes flowed whatever the generation: close the probe's traffic span first.
        probeTraffic.onCompleted(r.guid, r.atMs)
        // A result from an older core/network generation must not touch scheduler timing, metrics or state.
        if (r.generation != generation || net.offline) {
            counters.onProbeOutcome(r.atMs, ProbeOutcome.STALE_DROPPED)
            return emptyList()
        }
        scheduler.onCompleted(r.guid, r.atMs)
        counters.onProbeOutcome(r.atMs, AutoCounters.outcomeOf(r))
        val node = nodes[r.guid] ?: return drive(r.atMs)

        if (r.failure == FailureKind.ABORTED || r.failure == FailureKind.LOCAL_ERROR) {
            return drive(r.atMs)
        }

        val now = r.atMs
        val m = node.metrics
        // A cold probe is compared with the cold history only (against the warm baseline every cold probe would look like a surge).
        val baseline = if (r.ok && !r.warm && m.hasWarmSamples()) m.ewmaColdMs else m.baselineRttMs()
        // Step 2b: only probes of the active node and of healthy HOT/WARM contenders say anything about the user's network.
        // Probes of dead / COOLDOWN / UNHEALTHY / EXCLUDED / cold / unproven nodes feed neither the failure ratio, nor the
        // network-wide detector, nor lastInstabilityAt. Evaluated BEFORE the evidence changes the node's state.
        val signal = isSignalNode(r.guid, node.state)
        if (signal) {
            probeOutcomes.add(now to r.ok)
            while (probeOutcomes.size > 40) probeOutcomes.removeFirst()
        }

        if (r.ok) {
            if (node.needsRevalidation) { node.needsRevalidation = false; counters.onRevalidated(now) }
            m.recordSuccess(r.rttMs ?: 0L, now, warm = r.warm, coldMs = r.coldMs)
            net.record(r.guid, now, true, r.rttMs?.toDouble() ?: 0.0, baseline, signal)
            record(node.machine.onEvidence(true, m, now, false), m)
            if (failover.attempt?.verifying?.contains(r.guid) == true) failover.onCandidateVerified(r.guid)
            if (!r.warm) requestWarmFollowUp(r.guid, now)
        } else {
            net.record(r.guid, now, false, 0.0, baseline, signal)
            if (evaluateNetwork(now)) onGlobalDegradation(now)
            val suppress = net.suppressingFailures(now)
            if (!suppress) {
                if (node.needsRevalidation) {
                    // Step 4b: this node was kept HEALTHY across a network-wide degradation; its first real probe failed, so it is not
                    // trusted any more: back to UNKNOWN, then the normal unproven path (CHECKING ... UNHEALTHY) takes over.
                    node.needsRevalidation = false
                    counters.onRevalidationDemotion(now)
                    record(node.machine.resetForNetworkDegradation(now, "first probe after the network-wide degradation failed; not trusted"), m)
                }
                m.recordFailure(r.failure ?: FailureKind.TIMEOUT, now)
                if (signal) lastInstabilityAt = now
                record(node.machine.onEvidence(false, m, now, false), m)
            }
            if (failover.attempt?.verifying?.contains(r.guid) == true) failover.onCandidateFailed(r.guid)
            if (r.guid == conn.bestNode && !suppress) requestPriority(r.guid, PriorityCause.FAILURE_RECHECK, now)
        }
        return drive(now)
    }

    fun onPassive(e: PassiveEvent, now: Long): List<AutoAction> {
        val node = nodes[e.guid] ?: return drive(now)
        when (e) {
            is PassiveEvent.ConnectionSuccess -> {
                node.metrics.recordPassiveSuccess(now)
                record(node.machine.onEvidence(true, node.metrics, now, false), node.metrics)
            }
            is PassiveEvent.ConnectionFailure -> if (!net.suppressingFailures(now)) {
                node.metrics.recordFailure(e.kind, now)
                lastInstabilityAt = now
                record(node.machine.onEvidence(false, node.metrics, now, false), node.metrics)
            }
        }
        return drive(now)
    }

    fun onTraffic(perNode: Map<String, TrafficDelta>, tickMs: Long, now: Long): List<AutoAction> {
        // Wake-on-use: traffic that starts after an idle period is the moment a dead node would hurt.
        // One priority probe of the node in use is far cheaper than probing it all the time.
        // Step 3: drop the nodes whose bytes in this tick are explained by our own probes (see ProbeTrafficFilter).
        // Only the activity table and wake-on-use use the filtered view; the passive stall/throughput monitor below
        // still sees every byte exactly as before.
        var real = perNode
        if (config.health.probeTrafficFilterEnabled) {
            for ((g, d) in perNode) {
                when (probeTraffic.classify(g, d, tickMs, now)) {
                    ProbeTrafficFilter.Verdict.PROBE_ONLY -> {
                        if (real === perNode) real = HashMap(perNode)
                        (real as MutableMap<String, TrafficDelta>).remove(g)
                        counters.onTickIgnoredProbeOnly(now, d.upBytes + d.downBytes, probeTraffic.lastProbeCount)
                    }
                    ProbeTrafficFilter.Verdict.REAL -> counters.onTickProbeOverlapReal(now)
                    ProbeTrafficFilter.Verdict.NO_PROBE_NEARBY -> Unit
                }
            }
        }
        val wasIdle = conn.isIdle(now)
        val best = conn.bestNode
        if (wasIdle && best != null && !net.offline && real[best]?.let { it.upBytes > 0 || it.downBytes > 0 } == true) {
            val last = nodes[best]?.metrics?.lastSampleAt ?: 0L
            // Step 3b: screen on keeps the 4 s rule; screen off needs a really stale sample (see HealthCheckConfig).
            val minAge = if (screenOn) 4_000L else config.health.wakeOnUseMinSampleAgeScreenOffMs
            if (now - last > minAge) requestPriority(best, PriorityCause.WAKE_ON_USE, now)
        }
        for ((g, d) in perNode) {
            val node = nodes[g] ?: continue
            if (real === perNode || real.containsKey(g)) conn.recordTraffic(g, d, now)
            val o = passive.observe(g, d, tickMs, now)
            o.throughputKbps?.let { node.metrics.recordThroughput(it, now) }
            if (o.stallSuspected && node.state != NodeState.UNHEALTHY) requestPriority(g, PriorityCause.STALL_SUSPECT, now)
        }
        return drive(now)
    }

    fun onSwitchApplied(guid: String, ok: Boolean, now: Long): List<AutoAction> {
        val p = pendingApply
        pendingApply = null
        if (p == null || p.guid != guid) return drive(now)
        if (ok) {
            conn.setBest(guid, now)
            requestWarmFollowUp(guid, now)
            val ev = SwitchEvent(now, p.kind, p.from, guid, p.reason)
            lastSwitch = ev
            events.add(ev)
            while (events.size > 20) events.removeFirst()
            policy.onSwitched(now)
            counters.onSwitchApplied(now, p.kind)
            log("best node change: ${p.from ?: "<none>"} -> $guid kind=${p.kind} reason=\"${p.reason}\" | $pendingTrace")
            if (p.kind == SwitchKind.FAILOVER) { counters.onFailoverApplyResult(now, true); failover.onFinished(now); failoverCount++ }
            phase = AutoPhase.CONNECTED
        } else {
            log("best node change FAILED to apply: ${p.from ?: "<none>"} -> $guid kind=${p.kind} | $pendingTrace")
            if (p.kind == SwitchKind.FAILOVER) { counters.onFailoverApplyResult(now, false); failover.cancel() }
            applyBackoffUntil = now + 2_000
            phase = AutoPhase.DEGRADED
        }
        return drive(now)
    }

    fun tick(now: Long): List<AutoAction> = drive(now)

    fun nextWakeInMs(now: Long): Long {
        if (phase == AutoPhase.IDLE || net.offline) return Long.MAX_VALUE / 4
        val ctx = probeContext(now)
        var wake = scheduler.nextDueInMs(now, nodes.values, pool, ctx)
        failover.nextWakeInMs(now).let { wake = minOf(wake, it) }
        for (n in nodes.values) if (n.state == NodeState.UNHEALTHY) wake = minOf(wake, maxOf(0L, n.machine.cooldownUntil - now))
        return wake.coerceAtLeast(0L)
    }

    // ---------------------------------------------------------------- core loop

    private fun drive(now: Long): List<AutoAction> {
        val out = ArrayList<AutoAction>()
        if (phase == AutoPhase.IDLE) return out

        for (n in nodes.values) record(n.machine.onTick(now), n.metrics)
        val wasGloballyDegraded = net.degraded
        if (evaluateNetwork(now)) onGlobalDegradation(now)
        else if (wasGloballyDegraded && !net.degraded) policy.startWarmup(now)

        pool.rebuild(nodes.values, scoring, config.strategy, conn.bestNode, config.failover.standbyCount, now, liveGates = warmGates)
        if (pendingApply == null && now >= applyBackoffUntil) decide(now, out)
        if (pendingApply != null) phase = AutoPhase.RECONNECTING

        if (!net.offline) {
            val ctx = probeContext(now)
            val slots = (config.health.maxConcurrentProbes - scheduler.inFlightCount()).coerceAtLeast(0)
            for ((g, prio) in scheduler.pollDue(now, nodes.values, pool, ctx, slots)) {
                recordProbeIssued(g, prio, ctx, now)
                probeTraffic.onIssued(g, now)
                scheduler.onIssued(g)
                nodes[g]?.machine?.markChecking(now)?.let(::logState)
                out.add(AutoAction.Probe(g, prio, timeoutFor(g, prio), generation))
            }
            counters.advance(now, ctx.factor, screenOn, false)
        } else {
            counters.advance(now, Double.NaN, screenOn, true)
        }
        updatePoolGauge()

        if (phase == AutoPhase.PROBING && conn.bestNode != null && nodes[conn.bestNode]?.state == NodeState.HEALTHY) phase = AutoPhase.MONITORING
        if (phase == AutoPhase.CONNECTED && now - (lastSwitch?.atMs ?: now) > 2_000) phase = AutoPhase.MONITORING
        if (phase == AutoPhase.REVALIDATE && conn.bestNode != null && nodes[conn.bestNode]?.state == NodeState.HEALTHY) phase = AutoPhase.MONITORING
        return out
    }

    private fun decide(now: Long, out: MutableList<AutoAction>) {
        val best = conn.bestNode
        val bestNode = best?.let(nodes::get)

        if (failover.attempt != null && bestNode?.state == NodeState.HEALTHY && bestNode.metrics.consecutiveFailures == 0) {
            failover.cancel()
        }

        // Failover may start before the state machine reaches DEGRADED (three failures), independent of the normal 5s health tier:
        //  - LEGACY: one failed probe with a fresh standby, or two consecutive failures.
        //  - WARM: one DEFINITIVE failure (REFUSED/RESET/HANDSHAKE) with a standby that has a live sample this session; a single TIMEOUT
        //    is not enough, it needs a second consecutive failure (the FAILURE_RECHECK probe) or a DEGRADED/UNHEALTHY/... state.
        if (bestNode != null && failover.attempt == null && failover.canStart(now) && !net.suppressingFailures(now) && !failover.inStorm(now)) {
            val freshStandbyAvailable = pool.healthyRanked.any { candidate ->
                candidate.guid != best &&
                    candidate.lastOutcomeOk &&
                    candidate.liveSamples >= (if (warmGates) 1 else 2) &&
                    now - candidate.lastSampleAt <= config.failover.freshSampleMs
            }
            val failureCount = bestNode.metrics.consecutiveFailures
            val fastFailure = if (warmGates) {
                failureCount == 1 && freshStandbyAvailable && bestNode.metrics.lastFailureKind()?.isDefinitive == true
            } else {
                failureCount >= 1 && freshStandbyAvailable
            }
            val hardFailure = bestNode.state == NodeState.DEGRADED ||
                bestNode.state == NodeState.UNHEALTHY ||
                bestNode.state == NodeState.COOLDOWN ||
                bestNode.state == NodeState.RECOVERING ||
                bestNode.metrics.consecutiveFailures >= 2 ||
                fastFailure
            if (hardFailure) {
                val why = if (fastFailure && bestNode.metrics.consecutiveFailures == 1) {
                    "active node failed once; fresh healthy standby available"
                } else if (bestNode.metrics.consecutiveFailures >= 2) {
                    "${bestNode.metrics.consecutiveFailures} consecutive failures"
                } else {
                    "${bestNode.state.name.lowercase()}: ${stateLog.lastOrNull { it.guid == best }?.reason ?: "failing"}"
                }
                failover.begin(best, why, now)
                counters.onFailoverTriggered(now)
                phase = AutoPhase.DEGRADED
            }
        }

        if (failover.attempt != null) {
            phase = AutoPhase.FAILOVER
            val a = failover.attempt!!
            val candidates = pool.healthyRanked + pool.unprovenRanked
            when (val step = failover.step(now, candidates)) {
                is FailoverManager.Step.Switch -> {
                    pendingApply = AutoAction.ApplyBest(step.to, best, SwitchKind.FAILOVER, "${a.reason}; ${step.reason}")
                    pendingTrace = "${traceNode("from", best, now)} | ${traceNode("to", step.to, now)} | failover failedCandidates=${a.failedCandidates.size}${if (warmGates) " failKind=${bestNode?.metrics?.lastFailureKind()?.name ?: "-"}" else ""}"
                    out.add(pendingApply!!)
                }
                is FailoverManager.Step.Verify -> step.guids.forEach { requestPriority(it, PriorityCause.FAILOVER_VERIFY, now) }
                is FailoverManager.Step.Exhausted -> {
                    // WARM: a verify probe that timed out sooner than the node's own cold timeout is no proof that the node is dead.
                    val deadCandidates = if (warmGates) a.failedCandidates.count { countsAsDeadCandidate(it) } else a.failedCandidates.size
                    if (deadCandidates >= 2) {
                        val wasDegraded = net.degraded
                        net.forceRaise(now)
                        if (!wasDegraded) onDetectorFlip(now, false, signalNodeCount(), 0L)
                        onGlobalDegradation(now)
                    }
                    failover.rearm(now)
                    phase = AutoPhase.DEGRADED
                }
                else -> Unit
            }
            return
        }

        val ranked = pool.healthyRanked
        val warm = policy.isWarmup(now)
        val minHealthy = if (warm) 0L else config.switching.minHealthyBeforePromoteMs
        val minSamples = if (warm) minOf(config.switching.minSamplesBeforePromote, 2) else config.switching.minSamplesBeforePromote
        val challenger = ranked
            .asSequence()
            .filter { it.guid != best }
            .filter { nodes[it.guid]?.needsRevalidation != true }       // Step 4b: not promoted on pre-event samples
            .filter { it.healthyForMs >= minHealthy && it.liveSamples >= minSamples && it.lastOutcomeOk }
            .firstOrNull()
        val bestRanked = bestNode?.let { rankedOf(it, now) }
        val verdict = policy.evaluate(
            PolicyEngine.Input(
                now = now,
                best = bestRanked,
                challenger = challenger,
                frozen = net.suppressingFailures(now) || failover.inStorm(now),
                stableExit = config.stableExit,
                disruptive = disruptive,
                idle = conn.isIdle(now),
            )
        )
        if (verdict is PolicyEngine.Verdict.Switch) {
            val kind = if (verdict.initial) SwitchKind.INITIAL else SwitchKind.PERFORMANCE
            phase = AutoPhase.SELECTING
            pendingApply = AutoAction.ApplyBest(verdict.to, best, kind, verdict.reason)
            pendingTrace = "${traceNode("from", best, now)} | ${traceNode("to", verdict.to, now)} | confirmations=${policy.confirmationCount} warmup=${policy.isWarmup(now)} disruptive=$disruptive"
            out.add(pendingApply!!)
        }
    }

    private fun onGlobalDegradation(now: Long) {
        val keep = config.health.keepHealthyOnGlobalDegradation
        if (keep && !net.degraded) {
            // Step 4b: the detector CLEARED via the max-hold / no-evidence path. Like the normal clear it only restarts the warmup;
            // nodes are not reset a second time (they were handled when the detector raised).
            log("network-wide detector cleared (no-evidence path): nodes are NOT reset again, warmup restarted")
            policy.startWarmup(now)
            return
        }
        counters.onGlobalDegradation(now, raised = net.degraded)
        for (n in nodes.values) if (isSignalNode(n.guid, n.state)) signalMemory.add(n.guid)
        val since = net.degradedSince.takeIf { it > 0L } ?: now
        var resets = 0
        var kept = 0
        for (n in nodes.values) {
            if (n.machine.state != NodeState.UNKNOWN) {
                n.metrics.forgiveFailuresSince(since)
                if (keep && n.machine.state == NodeState.HEALTHY) {
                    // Step 4b: keep state and metrics, but do not trust the pre-event samples any more.
                    n.needsRevalidation = true
                    kept++
                    continue
                }
                resets++
                record(n.machine.resetForNetworkDegradation(now, "network-wide degradation; quality retained"), n.metrics)
            }
        }
        counters.onNodesReset(now, raised = net.degraded, nodes = resets)
        if (kept > 0) counters.onNodesKept(now, kept)
        if (keep) log("network-wide degradation handler: $kept HEALTHY node(s) kept (marked for revalidation), $resets other node(s) reset to UNKNOWN, failover cancelled, policy reset + warmup")
        else if (resets > 0) log("network-wide degradation handler: $resets node(s) reset to UNKNOWN (${if (net.degraded) "after a raise" else "detector already cleared"}), failover cancelled, policy reset + warmup")
        failover.cancel()
        policy.reset()
        policy.startWarmup(now)
    }

    /** evaluate() plus the observability and the one-off budget refill when it CLEARS. Behavior of the detector itself is untouched. */
    private fun evaluateNetwork(now: Long): Boolean {
        val was = net.degraded
        val sinceBefore = net.degradedSince
        val witnesses = signalNodeCount()
        val r = net.evaluate(now, witnesses)
        if (was != net.degraded) onDetectorFlip(now, was, witnesses, if (was) now - sinceBefore else 0L)
        return r
    }

    private fun onDetectorFlip(now: Long, wasDegraded: Boolean, witnesses: Int, heldMs: Long) {
        if (net.degraded) {
            val numbers = if (net.lastRaiseSide == "failover-exhausted") "two failover candidates failed"
            else "failures=${net.diagFailures}/${net.diagDistinct} ratio=${"%.2f".format(net.diagRatio)} dense=${net.diagDense} surged=${net.diagSurged}/${net.diagDistinct} surgeRatio=${"%.2f".format(net.diagSurgeRatio)}"
            log("network-wide detector RAISED: side=${net.lastRaiseSide} $numbers witnesses=$witnesses (min ${config.network.minNodes})")
        } else {
            counters.onDetectorCleared(now)
            log("network-wide detector CLEARED: reason=${net.lastClearReason} heldMs=$heldMs witnesses=$witnesses")
            if (config.health.refillBurstOnDetectorClear && !net.offline) {
                scheduler.refillBurst()
                counters.onBurstRefillAfterClear(now)
                log("probe budget refilled once after the clear (${config.health.coldBurst} tokens)")
            }
        }
    }

    private fun traceNode(label: String, guid: String?, now: Long): String {
        val n = guid?.let { nodes[it] } ?: return "$label=<none>"
        val r = rankedOf(n, now)
        val sample = if (r.lastSampleAt > 0) "${(now - r.lastSampleAt) / 1000}s ago" else "never"
        return "$label=${n.guid} lat=${"%.0f".format(r.effLatencyMs)}ms score=${"%.0f".format(r.score)} state=${r.state.name} healthy=${r.healthyForMs / 1000}s samples=${r.samples}${if (warmGates) " live=${r.liveSamples}" else ""} lastSample=$sample"
    }

    private fun updatePoolGauge() {
        var h = 0; var u = 0; var c = 0; var o = 0; var rv = 0
        for (n in nodes.values) {
            if (n.needsRevalidation) rv++
            when (n.state) {
                NodeState.HEALTHY -> h++
                NodeState.UNKNOWN -> u++
                NodeState.CHECKING -> c++
                else -> o++
            }
        }
        counters.setPoolGauge(h, u, c, o, rv)
    }

    /** Diagnostics only: classify and count a probe that is about to be launched. Must not influence decisions. */
    private fun recordProbeIssued(guid: String, priority: Boolean, ctx: ProbeContext, now: Long) {
        val node = nodes[guid] ?: return
        val kind = when {
            priority -> {
                val p = pendingCause.remove(guid)
                val cause = if (p != null && now - p.at <= PRIORITY_CAUSE_EXPIRY_MS) p.cause else PriorityCause.OTHER
                counters.onPriorityProbeIssued(now, cause)
                if (cause == PriorityCause.FAILOVER_VERIFY) ProbeKind.FAILOVER_VERIFY else ProbeKind.PRIORITY
            }
            node.state == NodeState.COOLDOWN -> ProbeKind.COOLDOWN
            else -> ProbeKind.SCHEDULED
        }
        val tier = scheduler.tierOf(node, pool, ctx)
        counters.onProbeIssued(now, pool.roleOf(guid), tier, kind, ctx.screenOn, scheduler.drewTokenInLastPoll(guid))
        if (tier == ProbeTier.ACTIVE) counters.onActiveProbe(now, guid in ctx.carrying, guid in ctx.rateCarrying, ctx.screenOn)
    }

    private val warmGates: Boolean get() = config.health.probeMode == ProbeMode.WARM

    /** Timeout derived from the node's cold-chain EWMA (the only kind of probe that can be as slow as a full handshake). */
    private fun coldTimeoutFor(guid: String): Long? {
        val m = nodes[guid]?.metrics ?: return null
        if (!m.hasCold()) return null
        return (m.ewmaColdMs * config.health.timeoutRttMultiple).toLong()
            .coerceIn(config.health.minProbeTimeoutMs, config.health.probeTimeoutMs)
    }

    private fun countsAsDeadCandidate(guid: String): Boolean {
        val m = nodes[guid]?.metrics ?: return true
        if (m.lastFailureKind() != FailureKind.TIMEOUT) return true
        return timeoutFor(guid, true) >= timeoutFor(guid, false)
    }

    private fun timeoutFor(guid: String, priority: Boolean): Long {
        if (warmGates) {
            val cold = coldTimeoutFor(guid)
            if (priority) return maxOf(config.health.priorityProbeTimeoutMs, cold ?: 0L).coerceAtMost(config.health.probeTimeoutMs)
            return cold ?: config.health.probeTimeoutMs
        }
        if (priority) return config.health.priorityProbeTimeoutMs
        val m = nodes[guid]?.metrics ?: return config.health.probeTimeoutMs
        if (!m.hasRtt()) return config.health.probeTimeoutMs
        return (m.effectiveLatencyMs() * config.health.timeoutRttMultiple).toLong()
            .coerceIn(config.health.minProbeTimeoutMs, config.health.probeTimeoutMs)
    }

    private fun probeContext(now: Long): ProbeContext {
        val recent = probeOutcomes.filter { now - it.first <= 30_000 }
        val failRatio = if (recent.size < 5) 0.0 else recent.count { !it.second }.toDouble() / recent.size
        val factor = AdaptiveProbing.factor(net.degraded, net.inChangeGrace(now), failRatio, now - lastInstabilityAt)
        val rateCarrying = if (!screenOn && config.health.screenOffCarryingByRateEnabled)
            conn.rateCarrying(now, config.health.screenOffCarryingWindowMs, config.health.screenOffCarryingMinBytesPerSec) else emptySet()
        return ProbeContext(factor, screenOn, conn.carrying(now), net.offline, powerSave, net.degraded, rateCarrying)
    }

    private fun rankedOf(n: AutoNode, now: Long): RankedNode {
        val s = scoring.score(n.metrics, n.state, now, config.strategy)
        return RankedNode(
            n.guid, s.total, s.effectiveLatencyMs, n.state,
            if (n.machine.healthySince > 0) now - n.machine.healthySince else 0L,
            n.metrics.sampleCount, if (n.needsRevalidation) 0L else n.metrics.lastSampleAt, n.metrics.lastOutcomeOk, n.machine.failedFirstChecks,
            liveSamples = if (warmGates) n.metrics.liveSampleCount else n.metrics.sampleCount,
        )
    }

    private fun record(c: StateChange?, @Suppress("UNUSED_PARAMETER") m: NodeMetrics) {
        if (c == null) return
        logState(c)
        if (c.to == NodeState.HEALTHY || c.to == NodeState.UNHEALTHY) signalMemory.remove(c.guid)
        // Step 2b: a dead / cold / unproven server tripping its own breaker is not instability of the connection.
        if ((c.to == NodeState.DEGRADED || c.to == NodeState.UNHEALTHY) && isSignalRole(c.guid)) lastInstabilityAt = c.atMs
    }

    /** Role-based (as of the last pool rebuild, i.e. before the transition): the active node or a HOT/WARM standby. */
    private fun isSignalRole(guid: String): Boolean {
        if (guid == conn.bestNode) return true
        val role = pool.roleOf(guid)
        return role == NodeRole.HOT_STANDBY || role == NodeRole.WARM_STANDBY
    }

    /**
     * Whether a probe result of [guid] (state BEFORE the result is applied) is evidence about the user's network:
     * the active node (unless its circuit is open) or a HEALTHY HOT/WARM standby. Everything else is evidence about
     * one server only.
     */
    private fun isSignalNode(guid: String, state: NodeState): Boolean =
        if (guid == conn.bestNode) state != NodeState.UNHEALTHY && state != NodeState.COOLDOWN
        else if (state == NodeState.HEALTHY) isSignalRole(guid)
        else (state == NodeState.UNKNOWN || state == NodeState.CHECKING) && guid in signalMemory

    /** How many nodes can currently act as network witnesses (the detector refuses to raise below its minimum). */
    private fun signalNodeCount(): Int {
        var n = 0
        for (node in nodes.values) if (isSignalNode(node.guid, node.state)) n++
        return n
    }

    private fun logState(c: StateChange) {
        stateLog.add(c)
        while (stateLog.size > 50) stateLog.removeFirst()
    }

    // ---------------------------------------------------------------- status

    fun status(now: Long): AutoStatus {
        val best = conn.bestNode
        val n = best?.let(nodes::get)
        val score = n?.let { scoring.score(it.metrics, it.state, now, config.strategy).total }
        val grade = when {
            n == null -> HealthGrade.UNKNOWN
            n.state == NodeState.UNHEALTHY || n.state == NodeState.COOLDOWN -> HealthGrade.DOWN
            n.state == NodeState.UNKNOWN || n.state == NodeState.CHECKING -> HealthGrade.UNKNOWN
            score == null -> HealthGrade.UNKNOWN
            score >= 85 -> HealthGrade.EXCELLENT
            score >= 70 -> HealthGrade.GOOD
            score >= 50 -> HealthGrade.FAIR
            else -> HealthGrade.POOR
        }
        val standby = pool.healthyRanked.firstOrNull { it.guid != best }?.guid
        // WARM: restored (seeded) numbers are history, not a measurement of this session: show "—" until the first live sample.
        val live = n?.metrics?.takeIf { !warmGates || it.liveSampleCount >= 1 }
        // WARM: latency/jitter are shown only from a WARM sample of this session (a cold-chain RTT is not what the user feels);
        // the cold-only fallback in NodeMetrics stays for internal ranking.
        val shown = n?.metrics?.takeIf { !warmGates || it.hasWarmSamples() }
        return AutoStatus(
            phase = phase,
            currentGuid = best,
            currentState = n?.state,
            latencyMs = shown?.takeIf(NodeMetrics::hasRtt)?.ewmaRttMs?.toLong(),
            jitterMs = shown?.jitterMs?.toLong(),
            lossPercent = live?.lossRatio()?.times(100.0),
            health = grade,
            standbyGuid = standby,
            failovers = failoverCount,
            lastSwitchAtMs = lastSwitch?.atMs ?: 0L,
            lastSwitch = lastSwitch,
            globalDegraded = net.degraded,
            poolSize = nodes.size,
            healthyCount = pool.healthyCount(),
            strategy = config.strategy,
            stableExit = config.stableExit,
            events = events.toList(),
        )
    }

    fun snapshots(elapsedNowMs: Long, wallNowMs: Long): Map<String, NodeSnapshot> =
        nodes.values.filter { it.metrics.hasRtt() }.associate { it.guid to it.metrics.toSnapshot(elapsedNowMs, wallNowMs) }
}
