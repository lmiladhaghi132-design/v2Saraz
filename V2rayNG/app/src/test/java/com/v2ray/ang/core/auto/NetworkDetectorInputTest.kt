package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 2b: what feeds the network-wide-outage detector. Thresholds, windows and the clear logic are NOT changed;
 * only the input (eligible witnesses) and the "enough witnesses" safety gate are new.
 */
class NetworkDetectorInputTest {

    // ---------------------------------------------------------------- detector unit level
    private val cfg = NetworkConfig()
    private fun det() = NetworkConditionDetector(cfg)

    @Test
    fun eligibleFailuresStillRaiseExactlyAsBefore() {
        val d = det()
        d.record("a", 1_000, false, 0.0, 50.0); d.record("b", 1_500, false, 0.0, 50.0); d.record("c", 2_000, false, 0.0, 50.0)
        assertTrue(d.evaluate(2_000))
        assertTrue(d.degraded)
    }

    @Test
    fun failuresOfIneligibleNodesAreNotRecordedAndNeverRaise() {
        val d = det()
        for (i in 0 until 10) d.record("dead$i", 1_000L + i * 100, false, 0.0, Double.NaN, eligible = false)
        assertFalse(d.evaluate(2_000))
        assertFalse(d.degraded)
    }

    @Test
    fun ineligibleSurgesAreIgnoredToo() {
        val d = det()
        for (i in 0 until 5) d.record("cold$i", 1_000L + i * 100, true, 900.0, 100.0, eligible = false)
        assertFalse(d.evaluate(2_000))
        for (i in 0 until 3) d.record("hot$i", 1_000L + i * 100, true, 900.0, 100.0, eligible = true)
        assertTrue("eligible surges still raise", d.evaluate(2_000))
    }

    @Test
    fun safetyGate_belowMinimumWitnessesTheDetectorNeverRaises() {
        val failures = det()
        for (i in 0 until 3) failures.record("n$i", 1_000L + i * 100, false, 0.0, 50.0)
        assertFalse("2 witnesses < minNodes(${cfg.minNodes})", failures.evaluate(2_000, eligibleNodes = 2))
        assertFalse(failures.degraded)
        assertTrue("same evidence with 3 witnesses raises", failures.evaluate(2_000, eligibleNodes = 3))

        val surge = det()
        for (i in 0 until 3) surge.record("n$i", 1_000L + i * 100, true, 900.0, 100.0)
        assertFalse("the gate covers the surge side as well", surge.evaluate(2_000, eligibleNodes = 2))
        assertTrue(surge.evaluate(2_000, eligibleNodes = 3))
    }

    @Test
    fun whileDegradedAnyNodesSuccessIsRecoveryEvidenceSoClearIsNotStarved() {
        val d = det()
        for (i in 0 until 3) d.record("n$i", 1_000L + i * 100, false, 0.0, 50.0)
        assertTrue(d.evaluate(1_500))
        // five other (ineligible, e.g. UNKNOWN) nodes answer: 3 failures / 8 nodes = 0.375 <= clearFailureRatio 0.4
        for (i in 0 until 5) d.record("u$i", 2_000L + i * 10, true, 80.0, 50.0, eligible = false)
        assertFalse(d.evaluate(2_100))
        assertFalse("cleared by the existing clear rule", d.degraded)
    }

    @Test
    fun whileHealthyAnIneligibleSuccessDoesNotDiluteTheFailureRatio() {
        val d = det()
        for (i in 0 until 3) d.record("n$i", 1_000L + i * 100, false, 0.0, 50.0)
        for (i in 0 until 6) d.record("cold$i", 1_200L + i * 10, true, 80.0, 50.0, eligible = false)
        assertTrue("6 cold successes must not hide a real outage", d.evaluate(1_500))
    }

    // ---------------------------------------------------------------- simulation level
    private class Pool(val sim: AutoSim, val ids: List<String>, val healthy: List<String>, val dead: List<String>)

    private fun deadPool(pool: Int, dead: Int, screenOffAt: Long? = null, hours: Long = 3): Pool {
        val sim = AutoSim()
        val ids = (0 until pool).map { "n$it" }
        val deadIds = ids.takeLast(dead)
        ids.forEachIndexed { i, g -> sim.model(g, if (g in deadIds) Models.dead() else Models.ok(40L + (i % 20) * 7)) }
        sim.start(ids, "n0")
        if (screenOffAt != null) sim.screen(screenOffAt, false)
        // sample every node's state once a minute: a healthy node must never fall back to UNKNOWN
        val everHealthy = HashSet<String>()
        val regressions = ArrayList<String>()
        var t = 30_000L
        while (t < hours * 3_600_000L) {
            val tt = t
            sim.at(tt) {
                for (g in ids - deadIds.toSet()) {
                    val st = stateOf(g)
                    if (st == NodeState.HEALTHY) everHealthy.add(g)
                    else if (g in everHealthy && (st == NodeState.UNKNOWN)) regressions.add("$g@${tt / 1000}s")
                }
                emptyList()
            }
            t += 60_000
        }
        sim.runFor(hours * 3_600_000L)
        check(regressions.isEmpty()) { "healthy nodes were reset to UNKNOWN: $regressions" }
        return Pool(sim, ids, ids - deadIds.toSet(), deadIds)
    }

    private fun assertCalm(p: Pool, label: String) {
        val t = p.sim.core.counters.total
        assertEquals("$label: detector never raised", 0L, t.globalDegradationRaised)
        assertEquals("$label: no reset handler ran", 0L, t.globalDegradationOther)
        val unstableMs = t.factorTimeMs[AutoCounters.factorBucket(0.75)]
        assertTrue("$label: unstable for ${unstableMs / 1000}s (only the 30 s after start allowed)", unstableMs <= 40_000L)
        assertEquals("$label: never in change grace", 0L, t.factorTimeMs[AutoCounters.factorBucket(0.5)])
        assertEquals("$label: never globally degraded", 0L, t.factorTimeMs[AutoCounters.factorBucket(2.5)])
        assertTrue("$label: reached the stable factors", t.factorTimeMs[AutoCounters.factorBucket(3.0)] > t.observedMs / 2)
        for (g in p.healthy) assertEquals("$label: $g", NodeState.HEALTHY, p.sim.core.stateOf(g))
    }

    /** Required test 1. */
    @Test
    fun tenDeadOfTwelve_activeHealthy_neverRaisesAndNeverResetsHealthyNodes() {
        assertCalm(deadPool(12, 10), "12 nodes, 10 dead, screen on")
        assertCalm(deadPool(12, 10, screenOffAt = 60_000), "12 nodes, 10 dead, screen off")
    }

    /** Same, but with enough witnesses (active + HOT + 2 WARM) that only the INPUT rule, not the safety gate, protects it. */
    @Test
    fun tenDeadOfFortyFive_enoughWitnesses_stillNeverRaises() {
        assertCalm(deadPool(45, 10), "45 nodes, 10 dead, screen on")
        assertCalm(deadPool(45, 10, screenOffAt = 60_000), "45 nodes, 10 dead, screen off")
        assertCalm(deadPool(45, 5), "45 nodes, 5 dead, screen on")
    }

    @Test
    fun deadServersDoNotMoveTheStateOfTheHealthyOnes_evenWhenManyTripTogether() {
        val p = deadPool(20, 17)      // only 3 healthy: witnesses == minNodes, 17 dead nodes tripping in lock-step
        assertEquals(0L, p.sim.core.counters.total.globalDegradationRaised)
        assertEquals(0L, p.sim.core.counters.total.globalDegradationOther)
    }

    // ---------------------------------------------------------------- a REAL outage
    private class Outage(val sim: AutoSim, val ids: List<String>, val startAt: Long, val firstRaiseAfterMs: Long, val statesAtRaise: Map<String, NodeState>, val failuresAtRaise: Map<String, Int>)

    private fun totalOutage(pool: Int, screenOff: Boolean, observeMs: Long = 120_000): Outage {
        val sim = AutoSim()
        val ids = (0 until pool).map { "n$it" }
        val t0 = 10 * 60_000L
        ids.forEach { sim.model(it, Models.deadFrom(t0, 60)) }
        sim.start(ids, "n0")
        if (screenOff) sim.screen(60_000, false)
        var first = -1L
        var states: Map<String, NodeState> = emptyMap()
        var fails: Map<String, Int> = emptyMap()
        var t = t0
        while (t < t0 + observeMs) {
            val tt = t
            sim.at(tt) {
                if (first < 0 && isGloballyDegraded()) {
                    first = tt - t0
                    states = ids.associateWith { stateOf(it)!! }
                    fails = ids.associateWith { metricsOf(it)!!.consecutiveFailures }
                }
                emptyList()
            }
            t += 500
        }
        sim.runUntil(t0 + observeMs)
        return Outage(sim, ids, t0, first, states, fails)
    }

    /** Required test 2: all active/HOT/WARM nodes fail within the window -> still raised (as fast as before), failures forgiven. */
    @Test
    fun realOutage_stillRaises_andFailuresAreForgivenAsToday() {
        for (screenOff in listOf(false, true)) for (pool in listOf(8, 12, 45)) {
            val o = totalOutage(pool, screenOff)
            val label = "pool=$pool screenOff=$screenOff"
            assertTrue("$label: raised (after ${o.firstRaiseAfterMs} ms)", o.firstRaiseAfterMs >= 0)
            // measured identical on the pre-Step-2 code: 13.5 s screen on; 1.5 s / 3 s / 66.5 s screen off (pool 8 / 12 / 45)
            val limit = if (screenOff && pool == 45) 70_000L else 15_000L
            assertTrue("$label: raised after ${o.firstRaiseAfterMs} ms, limit $limit", o.firstRaiseAfterMs <= limit)
            assertTrue("$label: no node was put into UNHEALTHY by the outage: ${o.statesAtRaise}", o.statesAtRaise.values.none { it == NodeState.UNHEALTHY || it == NodeState.COOLDOWN })
            // Step 4b: HEALTHY nodes are KEPT (marked for revalidation), every other state is reset to UNKNOWN/CHECKING as before
            // (before Step 4b this assertion required every node to be UNKNOWN/CHECKING). Failures are still forgiven: at most the ONE
            // failure that was recorded just before detection remains.
            assertTrue("$label: only HEALTHY (kept) or UNKNOWN/CHECKING (reset) nodes remain: ${o.statesAtRaise}", o.statesAtRaise.values.all { it == NodeState.HEALTHY || it == NodeState.UNKNOWN || it == NodeState.CHECKING })
            assertTrue("$label: failures forgiven, none near the degrade threshold: ${o.failuresAtRaise}", o.failuresAtRaise.values.all { it <= 1 })
            assertTrue("$label: handler ran", o.sim.core.counters.total.globalDegradationRaised >= 1)
        }
    }

    @Test
    fun realOutage_pausesFailover_whileDegraded() {
        val o = totalOutage(8, screenOff = false, observeMs = 120_000)
        assertTrue("no switch onto another node while the whole network is down (2 min): ${o.sim.applies.map { it.action.guid }}", o.sim.applies.isEmpty())
    }

    /** The witness memory: after the reset the nodes are UNKNOWN, a sustained outage must still be recognised and recovery stay fast. */
    @Test
    fun sustainedOutage_recoversQuicklyAfterRestore_evenWithTheScreenOff() {
        for (screenOff in listOf(false, true)) {
            val sim = AutoSim()
            val ids = (0 until 12).map { "n$it" }
            val t0 = 10 * 60_000L
            val restore = t0 + 30 * 60_000L
            ids.forEach { g ->
                sim.model(g, AutoSim.Model { _, issued, timeout ->
                    if (issued in t0 until restore) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT) else AutoSim.Resp(60, 60, null)
                })
            }
            sim.start(ids, "n0")
            if (screenOff) sim.screen(60_000, false)
            var firstHealthy = -1L
            var t = restore
            while (t < restore + 10 * 60_000L) {
                val tt = t
                sim.at(tt) { if (firstHealthy < 0 && ids.any { stateOf(it) == NodeState.HEALTHY }) firstHealthy = tt - restore; emptyList() }
                t += 1_000
            }
            sim.runUntil(restore + 10 * 60_000L)
            // pre-Step-2 code: 5-10 s. Without the witness memory this was ~595 s with the screen off.
            assertTrue("screenOff=$screenOff: first node healthy ${firstHealthy / 1000} s after the network returned", firstHealthy in 0..30_000)
            assertNotNull(sim.core.bestNode)
        }
    }

    // ---------------------------------------------------------------- back-off arithmetic (2c(i))
    @Test
    fun circuitOpenWaitFollowsTheListThenDoublesUpToTheCap() {
        val m = NodeStateMachine("g", StateConfig())
        val waits = (0..12).map { m.circuitOpenWaitMs(it) }
        assertEquals(listOf(1_000L, 2_000L, 5_000L, 10_000L, 30_000L, 60_000L), waits.take(6))     // first trips unchanged
        assertEquals(listOf(120_000L, 240_000L, 480_000L, 600_000L, 600_000L, 600_000L, 600_000L), waits.drop(6))
    }

    @Test
    fun circuitOpenWaitNeverShrinksBelowTheLastListEntry() {
        val m = NodeStateMachine("g", StateConfig(cooldownCapMs = 30_000))
        assertEquals(60_000L, m.circuitOpenWaitMs(5))
        assertEquals(60_000L, m.circuitOpenWaitMs(9))
        val noGrowth = NodeStateMachine("g", StateConfig(cooldownExtendFactor = 1.0))
        assertEquals(60_000L, noGrowth.circuitOpenWaitMs(20))
    }
}
