package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 3b item 5: when the network-wide detector CLEARS (not on raise), the probe budget is refilled once, so up to
 * coldBurst (10) unproven nodes are re-checked at once. What the detector resets, its thresholds and windows are untouched.
 */
class RefillOnClearTest {

    private class Result(val sim: AutoSim, val clearAtMs: Long)

    /** 39 servers (30 good, 9 dead), screen off from minute 10, a short total outage at minute 25 -> one raise + one clear. */
    private fun scenario(refill: Boolean, withEvent: Boolean = true): Result {
        val sim = AutoSim(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, refillBurstOnDetectorClear = refill, keepHealthyOnGlobalDegradation = false)))
        val ids = (0 until 39).map { "n$it" }
        val t0 = 25 * 60_000L
        ids.forEachIndexed { i, g ->
            sim.model(g, if (i >= 30) Models.dead() else AutoSim.Model { _, issued, timeout ->
                if (withEvent && issued in t0 until t0 + 30_000) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT) else AutoSim.Resp(40L + i * 5, 40L + i * 5, null)
            })
        }
        sim.start(ids, "n0"); sim.screen(10 * 60_000, false)
        if (withEvent) { sim.passiveFailure(t0 + 1_000, "n0"); sim.passiveFailure(t0 + 1_000, "n0") }
        sim.runUntil(t0 + 3_600_000L * 3)
        val clearAt = sim.logLines.firstOrNull { "CLEARED" in it }?.substringAfter("[")?.substringBefore("s]")?.toLong()?.times(1000) ?: -1L
        return Result(sim, clearAt)
    }

    /** Re-runs the scenario up to [t] and returns the number of HEALTHY nodes (the sim is deterministic). */
    private object Probe {
        fun healthyAt(refill: Boolean, t: Long): Int {
            val sim = AutoSim(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, refillBurstOnDetectorClear = refill, keepHealthyOnGlobalDegradation = false)))
            val ids = (0 until 39).map { "n$it" }
            val t0 = 25 * 60_000L
            ids.forEachIndexed { i, g ->
                sim.model(g, if (i >= 30) Models.dead() else AutoSim.Model { _, issued, timeout ->
                    if (issued in t0 until t0 + 30_000) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT) else AutoSim.Resp(40L + i * 5, 40L + i * 5, null)
                })
            }
            sim.start(ids, "n0"); sim.screen(10 * 60_000, false)
            sim.passiveFailure(t0 + 1_000, "n0"); sim.passiveFailure(t0 + 1_000, "n0")
            sim.runUntil(t)
            return ids.count { sim.core.stateOf(it) == NodeState.HEALTHY }
        }
    }

    @Test
    fun oneRaiseAndOneClear_refillSpendsOneBurstAndRecoversMuchFaster() {
        val off = scenario(refill = false)
        val on = scenario(refill = true)
        val tOff = off.sim.core.counters.total; val tOn = on.sim.core.counters.total
        assertEquals("one raise", 1L, tOn.globalDegradationRaised)
        assertEquals("one clear", 1L, tOn.detectorClears)
        assertEquals("exactly one refill", 1L, tOn.burstRefillsAfterClear)
        assertEquals("no refill when disabled", 0L, tOff.burstRefillsAfterClear)
        assertEquals("the same clear moment either way", off.clearAtMs, on.clearAtMs)

        val healthyOff = Probe.healthyAt(false, off.clearAtMs + 5 * 60_000L)
        val healthyOn = Probe.healthyAt(true, on.clearAtMs + 5 * 60_000L)
        // observed (sim): 2 -> 11 healthy nodes 5 min after the clear
        assertTrue("+5 min after the clear: without refill $healthyOff, with refill $healthyOn", healthyOn >= healthyOff + 6)

        val spentOff = off.sim.probes.count { it.issuedAt in off.clearAtMs until off.clearAtMs + 300_000 }
        val spentOn = on.sim.probes.count { it.issuedAt in on.clearAtMs until on.clearAtMs + 300_000 }
        // the refill costs one burst (<= coldBurst) of extra probes, once
        assertTrue("probes in the 5 min after the clear: $spentOff -> $spentOn", spentOn - spentOff in 5..(HealthCheckConfig().coldBurst + 2))
    }

    @Test
    fun whatTheDetectorResetsIsUnchanged() {
        val off = scenario(false).sim.core.counters.total
        val on = scenario(true).sim.core.counters.total
        assertEquals(off.globalDegradationRaised, on.globalDegradationRaised)
        assertEquals(off.globalDegradationOther, on.globalDegradationOther)
        assertEquals(off.nodeResetsOnRaise, on.nodeResetsOnRaise)
        assertEquals(off.nodeResetsOnOther, on.nodeResetsOnOther)
        assertEquals(off.detectorClears, on.detectorClears)
    }

    @Test
    fun probesPerHourReturnToTheCalmBaselineAfterwards() {
        val calm = scenario(refill = true, withEvent = false)
        val on = scenario(refill = true)
        val off = scenario(refill = false)
        // the hour that starts 60 min after the clear (calm run: the same wall-clock hour)
        fun hour(r: Result, from: Long) = r.sim.probes.count { it.issuedAt in from until from + 3_600_000 }
        val baseline = hour(calm, 25 * 60_000L + 3_600_000L + 30_000L).toDouble()
        val afterOn = hour(on, on.clearAtMs + 3_600_000L).toDouble()
        val afterOff = hour(off, off.clearAtMs + 3_600_000L).toDouble()
        // observed: 75 / 75 / 75 per hour
        assertTrue("with refill $afterOn/h vs calm $baseline/h", afterOn <= baseline * 1.15)
        assertTrue("without refill $afterOff/h vs calm $baseline/h", afterOff <= baseline * 1.15)
    }

    @Test
    fun noRefillOnARaise() {
        // stop right after the raise, before any clear: no refill yet
        val sim = AutoSim()
        val ids = (0 until 12).map { "n$it" }
        val t0 = 10 * 60_000L
        ids.forEach { g -> sim.model(g, AutoSim.Model { _, issued, timeout -> if (issued >= t0) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT) else AutoSim.Resp(60, 60, null) }) }
        sim.start(ids, "n0")
        sim.passiveFailure(t0 + 1_000, "n0"); sim.passiveFailure(t0 + 1_000, "n0")
        sim.runUntil(t0 + 20_000)
        assertTrue(sim.core.counters.total.globalDegradationRaised >= 1)
        assertEquals(0L, sim.core.counters.total.detectorClears)
        assertEquals(0L, sim.core.counters.total.burstRefillsAfterClear)
    }

    @Test
    fun noRefillWhenTheClearIsJustTheDeviceGoingOffline() {
        val sim = AutoSim()
        val ids = (0 until 12).map { "n$it" }
        val t0 = 10 * 60_000L
        ids.forEach { g -> sim.model(g, AutoSim.Model { _, issued, timeout -> if (issued >= t0) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT) else AutoSim.Resp(60, 60, null) }) }
        sim.start(ids, "n0")
        sim.passiveFailure(t0 + 1_000, "n0"); sim.passiveFailure(t0 + 1_000, "n0")
        sim.at(t0 + 30_000) { setOffline(true, t0 + 30_000) }
        sim.runUntil(t0 + 40_000)
        assertEquals("refill is for a recovering network, not for an offline phone", 0L, sim.core.counters.total.burstRefillsAfterClear)
    }
}
