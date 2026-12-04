package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import com.v2ray.ang.core.auto.AutoSim.Resp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** WARM probe mode: single-failure failover rules, live-sample evidence, cold-based timeouts, snapshot schema. */
class WarmProbeTest {

    private val warmCfg = AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, probeMode = ProbeMode.WARM))

    /** A is active, B a fresh standby with live samples; returns the sim and the instant at which A is made to fail. */
    private fun fixture(): Pair<AutoSim, Long> {
        val sim = AutoSim(warmCfg)
        sim.model("A", Models.ok(40))
        sim.model("B", Models.ok(80))
        sim.start(listOf("A", "B"), "A")
        sim.runFor(60_000)
        val b = sim.core.metricsOf("B")!!
        check(b.liveSampleCount >= 1) { "fixture: standby needs a live sample" }
        return sim to maxOf(b.lastSampleAt + 5_000, sim.now + 1)
    }

    @Test
    fun singleTimeoutDoesNotStartFailover() {
        val (sim, failAt) = fixture()
        sim.passiveFailure(failAt, "A", FailureKind.TIMEOUT)
        sim.runUntil(failAt + 20_000)
        assertTrue("no failover on one TIMEOUT: ${sim.applies.map { it.action.reason }}", sim.applies.none { it.action.kind == SwitchKind.FAILOVER })
    }

    @Test
    fun secondTimeoutStartsFailover() {
        val (sim, failAt) = fixture()
        sim.passiveFailure(failAt, "A", FailureKind.TIMEOUT)
        sim.passiveFailure(failAt, "A", FailureKind.TIMEOUT)
        sim.runUntil(failAt + 20_000)
        val a = sim.applies.first { it.action.kind == SwitchKind.FAILOVER }
        assertEquals("B", a.action.guid)
        assertEquals(failAt, a.at)
    }

    @Test
    fun singleRefusedWithLiveStandbySwitchesImmediately() {
        val (sim, failAt) = fixture()
        sim.passiveFailure(failAt, "A", FailureKind.REFUSED)
        sim.runUntil(failAt + 20_000)
        val a = sim.applies.first { it.action.kind == SwitchKind.FAILOVER }
        assertEquals("B", a.action.guid)
        assertEquals("same instant as the failure", failAt, a.at)
    }

    @Test
    fun seededOnlyStandbyIsNotFresh() {
        val now = 100_000L
        val seededOnly = RankedNode("B", 90.0, 50.0, NodeState.HEALTHY, 60_000, 10, now - 1_000, true, 0, liveSamples = 0)
        val live = seededOnly.copy(liveSamples = 3)
        val fm = FailoverManager()
        fm.begin("A", "test", now)
        assertTrue(fm.step(now, listOf(seededOnly)) is FailoverManager.Step.Verify)
        fm.cancel(); fm.begin("A", "test", now + 10_000)
        assertTrue(fm.step(now + 10_000, listOf(live.copy(lastSampleAt = now + 9_000))) is FailoverManager.Step.Switch)
    }

    private fun snap(version: Int) = NodeSnapshot(
        guid = "x", ewmaRttMs = 900.0, jitterMs = 10.0, lossRatio = 0.0, lastSeenMs = 999_000L,
        sampleCount = 10, ewmaColdMs = 900.0, schemaVersion = version,
    )

    @Test
    fun liveSampleCountIsNotRestoredBySeed() {
        val m = NodeMetrics("x")
        m.seed(snap(NodeMetrics.SNAPSHOT_SCHEMA), 1_000_000L)
        assertTrue(m.hasRtt())
        assertEquals(10, m.sampleCount)
        assertEquals(0, m.liveSampleCount)
        m.recordSuccess(120, 5_000L)
        assertEquals(1, m.liveSampleCount)
        m.resetTransient()
        assertEquals(0, m.liveSampleCount)
    }

    @Test
    fun snapshotWithOldSchemaVersionIsIgnored() {
        val old = NodeMetrics("x")
        old.seed(snap(1), 1_000_000L)
        assertFalse(old.hasRtt())
        assertEquals(0, old.sampleCount)
        assertEquals(1, NodeSnapshot().schemaVersion)
    }

    @Test
    fun warmSamplesDriveLatencyColdSamplesOnlyTheColdEwma() {
        val m = NodeMetrics("x")
        m.recordSuccess(900, 1_000L)                          // cold, no warm yet: used for latency too
        assertEquals(900.0, m.ewmaRttMs, 0.001)
        m.recordSuccess(150, 2_000L, warm = true)             // first warm sample replaces the cold-based statistics
        assertEquals(150.0, m.ewmaRttMs, 0.001)
        m.recordSuccess(1_000, 3_000L, coldMs = 1_000)        // cold again: only the cold EWMA moves
        assertEquals(150.0, m.ewmaRttMs, 0.001)
        assertEquals(0.3 * 1_000 + 0.7 * 900, m.ewmaColdMs, 0.001)
    }

    @Test
    fun priorityTimeoutFollowsTheColdTimeout() {
        val sim = AutoSim(warmCfg)
        sim.model("A", Models.ok(1_000))
        sim.model("B", Models.ok(2_000))
        sim.start(listOf("A", "B"), "A")
        sim.runFor(60_000)
        val failAt = sim.now + 1_000
        var fired = false
        sim.model("A", AutoSim.Model { _, issued, timeout ->
            if (!fired && issued >= failAt) { fired = true; Resp(timeout, null, FailureKind.TIMEOUT) } else Resp(1_000, 1_000, null)
        })
        sim.runFor(30_000)
        val prio = sim.probes.filter { it.guid == "A" && it.priority && it.issuedAt >= failAt }
        assertTrue("a failure re-check probe ran", prio.isNotEmpty())
        // cold EWMA 1000 ms x 4.0 = 4000 ms > priorityProbeTimeoutMs (3000), capped by probeTimeoutMs (4500)
        assertTrue("priority timeouts: ${prio.map { it.timeoutMs }}", prio.all { it.timeoutMs == 4_000L })
    }
}
