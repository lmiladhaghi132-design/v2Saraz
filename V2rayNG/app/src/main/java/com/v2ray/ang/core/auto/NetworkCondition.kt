package com.v2ray.ang.core.auto

import kotlin.math.max

/** Distinguishes user-network outages/surges from a single bad server. */
class NetworkConditionDetector(private val cfg: NetworkConfig = NetworkConfig()) {
    data class Obs(val at: Long, val ok: Boolean, val rtt: Double, val baseline: Double)

    private val history = HashMap<String, ArrayDeque<Obs>>()
    var degraded: Boolean = false
        private set
    var offline: Boolean = false
    var degradedSince: Long = 0L
        private set
    private var changeAt: Long = Long.MIN_VALUE / 4

    fun reset() {
        degraded = false
        offline = false
        degradedSince = 0L
        changeAt = Long.MIN_VALUE / 4
        history.clear()
    }

    fun setOffline(value: Boolean, now: Long) {
        if (offline == value) return
        offline = value
        degraded = false
        degradedSince = 0L
        history.clear()
        changeAt = now
    }

    fun onNetworkChanged(now: Long) {
        changeAt = now
        degraded = false
        degradedSince = 0L
        history.clear()
    }

    fun inChangeGrace(now: Long): Boolean = now - changeAt <= cfg.changeGraceMs

    /**
     * [eligible] = the probe came from the active node or a HOT/WARM standby that was healthy (see AutoCore.isSignalNode).
     * Probes of dead / COOLDOWN / UNHEALTHY / EXCLUDED / cold / unproven nodes say something about THAT server, not about
     * the user's network, so they are kept out of the failure side and the surge side entirely. The only exception: while the
     * detector is degraded, a plain success of any node is kept as recovery evidence (without a baseline, so it can never
     * count as a surge) so the existing clear logic is not starved after a real outage.
     */
    fun record(guid: String, now: Long, ok: Boolean, rtt: Double, baseline: Double, eligible: Boolean = true) {
        if (offline) return
        if (!eligible && !(ok && degraded)) return
        val q = history.getOrPut(guid) { ArrayDeque() }
        q.add(Obs(now, ok, rtt, if (eligible) baseline else Double.NaN))
        while (q.isNotEmpty() && now - q.first().at > cfg.windowMs) q.removeFirst()
    }

    /**
     * [eligibleNodes] = how many nodes can currently act as network witnesses (active + healthy HOT/WARM). Below
     * cfg.minNodes the detector must not RAISE (too little evidence that it is not just a few servers). Thresholds,
     * windows and the clear logic are unchanged.
     */
    // ---- observability only (Step 3b): numbers of the latest evaluation and why the state last flipped
    var diagDistinct = 0; private set
    var diagFailures = 0; private set
    var diagRatio = 0.0; private set
    var diagDense = false; private set
    var diagSurged = 0; private set
    var diagSurgeRatio = 0.0; private set
    var diagEligible = 0; private set
    /** "failure", "surge" or "failure+surge" for the last raise; "failover-exhausted" for forceRaise. */
    var lastRaiseSide: String = ""; private set
    /** Why the last clear happened. */
    var lastClearReason: String = ""; private set

    fun evaluate(now: Long, eligibleNodes: Int = Int.MAX_VALUE): Boolean {
        diagEligible = eligibleNodes
        if (offline) {
            val changed = degraded
            if (changed) lastClearReason = "went offline"
            degraded = false
            degradedSince = 0L
            return changed
        }
        val latest = history.mapValuesNotNull(now) ?: return clearIfNeeded(now)
        val distinct = latest.size
        val minNodes = minOf(cfg.minNodes.coerceAtLeast(2), distinct)
        if (minNodes < 2) return clearIfNeeded(now)

        val failures = latest.values.count { !it.ok }
        val ratio = failures.toDouble() / distinct
        val failureTimes = latest.values.filter { !it.ok }.map { it.at }.sorted()
        val denseFailures = failureTimes.size >= minNodes &&
            failureTimes.last() - failureTimes.first() <= cfg.simultaneousWindowMs

        val surged = latest.values.count { it.ok && !it.baseline.isNaN() && it.rtt >= max(it.baseline * cfg.surgeFactor, it.baseline + cfg.surgeMinExtraMs) }
        val surgeRatio = surged.toDouble() / distinct

        val canRaise = eligibleNodes >= cfg.minNodes
        val shouldRaise = canRaise && (
            (failures >= minNodes && ratio >= cfg.outageFailureRatio && denseFailures) ||
                (surged >= minNodes && surgeRatio >= cfg.surgeNodeRatio)
            )
        val shouldClear = ratio <= cfg.clearFailureRatio
        diagDistinct = distinct; diagFailures = failures; diagRatio = ratio; diagDense = denseFailures
        diagSurged = surged; diagSurgeRatio = surgeRatio

        return if (!degraded && shouldRaise) {
            val failureSide = failures >= minNodes && ratio >= cfg.outageFailureRatio && denseFailures
            val surgeSide = surged >= minNodes && surgeRatio >= cfg.surgeNodeRatio
            lastRaiseSide = if (failureSide && surgeSide) "failure+surge" else if (failureSide) "failure" else "surge"
            degraded = true
            degradedSince = now
            true
        } else if (degraded && shouldClear && !inChangeGrace(now)) {
            lastClearReason = "failure ratio ${"%.2f".format(ratio)} <= clear threshold ${cfg.clearFailureRatio}"
            degraded = false
            degradedSince = 0L
            false
        } else if (degraded && now - degradedSince > cfg.maxHoldMs && shouldClear) {
            lastClearReason = "max hold exceeded, ratio ${"%.2f".format(ratio)}"
            degraded = false
            degradedSince = 0L
            false
        } else false
    }

    fun forceRaise(now: Long) {
        if (!degraded) lastRaiseSide = "failover-exhausted"
        degraded = true
        if (degradedSince == 0L) degradedSince = now
    }

    fun suppressingFailures(now: Long): Boolean = offline || degraded || inChangeGrace(now)

    private fun clearIfNeeded(now: Long): Boolean {
        if (degraded && !inChangeGrace(now) && now - degradedSince > cfg.maxHoldMs) {
            lastClearReason = "max hold exceeded, no recent probe evidence from enough nodes"
            degraded = false
            degradedSince = 0L
            return true
        }
        return false
    }

    private fun HashMap<String, ArrayDeque<Obs>>.mapValuesNotNull(now: Long): Map<String, Obs>? {
        val out = LinkedHashMap<String, Obs>()
        for ((guid, q) in this) {
            while (q.isNotEmpty() && now - q.first().at > cfg.windowMs) q.removeFirst()
            q.lastOrNull()?.let { if (now - it.at <= cfg.windowMs) out[guid] = it }
        }
        return if (out.isEmpty()) null else out
    }
}
