package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * REGRESSION GUARD. These tests pin the failover contract and must pass UNCHANGED in every later step:
 *  - a fresh standby (< freshSampleMs = 20 s, >= 2 samples) is switched to immediately,
 *  - otherwise up to verifyFanout = 2 candidates are verified with priority probes inside the 2 s budget,
 *  - at the budget a candidate whose last good sample is <= staleSampleMaxMs = 150 s old is accepted,
 *  - a COOLDOWN / open-circuit node is never a candidate.
 * If one of these needs editing, the change is not allowed to be part of a probe-cost step.
 */
class FailoverRegressionTest {

    private val cfg = FailoverConfig()

    @Test
    fun configContractIsUnchanged() {
        assertEquals(2_000L, cfg.maxRecoveryTimeMs)
        assertEquals(20_000L, cfg.freshSampleMs)
        assertEquals(150_000L, cfg.staleSampleMaxMs)
        assertEquals(2, cfg.verifyFanout)
    }

    @Test
    fun freshStandbySwitchesImmediatelyOnTheFirstFailure() {
        val run = FailoverScenarios.freshStandby()
        assertEquals(1, run.applies.size)
        val a = run.applies[0]
        assertEquals(SwitchKind.FAILOVER, a.action.kind)
        assertEquals("B", a.action.guid)
        assertEquals("A", a.action.from)
        assertEquals("same instant as the failure", run.beginAt, a.at)
        assertTrue(a.action.reason, a.action.reason.contains("fresh healthy standby"))
        // No failover-verification probe was needed. A separate WARM-mode follow-up probe
        // may run after B becomes active; it is not part of failover verification.
        assertEquals(
            0L,
            run.sim.core.counters.total.priorityProbesByCause[PriorityCause.FAILOVER_VERIFY.ordinal],
        )
    }

    @Test
    fun staleStandbyIsVerifiedWithinTheBudgetAndThenUsed() {
        val run = FailoverScenarios.staleStandbys(ageAtBeginMs = 60_000)
        val verify = run.sim.probes.filter { it.priority && it.guid == "B" && it.issuedAt == run.beginAt }
        assertEquals("one priority verification probe at the failure instant", 1, verify.size)
        assertEquals(1, run.applies.size)
        val a = run.applies[0]
        assertEquals("B", a.action.guid)
        assertEquals(SwitchKind.FAILOVER, a.action.kind)
        assertTrue("switch ${a.at - run.beginAt} ms after the failure, budget is 2000", a.at - run.beginAt <= 2_000)
        assertTrue("candidate was re-verified, not accepted stale", run.sim.core.metricsOf("B")!!.lastSampleAt >= run.beginAt)
    }

    @Test
    fun twoStaleCandidatesBothGetVerificationProbesInsideTheBudget() {
        // Both verifications are slow (hang), so neither can short-circuit the other.
        val run = FailoverScenarios.staleStandbys(ageAtBeginMs = 60_000, candidates = listOf("B", "C"), candidatesHangAfterBegin = true)
        val prio = run.sim.probes.filter { it.priority && it.guid in setOf("B", "C") && it.issuedAt in run.beginAt..(run.beginAt + 2_000) }
        assertEquals("both candidates verified (verifyFanout=2) within the 2 s budget", setOf("B", "C"), prio.map { it.guid }.toSet())
        assertEquals(1, run.applies.size)
        assertEquals(run.beginAt + 2_000, run.applies[0].at)
        assertEquals("B", run.applies[0].action.guid)   // top-ranked candidate
    }

    @Test
    fun aQuicklyVerifiedTopCandidateSwitchesAtOnce() {
        val run = FailoverScenarios.staleStandbys(ageAtBeginMs = 60_000, candidates = listOf("B", "C"))
        assertEquals(1, run.applies.size)
        val a = run.applies[0]
        assertEquals("B", a.action.guid)
        assertTrue("switched ${a.at - run.beginAt} ms after the failure", a.at - run.beginAt <= 500)
        assertTrue(run.sim.core.metricsOf("B")!!.lastSampleAt >= run.beginAt)
    }

    @Test
    fun atTheBudgetADeadlineStaleCandidateIsAccepted() {
        // 100 s old, and its verification probe hangs (priority timeout 3 s > 2 s budget).
        val run = FailoverScenarios.staleStandbys(ageAtBeginMs = 100_000, candidatesHangAfterBegin = true)
        assertEquals(1, run.applies.size)
        val a = run.applies[0]
        assertEquals("B", a.action.guid)
        assertEquals("accepted exactly when the verification budget runs out", run.beginAt + 2_000, a.at)
        assertTrue(a.action.reason, a.action.reason.contains("budget exhausted"))
    }

    @Test
    fun staleCandidateUpTo150SecondsOldIsAcceptedAtTheDeadline() {
        // age at the deadline = 147 s + 2 s = 149 s
        val run = FailoverScenarios.staleStandbys(ageAtBeginMs = 147_000, candidatesHangAfterBegin = true)
        assertEquals(1, run.applies.size)
        assertEquals(run.beginAt + 2_000, run.applies[0].at)
    }

    @Test
    fun candidateOlderThan150SecondsIsNotAcceptedAtTheDeadline() {
        // age at the deadline = 149.5 s + 2 s = 151.5 s
        val run = FailoverScenarios.staleStandbys(ageAtBeginMs = 149_500, candidatesHangAfterBegin = true, runAfterMs = 2_500)
        assertTrue("no switch to a candidate that is too old: ${run.applies}", run.applies.isEmpty())
    }

    @Test
    fun cooldownNodeIsNeverAFailoverCandidate() {
        val sim = AutoSim()
        sim.model("A", Models.ok(40))
        sim.model("B", Models.dead())          // trips, spends its time in UNHEALTHY / COOLDOWN
        sim.model("C", Models.ok(90))
        sim.start(listOf("A", "B", "C"), "A")
        sim.runFor(120_000)
        val failAt = sim.now + 1_000
        sim.model("A", Models.deadFrom(failAt, 40))
        sim.passiveFailure(failAt, "A"); sim.passiveFailure(failAt, "A")
        sim.runFor(60_000)
        assertTrue("a failover happened", sim.applies.isNotEmpty())
        assertTrue("B (dead) never chosen: ${sim.applies.map { it.action.guid }}", sim.applies.none { it.action.guid == "B" })
        assertEquals("C", sim.applies.first().action.guid)
    }

    @Test
    fun withOnlyDeadAlternativesNoFailoverSwitchHappens() {
        val sim = AutoSim()
        sim.model("A", Models.ok(40))
        sim.model("B", Models.dead())
        sim.start(listOf("A", "B"), "A")
        sim.runFor(120_000)
        val failAt = sim.now + 1_000
        sim.model("A", Models.deadFrom(failAt, 40))
        sim.passiveFailure(failAt, "A"); sim.passiveFailure(failAt, "A")
        sim.runFor(60_000)
        assertFalse("must not switch onto a node that is down: ${sim.applies.map { it.action.guid }}", sim.applies.any { it.action.guid == "B" })
        assertNotNull(sim.core.bestNode)
    }
}
