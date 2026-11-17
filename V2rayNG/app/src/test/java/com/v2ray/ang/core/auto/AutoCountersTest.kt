package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AutoCountersTest {

    // ---------------------------------------------------------------- unit level (AutoCounters alone)
    @Test
    fun factorBucketsMapTheValuesTheSchedulerProduces() {
        val expected = listOf(0.5, 0.75, 1.0, 1.5, 2.0, 2.5, 3.0)
        expected.forEachIndexed { i, f -> assertEquals(i.toLong(), AutoCounters.factorBucket(f).toLong()) }
        assertEquals(expected.size.toLong(), AutoCounters.factorBucket(1.234).toLong())
    }

    @Test
    fun outcomeMappingCoversEveryFailureKind() {
        for (k in FailureKind.entries) {
            val o = AutoCounters.outcomeOf(ProbeResult("g", 0, null, k, 1))
            assertEquals(k.name, o.name)
        }
        assertEquals(ProbeOutcome.OK, AutoCounters.outcomeOf(ProbeResult("g", 0, 55, null, 1)))
    }

    @Test
    fun perDayBlocksRollOverAndOldDaysArePruned() {
        val c = AutoCounters(estimatedProbeBytes = 1_000, dayMs = 1_000, keepDays = 3)
        c.begin(0)
        for (t in longArrayOf(0, 500, 1_500, 2_500, 3_500, 4_500)) {
            c.onProbeIssued(t, NodeRole.PRIMARY, ProbeTier.ACTIVE, ProbeKind.SCHEDULED, true, false)
        }
        assertEquals(6L, c.total.probes)
        assertEquals(listOf(2, 3, 4), c.retainedDays().map { it.first })
        assertEquals(1L, c.day(4_999).probes)
        assertEquals(5, c.dayIndex(5_000) )
        assertEquals(6_000L, c.estimatedBytes(c.total.probes))
    }

    @Test
    fun timeIsAttributedToTheStateOfThePreviousDrive() {
        val c = AutoCounters()
        c.advance(0, 1.0, true, false)
        c.advance(10_000, 0.75, true, false)        // 10 s at f1.0, screen on
        c.advance(25_000, 0.75, false, false)       // 15 s at f0.75, screen on
        c.advance(60_000, Double.NaN, false, true)  // 35 s at f0.75, screen OFF
        c.advance(70_000, 1.5, true, false)         // 10 s offline, screen off
        val t = c.total
        assertEquals(10_000L, t.factorTimeMs[2])    // 1.0
        assertEquals(50_000L, t.factorTimeMs[1])    // 0.75
        assertEquals(10_000L, t.offlineMs)
        assertEquals(45_000L, t.screenOffMs)
        assertEquals(70_000L, t.observedMs)
    }

    @Test
    fun failoverLatencyIsTriggerToAcceptedApply() {
        val c = AutoCounters()
        c.onFailoverTriggered(1_000)
        c.onFailoverApplyResult(1_450, true)
        c.onFailoverTriggered(5_000)
        c.onFailoverApplyResult(5_100, false)       // a rejected apply is not a latency sample
        c.onFailoverApplyResult(7_000, true)        // retry accepted (trigger still pending)
        val t = c.total
        assertEquals(2L, t.failoverTriggers)
        assertEquals(2L, t.failoverApplied)
        assertEquals(1L, t.failoverApplyFailed)
        assertEquals(2_000L, t.failoverLatencyMaxMs)
        assertEquals(2_000L, t.failoverLatencyLastMs)
        assertEquals(2_450L, t.failoverLatencySumMs)
    }

    @Test
    fun snapshotWritesAreCounted() {
        val c = AutoCounters()
        c.onSnapshotWrite(0, 12); c.onSnapshotWrite(30_000, 12)
        assertEquals(2L, c.total.snapshotWrites)
        assertEquals(24L, c.total.snapshotNodeEntries)
    }

    @Test
    fun summaryIsOneShortLineAndLabelsBytesAsAnEstimate() {
        val c = AutoCounters(estimatedProbeBytes = 6_000)
        c.onProbeIssued(0, NodeRole.COLD, ProbeTier.COLD, ProbeKind.SCHEDULED, false, true)
        val line = c.summaryLine(1_000)
        assertFalse(line.contains('\n'))
        assertTrue(line.length < 1_500)
        assertTrue(line, line.contains("(est,"))
        assertTrue(line, line.contains("probes=1"))
        assertTrue(c.report(1_000).contains("ESTIMATE"))
    }

    @Test
    fun recordingIsCheap() {
        val c = AutoCounters()
        val t0 = System.nanoTime()
        val n = 2_000_000
        for (i in 0 until n) c.onProbeIssued(i.toLong(), NodeRole.COLD, ProbeTier.COLD, ProbeKind.SCHEDULED, true, false)
        val perCallNs = (System.nanoTime() - t0) / n
        println("onProbeIssued: ~$perCallNs ns/call")
        assertEquals(n.toLong(), c.total.probes)
        assertTrue("$perCallNs ns/call", perCallNs < 2_000)      // generous: not a benchmark, just a "no accidental O(n)" guard
    }

    // ---------------------------------------------------------------- scheduler hook
    @Test
    fun schedulerReportsWhichProbesDrewABudgetToken() {
        val cfg = HealthCheckConfig(jitterFraction = 0.0)
        val s = ProbeScheduler(cfg, Random(1))
        val prim = Fixtures.healthy("p", 40)
        val cool = Fixtures.cooldown("c")
        val cold = Fixtures.unknown("u")
        val nodes = listOf(prim, cool, cold)
        val pool = Fixtures.poolOf(nodes, "p")
        val out = s.pollDue(100_000, nodes, pool, Fixtures.ctx(), slots = 3).map { it.first }.toSet()
        assertEquals(setOf("p", "c", "u"), out)
        assertTrue(s.drewTokenInLastPoll("u"))
        assertFalse(s.drewTokenInLastPoll("p"))
        assertFalse(s.drewTokenInLastPoll("c"))
        s.pollDue(100_001, nodes, pool, Fixtures.ctx(), slots = 0)
        assertFalse("cleared on every poll", s.drewTokenInLastPoll("u"))
    }

    @Test
    fun tierOfMatchesTheIntervalLogic() {
        val n0 = Fixtures.healthy("n0", 40); val n1 = Fixtures.healthy("n1", 50); val n2 = Fixtures.healthy("n2", 60)
        val n3 = Fixtures.healthy("n3", 70); val n4 = Fixtures.healthy("n4", 80)
        val unk = Fixtures.unknown("unk"); val cool = Fixtures.cooldown("cool")
        val all = listOf(n0, n1, n2, n3, n4, unk, cool)
        val pool = Fixtures.poolOf(all, "n0")
        val s = ProbeScheduler(HealthCheckConfig(), Random(1))
        val c = Fixtures.ctx()
        assertEquals(ProbeTier.ACTIVE, s.tierOf(n0, pool, c))
        assertEquals(ProbeTier.STANDBY, s.tierOf(n1, pool, c))
        assertEquals(ProbeTier.WARM, s.tierOf(n2, pool, c))
        assertEquals(ProbeTier.COLD, s.tierOf(n4, pool, c))
        assertEquals(ProbeTier.CHECKING, s.tierOf(unk, pool, c))
        assertEquals(ProbeTier.COOLDOWN, s.tierOf(cool, pool, c))
    }

    // ---------------------------------------------------------------- integration with the real AutoCore
    private fun busySim(): AutoSim {
        val sim = AutoSim()
        val ids = (0 until 12).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, if (i == 11) Models.dead() else Models.ok(40L + i * 9)) }
        sim.start(ids, "n0")
        sim.screen(10 * 60_000, false)
        sim.screen(70 * 60_000, true)
        sim.runFor(2 * 3_600_000L)
        return sim
    }

    @Test
    fun probeCountersMatchTheHarnessRecordExactly() {
        val sim = busySim()
        val t = sim.core.counters.total
        assertEquals(sim.probes.size.toLong(), t.probes)
        assertEquals(t.probes, t.probesByKind.sum())
        assertEquals(t.probes, t.probesByRole.sum())
        assertEquals(t.probes, ProbeTier.entries.sumOf { t.tierTotal(it) })
        assertEquals(sim.probes.count { it.priority }.toLong(), t.probesByKind[ProbeKind.PRIORITY.ordinal] + t.probesByKind[ProbeKind.FAILOVER_VERIFY.ordinal])
        val screenOff = sim.probes.count { it.issuedAt in (10 * 60_000L)..(70 * 60_000L - 1) }
        assertTrue("screen-off probes ${t.probesScreenOff} vs harness $screenOff", kotlin.math.abs(t.probesScreenOff - screenOff) <= 2)
    }

    @Test
    fun outcomesAddUpToDeliveredResults() {
        val sim = busySim()
        val t = sim.core.counters.total
        val delivered = sim.probes.count { it.doneAt <= sim.now }
        assertEquals(delivered.toLong(), t.outcomes.sum())
        assertEquals(sim.probes.count { it.ok && it.doneAt <= sim.now }.toLong(), t.outcomes[ProbeOutcome.OK.ordinal])
        assertEquals(0L, t.outcomes[ProbeOutcome.STALE_DROPPED.ordinal])
    }

    @Test
    fun tokenProbesNeverExceedTheBucket() {
        val sim = busySim()
        val t = sim.core.counters.total
        val maxTokens = 10 + 3 * 10 + 0.5 * 60 + 3 * 50          // burst + 10 min on + 60 min off + 50 min on, upper bound
        assertTrue("token probes ${t.probesDrewToken} <= $maxTokens", t.probesDrewToken <= maxTokens + 1)
        assertTrue(t.probesDrewToken > 0)
        val nonBudgeted = t.tierTotal(ProbeTier.ACTIVE) + t.tierTotal(ProbeTier.COOLDOWN) + t.tierTotal(ProbeTier.STANDBY)
        assertTrue(t.probes - nonBudgeted >= t.probesDrewToken)
    }

    @Test
    fun screenOffTimeAndFactorBucketsAreAccounted() {
        val sim = busySim()
        val t = sim.core.counters.total
        val offMin = t.screenOffMs / 60_000.0
        assertTrue("screen-off minutes $offMin (expected 60 +/- 2)", offMin in 58.0..62.0)
        val bucketSum = t.factorTimeMs.sum() + t.offlineMs
        assertEquals(t.observedMs, bucketSum)
        assertTrue("observed ${t.observedMs}", t.observedMs in 7_150_000L..7_200_000L)
    }

    @Test
    fun screenOnAfterScreenOffCountsAPriorityProbeOfTheActiveNode() {
        val sim = busySim()
        val t = sim.core.counters.total
        assertTrue(t.probesByTierKind[ProbeTier.ACTIVE.ordinal][ProbeKind.PRIORITY.ordinal] >= 1)
        assertTrue(sim.probes.any { it.priority && it.guid == "n0" && it.issuedAt in (70 * 60_000L)..(70 * 60_000L + 100) })
    }

    @Test
    fun staleGenerationResultsAreCountedAndIgnored() {
        val sim = AutoSim()
        sim.model("n0", Models.ok(40)); sim.start(listOf("n0"), "n0")
        val gen = sim.core.currentGeneration()
        sim.core.onProbeResult(ProbeResult("n0", sim.now, 50, null, gen - 1))
        assertEquals(1L, sim.core.counters.total.outcomes[ProbeOutcome.STALE_DROPPED.ordinal])
    }

    @Test
    fun skippedDispatchIsCounted() {
        val sim = AutoSim()
        sim.start(listOf("n0"), "n0")
        sim.core.onProbeDispatchSkipped("n0", sim.core.currentGeneration(), 5)
        assertEquals(1L, sim.core.counters.total.dispatchSkipped)
    }

    @Test
    fun failoverLatencyIsReportedForTheFreshStandbyCase() {
        val run = FailoverScenarios.freshStandby()
        val t = run.sim.core.counters.total
        assertEquals(1L, t.failoverTriggers)
        assertEquals(1L, t.failoverApplied)
        assertEquals(0L, t.failoverLatencyLastMs)
        assertEquals(1L, t.switchesByKind[SwitchKind.FAILOVER.ordinal])
    }

    @Test
    fun failoverLatencyIsTheBudgetWhenTheDeadlineDecides() {
        val run = FailoverScenarios.staleStandbys(ageAtBeginMs = 100_000, candidatesHangAfterBegin = true)
        val t = run.sim.core.counters.total
        assertEquals(2_000L, t.failoverLatencyLastMs)
        assertEquals(2_000L, t.failoverLatencyMaxMs)
    }

    @Test
    fun dayBlocksFollowTheCoreClock() {
        val sim = AutoSim()
        sim.model("n0", Models.ok(40)); sim.model("n1", Models.ok(60))
        sim.start(listOf("n0", "n1"), "n0")
        sim.runFor(26 * 3_600_000L)
        val days = sim.core.counters.retainedDays()
        assertEquals(listOf(0, 1), days.map { it.first })
        assertEquals(sim.core.counters.total.probes, days.sumOf { it.second.probes })
    }
}
