package com.v2ray.ang.core.auto

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow

/** Quality history for one node. All runtime timestamps are elapsedRealtime-style values. */
class NodeMetrics(val guid: String, private val params: ScoringParams = ScoringParams()) {
    companion object {
        const val WINDOW = 20
        private const val RTT_ALPHA = 0.3
        private const val JITTER_ALPHA = 0.25
        private const val MAX_FAILURE_EVENTS = 32
        /** Version written by toSnapshot(); seed() ignores anything older (those EWMAs were cold-chain inflated). */
        const val SNAPSHOT_SCHEMA = 2
    }

    data class TimedOutcome(val ok: Boolean, val atMs: Long)
    data class TimedFailure(val kind: FailureKind, val atMs: Long)

    var ewmaRttMs: Double = Double.NaN
        private set
    var jitterMs: Double = 0.0
        private set
    /** EWMA of cold-chain probes only; drives probe timeouts. */
    var ewmaColdMs: Double = Double.NaN
        private set
    var sampleCount: Int = 0
        private set
    /** Samples taken in THIS session (not restored by seed()); evidence gates use this, scoring confidence keeps sampleCount. */
    var liveSampleCount: Int = 0
        private set
    var consecutiveFailures: Int = 0
        private set
    var consecutiveSuccesses: Int = 0
        private set
    var lastSuccessAt: Long = 0L
        private set
    var lastFailureAt: Long = 0L
        private set
    var lastSampleAt: Long = 0L
        private set
    var lastOutcomeOk: Boolean = false
        private set

    var throughputKbps: Double? = null
        private set
    var throughputLastAt: Long = 0L
        private set

    private val rtts = ArrayDeque<Double>()
    private val outcomes = ArrayDeque<TimedOutcome>()
    private val failures = ArrayDeque<TimedFailure>()
    private var lastRtt: Double = Double.NaN
    private var warmSeen = false
    private val drops = ArrayDeque<Long>()

    /**
     * [warm] = the probe reused a connection. A sample that is not warm is a cold-chain sample: it feeds [ewmaColdMs] (timeouts) and
     * the latency/jitter/p95 statistics only while no warm sample has been seen; the first warm sample replaces those statistics.
     */
    fun recordSuccess(rttMs: Long, now: Long, warm: Boolean = false, coldMs: Long? = null) {
        val rtt = rttMs.coerceAtLeast(0L).toDouble()
        val cold = coldMs?.coerceAtLeast(0L)?.toDouble() ?: if (!warm) rtt else null
        if (cold != null) ewmaColdMs = if (ewmaColdMs.isNaN()) cold else RTT_ALPHA * cold + (1 - RTT_ALPHA) * ewmaColdMs
        if (warm && !warmSeen) {
            warmSeen = true
            ewmaRttMs = Double.NaN
            jitterMs = 0.0
            lastRtt = Double.NaN
            rtts.clear()
        }
        if (warm || !warmSeen) {
            ewmaRttMs = if (ewmaRttMs.isNaN()) rtt else RTT_ALPHA * rtt + (1 - RTT_ALPHA) * ewmaRttMs
            if (!lastRtt.isNaN()) jitterMs += JITTER_ALPHA * (abs(rtt - lastRtt) - jitterMs)
            lastRtt = rtt
            pushRtt(rtt)
        }
        pushOutcome(true, now)
        sampleCount++
        liveSampleCount++
        consecutiveSuccesses++
        consecutiveFailures = 0
        lastSuccessAt = now
        lastSampleAt = now
        lastOutcomeOk = true
    }

    fun recordPassiveSuccess(now: Long) {
        consecutiveSuccesses++
        consecutiveFailures = 0
        lastSuccessAt = now
        decayFailureLedger(now)
    }

    fun recordFailure(kind: FailureKind, now: Long) {
        if (kind == FailureKind.ABORTED || kind == FailureKind.LOCAL_ERROR) return
        pushOutcome(false, now)
        failures.add(TimedFailure(kind, now))
        while (failures.size > MAX_FAILURE_EVENTS) failures.removeFirst()
        sampleCount++
        liveSampleCount++
        consecutiveFailures++
        consecutiveSuccesses = 0
        lastFailureAt = now
        lastSampleAt = now
        lastOutcomeOk = false
        decayFailureLedger(now)
    }

    fun recordThroughput(kbps: Double, now: Long) {
        if (!kbps.isFinite() || kbps < 0.0) return
        throughputKbps = if (throughputKbps == null) kbps else 0.7 * throughputKbps!! + 0.3 * kbps
        throughputLastAt = now
    }

    fun effectiveThroughputKbps(now: Long): Double? {
        val value = throughputKbps ?: return null
        val age = (now - throughputLastAt).coerceAtLeast(0L)
        return when {
            throughputLastAt == 0L -> null
            age <= 10_000L -> value
            age >= 120_000L -> null
            else -> value * (1.0 - (age - 10_000L) / 110_000.0)
        }
    }

    fun noteDrop(now: Long) {
        drops.add(now)
        while (drops.size > 16) drops.removeFirst()
    }

    fun recentDrops(now: Long): Int = drops.count { now - it <= params.flapWindowMs }

    fun decayedPenalty(now: Long): Double {
        decayFailureLedger(now)
        if (failures.isEmpty()) return 0.0
        return failures.sumOf { f ->
            val age = (now - f.atMs).coerceAtLeast(0L).toDouble()
            f.kind.weight * 0.5.pow(age / params.failureHalfLifeMs)
        }
    }

    fun lossRatio(): Double = if (outcomes.isEmpty()) 0.0 else outcomes.count { !it.ok }.toDouble() / outcomes.size
    fun outcomeCount(): Int = outcomes.size
    fun p50(): Double = percentile(0.50)
    fun p95(): Double = percentile(0.95)

    fun effectiveLatencyMs(): Double {
        if (ewmaRttMs.isNaN()) return Double.NaN
        if (rtts.size < 5) return ewmaRttMs
        val tail = params.tailLatencyShare.coerceIn(0.0, 1.0)
        return (1 - tail) * ewmaRttMs + tail * p95()
    }

    fun hasRtt(): Boolean = !ewmaRttMs.isNaN()
    fun hasCold(): Boolean = !ewmaColdMs.isNaN()
    fun hasWarmSamples(): Boolean = warmSeen
    /** Kind of the most recent recorded failure (null if none recorded / forgiven). */
    fun lastFailureKind(): FailureKind? = failures.lastOrNull()?.kind
    fun baselineRttMs(): Double = if (rtts.size >= 3) p50() else Double.NaN

    /** Remove only failure evidence created at/after a known network outage start. */
    fun forgiveFailuresSince(outageSince: Long) {
        if (outageSince <= 0L) return
        val kept = outcomes.filterNot { !it.ok && it.atMs >= outageSince }
        outcomes.clear()
        outcomes.addAll(kept)
        failures.removeAll { it.atMs >= outageSince }

        lastFailureAt = failures.lastOrNull()?.atMs ?: 0L
        lastOutcomeOk = outcomes.lastOrNull()?.ok ?: false
        consecutiveFailures = 0
        consecutiveSuccesses = 0
        for (item in outcomes.asReversed()) {
            if (item.ok) {
                if (consecutiveFailures == 0) consecutiveSuccesses++ else break
            } else {
                if (consecutiveSuccesses == 0) consecutiveFailures++ else break
            }
        }
    }

    /** Compatibility helper used only where the exact outage boundary is unknown. */
    fun forgiveRecentFailures() {
        val boundary = lastFailureAt
        if (boundary > 0L) forgiveFailuresSince(boundary)
        else consecutiveFailures = 0
    }

    /** Forget measurements that are tied to the old network; called on an actual network change. */
    fun resetTransient() {
        ewmaRttMs = Double.NaN
        ewmaColdMs = Double.NaN
        warmSeen = false
        jitterMs = 0.0
        sampleCount = 0
        liveSampleCount = 0
        consecutiveFailures = 0
        consecutiveSuccesses = 0
        lastSuccessAt = 0L
        lastFailureAt = 0L
        lastSampleAt = 0L
        lastOutcomeOk = false
        lastRtt = Double.NaN
        rtts.clear()
        outcomes.clear()
        failures.clear()
        drops.clear()
        throughputKbps = null
        throughputLastAt = 0L
    }

    /** Restore only reasonably fresh wall-clock knowledge; never restore elapsedRealtime as-is. */
    fun seed(snapshot: NodeSnapshot, wallNowMs: Long) {
        if (snapshot.schemaVersion < SNAPSHOT_SCHEMA) return
        if (snapshot.lastSeenMs <= 0L) return
        val age = (wallNowMs - snapshot.lastSeenMs).coerceAtLeast(0L)
        if (age > 24 * 60 * 60_000L) return
        if (snapshot.ewmaRttMs >= 0 && ewmaRttMs.isNaN()) {
            ewmaRttMs = snapshot.ewmaRttMs
            jitterMs = snapshot.jitterMs.coerceAtLeast(0.0)
            if (snapshot.ewmaColdMs >= 0 && ewmaColdMs.isNaN()) ewmaColdMs = snapshot.ewmaColdMs
            sampleCount = snapshot.sampleCount.coerceIn(0, WINDOW * 4)
            val total = snapshot.sampleCount.coerceIn(0, WINDOW)
            val failuresCount = (total * snapshot.lossRatio.coerceIn(0.0, 1.0)).toInt()
            repeat(total - failuresCount) { outcomes.add(TimedOutcome(true, 0L)) }
            repeat(failuresCount) { outcomes.add(TimedOutcome(false, 0L)) }
            lastOutcomeOk = snapshot.lastFailureMs <= snapshot.lastSeenMs
            lastSampleAt = 0L // a persisted sample is not treated as fresh in the new session
            lastSuccessAt = 0L
            lastFailureAt = 0L
        }
        if (snapshot.throughputKbps != null && snapshot.throughputLastMs > 0L && wallNowMs - snapshot.throughputLastMs <= 120_000L) {
            throughputKbps = snapshot.throughputKbps
            throughputLastAt = 0L // runtime value must be re-established by live traffic
        }
    }

    /** Serialize runtime times as wall-clock times so values survive process/device restarts. */
    fun toSnapshot(elapsedNowMs: Long, wallNowMs: Long): NodeSnapshot = NodeSnapshot(
        guid = guid,
        ewmaRttMs = if (ewmaRttMs.isNaN()) -1.0 else ewmaRttMs,
        jitterMs = jitterMs,
        lossRatio = lossRatio(),
        lastSeenMs = wallTimestamp(lastSampleAt, elapsedNowMs, wallNowMs),
        lastFailureMs = wallTimestamp(lastFailureAt, elapsedNowMs, wallNowMs),
        sampleCount = sampleCount,
        throughputKbps = throughputKbps,
        throughputLastMs = wallTimestamp(throughputLastAt, elapsedNowMs, wallNowMs),
        ewmaColdMs = if (ewmaColdMs.isNaN()) -1.0 else ewmaColdMs,
        schemaVersion = SNAPSHOT_SCHEMA,
    )

    private fun wallTimestamp(elapsed: Long, elapsedNow: Long, wallNow: Long): Long {
        if (elapsed <= 0L) return 0L
        return wallNow - (elapsedNow - elapsed).coerceAtLeast(0L)
    }

    private fun decayFailureLedger(now: Long) {
        // Drop only very old events; decayed weights then naturally approach zero.
        while (failures.isNotEmpty() && now - failures.first().atMs > params.failureHalfLifeMs * 8) failures.removeFirst()
    }

    private fun pushOutcome(ok: Boolean, now: Long) {
        outcomes.add(TimedOutcome(ok, now))
        while (outcomes.size > WINDOW) outcomes.removeFirst()
    }

    private fun pushRtt(rtt: Double) {
        rtts.add(rtt)
        while (rtts.size > WINDOW) rtts.removeFirst()
    }

    private fun percentile(p: Double): Double {
        if (rtts.isEmpty()) return Double.NaN
        val sorted = rtts.sorted()
        val idx = (ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.size - 1)
        return sorted[idx]
    }
}
