package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 3b items 2 and 3: log lines for best-node changes and detector raise/clear, and the pool-state gauge. No behavior change. */
class ObservabilityTest {

    private fun lines(sim: AutoSim, vararg needles: String) = sim.logLines.filter { l -> needles.all { it in l } }

    // ---------------------------------------------------------------- best-node changes
    @Test
    fun failoverSwitchIsLoggedWithBothNodesAndTheNumbersUsed() {
        val run = FailoverScenarios.freshStandby()
        val l = lines(run.sim, "best node change:", "kind=FAILOVER")
        assertEquals(run.sim.logLines.toString(), 1, l.size)
        val line = l[0]
        assertTrue(line, line.contains("A -> B"))
        assertTrue(line, line.contains("reason=\"") && line.contains("fresh healthy standby"))
        for (needle in listOf("from=A lat=", "to=B lat=", "score=", "state=HEALTHY", "healthy=", "samples=", "lastSample=", "failover failedCandidates=0")) assertTrue("$needle in $line", line.contains(needle))
    }

    @Test
    fun initialSelectionIsLoggedAsInitial() {
        val sim = AutoSim()
        val ids = (0 until 6).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, Models.ok(40L + i * 10)) }
        sim.start(ids, null)
        sim.runFor(60_000)
        val l = lines(sim, "best node change:", "kind=INITIAL")
        assertTrue(sim.logLines.toString(), l.isNotEmpty())
        assertTrue(l[0], l[0].contains("<none> ->") && l[0].contains("confirmations=") && l[0].contains("to=") && l[0].contains("samples="))
    }

    @Test
    fun performanceSwitchIsLoggedWithConfirmationsAndWarmup() {
        val sim = AutoSim()
        val ids = (0 until 6).map { "n$it" }
        sim.model("n0", Models.ok(300))                       // the initial pick is slow ...
        ids.drop(1).forEachIndexed { i, g -> sim.model(g, Models.ok(40L + i * 5)) }   // ... the others are much better
        sim.start(ids, "n0")
        sim.runFor(10 * 60_000)
        val l = lines(sim, "best node change:", "kind=PERFORMANCE")
        assertTrue(sim.logLines.toString(), l.isNotEmpty())
        val line = l[0]
        assertTrue(line, line.contains("n0 -> ") && line.contains("sustained") && line.contains("from=n0 lat=") && line.contains("score="))
        assertTrue(line, Regex("confirmations=[0-9]+ warmup=(true|false) disruptive=(true|false)").containsMatchIn(line))
        assertEquals("every applied switch is logged exactly once", sim.applies.size, lines(sim, "best node change:").size)
    }

    @Test
    fun aFailedApplyIsLoggedToo() {
        val sim = AutoSim(applyOk = false)
        sim.model("n0", Models.ok(300)); sim.model("n1", Models.ok(40)); sim.model("n2", Models.ok(50))
        sim.start(listOf("n0", "n1", "n2"), "n0")
        sim.runFor(5 * 60_000)
        assertTrue(sim.logLines.toString(), lines(sim, "best node change FAILED to apply:").isNotEmpty())
        assertTrue(lines(sim, "best node change:").isEmpty())
    }

    // ---------------------------------------------------------------- detector raise / clear
    /** [keepHealthy] = false pins the Step 3b behaviour (reset every node on a raise) for the tests that document it. */
    private fun outage(restoreAfterMs: Long = 60_000, keepHealthy: Boolean = true): AutoSim {
        val sim = AutoSim(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, keepHealthyOnGlobalDegradation = keepHealthy)))
        val ids = (0 until 12).map { "n$it" }
        val t0 = 10 * 60_000L
        ids.forEach { g -> sim.model(g, AutoSim.Model { _, issued, timeout -> if (issued in t0 until t0 + restoreAfterMs) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT) else AutoSim.Resp(60, 60, null) }) }
        sim.start(ids, "n0")
        sim.passiveFailure(t0 + 1_000, "n0"); sim.passiveFailure(t0 + 1_000, "n0")
        sim.runUntil(t0 + 10 * 60_000L)
        return sim
    }

    @Test
    fun detectorRaiseIsLoggedWithSideNumbersAndWitnesses() {
        val sim = outage()
        val raised = lines(sim, "network-wide detector RAISED:")
        assertTrue(sim.logLines.toString(), raised.isNotEmpty())
        val line = raised[0]
        for (needle in listOf("side=failure", "failures=", "ratio=", "dense=true", "surged=", "surgeRatio=", "witnesses=", "(min 3)")) assertTrue("$needle in $line", line.contains(needle))
        val witnesses = Regex("witnesses=([0-9]+)").find(line)!!.groupValues[1].toInt()
        assertTrue("witnesses $witnesses >= 3", witnesses >= 3)
    }

    @Test
    fun detectorClearIsLoggedWithTheReason() {
        val sim = outage()
        val cleared = lines(sim, "network-wide detector CLEARED:")
        assertTrue(sim.logLines.toString(), cleared.isNotEmpty())
        assertTrue(cleared[0], cleared[0].contains("reason=") && cleared[0].contains("heldMs=") && cleared[0].contains("witnesses="))
        assertTrue("raise comes before clear", sim.logLines.indexOfFirst { "RAISED" in it } < sim.logLines.indexOfFirst { "CLEARED" in it })
        assertEquals("one line per flip", sim.core.counters.total.detectorClears, cleared.size.toLong())
    }

    @Test
    fun theHandlerLogsHowManyNodesItReset() {
        val sim = outage(keepHealthy = false)       // Step 3b semantics: every node is reset
        val h = lines(sim, "network-wide degradation handler:")
        assertTrue(sim.logLines.toString(), h.isNotEmpty())
        assertTrue(h[0], Regex("handler: [0-9]+ node\\(s\\) reset to UNKNOWN").containsMatchIn(h[0]))
        val t = sim.core.counters.total
        assertTrue("resets on raise ${t.nodeResetsOnRaise}", t.nodeResetsOnRaise >= 10)
        val logged = h.sumOf { Regex("handler: ([0-9]+) node").find(it)!!.groupValues[1].toLong() }
        assertEquals("counter == what was logged", t.nodeResetsOnRaise + t.nodeResetsOnOther, logged)
    }

    @Test
    fun aQuietNetworkLogsNoDetectorLines() {
        val sim = AutoSim()
        val ids = (0 until 12).map { "n$it" }
        ids.forEach { sim.model(it, Models.ok(60)) }
        sim.start(ids, "n0")
        sim.runFor(2 * 3_600_000L)
        assertTrue(sim.logLines.toString(), lines(sim, "detector").isEmpty())
        assertEquals(0L, sim.core.counters.total.nodeResetsOnRaise)
    }

    // ---------------------------------------------------------------- pool gauge
    private fun gaugeFromStates(sim: AutoSim, ids: List<String>): String {
        var h = 0; var u = 0; var c = 0; var o = 0
        for (g in ids) when (sim.core.stateOf(g)) { NodeState.HEALTHY -> h++; NodeState.UNKNOWN -> u++; NodeState.CHECKING -> c++; else -> o++ }
        return "pool[healthy=$h unknown=$u checking=$c other=$o]"
    }

    @Test
    fun poolGaugeMatchesTheRealNodeStatesInTheCountersLine() {
        val sim = AutoSim()
        val ids = (0 until 20).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, if (i >= 15) Models.dead() else Models.ok(40L + i)) }
        sim.start(ids, "n0")
        for (minutes in listOf(0L, 1L, 5L, 30L, 60L)) {
            sim.runUntil(minutes * 60_000 + 30_000)
            val line = sim.core.counters.summaryLine(sim.now)
            assertTrue("at $minutes min: ${gaugeFromStates(sim, ids)} expected in $line", line.contains(gaugeFromStates(sim, ids)))
        }
        val final = sim.core.counters
        assertEquals(20, final.poolHealthy + final.poolUnknown + final.poolChecking + final.poolOther)
        assertTrue(final.poolOther >= 1)      // dead nodes in UNHEALTHY / COOLDOWN
    }

    @Test
    fun poolGaugeShowsTheCollapseAndTheSlowRecoveryAfterADetectorReset() {
        val sim = AutoSim(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, keepHealthyOnGlobalDegradation = false)))   // Step 3b semantics: the pool collapses
        val ids = (0 until 39).map { "n$it" }
        val t0 = 25 * 60_000L
        ids.forEach { g -> sim.model(g, AutoSim.Model { _, issued, timeout -> if (issued in t0 until t0 + 30_000) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT) else AutoSim.Resp(60, 60, null) }) }
        sim.start(ids, "n0"); sim.screen(10 * 60_000, false)
        sim.passiveFailure(t0 + 1_000, "n0"); sim.passiveFailure(t0 + 1_000, "n0")
        sim.runUntil(t0 - 1_000)
        val before = sim.core.counters.poolHealthy
        assertTrue("most of the pool was healthy before the event: $before", before >= 25)   // screen-off discovery is token-limited
        sim.runUntil(t0 + 40_000)
        assertTrue("collapsed from $before: healthy=${sim.core.counters.poolHealthy}", sim.core.counters.poolHealthy <= 5)
        assertTrue(sim.core.counters.poolUnknown + sim.core.counters.poolChecking >= 30)
    }
}
