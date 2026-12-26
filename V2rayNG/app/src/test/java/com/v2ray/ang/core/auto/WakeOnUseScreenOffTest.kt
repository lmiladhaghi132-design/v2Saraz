package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 3b item 1: with the screen off, wake-on-use needs a really stale sample (default 90 s); screen on keeps the 4 s rule. */
class WakeOnUseScreenOffTest {

    private fun cfg(wakeOffMs: Long = 90_000L, slowActive: Boolean = false) = AutoConfig(
        health = HealthCheckConfig(
            jitterFraction = 0.0,
            wakeOnUseMinSampleAgeScreenOffMs = wakeOffMs,
            // slow active node: its own samples are >= 8 min apart, so the sample age is controlled by the test
            activeIntervalMs = if (slowActive) 600_000 else HealthCheckConfig().activeIntervalMs,
            maxActiveMs = if (slowActive) 900_000 else HealthCheckConfig().maxActiveMs,
        ),
    )

    private fun cause(sim: AutoSim, c: PriorityCause) = sim.core.counters.total.priorityProbesByCause[c.ordinal]

    private fun sim(cfg: AutoConfig, screenOffAt: Long? = 60_000, monitor: Boolean = true): AutoSim {
        val s = AutoSim(cfg, warm = true)
        val ids = (0 until 12).map { "n$it" }
        ids.forEachIndexed { i, g -> s.model(g, Models.ok(40L + i * 7)) }
        s.start(ids, "n0")
        if (screenOffAt != null) s.screen(screenOffAt, false)
        if (monitor) s.enableTrafficMonitor(0)
        return s
    }

    private fun bursts(s: AutoSim, from: Long, to: Long, gaps: List<Long>) {
        var t = from; var i = 0
        while (t < to) { s.userFlow("n0", t, t + 1_000, 1_000, 3_000); t += gaps[i++ % gaps.size] }
    }

    /** Background traffic through whichever node is active at that moment (a very slow-probed node can lose the active role). */
    private fun burstsOnBest(s: AutoSim, from: Long, to: Long, everyMs: Long) {
        var t = from
        while (t < to) { val tt = t; s.at(tt) { onTraffic(mapOf(bestNode!! to TrafficDelta(1_000, 3_000)), 5_000, tt) }; t += everyMs }
    }

    @Test
    fun defaults() {
        assertEquals(90_000L, HealthCheckConfig().wakeOnUseMinSampleAgeScreenOffMs)
        assertTrue(HealthCheckConfig().refillBurstOnDetectorClear)
    }

    /** The background-burst pattern from the device log: small real traffic every 15-30 s, silent gaps > 8 s, screen off. */
    @Test
    fun backgroundBurstsWithTheScreenOffCauseAtMostOneWakeProbePer90s() {
        for ((label, gaps) in listOf("15 s" to listOf(15_000L), "30 s" to listOf(30_000L), "15/30 s alternating" to listOf(15_000L, 30_000L))) {
            val old = sim(cfg(wakeOffMs = 4_000L)); bursts(old, 10 * 60_000L + 3_700, 3_600_000L, gaps); old.runFor(3_600_000L)
            val new = sim(cfg()); bursts(new, 10 * 60_000L + 3_700, 3_600_000L, gaps); new.runFor(3_600_000L)
            val wakeOld = cause(old, PriorityCause.WAKE_ON_USE); val wakeNew = cause(new, PriorityCause.WAKE_ON_USE)
            assertTrue("$label: old rule $wakeOld wake probes/h (expected ~100+)", wakeOld >= 80)
            assertTrue("$label: new rule $wakeNew wake probes/h, at most 1 per 90 s = 40", wakeNew <= 40)
            assertTrue("$label: total probes/h $old -> $new", new.core.counters.total.probes <= old.core.counters.total.probes)
        }
    }

    /** Exercises the 90 s rule itself: when the node's own probes are rare, wake probes DO fire, but never closer than 90 s. */
    @Test
    fun whenSamplesAreReallyStaleWakeProbesFireButNeverCloserThan90s() {
        val s = sim(cfg(slowActive = true), monitor = false)
        burstsOnBest(s, 10 * 60_000L + 3_700, 3_600_000L, 20_000L)
        s.runFor(3_600_000L)
        val prio = s.probes.filter { it.priority && it.issuedAt > 12 * 60_000L }
        val gaps = prio.zipWithNext { a, b -> b.issuedAt - a.issuedAt }
        val wake = cause(s, PriorityCause.WAKE_ON_USE)
        assertTrue("wake probes $wake in ~1 h (about one per 90 s)", wake in 25..42)
        assertTrue("consecutive wake probes >= 90 s apart: ${gaps.minOrNull()}", gaps.all { it >= 89_000L })
    }

    private class Flow(val sim: AutoSim, val flowStart: Long, val sampleAt: Long)

    /** Waits for a fresh n0 sample, then starts a user flow when that sample is [ageMs] old. */
    private fun flowAfterSampleAge(cfg: AutoConfig, screenOff: Boolean, ageMs: Long): Flow {
        val s = sim(cfg, if (screenOff) 60_000L else null)
        s.runUntil(30 * 60_000L)
        val prev = s.core.metricsOf("n0")!!.lastSampleAt
        // slow-active nodes get no new sample for >= 8 min: just use the current one
        val sampleAt = if (cfg.health.activeIntervalMs >= 600_000) prev else {
            while (s.core.metricsOf("n0")!!.lastSampleAt == prev) s.runFor(250)
            s.core.metricsOf("n0")!!.lastSampleAt
        }
        val start = sampleAt + ageMs
        check(start > s.now) { "fixture: flow start must be in the future (sample ${s.now - sampleAt} ms old already)" }
        s.userFlow("n0", start, start + 120_000, 2_000, 20_000)
        s.runUntil(start + 12_000)
        return Flow(s, start, sampleAt)
    }

    /** Required: the first real traffic after more than 90 s without a sample still gets exactly one priority probe. */
    @Test
    fun firstRealTrafficAfterMoreThan90sStillGetsOnePriorityProbe() {
        // sample age: the slow-active fixture keeps the last discovery sample; make the flow start when it is 100 s old at that time
        val s = sim(cfg(slowActive = true))
        s.runUntil(20_000L)
        val best = s.core.bestNode!!
        val sampleAt = s.core.metricsOf(best)!!.lastSampleAt
        val start = sampleAt + 100_000L
        assertTrue("fixture: still in the future", start > s.now)
        s.userFlow(best, start, start + 120_000, 2_000, 20_000)
        s.runUntil(start + 12_000)
        assertEquals("the node in use is still the active one", best, s.core.bestNode)
        val wake = s.probes.filter { it.priority && it.guid == best && it.issuedAt >= start && it.issuedAt <= start + 5_500 }
        assertEquals("one priority probe within one 5 s tick of the first bytes (sample ${start - sampleAt} ms old)", 1, wake.size)
        assertEquals(1L, cause(s, PriorityCause.WAKE_ON_USE))
    }

    @Test
    fun trafficOnASampleYoungerThan90sDoesNotWakeTheNodeWhileTheScreenIsOff() {
        val s = sim(cfg(slowActive = true))
        s.runUntil(20_000L)
        val best = s.core.bestNode!!
        val sampleAt = s.core.metricsOf(best)!!.lastSampleAt
        val start = sampleAt + 60_000L
        assertTrue(start > s.now)
        s.userFlow(best, start, start + 120_000, 2_000, 20_000)
        s.runUntil(start + 12_000)
        assertEquals(0L, cause(s, PriorityCause.WAKE_ON_USE))
        assertEquals(0L, s.core.counters.total.priorityRequestsByCause[PriorityCause.WAKE_ON_USE.ordinal])
        assertTrue("traffic is still seen as activity", best in s.core.carryingNodes(s.now))
    }

    /** Screen ON is unchanged: the fixed 4 s rule, whatever the screen-off value is. */
    @Test
    fun screenOnKeepsTheFourSecondRule() {
        val huge = cfg(wakeOffMs = 600_000L)
        val stale = flowAfterSampleAge(huge, screenOff = false, ageMs = 6_000)
        assertEquals("sample 6 s old, screen on", 1L, cause(stale.sim, PriorityCause.WAKE_ON_USE))
        val fresh = flowAfterSampleAge(huge, screenOff = false, ageMs = 1_000)
        assertEquals("sample 1 s old, screen on", 0L, cause(fresh.sim, PriorityCause.WAKE_ON_USE))
    }

    @Test
    fun theOtherPriorityCausesAreNotAffectedWithTheScreenOff() {
        // failure re-check of the active node
        val a = sim(cfg())
        a.runUntil(20 * 60_000L)
        a.model("n0", Models.deadFrom(a.now + 1, 40))
        a.runFor(5 * 60_000L)
        assertTrue("recheck ${cause(a, PriorityCause.FAILURE_RECHECK)}", cause(a, PriorityCause.FAILURE_RECHECK) >= 1)
        // stall suspicion (up-only traffic) with a FRESH sample: not gated by the sample age
        val b = sim(cfg(), monitor = false)
        b.runUntil(20 * 60_000L)
        val t0 = b.now + 1_000
        for (i in 0 until 10) b.traffic(t0 + i * 1_000L, "n0", up = 3_000, down = 0, tickMs = 1_000)
        b.runUntil(t0 + 12_000)
        assertTrue("stall ${cause(b, PriorityCause.STALL_SUSPECT)}", cause(b, PriorityCause.STALL_SUSPECT) >= 1)
        // screen-on revalidation
        val c = sim(cfg(), screenOffAt = 60_000)
        c.screen(20 * 60_000L, true)
        c.runFor(21 * 60_000L)
        assertEquals(1L, cause(c, PriorityCause.SCREEN_ON))
    }
}
