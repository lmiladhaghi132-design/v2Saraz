package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Addendum to Step 3: priority probes split by cause (fake clock), plus what the probe-traffic filter does and does not change. */
class PriorityCauseTest {

    private fun cause(sim: AutoSim, c: PriorityCause) = sim.core.counters.total.priorityProbesByCause[c.ordinal]
    private fun requests(sim: AutoSim, c: PriorityCause) = sim.core.counters.total.priorityRequestsByCause[c.ordinal]

    private fun calmSim(filter: Boolean = true, monitor: Boolean = false, screenOffAt: Long? = null): AutoSim {
        // pre-3b wake rule (4 s even with the screen off): these tests document the Step 3 filter, not the 3b screen-off rule
        val sim = AutoSim(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, probeTrafficFilterEnabled = filter, wakeOnUseMinSampleAgeScreenOffMs = 4_000L)), warm = true)
        val ids = (0 until 12).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, Models.ok(40L + i * 7)) }
        sim.start(ids, "n0")
        if (screenOffAt != null) sim.screen(screenOffAt, false)
        if (monitor) sim.enableTrafficMonitor(0)
        return sim
    }

    private fun assertNoUnattributed(sim: AutoSim) = assertEquals("every priority probe has a cause", 0L, cause(sim, PriorityCause.OTHER))

    private fun assertInvariants(sim: AutoSim) {
        val t = sim.core.counters.total
        assertEquals("causes add up to the priority + failover-verify probes", t.probesByKind[ProbeKind.PRIORITY.ordinal] + t.probesByKind[ProbeKind.FAILOVER_VERIFY.ordinal], t.priorityProbesByCause.sum())
        for (c in PriorityCause.entries) assertTrue("$c: probes ${t.priorityProbesByCause[c.ordinal]} <= requests ${t.priorityRequestsByCause[c.ordinal]}", t.priorityProbesByCause[c.ordinal] <= t.priorityRequestsByCause[c.ordinal] || c == PriorityCause.OTHER)
        assertNoUnattributed(sim)
    }

    // ---------------------------------------------------------------- one scenario per cause
    @Test
    fun screenOnIsCounted() {
        val sim = calmSim(screenOffAt = 5 * 60_000)
        sim.screen(20 * 60_000, true)
        sim.runFor(25 * 60_000)
        assertEquals(1L, requests(sim, PriorityCause.SCREEN_ON))
        assertEquals(1L, cause(sim, PriorityCause.SCREEN_ON))
        assertTrue(sim.probes.any { it.priority && it.guid == "n0" && it.issuedAt in (20 * 60_000L)..(20 * 60_000L + 100) })
        assertInvariants(sim)
    }

    @Test
    fun wakeOnUseIsCounted() {
        val sim = calmSim(monitor = true)
        sim.runUntil(20 * 60_000)
        val prev = sim.core.metricsOf("n0")!!.lastSampleAt
        while (sim.core.metricsOf("n0")!!.lastSampleAt == prev) sim.runFor(250)
        val flowStart = sim.core.metricsOf("n0")!!.lastSampleAt + 6_000        // sample is 6 s old (> 4 s) when the first bytes arrive
        val before = cause(sim, PriorityCause.WAKE_ON_USE)
        sim.userFlow("n0", flowStart, flowStart + 20_000, 2_000, 20_000)
        sim.runUntil(flowStart + 5_000)
        assertEquals(1L, cause(sim, PriorityCause.WAKE_ON_USE) - before)
        assertEquals(1L, requests(sim, PriorityCause.WAKE_ON_USE))
        assertEquals("not mislabelled as anything else", 0L, cause(sim, PriorityCause.STALL_SUSPECT))
        assertInvariants(sim)
    }

    @Test
    fun wakeOnUseIsNotRequestedWhenTheSampleIsFresh() {
        val sim = calmSim(monitor = true)
        sim.runUntil(20 * 60_000)
        val prev = sim.core.metricsOf("n0")!!.lastSampleAt
        while (sim.core.metricsOf("n0")!!.lastSampleAt == prev) sim.runFor(250)
        val flowStart = sim.core.metricsOf("n0")!!.lastSampleAt + 1_000        // only 1 s old: the existing 4 s rule skips the probe
        val before = requests(sim, PriorityCause.WAKE_ON_USE)
        sim.userFlow("n0", flowStart, flowStart + 20_000, 2_000, 20_000)
        sim.runUntil(flowStart + 3_000)
        assertEquals(before, requests(sim, PriorityCause.WAKE_ON_USE))
    }

    @Test
    fun stallSuspicionIsCounted() {
        val sim = calmSim()
        sim.runUntil(20 * 60_000)
        val t0 = sim.now + 1_000
        for (i in 0 until 10) sim.traffic(t0 + i * 1_000L, "n0", up = 3_000, down = 0, tickMs = 1_000)   // data goes up, nothing comes back
        sim.runUntil(t0 + 12_000)
        assertTrue("stall requests ${requests(sim, PriorityCause.STALL_SUSPECT)}", requests(sim, PriorityCause.STALL_SUSPECT) >= 1)
        assertTrue(cause(sim, PriorityCause.STALL_SUSPECT) >= 1)
        assertInvariants(sim)
    }

    @Test
    fun failureRecheckIsCounted() {
        val sim = calmSim()
        sim.runUntil(10 * 60_000)
        sim.model("n0", Models.deadFrom(sim.now + 1, 40))
        sim.runFor(2 * 60_000)
        assertTrue("recheck requests ${requests(sim, PriorityCause.FAILURE_RECHECK)}", requests(sim, PriorityCause.FAILURE_RECHECK) >= 1)
        assertTrue(cause(sim, PriorityCause.FAILURE_RECHECK) >= 1)
        assertInvariants(sim)
    }

    @Test
    fun failoverVerificationIsCountedAsItsOwnCause() {
        val run = FailoverScenarios.staleStandbys(ageAtBeginMs = 60_000, candidates = listOf("B", "C"), candidatesHangAfterBegin = true)
        val sim = run.sim
        assertTrue(cause(sim, PriorityCause.FAILOVER_VERIFY) >= 2)
        assertEquals(sim.core.counters.total.probesByKind[ProbeKind.FAILOVER_VERIFY.ordinal], cause(sim, PriorityCause.FAILOVER_VERIFY))
        assertInvariants(sim)
    }

    @Test
    fun aQuietCalmNetworkHasNoPriorityProbesAtAll() {
        val sim = calmSim(filter = true, monitor = true, screenOffAt = 60_000)
        sim.runFor(60 * 60_000)
        assertEquals(0L, sim.core.counters.total.priorityProbesByCause.sum())
    }

    @Test
    fun invariantsHoldInAMixedBusyDay() {
        val sim = calmSim(monitor = true)
        sim.model("n11", Models.dead())
        sim.screen(10 * 60_000, false); sim.screen(40 * 60_000, true)
        var t = 12 * 60_000L
        while (t < 90 * 60_000) { sim.userFlow("n0", t, t + 2_000, 2_000, 8_000); t += 47_000 }
        sim.runFor(2 * 3_600_000L)
        assertInvariants(sim)
        assertTrue(cause(sim, PriorityCause.WAKE_ON_USE) > 0)
        assertTrue(cause(sim, PriorityCause.SCREEN_ON) == 1L)
    }

    @Test
    fun countersLineShowsEveryCause() {
        val sim = calmSim(screenOffAt = 60_000)
        sim.screen(10 * 60_000, true)
        sim.runFor(12 * 60_000)
        val line = sim.core.counters.summaryLine(sim.now)
        assertTrue(line, line.contains("prio[wake=") && line.contains("stall=") && line.contains("recheck=") && line.contains("screenOn=1") && line.contains("verify=") && line.contains("other=0"))
        assertTrue(line, line.contains("req[wake="))
        assertTrue(!line.contains('\n'))
        assertTrue(sim.core.counters.report(sim.now).contains("priority probes by cause"))
    }

    // ---------------------------------------------------------------- what the Step 3 filter does (and does not) change
    private fun hourWithBursts(filter: Boolean, everyMs: Long?, bytes: Pair<Long, Long> = 1_000L to 3_000L): AutoSim {
        val sim = calmSim(filter = filter, monitor = true, screenOffAt = 60_000)
        if (everyMs != null) {
            var t = 10 * 60_000L + 3_700
            while (t < 60 * 60_000L) { sim.userFlow("n0", t, t + 1_000, bytes.first, bytes.second); t += everyMs }
        }
        sim.runFor(60 * 60_000L)
        return sim
    }

    /** The part of the log's finding 1 that the filter removes: wake-on-use triggered by our own probes' bytes. */
    @Test
    fun filterRemovesWakeProbesThatWereTriggeredByTheProbesOwnBytes() {
        val old = cause(hourWithBursts(filter = false, everyMs = null), PriorityCause.WAKE_ON_USE)
        val new = cause(hourWithBursts(filter = true, everyMs = null), PriorityCause.WAKE_ON_USE)
        assertTrue("filter off: $old wake probes/h on an idle phone (observed 24)", old >= 15)
        assertEquals("filter on", 0L, new)
    }

    /** The part that remains: genuine background traffic (DoT, Telegram ...) is real activity and still wakes the node. */
    @Test
    fun genuineBackgroundBurstsStillTriggerWakeOnUse_theFilterDoesNotRemoveThem() {
        val old = cause(hourWithBursts(false, 30_000), PriorityCause.WAKE_ON_USE)
        val sim = hourWithBursts(true, 30_000)
        val new = cause(sim, PriorityCause.WAKE_ON_USE)
        // observed: 83/h without the filter, 100/h with it (~1.7/min, close to the ~2/min on the device)
        assertTrue("filter on: $new wake probes/h with a 4 KB burst every 30 s", new in 80..130)
        assertTrue("the filter does not reduce it: $old -> $new", new >= old)
        assertEquals(0L, cause(sim, PriorityCause.STALL_SUSPECT))
    }

    /** Size does not matter for a burst that does not overlap a probe: the ceiling only applies to ticks that overlap one. */
    @Test
    fun burstSizeAboveTheCeilingMakesNoDifferenceWhenItDoesNotOverlapAProbe() {
        val small = cause(hourWithBursts(true, 30_000, 1_000L to 3_000L), PriorityCause.WAKE_ON_USE)
        val large = cause(hourWithBursts(true, 30_000, 4_000L to 40_000L), PriorityCause.WAKE_ON_USE)
        assertEquals(small, large)
    }

    /** Wake probes scale with the burst rate; the only spacing is "8 s idle" + "sample older than 4 s". */
    @Test
    fun wakeProbesScaleWithTheBurstRate() {
        val every60 = cause(hourWithBursts(true, 60_000), PriorityCause.WAKE_ON_USE)
        val every15 = cause(hourWithBursts(true, 15_000), PriorityCause.WAKE_ON_USE)
        assertTrue("60 s: $every60, 15 s: $every15", every15 > every60 * 3)
    }
}
