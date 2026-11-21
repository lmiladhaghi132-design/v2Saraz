package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 4b: on a network-wide detector RAISE nodes that were HEALTHY keep their state and metrics (marked "needs revalidation");
 * everything else is reset as before; no second reset on the max-hold clear; refill-on-clear stays.
 * Pool: 39 servers (30 good, 9 dead), screen off from minute 10, a 30 s total outage at 25:00 -> one raise and one clear.
 */
class KeepHealthyOnRaiseTest {

    private fun cfg(keep: Boolean = true, refill: Boolean = true) = AutoConfig(
        health = HealthCheckConfig(jitterFraction = 0.0, keepHealthyOnGlobalDegradation = keep, refillBurstOnDetectorClear = refill),
        switching = SwitchConfig(policyHardeningEnabled = true),
    )

    private val ids = (0 until 39).map { "n$it" }
    private fun healthy(sim: AutoSim) = ids.count { sim.core.stateOf(it) == NodeState.HEALTHY }

    private class Marks(val raiseAt: Long, val clearAt: Long)

    private fun marks(keep: Boolean): Marks {
        val sim = Step4Scenarios.singleOutage(cfg(keep), runMs = 60 * 60_000L)
        return Marks(Step4Scenarios.logTime(sim, "RAISED"), Step4Scenarios.logTime(sim, "CLEARED"))
    }

    /** Required: right after the clear the healthy count equals the count before the raise. */
    @Test
    fun healthyCountRightAfterTheClearEqualsTheCountBeforeTheRaise() {
        val m = marks(keep = true)
        assertTrue("raise ${m.raiseAt}, clear ${m.clearAt}", m.raiseAt in 1_500_000L..1_530_000L && m.clearAt > m.raiseAt)
        val before = healthy(Step4Scenarios.singleOutage(cfg(), runMs = m.raiseAt - 5_000))
        val afterClear = healthy(Step4Scenarios.singleOutage(cfg(), runMs = m.clearAt + 1_000))
        val during = healthy(Step4Scenarios.singleOutage(cfg(), runMs = m.raiseAt + 5_000))
        assertTrue("a real pool before the event: $before", before >= 25)
        assertEquals("healthy before the raise == right after the clear", before, afterClear)
        assertEquals("and also while degraded", before, during)

        // the flag off (Step 3b) collapses the pool at the raise
        val mOff = marks(keep = false)
        val afterClearOff = healthy(Step4Scenarios.singleOutage(cfg(keep = false), runMs = mOff.clearAt + 1_000))
        assertTrue("Step 3b behaviour: $afterClearOff healthy right after the clear (before: $before)", afterClearOff <= 5)
    }

    @Test
    fun noSecondResetOnTheMaxHoldClearPath() {
        val on = Step4Scenarios.singleOutage(cfg(), runMs = 60 * 60_000L).core.counters.total
        val off = Step4Scenarios.singleOutage(cfg(keep = false), runMs = 60 * 60_000L).core.counters.total
        assertEquals(1L, on.globalDegradationRaised)
        assertEquals(1L, on.detectorClears)
        assertEquals("handler did not run again on the clear", 0L, on.globalDegradationOther)
        assertEquals(0L, on.nodeResetsOnOther)
        assertEquals("Step 3b: the clear ran the handler (and reset) a second time", 1L, off.globalDegradationOther)
        assertTrue(off.nodeResetsOnOther >= 1)
    }

    @Test
    fun theNoEvidenceClearIsLoggedAndTheHandlerReportsKeptAndResetNodes() {
        val sim = Step4Scenarios.singleOutage(cfg(), runMs = 60 * 60_000L)
        val handler = sim.logLines.firstOrNull { "network-wide degradation handler:" in it }!!
        assertTrue(handler, Regex("handler: [0-9]+ HEALTHY node\\(s\\) kept \\(marked for revalidation\\), [0-9]+ other node\\(s\\) reset to UNKNOWN").containsMatchIn(handler))
        val t = sim.core.counters.total
        assertTrue("kept ${t.nodesKeptOnRaise}", t.nodesKeptOnRaise >= 25)
        assertTrue("only the non-HEALTHY nodes were reset: ${t.nodeResetsOnRaise}", t.nodeResetsOnRaise in 1..12)
        if (sim.logLines.any { "no recent probe evidence" in it }) assertTrue(sim.logLines.any { "NOT reset again" in it })
    }

    @Test
    fun forgivenFailuresPolicyResetAndRefillOnClearAreKept() {
        val sim = Step4Scenarios.singleOutage(cfg(), runMs = 60 * 60_000L)
        val t = sim.core.counters.total
        assertEquals("refill on clear stays (Step 3b)", 1L, t.burstRefillsAfterClear)
        // failures during the degraded period are forgiven: no healthy node was demoted by the outage
        assertEquals(0L, t.revalidationDemotions)
        for (g in ids.take(30)) assertTrue("$g is ${sim.core.stateOf(g)}", sim.core.stateOf(g) != NodeState.UNHEALTHY)
        assertTrue(sim.logLines.any { "policy reset + warmup" in it })
    }

    // ---------------------------------------------------------------- failover right after the clear
    private class Failover(val sim: AutoSim, val begin: Long, val raiseAt: Long)

    private fun failoverAfterClear(keep: Boolean): Failover {
        val m = marks(keep)
        val at = m.clearAt + 300                      // right after the clear: nothing has been revalidated yet
        val best = Step4Scenarios.singleOutage(cfg(keep), runMs = at - 1).core.bestNode!!
        val sim = Step4Scenarios.singleOutage(cfg(keep), runMs = at + 20_000, before = { s ->
            s.model(best, Models.deadFrom(at, 40))
            s.at(at) { onPassive(PassiveEvent.ConnectionFailure(best, FailureKind.RESET), at) }
            s.at(at) { onPassive(PassiveEvent.ConnectionFailure(best, FailureKind.RESET), at) }
        })
        return Failover(sim, at, m.raiseAt)
    }

    /** Required: failover right after the clear still switches within the 2 s verification budget, on a node sampled AFTER the event. */
    @Test
    fun failoverRightAfterTheClearSwitchesWithinTheVerificationBudget() {
        for (keep in listOf(true, false)) {
            val f = failoverAfterClear(keep)
            val fo = f.sim.applies.filter { it.action.kind == SwitchKind.FAILOVER && it.at >= f.begin }
            assertTrue("keep=$keep: a failover happened: ${f.sim.applies.map { it.action.kind to it.at }}", fo.isNotEmpty())
            val a = fo.first()
            assertTrue("keep=$keep: failover ${a.at - f.begin} ms after the failure (budget 2000)", a.at - f.begin <= 2_000)
            assertTrue(a.action.guid != a.action.from)
            val sampledAt = f.sim.core.metricsOf(a.action.guid)!!.lastSampleAt
            assertTrue("keep=$keep: the chosen node was (re)measured after the raise, not trusted on a pre-event sample ($sampledAt vs raise ${f.raiseAt})", sampledAt > f.raiseAt)
        }
        val on = failoverAfterClear(true)
        assertTrue("candidates were verified, not trusted", on.sim.core.counters.total.priorityProbesByCause[PriorityCause.FAILOVER_VERIFY.ordinal] >= 1)
    }

    // ---------------------------------------------------------------- "verified, not trusted"
    /** Mechanism level: a kept node ranks with lastSampleAt = 0, so failover neither calls it fresh nor accepts it as "stale but recent". */
    @Test
    fun aMarkedNodeIsNeitherFreshNorAcceptableStaleForFailover() {
        val now = 1_000_000L
        fun step(flagB: Boolean, ageMs: Long, at: Long): FailoverManager.Step {
            val a = Fixtures.healthy("A", 40, now - 300_000)
            val b = Fixtures.healthy("B", 50, now - ageMs)
            b.needsRevalidation = flagB
            val pool = Fixtures.poolOf(listOf(a, b), best = "A", now = now)
            assertEquals(if (flagB) 0L else b.metrics.lastSampleAt, pool.healthyRanked.first { it.guid == "B" }.lastSampleAt)
            val fm = FailoverManager(); fm.begin("A", "test", now)
            return fm.step(at, pool.healthyRanked)
        }
        // fresh sample (5 s old): unmarked -> immediate switch; marked -> must be verified first
        assertTrue(step(false, 5_000, now) is FailoverManager.Step.Switch)
        assertTrue("marked: ${step(true, 5_000, now)}", step(true, 5_000, now) is FailoverManager.Step.Verify)
        // 100 s old sample at the 2 s deadline: unmarked -> accepted as stale-but-recent; marked -> not trusted
        val deadline = now + FailoverConfig().maxRecoveryTimeMs
        assertTrue(step(false, 100_000, deadline) is FailoverManager.Step.Switch)
        assertFalse("marked: ${step(true, 100_000, deadline)}", step(true, 100_000, deadline) is FailoverManager.Step.Switch)
    }

    /**
     * SMOKE TEST (does not discriminate by itself): screen ON, a 90 s total outage, so the detector clears (no-evidence path) while the outage
     * is still on and the kept nodes have not been re-measured. The active node then fails and nobody can be verified. No failover is taken
     * onto an unverified node. In this scenario the failing verification probes make the detector RAISE again within a second, which cancels the
     * failover whether or not nodes are marked, so the real proof of "verified, not trusted" is the mechanism test above
     * (aMarkedNodeIsNeitherFreshNorAcceptableStaleForFailover) plus the demotion / revalidation tests. Refill is disabled to keep it simple.
     */
    @Test
    fun coreLevel_smoke_noFailoverOntoKeptNodesWhileTheOutageIsStillOn() {
        val t0 = 10 * 60_000L
        fun build(keep: Boolean, failAt: Long?): AutoSim {
            val sim = AutoSim(cfg(keep, refill = false))
            val ids12 = (0 until 12).map { "n$it" }
            ids12.forEachIndexed { i, g -> sim.model(g, AutoSim.Model { _, issued, timeout ->
                if (issued in t0 until t0 + 90_000) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT) else AutoSim.Resp(40L + i * 5, 40L + i * 5, null) }) }
            sim.start(ids12, "n0")
            sim.passiveFailure(t0 + 1_000, "n0"); sim.passiveFailure(t0 + 1_000, "n0")
            if (failAt != null) {
                sim.at(failAt) { onPassive(PassiveEvent.ConnectionFailure(bestNode!!, FailureKind.RESET), failAt) }
                sim.at(failAt) { onPassive(PassiveEvent.ConnectionFailure(bestNode!!, FailureKind.RESET), failAt) }
            }
            sim.runUntil((failAt ?: (t0 + 5 * 60_000L)) + 20_000)
            return sim
        }
        val probe = build(true, null)
        val clearAt = Step4Scenarios.logTime(probe, "CLEARED")
        assertTrue("the detector cleared at $clearAt while the outage (until ${t0 + 90_000}) is still on", clearAt in (t0 + 30_000)..(t0 + 90_000))
        assertTrue("the kept nodes are still unvalidated at the clear: ${probe.core.counters.poolNeedsRevalidation}", build(true, clearAt + 300).core.counters.total.nodesKeptOnRaise > 5)
        val at = clearAt + 300
        val kept = build(true, at).applies.filter { it.action.kind == SwitchKind.FAILOVER && it.at >= at }
        assertTrue("keep=true: no failover onto an unverified node: ${kept.map { it.action.guid to (it.at - at) }}", kept.isEmpty())
        // control: Step 3b behaviour (every node UNKNOWN) does not trust them either; so the refusal above is not an artefact of the scenario
        val off = build(false, at).applies.filter { it.action.kind == SwitchKind.FAILOVER && it.at >= at }
        assertTrue("keep=false: ${off.map { it.action.guid }}", off.isEmpty())
    }

    // ---------------------------------------------------------------- a node that died during the outage
    /** Required: a node that died during the outage leaves HEALTHY on its first failed probe after the clear. */
    @Test
    fun aNodeThatDiedDuringTheOutageIsDemotedByItsFirstFailedProbe() {
        val t0 = 25 * 60_000L
        fun deadNode(s: AutoSim) = s.model("n1", Models.deadFrom(t0, 0))            // n1 (a good HOT/WARM node) dies with the outage and never comes back
        val find = Step4Scenarios.singleOutage(cfg(), runMs = 3 * 3_600_000L, before = ::deadNode)
        val raiseAt = Step4Scenarios.logTime(find, "RAISED"); val clearAt = Step4Scenarios.logTime(find, "CLEARED")
        val firstFail = find.probes.first { it.guid == "n1" && it.issuedAt >= clearAt && !it.ok }
        // state just before and just after that probe's result
        val seen = HashMap<String, NodeState?>()
        Step4Scenarios.singleOutage(cfg(), runMs = firstFail.doneAt + 5_000, before = { s ->
            deadNode(s)
            s.at(firstFail.doneAt - 1) { seen["before"] = stateOf("n1"); emptyList() }
            s.at(firstFail.doneAt + 1) { seen["after"] = stateOf("n1"); emptyList() }
        })
        assertEquals("kept HEALTHY across the raise and the clear (its pre-event samples are not trusted)", NodeState.HEALTHY, seen["before"])
        assertTrue("left HEALTHY on its first failed probe: ${seen["after"]}", seen["after"] != NodeState.HEALTHY)
        assertEquals(1L, find.core.counters.total.revalidationDemotions)
        // and from there it follows the normal path to a tripped circuit
        assertTrue("n1 ends as ${find.core.stateOf("n1")}", find.core.stateOf("n1") in listOf(NodeState.UNHEALTHY, NodeState.COOLDOWN))
        assertTrue("n1 never answered after the outage began (raise $raiseAt)", find.probes.none { it.guid == "n1" && it.issuedAt >= t0 && it.ok })
    }

    /**
     * A kept node is revalidated by its first probe result. With the screen off the shared probe budget is tiny, so mostly the nodes that are
     * probed on a schedule (active, HOT/WARM) get revalidated soon; the rest stay marked (they are verified on demand by failover and are not
     * promoted on pre-event samples). Healthy nodes that answer are never demoted.
     */
    @Test
    fun keptNodesThatAnswerTheirFirstProbeAreRevalidatedAndStayHealthy() {
        val sim = Step4Scenarios.singleOutage(cfg(), runMs = 3 * 3_600_000L)
        val t = sim.core.counters.total
        assertTrue("revalidated ${t.revalidated}", t.revalidated >= 3)             // observed 4: the active node and the scheduled standbys
        assertEquals(0L, t.revalidationDemotions)
        assertTrue("pool still healthy: ${healthy(sim)}", healthy(sim) >= 25)
        assertEquals("marked + revalidated == kept (nothing is lost or double counted)", t.nodesKeptOnRaise, t.revalidated + sim.core.counters.poolNeedsRevalidation.toLong())
    }

    // ---------------------------------------------------------------- cost
    /** Required: probes/h afterwards return to the calm baseline. */
    @Test
    fun probesPerHourReturnToTheCalmBaseline() {
        fun hour(sim: AutoSim, from: Long) = sim.probes.count { it.issuedAt in from until from + 3_600_000 }.toDouble()
        val clearAt = marks(true).clearAt
        val on = Step4Scenarios.singleOutage(cfg(), runMs = clearAt + 2 * 3_600_000L)
        // calm baseline: same pool, no outage at all (outage window moved far away)
        val calm = AutoSim(cfg())
        val t0 = 25 * 60_000L
        ids.forEachIndexed { i, g -> calm.model(g, if (i >= 30) Models.dead() else Models.ok(40L + i * 5)) }
        calm.start(ids, "n0"); calm.screen(10 * 60_000, false)
        calm.runUntil(clearAt + 2 * 3_600_000L)
        val afterOn = hour(on, clearAt + 3_600_000L); val baseline = hour(calm, clearAt + 3_600_000L)
        assertTrue("after the event $afterOn/h vs calm $baseline/h", afterOn <= baseline * 1.15)
        // observed (sim): 75 vs 75
        val offAfter = hour(Step4Scenarios.singleOutage(cfg(keep = false), runMs = clearAt + 2 * 3_600_000L), clearAt + 3_600_000L)
        assertTrue("Step 3b behaviour also returns: $offAfter/h", offAfter <= baseline * 1.15)
    }

    // ---------------------------------------------------------------- the flag off is the old behaviour
    @Test
    fun withTheFlagOffTheHandlerStillResetsEveryNodeOnTheRaise() {
        val m = marks(keep = false)
        val sim = Step4Scenarios.singleOutage(cfg(keep = false), runMs = m.raiseAt + 5_000)
        assertTrue("healthy ${healthy(sim)} right after the raise", healthy(sim) <= 2)
        assertEquals(0L, sim.core.counters.total.nodesKeptOnRaise)
    }
}
