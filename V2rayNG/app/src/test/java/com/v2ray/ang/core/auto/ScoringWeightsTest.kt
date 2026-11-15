package com.v2ray.ang.core.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 0: the always-missing "load" factor was removed. Because it was always dropped by the
 * renormalisation, scores must be bit-for-bit the same (within 1e-9) as the old formula.
 */
class ScoringWeightsTest {

    private val eps = 1e-9

    /** The ORIGINAL preset values, including the old load weight (7 terms, in the old order). */
    private data class OldW(
        val latency: Double, val loss: Double, val jitter: Double, val failures: Double,
        val load: Double, val stability: Double, val throughput: Double,
    )

    private fun oldWeights(t: StrategyType) = when (t) {
        StrategyType.BALANCED -> OldW(0.45, 0.20, 0.15, 0.10, 0.10, 0.10, 0.05)
        StrategyType.GAMING -> OldW(0.50, 0.25, 0.25, 0.10, 0.05, 0.10, 0.00)
        StrategyType.STREAMING -> OldW(0.15, 0.25, 0.15, 0.15, 0.05, 0.30, 0.10)
        StrategyType.DOWNLOAD -> OldW(0.10, 0.20, 0.05, 0.10, 0.10, 0.15, 0.40)
    }

    private fun oldWeightOf(w: OldW, term: String): Double = when (term) {
        "latency" -> w.latency
        "loss" -> w.loss
        "jitter" -> w.jitter
        "failures" -> w.failures
        "stability" -> w.stability
        "throughput" -> w.throughput
        else -> error("unexpected term $term")
    }

    /**
     * Old scoring formula (load always missing => never in [parts]): weighted mean of the
     * available goodness values with the OLD raw weights, then confidence and state factors.
     */
    private fun oldTotal(
        score: NodeScore, m: NodeMetrics, state: NodeState, strategy: StrategyType, p: ScoringParams,
    ): Double {
        val w = oldWeights(strategy)
        val avail = score.parts.keys.filter { oldWeightOf(w, it) > 0.0 }
        val wSum = avail.sumOf { oldWeightOf(w, it) }
        val base = if (wSum <= 0.0) 0.0 else avail.sumOf { score.parts.getValue(it) * oldWeightOf(w, it) } / wSum
        val conf = (m.sampleCount.toDouble() / p.confidenceSamples).coerceIn(0.0, 1.0)
        val stateFactor = when (state) {
            NodeState.DEGRADED -> p.degradedFactor
            NodeState.RECOVERING -> p.recoveringFactor
            else -> 1.0
        }
        return 100.0 * base * (0.8 + 0.2 * conf) * stateFactor
    }

    private fun fixture(withThroughput: Boolean): Pair<NodeMetrics, Long> {
        val m = NodeMetrics("n1")
        var t = 1_000L
        val rtts = longArrayOf(80, 95, 70, 210, 85, 90, 400, 88, 92, 79)
        for (r in rtts) { m.recordSuccess(r, t); t += 6_000 }
        m.recordFailure(FailureKind.TIMEOUT, t); t += 6_000
        m.recordSuccess(120, t); t += 6_000
        m.noteDrop(t - 20_000)
        if (withThroughput) m.recordThroughput(7_500.0, t)
        return m to t
    }

    @Test
    fun presetWeightsSumToOnePerMode() {
        for (type in StrategyType.entries) {
            val w = Strategies.weightsFor(type)
            assertEquals("sum for $type", 1.0, w.sum, eps)
        }
    }

    @Test
    fun presetKeepsRelativeProportionsOfOldWeights() {
        for (type in StrategyType.entries) {
            val o = oldWeights(type)
            val oldSum = o.latency + o.loss + o.jitter + o.failures + o.stability + o.throughput
            val w = Strategies.weightsFor(type)
            assertEquals(o.latency / oldSum, w.latency, eps)
            assertEquals(o.loss / oldSum, w.loss, eps)
            assertEquals(o.jitter / oldSum, w.jitter, eps)
            assertEquals(o.failures / oldSum, w.failures, eps)
            assertEquals(o.stability / oldSum, w.stability, eps)
            assertEquals(o.throughput / oldSum, w.throughput, eps)
        }
    }

    @Test
    fun scoreMatchesOldFormulaForEveryStrategyAndState() {
        val p = ScoringParams()
        val engine = ScoringEngine(p)
        for (withThroughput in listOf(true, false)) {
            val (m, now) = fixture(withThroughput)
            for (type in StrategyType.entries) {
                for (state in listOf(NodeState.HEALTHY, NodeState.DEGRADED, NodeState.RECOVERING)) {
                    val s = engine.score(m, state, now, type)
                    val before = oldTotal(s, m, state, type, p)
                    assertEquals("$type/$state/thr=$withThroughput", before, s.total, eps)
                }
            }
        }
    }

    @Test
    fun missingThroughputIsDroppedAndOthersRenormalized() {
        val engine = ScoringEngine()
        val (m, now) = fixture(withThroughput = false)
        val s = engine.score(m, NodeState.HEALTHY, now, StrategyType.DOWNLOAD)
        assertFalse(s.parts.containsKey("throughput"))
        assertFalse(s.parts.containsKey("load"))
        // Uniformly perfect goodness would give 100 * confFactor regardless of which terms exist.
        val perfect = NodeMetrics("p")
        perfect.recordSuccess(0, 1_000)
        val ps = engine.score(perfect, NodeState.HEALTHY, 1_000, StrategyType.DOWNLOAD)
        assertTrue(ps.total > 0.0)
        assertFalse(ps.parts.containsKey("throughput"))
    }

    @Test
    fun customWeightsPathStillRenormalizes() {
        val (m, now) = fixture(withThroughput = true)
        val custom = Weights(2.0, 1.0, 1.0, 1.0, 1.0, 1.0)
        val s = ScoringEngine(ScoringParams(), custom).score(m, NodeState.HEALTHY, now, StrategyType.BALANCED)
        val scaled = ScoringEngine(ScoringParams(), Weights(4.0, 2.0, 2.0, 2.0, 2.0, 2.0))
            .score(m, NodeState.HEALTHY, now, StrategyType.BALANCED)
        assertEquals("only relative proportions matter", s.total, scaled.total, eps)
    }

    @Test
    fun normalizedWeightsWithNonPositiveSumAreReturnedUnchanged() {
        val z = Weights(0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        assertEquals(z, z.normalized())
    }
}
