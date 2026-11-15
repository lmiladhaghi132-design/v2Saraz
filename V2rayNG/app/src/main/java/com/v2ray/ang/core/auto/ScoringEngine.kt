package com.v2ray.ang.core.auto

import kotlin.math.max
import kotlin.math.min

/**
 * Relative importance of each quality term. Weights are relative: at scoring time they are
 * re-normalised over the terms that are actually available for a node (e.g. no throughput
 * sample yet -> the throughput term is dropped and the others share its weight).
 */
data class Weights(
    val latency: Double,
    val loss: Double,
    val jitter: Double,
    val failures: Double,
    val stability: Double,
    val throughput: Double,
) {
    val sum: Double get() = latency + loss + jitter + failures + stability + throughput

    /** Same proportions, scaled so the weights add up to 1.0. Returns this unchanged if the sum is not positive. */
    fun normalized(): Weights {
        val s = sum
        if (s <= 0.0) return this
        return Weights(latency / s, loss / s, jitter / s, failures / s, stability / s, throughput / s)
    }
}

/** Strategy presets (section 6): the weights are NOT hard-coded for every situation. */
object Strategies {
    /**
     * Raw preset values, kept exactly as they were before the unused server-load term was removed
     * (that term was always missing and therefore always dropped by renormalisation). They are
     * normalised below, so every preset sums to 1.0 and scores are unchanged.
     */
    private fun raw(type: StrategyType): Weights = when (type) {
        StrategyType.BALANCED -> Weights(0.45, 0.20, 0.15, 0.10, 0.10, 0.05)
        // latency up, jitter up-up, loss up-up
        StrategyType.GAMING -> Weights(0.50, 0.25, 0.25, 0.10, 0.10, 0.00)
        // stability up-up, loss up-up, jitter up
        StrategyType.STREAMING -> Weights(0.15, 0.25, 0.15, 0.15, 0.30, 0.10)
        // throughput up-up, loss up, latency down
        StrategyType.DOWNLOAD -> Weights(0.10, 0.20, 0.05, 0.10, 0.15, 0.40)
    }

    fun weightsFor(type: StrategyType): Weights = raw(type).normalized()
}

/** Score of one node, 0..100 (higher is better) with the breakdown that explains it. */
data class NodeScore(
    val guid: String,
    val total: Double,
    /** Goodness 0..1 of each available term, for debugging and the UI. */
    val parts: Map<String, Double>,
    val confidence: Double,
    val effectiveLatencyMs: Double,
)

class ScoringEngine(
    private val params: ScoringParams = ScoringParams(),
    /** User-supplied weights (advanced JSON config); null = use the strategy preset. */
    private val customWeights: Weights? = null,
) {

    fun score(m: NodeMetrics, state: NodeState, now: Long, strategy: StrategyType): NodeScore {
        val eff = m.effectiveLatencyMs()
        if (eff.isNaN()) {
            // Never measured successfully: no evidence of quality at all.
            return NodeScore(m.guid, 0.0, emptyMap(), 0.0, Double.NaN)
        }
        val w = customWeights ?: Strategies.weightsFor(strategy)

        val parts = LinkedHashMap<String, Double>()
        val weights = LinkedHashMap<String, Double>()
        fun add(name: String, weight: Double, goodness: Double?) {
            if (goodness == null || weight <= 0.0) return
            parts[name] = goodness
            weights[name] = weight
        }

        add("latency", w.latency, 1.0 - clamp(eff / params.latencyCeilingMs))
        add("loss", w.loss, 1.0 - clamp(m.lossRatio() / params.lossCeiling))
        add("jitter", w.jitter, 1.0 - clamp(m.jitterMs / params.jitterCeilingMs))
        add("failures", w.failures, 1.0 - clamp(m.decayedPenalty(now) / params.failurePenaltyCeiling))
        add("stability", w.stability, stability(m, now))
        add("throughput", w.throughput, m.effectiveThroughputKbps(now)?.let { clamp(it / params.throughputCeilingKbps) })

        val wSum = weights.values.sum()
        val base = if (wSum <= 0.0) 0.0 else parts.entries.sumOf { (k, g) -> g * weights.getValue(k) } / wSum

        // A node with one lucky sample must not outrank one with a track record.
        val confidence = clamp(m.sampleCount.toDouble() / params.confidenceSamples)
        val confFactor = 0.8 + 0.2 * confidence
        val stateFactor = when (state) {
            NodeState.DEGRADED -> params.degradedFactor
            NodeState.RECOVERING -> params.recoveringFactor
            else -> 1.0
        }
        return NodeScore(m.guid, 100.0 * base * confFactor * stateFactor, parts, confidence, eff)
    }

    /** Instability = heavy latency tail + recent flapping between states (section 23). */
    private fun stability(m: NodeMetrics, now: Long): Double {
        val p50 = m.p50()
        val tail = if (!p50.isNaN() && p50 > 0 && m.outcomeCount() >= 5) {
            clamp((m.p95() / p50 - 1.3) / 2.7)
        } else 0.0
        val flap = clamp(m.recentDrops(now) / 3.0)
        return 1.0 - clamp(0.6 * tail + 0.4 * flap)
    }

    private fun clamp(v: Double): Double = max(0.0, min(1.0, v))
}
