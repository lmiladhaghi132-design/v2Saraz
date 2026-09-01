package com.v2ray.ang.core.autoengine

import com.v2ray.ang.dto.entities.ServerHealthRecord
import kotlin.math.max
import kotlin.math.min

/**
 * Deterministic, weighted scoring for [ServerHealthRecord]s.
 *
 * Design goals (see the architecture doc for the full rationale):
 *  - No machine learning: every number below is explainable and tunable.
 *  - Lowest ping is NOT automatically the winner — success rate and
 *    stability are weighted at least as heavily as raw latency.
 *  - A record built from a single lucky/unlucky sample must not outrank a
 *    record with a long, consistent history. That's what [confidence] is for.
 *  - Pure functions only: nothing here touches MMKV, Android, or coroutines,
 *    so this object is trivially unit-testable with plain data.
 */
object HealthScoring {

    /** Tunable weights for the three score components. Must sum to 1.0. */
    data class Weights(
        val latency: Double = 0.35,
        val successRate: Double = 0.35,
        val stability: Double = 0.30,
    )

    /** Tunable thresholds/ceilings used to normalize raw measurements into 0..1. */
    data class Params(
        val weights: Weights = Weights(),
        /** Latency at/above this is treated as "as bad as it gets" (score 0). */
        val latencyCeilingMs: Double = 800.0,
        /** Jitter at/above this is treated as maximally unstable. */
        val jitterCeilingMs: Double = 150.0,
        /** Consecutive failures at/above this fully zero out the stability term. */
        val consecutiveFailureCeiling: Int = 3,
        /** throughputAnomalyCount at/above this fully saturates its stability
         *  penalty (see ServerHealthRecord.throughputAnomalyCount and
         *  HealthRecordUpdater.recordThroughputAnomalySample). */
        val throughputAnomalyCeiling: Int = 3,
        /** Sample count at/above this is treated as "fully confident". */
        val confidenceSampleCeiling: Int = 8,
        /** Records untested for longer than this are considered fully stale;
         *  their confidence decays to [minStaleConfidenceFactor] over this window. */
        val staleAfterMillis: Long = 45L * 60_000L, // 45 minutes
        /** Confidence multiplier floor once a record is maximally stale — never
         *  drop a previously-good server to absolute zero just because it
         *  wasn't re-tested recently; that would make every stale-but-decent
         *  server indistinguishable from one that's never been seen. */
        val minStaleConfidenceFactor: Double = 0.3,
    )

    /** Result of scoring one record, kept around for logging/debugging/UI. */
    data class Score(
        val guid: String,
        val normalizedLatency: Double,
        val successRate: Double,
        val stability: Double,
        val confidence: Double,
        val healthScore: Double,
        val finalScore: Double,
    )

    /**
     * Score a single record against [now]. Never throws; malformed/empty
     * records simply score at the bottom (finalScore == 0.0) rather than
     * being excluded outright — exclusion is a separate, explicit policy
     * decision (see AutoEngine's hard-exclude step), not something the
     * scoring function should silently decide on its own.
     */
    fun score(record: ServerHealthRecord, now: Long, params: Params = Params()): Score {
        val normalizedLatency = normalizedLatency(record, params)
        val successRate = successRate(record)
        val stability = stability(record, params)
        val confidence = confidence(record, now, params)

        val w = params.weights
        val healthScore =
            w.latency * normalizedLatency +
                w.successRate * successRate +
                w.stability * stability

        // Confidence never zeroes a score outright (0.5 floor below) so a
        // completely untested server still ranks below a poorly-but-known
        // one, but isn't treated as equally bad as a server with a proven
        // track record of failure.
        val finalScore = healthScore * (0.5 + 0.5 * confidence)

        return Score(
            guid = record.guid,
            normalizedLatency = normalizedLatency,
            successRate = successRate,
            stability = stability,
            confidence = confidence,
            healthScore = healthScore,
            finalScore = finalScore,
        )
    }

    /** Convenience batch scorer, pre-sorted best-first. */
    fun rank(records: List<ServerHealthRecord>, now: Long, params: Params = Params()): List<Score> {
        return records
            .map { score(it, now, params) }
            .sortedByDescending { it.finalScore }
    }

    private fun normalizedLatency(record: ServerHealthRecord, params: Params): Double {
        if (record.latencyMs < 0.0) return 0.0 // never measured => treat as worst-case latency
        val ratio = record.latencyMs / params.latencyCeilingMs
        return clamp(1.0 - ratio, 0.0, 1.0)
    }

    private fun successRate(record: ServerHealthRecord): Double {
        val total = record.successCount + record.failureCount + record.timeoutCount
        if (total <= 0) return 0.0 // untested: no evidence of success either
        return record.successCount.toDouble() / total.toDouble()
    }

    private fun stability(record: ServerHealthRecord, params: Params): Double {
        val jitterPenalty = clamp(record.latencyJitterMs / params.jitterCeilingMs, 0.0, 1.0) * 0.5
        val consecutivePenalty =
            clamp(
                record.consecutiveFailures.toDouble() / params.consecutiveFailureCeiling.toDouble(),
                0.0,
                1.0,
            ) * 0.5
        // Handshake errors are a stronger, separate signal than generic
        // failures: even a single one this session knocks stability down
        // noticeably, since it usually means the server is actively
        // rejecting/blocking rather than just being slow.
        val handshakePenalty = if (record.handshakeErrorCount > 0) 0.2 else 0.0
        // "Ping succeeds but real data doesn't flow" — throttling/selective
        // blocking that latency and handshake checks alone never catch. Given
        // real weight here (0.4) since it is direct, measured evidence of the
        // thing that actually matters to the person using the connection.
        val throughputPenalty =
            clamp(
                record.throughputAnomalyCount.toDouble() / params.throughputAnomalyCeiling.toDouble(),
                0.0,
                1.0,
            ) * 0.4
        return clamp(1.0 - jitterPenalty - consecutivePenalty - handshakePenalty - throughputPenalty, 0.0, 1.0)
    }

    private fun confidence(record: ServerHealthRecord, now: Long, params: Params): Double {
        if (record.sampleCount <= 0) return 0.0
        val sampleConfidence =
            clamp(record.sampleCount.toDouble() / params.confidenceSampleCeiling.toDouble(), 0.0, 1.0)

        val lastSignal = max(record.lastTestTime, record.lastConnectedTime)
        if (lastSignal <= 0L) return sampleConfidence

        val age = (now - lastSignal).coerceAtLeast(0L)
        if (age <= 0L) return sampleConfidence

        val staleness = clamp(age.toDouble() / params.staleAfterMillis.toDouble(), 0.0, 1.0)
        val recencyFactor = 1.0 - staleness * (1.0 - params.minStaleConfidenceFactor)
        return sampleConfidence * recencyFactor
    }

    private fun clamp(value: Double, minValue: Double, maxValue: Double): Double =
        min(max(value, minValue), maxValue)
}
