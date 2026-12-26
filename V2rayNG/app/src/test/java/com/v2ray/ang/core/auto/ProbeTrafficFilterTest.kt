package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import com.v2ray.ang.core.auto.ProbeTrafficFilter.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 3: probe bytes must not look like user activity. The native stats API only gives per-outbound totals, so the
 * filter is a conservative threshold on ticks that overlap one of our own probes (see ProbeTrafficFilter).
 */
class ProbeTrafficFilterTest {

    private val cfg = HealthCheckConfig(jitterFraction = 0.0)
    private fun filter() = ProbeTrafficFilter(cfg)
    private fun bytes(total: Long) = TrafficDelta(total / 5, total - total / 5)

    // ---------------------------------------------------------------- the filter on its own
    @Test
    fun configDefaultsAreTheDocumentedOnes() {
        assertTrue(cfg.probeTrafficFilterEnabled)
        assertEquals(6_000L, cfg.estimatedProbeBytes)
        assertEquals(2.0, cfg.probeTrafficMarginFactor, 0.0)
        assertEquals(2_048L, cfg.probeTrafficExtraBytes)
        assertEquals(1_000L, cfg.probeTrafficOverlapSlackMs)
    }

    @Test
    fun ceilingScalesWithTheNumberOfOverlappingProbes() {
        val f = filter()
        assertEquals(14_048L, f.ceilingBytes(1))
        assertEquals(26_048L, f.ceilingBytes(2))
    }

    @Test
    fun aTickWithoutAProbeNearbyIsNeverFiltered() {
        val f = filter()
        assertEquals(Verdict.NO_PROBE_NEARBY, f.classify("a", bytes(500), 1_000, 100_000))
        f.onIssued("b", 100_000); f.onCompleted("b", 100_200)       // another node's probe does not matter
        assertEquals(Verdict.NO_PROBE_NEARBY, f.classify("a", bytes(500), 1_000, 100_300))
        assertEquals("zero bytes are not an event at all", Verdict.NO_PROBE_NEARBY, f.classify("b", TrafficDelta(0, 0), 1_000, 100_300))
    }

    @Test
    fun probeSizedBytesInAProbeTickAreProbeOnlyAndLargerOnesAreReal() {
        val f = filter()
        f.onIssued("a", 100_000); f.onCompleted("a", 100_300)
        assertEquals(Verdict.PROBE_ONLY, f.classify("a", bytes(6_000), 1_000, 100_500))
        assertEquals(1, f.lastProbeCount)
        assertEquals(Verdict.PROBE_ONLY, f.classify("a", bytes(14_048), 1_000, 100_500))     // exactly the ceiling
        assertEquals(Verdict.REAL, f.classify("a", bytes(14_049), 1_000, 100_500))
        assertEquals(Verdict.REAL, f.classify("a", bytes(200_000), 1_000, 100_500))
    }

    @Test
    fun twoProbesInOneTickRaiseTheCeiling() {
        val f = filter()
        f.onIssued("a", 100_000); f.onCompleted("a", 100_200)
        f.onIssued("a", 100_400); f.onCompleted("a", 100_600)
        assertEquals(Verdict.PROBE_ONLY, f.classify("a", bytes(12_000), 5_000, 101_000))
        assertEquals(2, f.lastProbeCount)
        assertEquals(Verdict.PROBE_ONLY, f.classify("a", bytes(26_048), 5_000, 101_000))
        assertEquals(Verdict.REAL, f.classify("a", bytes(26_049), 5_000, 101_000))
    }

    @Test
    fun overlapWindowIncludesTheTickAndTheSlackButNothingOlder() {
        val f = filter()
        f.onIssued("a", 100_000); f.onCompleted("a", 100_500)
        // tick window = (now - tickMs, now], plus 1 s slack on both sides
        assertEquals(1, f.overlapping("a", 1_000, 101_400))     // tick starts at 100_400, probe ended 100_500: overlaps
        assertEquals(1, f.overlapping("a", 1_000, 102_400))     // ended 100_500 >= 102_400-1_000-1_000 = 100_400: slack
        assertEquals(0, f.overlapping("a", 1_000, 102_600))     // 100_500 < 100_600: out
        assertEquals(1, f.overlapping("a", 1_000, 99_500))      // probe starts within the slack after the tick
        assertEquals(0, f.overlapping("a", 1_000, 98_900))
    }

    @Test
    fun aProbeThatNeverReportsExpiresAtTheProbeTimeout() {
        val f = filter()
        f.onIssued("a", 100_000)                                // result never arrives (job cancelled)
        assertEquals(1, f.overlapping("a", 1_000, 100_000 + 4_500))
        assertEquals(0, f.overlapping("a", 1_000, 100_000 + 4_500 + 3_000))
    }

    @Test
    fun aProbeThatWasNeverLaunchedStopsClaimingBytesImmediately() {
        val f = filter()
        f.onIssued("a", 100_000)
        f.onCompleted("a", 100_000)                             // dispatch skipped
        assertEquals(0, f.overlapping("a", 1_000, 102_500))
    }

    @Test
    fun clearForgetsEverything() {
        val f = filter()
        f.onIssued("a", 100_000); f.onCompleted("a", 100_100)
        f.clear()
        assertEquals(Verdict.NO_PROBE_NEARBY, f.classify("a", bytes(500), 1_000, 100_200))
    }

    // ---------------------------------------------------------------- the core with a traffic monitor (fake clock)
    private class Sampled(val sim: AutoSim, val carrying: Int, val idle: Int, val samples: Int)

    private fun sampledRun(filter: Boolean, screenOff: Boolean, hours: Long = 2): Sampled {
        val sim = AutoSim(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, probeTrafficFilterEnabled = filter)))
        val ids = (0 until 12).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, Models.ok(40L + i * 7)) }
        sim.start(ids, "n0")
        if (screenOff) sim.screen(60_000, false)
        sim.enableTrafficMonitor(0)
        var carrying = 0; var idle = 0; var samples = 0
        var t = 120_000L
        while (t < hours * 3_600_000L) {
            val tt = t
            sim.at(tt) { samples++; if (carryingNodes(tt).isNotEmpty()) carrying++; if (isIdle(tt)) idle++; emptyList() }
            t += 1_000
        }
        sim.runFor(hours * 3_600_000L)
        return Sampled(sim, carrying, idle, samples)
    }

    /** Required: probe-only traffic never makes the node carrying (or non-idle). */
    @Test
    fun probeOnlyTrafficNeverMakesAnyNodeCarrying() {
        for (screenOff in listOf(false, true)) {
            val r = sampledRun(filter = true, screenOff = screenOff)
            assertEquals("screenOff=$screenOff: nobody carrying at any sample", 0, r.carrying)
            assertEquals("screenOff=$screenOff: always idle", r.samples, r.idle)
        }
    }

    /** Why the filter exists: without it the probes keep their own node "carrying" (screen on: all the time). */
    @Test
    fun withoutTheFilterProbesKeepTheNodeCarrying_ThisIsTheOldBehavior() {
        val on = sampledRun(filter = false, screenOff = false)
        assertTrue("screen on: carrying ${on.carrying}/${on.samples}", on.carrying > on.samples * 0.9)
        val off = sampledRun(filter = false, screenOff = true)
        assertTrue("screen off: carrying ${off.carrying}/${off.samples}", off.carrying > off.samples * 0.05)
    }

    @Test
    fun noMoreSelfSustainingProbeLoopOnAnIdleDevice() {
        val on = sampledRun(true, screenOff = false)
        val old = sampledRun(false, screenOff = false)
        val perHourNew = on.sim.core.counters.total.probes / 2.0
        val perHourOld = old.sim.core.counters.total.probes / 2.0
        // observed: 314 vs 561 per hour (a truly idle calm network is ~305)
        assertTrue("with filter $perHourNew/h", perHourNew <= 340.0)
        assertTrue("old behavior $perHourOld/h", perHourOld >= 500.0)
        val offNew = sampledRun(true, screenOff = true).sim.core.counters.total.probes / 2.0
        val offOld = sampledRun(false, screenOff = true).sim.core.counters.total.probes / 2.0
        assertTrue("screen off: $offOld -> $offNew", offNew < offOld)
        assertTrue("screen off with filter $offNew/h (calm baseline ~80)", offNew <= 100.0)
    }

    @Test
    fun ignoredTickCounterMatchesTheHarnessExactly() {
        for (screenOff in listOf(false, true)) {
            val r = sampledRun(true, screenOff, hours = 1)
            val c = r.sim.core.counters.total
            // an idle device: every tick the monitor delivered consists of probe bytes only
            assertEquals("screenOff=$screenOff", r.sim.ticks.size.toLong(), c.ticksIgnoredProbeOnly)
            assertEquals(0L, c.ticksProbeOverlapReal)
            assertEquals("observed bytes per probe == the harness' 1200 up + 4800 down", 6_000L, c.probeOnlyTickBytes / c.probeOnlyTickProbes)
            assertTrue("ticks ignored: ${c.ticksIgnoredProbeOnly}", c.ticksIgnoredProbeOnly > 40)
        }
    }

    @Test
    fun filterDisabledNeverCountsIgnoredTicks() {
        val c = sampledRun(false, false, hours = 1).sim.core.counters.total
        assertEquals(0L, c.ticksIgnoredProbeOnly)
        assertEquals(0L, c.ticksProbeOverlapReal)
    }

    private fun simWithFlow(screenOff: Boolean, filter: Boolean = true, flowBps: Pair<Long, Long> = 2_000L to 20_000L, afterSampleMs: Long = 6_000): Triple<AutoSim, Long, Long> {
        // pre-3b wake rule (4 s even with the screen off): this helper documents the Step 3 filter, not the 3b screen-off rule
        val sim = AutoSim(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, probeTrafficFilterEnabled = filter, wakeOnUseMinSampleAgeScreenOffMs = 4_000L)), warm = true)
        val ids = (0 until 12).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, Models.ok(40L + i * 7)) }
        sim.start(ids, "n0")
        if (screenOff) sim.screen(60_000, false)
        sim.enableTrafficMonitor(0)
        sim.runUntil(30 * 60_000L)
        // wait for a fresh n0 sample, then start the user flow when that sample is `afterSampleMs` old (stale for wake-on-use)
        val prev = sim.core.metricsOf("n0")!!.lastSampleAt
        while (sim.core.metricsOf("n0")!!.lastSampleAt == prev) sim.runFor(250)
        val sampleAt = sim.core.metricsOf("n0")!!.lastSampleAt
        val flowStart = sampleAt + afterSampleMs
        sim.userFlow("n0", flowStart, flowStart + 120_000, flowBps.first, flowBps.second)
        sim.runUntil(flowStart + 30_000)
        return Triple(sim, flowStart, sampleAt)
    }

    /** Required: real traffic still makes the node carrying. */
    @Test
    fun realTrafficMakesTheNodeCarrying() {
        for (screenOff in listOf(false, true)) {
            val (sim, flowStart, _) = simWithFlow(screenOff)
            val seenAt = sim.now
            assertTrue("screenOff=$screenOff: n0 carrying at ${seenAt - flowStart} ms after the flow started", "n0" in sim.core.carryingNodes(seenAt))
            assertFalse(sim.core.isIdle(seenAt))
            assertTrue("other nodes are not", sim.core.carryingNodes(seenAt) == setOf("n0"))
        }
    }

    /** Required: wake-on-use still fires for real user traffic after idle (screen on AND off). */
    @Test
    fun wakeOnUseStillFiresForRealTrafficAfterIdle() {
        for (screenOff in listOf(false, true)) {
            val (sim, flowStart, sampleAt) = simWithFlow(screenOff)
            val tickMs = if (screenOff) 5_000L else 1_000L
            val wake = sim.probes.filter { it.priority && it.guid == "n0" && it.issuedAt >= flowStart && it.issuedAt <= flowStart + tickMs + 500 }
            assertEquals("screenOff=$screenOff: one priority probe of the node in use within one tick of the first real bytes (sample was ${flowStart - sampleAt} ms old)", 1, wake.size)
        }
    }

    /** Without the filter, a screen-on idle device never wakes: its own probes made the node look busy. */
    @Test
    fun withoutTheFilterWakeOnUseIsSuppressedWhileTheScreenIsOn_ThisIsTheOldBehavior() {
        val (sim, flowStart, _) = simWithFlow(screenOff = false, filter = false)
        val wake = sim.probes.filter { it.priority && it.guid == "n0" && it.issuedAt >= flowStart && it.issuedAt <= flowStart + 1_500 }
        assertTrue("old behavior: no wake probe ($wake)", wake.isEmpty())
    }

    /** A real burst that starts right before a scheduled probe: that tick overlaps the probe but is far above the ceiling. */
    @Test
    fun aRealBurstInsideAProbeTickIsKeptAndCounted() {
        // screen off: active probe every 48 s, ticks every 5 s; the flow starts 44 s after the last sample, i.e. just before the next probe
        val (sim, flowStart, _) = simWithFlow(screenOff = true, afterSampleMs = 44_000)
        val c = sim.core.counters.total
        assertTrue("a probe overlapped the real traffic: keptAsReal=${c.ticksProbeOverlapReal}", c.ticksProbeOverlapReal >= 1)
        assertTrue("n0 carrying ${sim.now - flowStart} ms after the flow started", "n0" in sim.core.carryingNodes(sim.now))
    }

    /** Trade-off, pinned: a keep-alive-sized trickle is ignored in ticks that overlap a probe, but not in the others. */
    @Test
    fun tinyOngoingTrafficIsStillSeenBecauseMostTicksHaveNoProbe() {
        val (sim, _, _) = simWithFlow(screenOff = false, flowBps = 100L to 300L)
        assertTrue("trickle seen as activity", "n0" in sim.core.carryingNodes(sim.now))
    }

    @Test
    fun aFailedProbeIsAlsoProbeOnly() {
        val sim = AutoSim(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0)))
        val ids = (0 until 6).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, if (g == "n5") Models.dead() else Models.ok(40L + i * 7)) }
        sim.start(ids, "n0")
        sim.enableTrafficMonitor(0)
        var carryingDead = 0
        var t = 60_000L
        while (t < 3_600_000L) { val tt = t; sim.at(tt) { if ("n5" in carryingNodes(tt)) carryingDead++; emptyList() }; t += 1_000 }
        sim.runFor(3_600_000L)
        assertEquals("a dead node's failed probes (a few hundred bytes up) never look like activity", 0, carryingDead)
    }
}
