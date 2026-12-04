package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 4a: confirmations are measurements (not clock ticks); a dwell keeps PERFORMANCE switches from chaining in warmup. */
class PolicyHardeningTest {

    private fun engine(hardened: Boolean = true) = PolicyEngine(SwitchConfig(policyHardeningEnabled = hardened))

    private fun best(sampleAt: Long) = RankedNode("A", 70.0, 100.0, NodeState.HEALTHY, 600_000, 50, sampleAt, true, 0)
    private fun challenger(sampleAt: Long) = RankedNode("B", 90.0, 60.0, NodeState.HEALTHY, 60_000, 8, sampleAt, true, 0)

    private fun eval(e: PolicyEngine, now: Long, bestAt: Long, chAt: Long, disruptive: Boolean = false) =
        e.evaluate(PolicyEngine.Input(now, best(bestAt), challenger(chAt), frozen = false, stableExit = false, disruptive = disruptive, idle = true))

    // ---------------------------------------------------------------- 1. measurement-driven confirmations
    /** Required: frozen sample times with advancing event time never produce a PERFORMANCE switch. */
    @Test
    fun frozenSamplesWithAdvancingEventTimeNeverSwitch() {
        val e = engine()
        var t = 100_000L
        repeat(2_000) {                                         // 30 minutes of events, every 900 ms
            val v = eval(e, t, bestAt = 1_000, chAt = 1_000)    // nobody measured anything since t = 1 s
            assertTrue("t=$t: $v", v is PolicyEngine.Verdict.Hold)
            t += 900
        }
        assertEquals("the count never advanced past the first sighting", 1, e.confirmationCount)
    }

    @Test
    fun theOldBehaviorSwitchesOnTheSameFrozenData_ThisIsWhatWasFixed() {
        val e = engine(hardened = false)
        val verdicts = listOf(100_000L, 100_900L, 101_800L).map { eval(e, it, 1_000, 1_000) }
        assertTrue(verdicts.last().toString(), verdicts.last() is PolicyEngine.Verdict.Switch)
    }

    /** Required: fresh samples still produce the switch, after the usual 3 confirmations 900 ms apart. */
    @Test
    fun freshSamplesOfBothNodesStillSwitchAfterThreeConfirmations() {
        val e = engine()
        assertTrue(eval(e, 100_000, 99_000, 99_000) is PolicyEngine.Verdict.Hold)           // 1/3: first sighting
        assertTrue(eval(e, 100_900, 100_500, 100_500) is PolicyEngine.Verdict.Hold)         // 2/3: both sampled after 100 000
        val v = eval(e, 101_800, 101_000, 101_000)                                          // 3/3
        assertTrue(v.toString(), v is PolicyEngine.Verdict.Switch)
        assertEquals(3, e.confirmationCount)
    }

    @Test
    fun bothNodesMustHaveAFreshSample() {
        val e = engine()
        eval(e, 100_000, 99_000, 99_000)
        // only the challenger measured something new
        val onlyCh = eval(e, 100_900, bestAt = 99_000, chAt = 100_500) as PolicyEngine.Verdict.Hold
        assertTrue(onlyCh.reason, onlyCh.reason.contains("confirming 1/3") && onlyCh.reason.contains("waiting for fresh samples"))
        // only the active node
        val onlyBest = eval(e, 101_800, bestAt = 101_000, chAt = 99_000) as PolicyEngine.Verdict.Hold
        assertTrue(onlyBest.reason, onlyBest.reason.contains("confirming 1/3"))
        assertEquals(1, e.confirmationCount)
        // both
        eval(e, 102_700, 102_000, 102_000)
        assertEquals(2, e.confirmationCount)
    }

    @Test
    fun theNineHundredMillisecondSpacingStillApplies() {
        val e = engine()
        eval(e, 100_000, 99_000, 99_000)
        var t = 100_100L
        while (t < 100_900) { eval(e, t, t - 50, t - 50); t += 100 }           // fresh samples every 100 ms, but < 900 ms since the last confirmation
        assertEquals(1, e.confirmationCount)
        eval(e, 100_900, 100_850, 100_850)
        assertEquals(2, e.confirmationCount)
    }

    @Test
    fun warmupKeepsItsTwoConfirmationsAndNowNeedsOneFreshSampleEach() {
        val e = engine(); e.startWarmup(100_000)
        eval(e, 100_000, 99_000, 99_000)
        assertTrue("stale: no second confirmation", eval(e, 100_900, 99_000, 99_000) is PolicyEngine.Verdict.Hold)
        val v = eval(e, 101_800, 101_000, 101_000)
        assertTrue(v.toString(), v is PolicyEngine.Verdict.Switch)
        assertEquals(2, e.confirmationCount)
    }

    @Test
    fun thresholdsAndCountsAreUnchanged() {
        val c = SwitchConfig()
        assertEquals(0.15, c.minImprovement, 0.0)
        assertEquals(15.0, c.minRttGainMs, 0.0)
        assertEquals(3, c.confirmations)
        assertEquals(900L, c.confirmSpacingMs)
        assertEquals(30_000L, c.minDwellMs)
        assertEquals(30_000L, c.minHealthyBeforePromoteMs)
        assertEquals(5, c.minSamplesBeforePromote)
        assertEquals(2, c.warmupConfirmations)
    }

    // ---------------------------------------------------------------- 2. dwell
    /** Required: an INITIAL switch followed by a PERFORMANCE switch in warmup is blocked for the dwell. */
    @Test
    fun initialThenPerformanceChainIsBlockedForTheDwellInWarmup() {
        val e = engine(); e.startWarmup(100_000)
        val initial = e.evaluate(PolicyEngine.Input(100_000, null, challenger(99_000), false, false, false, true))
        assertTrue(initial.toString(), initial is PolicyEngine.Verdict.Switch && (initial as PolicyEngine.Verdict.Switch).initial)
        e.onSwitched(100_000)
        // a better node shows up right away, with fresh samples every second
        val seen = ArrayList<String>()
        var switchedAt = -1L
        var t = 101_000L
        while (t <= 116_000L && switchedAt < 0) {
            val v = eval(e, t, bestAt = t - 100, chAt = t - 100)
            if (v is PolicyEngine.Verdict.Switch) switchedAt = t else seen.add((v as PolicyEngine.Verdict.Hold).reason)
            t += 1_000
        }
        // warmup lasts 20 s (until 120 000); dwell 15 s -> not before 115 000
        assertEquals("first PERFORMANCE switch only after the 15 s dwell", 115_000L, switchedAt)
        assertTrue(seen.toString(), seen.any { it.contains("minimum dwell") })
    }

    @Test
    fun theOldBehaviorChainsAfterTwoSeconds_ThisIsWhatWasFixed() {
        val e = engine(hardened = false); e.startWarmup(100_000)
        e.onSwitched(100_000)
        var switchedAt = -1L
        var t = 101_000L
        while (t <= 110_000L && switchedAt < 0) { if (eval(e, t, t - 100, t - 100) is PolicyEngine.Verdict.Switch) switchedAt = t; t += 1_000 }
        assertEquals("pre-hardening: the chain happens ~2 s after the previous switch", 102_000L, switchedAt)
    }

    @Test
    fun initialSwitchesThemselvesStayImmediate() {
        val e = engine(); e.startWarmup(100_000)
        e.onSwitched(99_990)                                                           // a switch 10 ms ago
        // the first pick (no best yet)
        assertTrue(e.evaluate(PolicyEngine.Input(100_000, null, challenger(99_000), false, false, false, true)).let { it is PolicyEngine.Verdict.Switch && it.initial })
        // the switch after the active node's first failed re-check
        val failedFirst = RankedNode("A", 0.0, 0.0, NodeState.CHECKING, 0, 1, 99_000, false, failedFirstChecks = 1)
        val v = e.evaluate(PolicyEngine.Input(100_001, failedFirst, challenger(99_000), false, false, false, true))
        assertTrue(v.toString(), v is PolicyEngine.Verdict.Switch && v.initial)
    }

    @Test
    fun outsideWarmupTheNormalThirtySecondDwellStillApplies() {
        for (hardened in listOf(false, true)) {
            val e = engine(hardened)                                                  // no warmup
            e.onSwitched(100_000)
            var switchedAt = -1L
            var t = 101_000L
            while (t <= 140_000L && switchedAt < 0) { if (eval(e, t, t - 100, t - 100) is PolicyEngine.Verdict.Switch) switchedAt = t; t += 1_000 }
            assertEquals("hardened=$hardened", 130_000L, switchedAt)
        }
    }

    @Test
    fun theWarmupDwellScalesForDisruptiveSwitchesLikeTheNormalOne() {
        val e = engine(); e.startWarmup(100_000)
        e.onSwitched(100_000)
        var switchedAt = -1L
        var t = 101_000L
        // disruptive: needs the extra confirmation and the dwell factor (3x) -> 45 s, but warmup is over at 120 s: normal 30 s x 3 = 90 s applies then
        while (t <= 200_000L && switchedAt < 0) { if (eval(e, t, t - 100, t - 100, disruptive = true) is PolicyEngine.Verdict.Switch) switchedAt = t; t += 1_000 }
        assertTrue("switched at $switchedAt", switchedAt >= 145_000L)
    }

    // ---------------------------------------------------------------- the core uses it with real sample times
    private fun snapshotsOfAHistory(): Map<String, NodeSnapshot> {
        val a = AutoSim()
        val ids = (0 until 8).map { "n$it" }
        ids.forEachIndexed { i, g -> a.model(g, Models.ok(if (i == 0) 300L else 40L + i * 5)) }
        a.start(ids, "n1")
        a.runFor(40 * 60_000L)
        return a.core.snapshots(a.now, 1_700_000_000_000L)
    }

    private fun frozenSamplesCfg(hardened: Boolean, probeMode: ProbeMode = ProbeMode.WARM) = AutoConfig(
        health = HealthCheckConfig(
            jitterFraction = 0.0, probeMode = probeMode,
            activeIntervalMs = 600_000, maxActiveMs = 900_000, standbyIntervalMs = 600_000, maxStandbyMs = 600_000,
            warmIntervalMs = 600_000, maxWarmMs = 600_000, coldIntervalMs = 900_000, maxColdMs = 900_000,
        ),
        switching = SwitchConfig(policyHardeningEnabled = hardened),
    )

    /**
     * Core level: the nodes are restored from persisted snapshots (many retained samples, but no fresh sample time), the pick is a poor
     * node, and every node is probed once and then never again for the next minutes while events keep arriving every second.
     */
    private fun frozenRun(hardened: Boolean, probeMode: ProbeMode = ProbeMode.WARM): AutoSim {
        val snaps = snapshotsOfAHistory()
        val sim = AutoSim(frozenSamplesCfg(hardened, probeMode))
        val ids = (0 until 8).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, Models.ok(if (i == 0) 300L else 40L + i * 5)) }
        sim.start(ids, "n0", snaps)
        var t = 1_000L
        while (t < 10 * 60_000L) { val tt = t; sim.at(tt) { onTraffic(mapOf("n7" to TrafficDelta(10, 10)), 1_000, tt) }; t += 1_000 }
        sim.runUntil(10 * 60_000L)
        return sim
    }

    @Test
    fun coreLevel_frozenSamplesWithAdvancingEventTimeNeverProducePerformanceSwitch() {
        val sim = frozenRun(hardened = true)
        assertEquals("no PERFORMANCE switch in 10 minutes of events on frozen samples", 0, Step4Scenarios.changes(sim, SwitchKind.PERFORMANCE))
        // every node really was sampled only at discovery: the harness' probe log has nothing newer than the first minute for n0/n1
        assertTrue(sim.probes.filter { it.guid == "n1" && it.issuedAt > 120_000 }.isEmpty())
    }

    @Test
    fun coreLevel_theOldBehaviorSwitchedOnTheSameFrozenData() {
        // WARM default: observed no switch at all, restored samples do not count as live samples (liveSampleCount gate) (was: a PERFORMANCE switch
        // on the frozen restored data). Pinned to LEGACY: this test documents the pre-hardening legacy behavior; the WARM side is the next test.
        val sim = frozenRun(hardened = false, probeMode = ProbeMode.LEGACY)
        assertTrue("pre-hardening: ${sim.applies.map { it.action.kind to it.at }}", Step4Scenarios.changes(sim, SwitchKind.PERFORMANCE) >= 1)
    }

    @Test
    fun coreLevel_warmLiveSampleGateAlsoBlocksFrozenRestoredDataWithoutHardening() {
        val sim = frozenRun(hardened = false, probeMode = ProbeMode.WARM)
        assertEquals("WARM: no PERFORMANCE switch on frozen restored data even with hardening off", 0, Step4Scenarios.changes(sim, SwitchKind.PERFORMANCE))
    }

    /** Required: fresh samples still produce PERFORMANCE switches in the real core, flags on. */
    @Test
    fun coreLevel_freshSamplesStillSwitch() {
        val sim = AutoSim()
        val ids = (0 until 6).map { "n$it" }
        sim.model("n0", Models.ok(300))
        ids.drop(1).forEachIndexed { i, g -> sim.model(g, Models.ok(40L + i * 5)) }
        sim.start(ids, "n0")
        sim.runFor(15 * 60_000)
        assertTrue(sim.applies.map { it.action.kind }.toString(), Step4Scenarios.changes(sim, SwitchKind.PERFORMANCE) >= 1)
        assertFalse(sim.core.bestNode == "n0")
    }

    /** Required: failover is unaffected (the policy engine is not involved, FailoverRegressionTest passes unchanged). */
    @Test
    fun failoverIsIdenticalWithHardeningOnAndOff() {
        fun run(hardened: Boolean) = Step4Scenarios.failover(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, keepHealthyOnGlobalDegradation = false), switching = SwitchConfig(policyHardeningEnabled = hardened)))
        val on = run(true); val off = run(false)
        assertEquals(off.applies.map { Triple(it.at, it.action.kind, it.action.guid) }, on.applies.map { Triple(it.at, it.action.kind, it.action.guid) })
        assertTrue(on.applies.any { it.action.kind == SwitchKind.FAILOVER })
    }

    @Test
    fun aFailoverRightAfterAnInitialSwitchInWarmupIsImmediate() {
        val sim = AutoSim()
        sim.model("A", Models.ok(40)); sim.model("B", Models.ok(60))
        sim.start(listOf("A", "B"), null)                       // no pick yet: the INITIAL selection comes once a node has 2 samples
        sim.runFor(120_000)
        assertTrue(sim.applies.map { it.action.kind }.toString(), sim.applies.any { it.action.kind == SwitchKind.INITIAL })
        val best = sim.core.bestNode!!
        val other = if (best == "A") "B" else "A"
        sim.model(best, Models.deadFrom(sim.now + 1, 40))
        val t0 = sim.now + 1_000
        sim.passiveFailure(t0, best); sim.passiveFailure(t0, best)
        sim.runUntil(t0 + 5_000)
        val fo = sim.applies.filter { it.action.kind == SwitchKind.FAILOVER }
        assertEquals(1, fo.size)
        assertEquals(other, fo[0].action.guid)
        assertTrue("failover ${fo[0].at - t0} ms after the failure (no dwell on FAILOVER)", fo[0].at - t0 <= 2_000)
    }
}
