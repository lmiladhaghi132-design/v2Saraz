package com.v2ray.ang.core.autoengine

import com.v2ray.ang.dto.entities.ServerHealthRecord

/**
 * Pure mutation helpers for [ServerHealthRecord].
 *
 * Kept separate from [HealthScoring] and from [ServerHealthRecord] itself so
 * that "how a record is built up over time" and "how a record is turned into
 * a score" can be tested and tuned independently. Every function here takes
 * the current record and returns a new one (no hidden state, no MMKV, no
 * Android) so callers (RealPingWorkerService results, live-connection
 * signals, traffic-stat sampling) can all funnel through the same logic
 * regardless of where the signal came from.
 */
object HealthRecordUpdater {

    /** EMA smoothing factor: higher = more weight on the newest sample.
     *  0.35 means roughly the last ~5 samples dominate the running average,
     *  which is enough to smooth out one-off noise without making the
     *  record slow to reflect a real, sustained change. */
    private const val LATENCY_EMA_ALPHA = 0.35
    private const val JITTER_EMA_ALPHA = 0.35

    /**
     * Record a successful measurement (idle probe or live connection).
     * [latencyMs] must be a real, non-negative measurement.
     */
    fun recordSuccess(record: ServerHealthRecord, latencyMs: Long, now: Long, isLiveConnection: Boolean = false): ServerHealthRecord {
        val safeLatency = latencyMs.coerceAtLeast(0L).toDouble()
        val previousLatency = record.latencyMs
        val newLatency = if (previousLatency < 0.0) {
            safeLatency // first ever sample: no history to blend with
        } else {
            ema(previousLatency, safeLatency, LATENCY_EMA_ALPHA)
        }
        val sampleJitter = if (previousLatency >= 0.0) kotlin.math.abs(safeLatency - previousLatency) else 0.0
        val newJitter = ema(record.latencyJitterMs, sampleJitter, JITTER_EMA_ALPHA)

        return record.copy(
            latencyMs = newLatency,
            latencyJitterMs = newJitter,
            successCount = record.successCount + 1,
            consecutiveFailures = 0,
            lastTestTime = now,
            lastConnectedTime = if (isLiveConnection) now else record.lastConnectedTime,
            sampleCount = record.sampleCount + 1,
        )
    }

    /**
     * Record a failed measurement. [timeout] and [handshakeError] are not
     * mutually exclusive signals in principle, but callers should generally
     * classify a given failure as one or the other for clean bookkeeping.
     */
    fun recordFailure(
        record: ServerHealthRecord,
        now: Long,
        timeout: Boolean = false,
        handshakeError: Boolean = false,
    ): ServerHealthRecord {
        return record.copy(
            failureCount = record.failureCount + if (!timeout) 1 else 0,
            timeoutCount = record.timeoutCount + if (timeout) 1 else 0,
            handshakeErrorCount = record.handshakeErrorCount + if (handshakeError) 1 else 0,
            consecutiveFailures = record.consecutiveFailures + 1,
            lastTestTime = now,
            lastFailureTime = now,
            sampleCount = record.sampleCount + 1,
        )
    }

    /** Attach a real throughput sample gathered while this server actually
     *  carried live traffic (see CoreServiceManager.queryAllOutboundTrafficStats). */
    fun recordThroughput(record: ServerHealthRecord, downloadKbps: Double, uploadKbps: Double, now: Long): ServerHealthRecord {
        return record.copy(
            downloadKbps = if (record.downloadKbps == null) downloadKbps else ema(record.downloadKbps!!, downloadKbps, LATENCY_EMA_ALPHA),
            uploadKbps = if (record.uploadKbps == null) uploadKbps else ema(record.uploadKbps!!, uploadKbps, LATENCY_EMA_ALPHA),
            lastConnectedTime = now,
        )
    }

    /**
     * Updates [ServerHealthRecord.throughputAnomalyCount] from one real
     * throughput sample. This is a distinct signal from [recordThroughput]'s
     * raw EMA numbers (which are absolute and not comparable across users'
     * baseline bandwidth) — it only fires when health data says "this looks
     * fine" (recent successes, no active failure streak) yet the measured
     * rate is near zero, which is a specific, self-relative anomaly rather
     * than a judgment about what throughput "should" be.
     *
     * @param recentPingSuccess Whether this server's own health signals
     *   (typically `record.consecutiveFailures == 0`) currently say it's
     *   healthy — the anomaly only means something when paired with "and yet
     *   pings still succeed."
     * @param anomalyThresholdKbps Download rate at/below which a sample counts
     *   as anomalous. Deliberately tiny (a handful of kbps) — this is meant to
     *   catch "essentially nothing is getting through," not "this connection
     *   is merely slow."
     */
    fun recordThroughputAnomalySample(
        record: ServerHealthRecord,
        downloadKbps: Double,
        recentPingSuccess: Boolean,
        anomalyThresholdKbps: Double = 5.0,
        maxAnomalyCount: Int = 5,
    ): ServerHealthRecord {
        val isAnomalous = recentPingSuccess && downloadKbps <= anomalyThresholdKbps
        val nextCount = if (isAnomalous) {
            (record.throughputAnomalyCount + 1).coerceAtMost(maxAnomalyCount)
        } else {
            // One good sample decays the count rather than clearing it outright,
            // mirroring how consecutiveFailures/jitter elsewhere favor recent
            // trends over any single sample, in either direction.
            (record.throughputAnomalyCount - 1).coerceAtLeast(0)
        }
        return record.copy(throughputAnomalyCount = nextCount)
    }

    private fun ema(previous: Double, sample: Double, alpha: Double): Double =
        alpha * sample + (1 - alpha) * previous
}
