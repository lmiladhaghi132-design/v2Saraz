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

    fun record(guid: String, now: Long, ok: Boolean, rtt: Double, baseline: Double) {
        if (offline) return
        val q = history.getOrPut(guid) { ArrayDeque() }
        q.add(Obs(now, ok, rtt, baseline))
        while (q.isNotEmpty() && now - q.first().at > cfg.windowMs) q.removeFirst()
    }

    fun evaluate(now: Long): Boolean {
        if (offline) {
            val changed = degraded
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

        val shouldRaise = (failures >= minNodes && ratio >= cfg.outageFailureRatio && denseFailures) ||
            (surged >= minNodes && surgeRatio >= cfg.surgeNodeRatio)
        val shouldClear = ratio <= cfg.clearFailureRatio

        return if (!degraded && shouldRaise) {
            degraded = true
            degradedSince = now
            true
        } else if (degraded && shouldClear && !inChangeGrace(now)) {
            degraded = false
            degradedSince = 0L
            false
        } else if (degraded && now - degradedSince > cfg.maxHoldMs && shouldClear) {
            degraded = false
            degradedSince = 0L
            false
        } else false
    }

    fun forceRaise(now: Long) {
        degraded = true
        if (degradedSince == 0L) degradedSince = now
    }

    fun suppressingFailures(now: Long): Boolean = offline || degraded || inChangeGrace(now)

    private fun clearIfNeeded(now: Long): Boolean {
        if (degraded && !inChangeGrace(now) && now - degradedSince > cfg.maxHoldMs) {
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
