package com.v2ray.ang.core.auto

/** Why a probe was launched. Exactly one kind per probe. */
enum class ProbeKind {
    /** Normal interval-driven probe. */
    SCHEDULED,

    /** Out-of-schedule probe: wake-on-use, screen-on revalidation, stall suspicion, re-check after a failure. */
    PRIORITY,

    /** Priority probe requested by an in-progress failover to verify a stale candidate. */
    FAILOVER_VERIFY,

    /** Trial probe of a node whose circuit breaker is in COOLDOWN. */
    COOLDOWN,
}

/**
 * Why an out-of-schedule (priority) probe was requested. One probe is attributed to ONE cause: if several requests for the
 * same node coincide before the probe is issued, the first one wins (a FAILOVER_VERIFY request always takes over).
 */
enum class PriorityCause {
    /** Real traffic started after an idle period and the node's last sample is older than 4 s. */
    WAKE_ON_USE,

    /** Passive monitor: data goes up, nothing comes back (suspected black hole). */
    STALL_SUSPECT,

    /** The active node just failed a probe: immediate second opinion. */
    FAILURE_RECHECK,

    /** The screen turned on: revalidate the active node at once. */
    SCREEN_ON,

    /** A failover asked for a fresh sample of a candidate. */
    FAILOVER_VERIFY,

    /** Priority probe without a recorded cause (request older than the priority expiry). Should stay 0. */
    OTHER,
}

/** Result of a probe as seen by the core. FailureKind names are reused; STALE_DROPPED = result ignored (old generation / offline). */
enum class ProbeOutcome { OK, TIMEOUT, REFUSED, RESET, HANDSHAKE, LOSS_SPIKE, ABORTED, LOCAL_ERROR, STALE_DROPPED }

/**
 * One block of counters. Plain arrays / longs only: recording is a few array increments, no allocation,
 * no hashing, so the overhead is negligible even on the hot path.
 */
class CounterSet {
    var probes = 0L
    val probesByRole = LongArray(NodeRole.entries.size)
    val probesByKind = LongArray(ProbeKind.entries.size)

    /** Priority probes ISSUED per cause (sums to probesByKind[PRIORITY] + probesByKind[FAILOVER_VERIFY]). */
    val priorityProbesByCause = LongArray(PriorityCause.entries.size)

    /** Priority REQUESTS per cause (a request is dropped if the node is already being probed, and coalesced with others). */
    val priorityRequestsByCause = LongArray(PriorityCause.entries.size)

    /** [tier][kind] */
    val probesByTierKind = Array(ProbeTier.entries.size) { LongArray(ProbeKind.entries.size) }
    var probesScreenOff = 0L
    var probesDrewToken = 0L
    val outcomes = LongArray(ProbeOutcome.entries.size)
    var dispatchSkipped = 0L

    var snapshotWrites = 0L
    var snapshotNodeEntries = 0L

    var failoverTriggers = 0L
    var failoverApplied = 0L
    var failoverApplyFailed = 0L
    var failoverLatencySumMs = 0L
    var failoverLatencyMaxMs = 0L
    var failoverLatencyLastMs = -1L
    val switchesByKind = LongArray(SwitchKind.entries.size)

    /** Step 3: per-node stats ticks that overlapped a probe and were judged "probe only" (NOT counted as user activity). */
    /** Step 3b: detector CLEARS (any reason), node resets caused by detector raises / by the other handler runs, and clear-time budget refills. */
    var detectorClears = 0L
    var nodeResetsOnRaise = 0L
    var nodeResetsOnOther = 0L
    var burstRefillsAfterClear = 0L

    /** Step 4b: HEALTHY nodes kept (marked for revalidation) by raises; revalidated by a successful probe; demoted by a failed first probe. */
    var nodesKeptOnRaise = 0L

    /** Step 4c: ACTIVE-tier probes by the node's traffic state at issue time (screen-off ones separately). */
    var activeProbes = 0L
    var activeProbesCarrying15s = 0L
    var activeProbesRateCarrying = 0L
    var activeProbesScreenOff = 0L
    var activeProbesScreenOffCarrying15s = 0L
    var activeProbesScreenOffRateCarrying = 0L
    var revalidated = 0L
    var revalidationDemotions = 0L

    var ticksIgnoredProbeOnly = 0L
    /** Total bytes (up+down) and probes of those ignored node-ticks: bytes / probes is an OBSERVED upper bound of one probe's size. */
    var probeOnlyTickBytes = 0L
    var probeOnlyTickProbes = 0L
    var probeOnlyTickMaxBytesPerProbe = 0L
    /** Node-ticks that overlapped a probe but carried more than the probe-only ceiling (kept as real activity). */
    var ticksProbeOverlapReal = 0L

    /** Network-wide degradation handled by the core (nodes reset to UNKNOWN, failover cancelled). [raised] = detector is degraded afterwards. */
    var globalDegradationRaised = 0L
    var globalDegradationOther = 0L

    /** Milliseconds observed per adaptive-factor bucket (see [AutoCounters.FACTORS]; last slot = "other"). */
    val factorTimeMs = LongArray(AutoCounters.FACTORS.size + 1)
    var screenOffMs = 0L
    var offlineMs = 0L
    var observedMs = 0L

    fun tierTotal(t: ProbeTier): Long = probesByTierKind[t.ordinal].sum()
    fun failures(): Long = ProbeOutcome.entries.sumOf { o ->
        if (o == ProbeOutcome.OK || o == ProbeOutcome.ABORTED || o == ProbeOutcome.LOCAL_ERROR || o == ProbeOutcome.STALE_DROPPED) 0L else outcomes[o.ordinal]
    }
}

/**
 * Debug-friendly in-memory counters for the Auto probing / failover machinery.
 *
 *  - Everything is keyed on the `now` the core already passes around (elapsedRealtime-style), so the
 *    counters are fully deterministic under a fake clock.
 *  - "Since start" ([total]) and per-"day" blocks. A day is 24 h of runtime counted from [begin], not a
 *    calendar day. The last [keepDays] blocks are kept.
 *  - NOT persisted: counters reset with the Auto session (process / service restart).
 *  - Probe bytes are NOT measured. [estimatedProbeBytes] x probes is an ESTIMATE and is always labelled as such.
 *  - Single-writer: updated only from the Auto actor. Reading from another thread (debug dump) is racy but
 *    harmless: values are monotonically increasing longs.
 *  - Time-in-bucket figures are sampled when the core is driven (probe results, traffic ticks, timers), so
 *    their resolution is the gap between two drives (seconds while active, up to ~minutes when idle).
 */
class AutoCounters(
    private val estimatedProbeBytes: Long = 0L,
    private val dayMs: Long = DAY_MS,
    private val keepDays: Int = 8,
) {
    companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L

        /** Estimated outbound traffic per probe; all values remain estimates until measured. */
        const val LEGACY_COLD_PROBE_BYTES = 6_000L
        const val WARM_PROBE_BYTES = 6_000L
        const val COLD_IN_WARM_MODE_PROBE_BYTES = 6_000L

        /** Adaptive probing factors the scheduler can produce (see AdaptiveProbing.factor); anything else lands in "other". */
        val FACTORS = doubleArrayOf(0.5, 0.75, 1.0, 1.5, 2.0, 2.5, 3.0)

        fun factorBucket(f: Double): Int {
            for (i in FACTORS.indices) if (kotlin.math.abs(FACTORS[i] - f) < 1e-9) return i
            return FACTORS.size
        }

        fun outcomeOf(r: ProbeResult): ProbeOutcome =
            if (r.ok) ProbeOutcome.OK else (r.failure?.let { ProbeOutcome.valueOf(it.name) } ?: ProbeOutcome.TIMEOUT)
    }

    /** Totals since [begin]. */
    val total = CounterSet()
    private val days = LinkedHashMap<Int, CounterSet>()

    var startedAt: Long = Long.MIN_VALUE
        private set
    private var lastAdvanceAt = Long.MIN_VALUE
    private var prevFactorBucket = FACTORS.size
    private var prevScreenOn = true
    private var prevOffline = false
    private var failoverTriggerAt = Long.MIN_VALUE

    fun begin(now: Long) {
        if (startedAt == Long.MIN_VALUE) startedAt = now
    }

    fun dayIndex(now: Long): Int {
        if (startedAt == Long.MIN_VALUE) return 0
        return ((now - startedAt).coerceAtLeast(0L) / dayMs).toInt()
    }

    /** Counters of the day that contains [now] (empty block if nothing happened yet). */
    fun day(now: Long): CounterSet = dayBlock(now)

    fun retainedDays(): List<Pair<Int, CounterSet>> = days.entries.map { it.key to it.value }

    private fun dayBlock(now: Long): CounterSet {
        begin(now)
        val idx = dayIndex(now)
        val existing = days[idx]
        if (existing != null) return existing
        val fresh = CounterSet()
        days[idx] = fresh
        while (days.size > keepDays) days.remove(days.keys.first())
        return fresh
    }

    private inline fun each(now: Long, f: (CounterSet) -> Unit) {
        f(total)
        f(dayBlock(now))
    }

    // ------------------------------------------------------------------ probes

    fun onProbeIssued(now: Long, role: NodeRole, tier: ProbeTier, kind: ProbeKind, screenOn: Boolean, drewToken: Boolean) = each(now) {
        it.probes++
        it.probesByRole[role.ordinal]++
        it.probesByKind[kind.ordinal]++
        it.probesByTierKind[tier.ordinal][kind.ordinal]++
        if (!screenOn) it.probesScreenOff++
        if (drewToken) it.probesDrewToken++
    }

    fun onPriorityRequested(now: Long, cause: PriorityCause) = each(now) { it.priorityRequestsByCause[cause.ordinal]++ }

    fun onPriorityProbeIssued(now: Long, cause: PriorityCause) = each(now) { it.priorityProbesByCause[cause.ordinal]++ }

    fun onProbeOutcome(now: Long, outcome: ProbeOutcome) = each(now) { it.outcomes[outcome.ordinal]++ }

    fun onDetectorCleared(now: Long) = each(now) { it.detectorClears++ }

    fun onNodesReset(now: Long, raised: Boolean, nodes: Int) = each(now) { if (raised) it.nodeResetsOnRaise += nodes else it.nodeResetsOnOther += nodes }

    fun onBurstRefillAfterClear(now: Long) = each(now) { it.burstRefillsAfterClear++ }

    fun onActiveProbe(now: Long, carrying15s: Boolean, rateCarrying: Boolean, screenOn: Boolean) = each(now) {
        it.activeProbes++
        if (carrying15s) it.activeProbesCarrying15s++
        if (rateCarrying) it.activeProbesRateCarrying++
        if (!screenOn) {
            it.activeProbesScreenOff++
            if (carrying15s) it.activeProbesScreenOffCarrying15s++
            if (rateCarrying) it.activeProbesScreenOffRateCarrying++
        }
    }

    fun onNodesKept(now: Long, n: Int) = each(now) { it.nodesKeptOnRaise += n }

    fun onRevalidated(now: Long) = each(now) { it.revalidated++ }

    fun onRevalidationDemotion(now: Long) = each(now) { it.revalidationDemotions++ }

    // ---- gauge (current value, not cumulative): how many nodes are in which state right now
    var poolHealthy = 0; private set
    var poolUnknown = 0; private set
    var poolChecking = 0; private set
    var poolOther = 0; private set
    var poolNeedsRevalidation = 0; private set

    fun setPoolGauge(healthy: Int, unknown: Int, checking: Int, other: Int, needsRevalidation: Int = 0) {
        poolHealthy = healthy; poolUnknown = unknown; poolChecking = checking; poolOther = other; poolNeedsRevalidation = needsRevalidation
    }

    private fun poolGauge() = "healthy=$poolHealthy unknown=$poolUnknown checking=$poolChecking other=$poolOther"

    fun onDispatchSkipped(now: Long) = each(now) { it.dispatchSkipped++ }

    // ------------------------------------------------------------------ snapshots

    /** One persistSnapshots() call that wrote [nodeEntries] node snapshots. */
    fun onSnapshotWrite(now: Long, nodeEntries: Int) = each(now) {
        it.snapshotWrites++
        it.snapshotNodeEntries += nodeEntries
    }

    // ------------------------------------------------------------------ failover / switches

    fun onFailoverTriggered(now: Long) {
        failoverTriggerAt = now
        each(now) { it.failoverTriggers++ }
    }

    /** The runtime reported the result of a FAILOVER ApplyBest. Latency = trigger -> accepted (ok only). */
    fun onFailoverApplyResult(now: Long, ok: Boolean) {
        if (!ok) {
            each(now) { it.failoverApplyFailed++ }
            return
        }
        val lat = if (failoverTriggerAt == Long.MIN_VALUE) -1L else (now - failoverTriggerAt).coerceAtLeast(0L)
        failoverTriggerAt = Long.MIN_VALUE
        each(now) {
            it.failoverApplied++
            if (lat >= 0) {
                it.failoverLatencySumMs += lat
                it.failoverLatencyLastMs = lat
                if (lat > it.failoverLatencyMaxMs) it.failoverLatencyMaxMs = lat
            }
        }
    }

    /**
     * AutoCore.onGlobalDegradation ran. [raised] = the detector is in the degraded state afterwards;
     * otherwise the same handler ran because evaluate() returned true while CLEARING (max-hold timeout / offline).
     */
    fun onGlobalDegradation(now: Long, raised: Boolean) = each(now) {
        if (raised) it.globalDegradationRaised++ else it.globalDegradationOther++
    }

    /** A stats tick of one node was ignored as probe-only ([bytes] = its up+down, [probes] = probes that overlapped it). */
    fun onTickIgnoredProbeOnly(now: Long, bytes: Long, probes: Int) = each(now) {
        it.ticksIgnoredProbeOnly++
        it.probeOnlyTickBytes += bytes
        it.probeOnlyTickProbes += probes
        val per = if (probes > 0) bytes / probes else bytes
        if (per > it.probeOnlyTickMaxBytesPerProbe) it.probeOnlyTickMaxBytesPerProbe = per
    }

    fun onTickProbeOverlapReal(now: Long) = each(now) { it.ticksProbeOverlapReal++ }

    fun onSwitchApplied(now: Long, kind: SwitchKind) = each(now) { it.switchesByKind[kind.ordinal]++ }

    // ------------------------------------------------------------------ time accounting

    /**
     * Called once per core drive with the state AFTER the drive. The time since the previous call is
     * attributed to the state recorded at the previous call. [factor] is NaN while offline.
     */
    fun advance(now: Long, factor: Double, screenOn: Boolean, offline: Boolean) {
        begin(now)
        if (lastAdvanceAt != Long.MIN_VALUE) {
            val dt = (now - lastAdvanceAt).coerceAtLeast(0L)
            if (dt > 0) each(now) {
                it.observedMs += dt
                if (prevOffline) it.offlineMs += dt else it.factorTimeMs[prevFactorBucket] += dt
                if (!prevScreenOn) it.screenOffMs += dt
            }
        }
        lastAdvanceAt = now
        prevFactorBucket = if (factor.isNaN()) FACTORS.size else factorBucket(factor)
        prevScreenOn = screenOn
        prevOffline = offline
    }

    // ------------------------------------------------------------------ output

    fun estimatedBytes(probes: Long): Long = probes * estimatedProbeBytes

    private fun fmtDur(ms: Long): String {
        val s = ms / 1000
        return when {
            s < 120 -> "${s}s"
            s < 7200 -> "${s / 60}m${(s % 60).toString().padStart(2, '0')}s"
            else -> "${s / 3600}h${((s % 3600) / 60).toString().padStart(2, '0')}m"
        }
    }

    private fun fmtBytes(b: Long): String = when {
        b < 10_000 -> "${b}B"
        b < 10_000_000 -> "${b / 1000}KB"
        else -> "${b / 1_000_000}MB"
    }

    private fun factorTimes(c: CounterSet): String {
        val sb = StringBuilder()
        for (i in FACTORS.indices) {
            val ms = c.factorTimeMs[i]
            if (ms > 0) sb.append(" f").append(FACTORS[i]).append('=').append(fmtDur(ms))
        }
        val other = c.factorTimeMs[FACTORS.size]
        if (other > 0) sb.append(" fother=").append(fmtDur(other))
        return if (sb.isEmpty()) " (none)" else sb.toString()
    }

    private fun tiers(c: CounterSet): String =
        ProbeTier.entries.joinToString(",") { "${it.name.take(3)}=${c.tierTotal(it)}" }

    private fun kinds(c: CounterSet): String =
        ProbeKind.entries.joinToString(",") { "${it.name.lowercase()}=${c.probesByKind[it.ordinal]}" }

    private fun outcomesStr(c: CounterSet): String {
        val o = c.outcomes
        return "ok=${o[ProbeOutcome.OK.ordinal]} fail=${c.failures()} abort=${o[ProbeOutcome.ABORTED.ordinal]} " +
            "local=${o[ProbeOutcome.LOCAL_ERROR.ordinal]} stale=${o[ProbeOutcome.STALE_DROPPED.ordinal]}"
    }

    private fun causes(a: LongArray): String =
        PriorityCause.entries.joinToString(" ") { "${causeLabel(it)}=${a[it.ordinal]}" }

    private fun causeLabel(c: PriorityCause) = when (c) {
        PriorityCause.WAKE_ON_USE -> "wake"
        PriorityCause.STALL_SUSPECT -> "stall"
        PriorityCause.FAILURE_RECHECK -> "recheck"
        PriorityCause.SCREEN_ON -> "screenOn"
        PriorityCause.FAILOVER_VERIFY -> "verify"
        PriorityCause.OTHER -> "other"
    }

    private fun probeOnlyAvg(c: CounterSet): Long = if (c.probeOnlyTickProbes > 0) c.probeOnlyTickBytes / c.probeOnlyTickProbes else -1L

    private fun failover(c: CounterSet): String {
        val avg = if (c.failoverApplied > 0 && c.failoverLatencySumMs >= 0) c.failoverLatencySumMs / c.failoverApplied else -1L
        return "trig=${c.failoverTriggers} ok=${c.failoverApplied} applyFail=${c.failoverApplyFailed} " +
            "latMs last/avg/max=${c.failoverLatencyLastMs}/$avg/${c.failoverLatencyMaxMs}"
    }

    /** One line, safe for logcat. Estimates are marked "(est)". */
    fun summaryLine(now: Long): String {
        val t = total
        val d = day(now)
        return "counters day=${dayIndex(now)} observed=${fmtDur(t.observedMs)} | pool[${poolGauge()}] reval=$poolNeedsRevalidation keptOnRaise=${t.nodesKeptOnRaise} revalOk/demoted=${t.revalidated}/${t.revalidationDemotions} | act[total=${t.activeProbes} carry15s=${t.activeProbesCarrying15s} rate=${t.activeProbesRateCarrying} screenOff=${t.activeProbesScreenOff}/${t.activeProbesScreenOffCarrying15s}/${t.activeProbesScreenOffRateCarrying}] | probes=${t.probes} tier[${tiers(t)}] kind[${kinds(t)}] " +
            "screenOff=${t.probesScreenOff} token=${t.probesDrewToken} | prio[${causes(t.priorityProbesByCause)}] req[${causes(t.priorityRequestsByCause)}] | outcome[${outcomesStr(t)}] skipped=${t.dispatchSkipped} | " +
            "snapshots=${t.snapshotWrites}w/${t.snapshotNodeEntries}n | failover[${failover(t)}] | " +
            "netDegr raised=${t.globalDegradationRaised} other=${t.globalDegradationOther} cleared=${t.detectorClears} nodeResets raise/other=${t.nodeResetsOnRaise}/${t.nodeResetsOnOther} refillAfterClear=${t.burstRefillsAfterClear} | " +
            "probeTicks ignored=${t.ticksIgnoredProbeOnly} keptReal=${t.ticksProbeOverlapReal} obsB/probe(avg/max)=${probeOnlyAvg(t)}/${t.probeOnlyTickMaxBytesPerProbe} | " +
            "time[screenOff=${fmtDur(t.screenOffMs)} offline=${fmtDur(t.offlineMs)}${factorTimes(t)}] | " +
            "today probes=${d.probes} | bytes~${fmtBytes(estimatedBytes(t.probes))}(est, ${estimatedProbeBytes}B/probe)"
    }

    /** Multi-line report for the debug path: totals + every retained day. */
    fun report(now: Long): String {
        val sb = StringBuilder()
        fun block(title: String, c: CounterSet) {
            sb.append(title).append('\n')
            sb.append("  probes=${c.probes} byRole[")
                .append(NodeRole.entries.joinToString(",") { "${it.name.take(4)}=${c.probesByRole[it.ordinal]}" }).append("]\n")
            sb.append("  byKind[${kinds(c)}] screenOff=${c.probesScreenOff} drewToken=${c.probesDrewToken}\n")
            sb.append("  priority probes by cause [${causes(c.priorityProbesByCause)}]  requests [${causes(c.priorityRequestsByCause)}]\n")
            for (t in ProbeTier.entries) {
                val row = c.probesByTierKind[t.ordinal]
                if (row.sum() > 0) sb.append("  tier ${t.name}: ").append(ProbeKind.entries.joinToString(" ") { "${it.name.lowercase()}=${row[it.ordinal]}" }).append('\n')
            }
            sb.append("  outcomes ").append(ProbeOutcome.entries.filter { c.outcomes[it.ordinal] > 0 }.joinToString(" ") { "${it.name.lowercase()}=${c.outcomes[it.ordinal]}" }.ifEmpty { "(none)" }).append('\n')
            sb.append("  dispatchSkipped=${c.dispatchSkipped} snapshots=${c.snapshotWrites} writes / ${c.snapshotNodeEntries} node entries\n")
            sb.append("  failover ${failover(c)} switches[${SwitchKind.entries.joinToString(",") { "${it.name.lowercase()}=${c.switchesByKind[it.ordinal]}" }}]\n")
            sb.append("  probeTicks ignoredAsProbeOnly=${c.ticksIgnoredProbeOnly} keptAsRealOverlap=${c.ticksProbeOverlapReal} " +
                "observedBytesPerProbe avg/max=${probeOnlyAvg(c)}/${c.probeOnlyTickMaxBytesPerProbe} (observed in ignored ticks; includes any user bytes in them)\n")
            sb.append("  globalDegradation raised=${c.globalDegradationRaised} otherResets=${c.globalDegradationOther} cleared=${c.detectorClears} nodeResets(raise/other)=${c.nodeResetsOnRaise}/${c.nodeResetsOnOther} burstRefillsAfterClear=${c.burstRefillsAfterClear}\n")
            sb.append("  time observed=${fmtDur(c.observedMs)} screenOff=${fmtDur(c.screenOffMs)} offline=${fmtDur(c.offlineMs)}${factorTimes(c)}\n")
            sb.append("  estimated probe traffic ~${fmtBytes(estimatedBytes(c.probes))} (ESTIMATE: ${c.probes} probes x ${estimatedProbeBytes} B; not measured)\n")
        }
        sb.append("pool now: ${poolGauge()}\n")
        block("== since start (observed ${fmtDur(total.observedMs)}) ==", total)
        for ((idx, c) in retainedDays()) block("== day $idx${if (idx == dayIndex(now)) " (current)" else ""} ==", c)
        return sb.toString().trimEnd()
    }
}
