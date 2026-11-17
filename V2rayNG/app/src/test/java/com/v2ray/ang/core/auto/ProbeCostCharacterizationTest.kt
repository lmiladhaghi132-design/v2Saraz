package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 1 characterization of the CURRENT probe cost, from fake-clock simulations of the real AutoCore
 * (NOT device measurements). Bands are deliberately tolerant; tests tagged STEP2 pin behavior that Step 2
 * changes on purpose and must be edited in that commit.
 *
 * Model: healthy nodes answer in 40-180 ms; a dead node black-holes (probe runs into its timeout).
 */
class ProbeCostCharacterizationTest {

    private class Result(val sim: AutoSim, val dead: List<String>) {
        val c get() = sim.core.counters.total
        fun perDeadNodePerHour(hours: Double) = if (dead.isEmpty()) 0.0 else dead.sumOf { sim.probesOf(it) } / dead.size / hours
    }

    private fun simulate(pool: Int, dead: Int, screenOffAtMs: Long? = null, hours: Long = 2): Result {
        val sim = AutoSim()
        val ids = (0 until pool).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, if (i >= pool - dead) Models.dead() else Models.ok(40L + (i % 20) * 7)) }
        sim.start(ids, "n0")
        if (screenOffAtMs != null) sim.screen(screenOffAtMs, false)
        sim.runFor(hours * 3_600_000L)
        return Result(sim, ids.takeLast(dead))
    }

    // ---------------------------------------------------------------- calm baselines (must stay put in Step 2)
    @Test
    fun calmBaselineDoesNotDependOnPoolSize() {
        val on12 = simulate(12, 0).c.probes
        val on45 = simulate(45, 0).c.probes
        // observed 629 / 628 over 2 h, screen on
        assertTrue("12 nodes: $on12", on12 in 590..670)
        assertTrue("45 nodes: $on45", on45 in 590..670)
    }

    @Test
    fun calmScreenOffBaseline() {
        val off12 = simulate(12, 0, screenOffAtMs = 60_000).c.probes
        val off45 = simulate(45, 0, screenOffAtMs = 60_000).c.probes
        // observed 174 / 174 over 2 h
        assertTrue("12 nodes: $off12", off12 in 160..190)
        assertTrue("45 nodes: $off45", off45 in 160..190)
    }

    @Test
    fun calmNetworkStaysInTheStableFactorBuckets() {
        val r = simulate(12, 0)
        val unstableMin = r.c.factorTimeMs[1] / 60_000.0       // 0.75 bucket
        assertTrue("unstable $unstableMin min (only the first 30 s after start)", unstableMin < 1.0)
    }

    // ---------------------------------------------------------------- dead servers (audit hypothesis)
    /** STEP2 (2b): one dead server multiplies probe volume ~3x with screen on and ~7x with screen off. */
    @Test
    fun oneDeadServerMultipliesProbeVolume_STEP2() {
        val calmOn = simulate(12, 0).c.probes
        val deadOn = simulate(12, 1).c.probes
        val calmOff = simulate(12, 0, 60_000).c.probes
        val deadOff = simulate(12, 1, 60_000).c.probes
        // observed 629 -> 1892 (3.0x) and 174 -> 1214 (7.0x)
        assertTrue("screen on: $calmOn -> $deadOn", deadOn >= calmOn * 2.5)
        assertTrue("screen off: $calmOff -> $deadOff", deadOff >= calmOff * 5.0)
    }

    /** STEP2 (2a+2b): the ACTIVE node is probed far more often because a dead server keeps the factor at 0.75. */
    @Test
    fun oneDeadServerKeepsActiveNodeOnTheUnstableLeash_STEP2() {
        val calm = simulate(12, 0, 60_000)
        val dead = simulate(12, 1, 60_000)
        val calmActive = calm.c.tierTotal(ProbeTier.ACTIVE)
        val deadActive = dead.c.tierTotal(ProbeTier.ACTIVE)
        val unstableMin = dead.c.factorTimeMs[1] / 60_000.0
        // observed active-tier probes 87 -> 799 and ~57 of 120 min in the 0.75 bucket
        assertTrue("active probes (screen off): $calmActive -> $deadActive", deadActive >= calmActive * 6)
        assertTrue("minutes at factor 0.75: $unstableMin of 120", unstableMin >= 40.0)
    }

    /** STEP2 (2b): every probe failure of ANY node (also a dead one) restarts the 30 s instability window. */
    @Test
    fun deadServerFailuresAreWhatDriveTheUnstableFactor_STEP2() {
        val sim = AutoSim()
        val ids = listOf("n0", "n1", "dead")
        sim.model("n0", Models.ok(40)); sim.model("n1", Models.ok(60)); sim.model("dead", Models.dead())
        sim.start(ids, "n0")
        sim.runFor(40 * 60_000L)
        val shareUnstable = sim.core.counters.total.factorTimeMs[1].toDouble() / sim.core.counters.total.observedMs
        assertTrue("share of time at 0.75 with one dead node: $shareUnstable", shareUnstable > 0.3)
    }

    // ---------------------------------------------------------------- COOLDOWN cadence
    /** STEP2 (2c): a dead node is retried about once a minute, with the screen on or off. */
    @Test
    fun cooldownCadenceIsAboutOncePerMinuteRegardlessOfScreen_STEP2() {
        val on = simulate(12, 1).perDeadNodePerHour(2.0)
        val off = simulate(12, 1, 60_000).perDeadNodePerHour(2.0)
        // observed 58.5 / hour both (backoff ladder 1,2,5,10,30,60 s + ~4.5 s per timed-out probe)
        assertTrue("screen on: $on probes/h", on in 54.0..62.0)
        assertTrue("screen off: $off probes/h", off in 54.0..62.0)
    }

    @Test
    fun cooldownProbesAreCountedAsTheirOwnKind() {
        val r = simulate(12, 1)
        val cooldown = r.c.probesByKind[ProbeKind.COOLDOWN.ordinal]
        assertTrue("cooldown probes $cooldown", cooldown in 100..125)    // observed 114
        assertEquals(cooldown, r.c.tierTotal(ProbeTier.COOLDOWN))
    }

    /** STEP2 (2c): the backoff ladder for the first trips. Must NOT change in Step 2. */
    @Test
    fun backoffLadderForTheFirstTrips() {
        val sim = AutoSim()
        sim.model("n0", Models.ok(40)); sim.model("d", Models.dead())
        sim.start(listOf("n0", "d"), "n0")
        sim.runFor(15 * 60_000L)
        val cooldownProbes = sim.probes.filter { it.guid == "d" && it.state == NodeState.COOLDOWN }
        // time between the END of one failed trial and the START of the next trial = circuit-open wait
        val gaps = cooldownProbes.zipWithNext { a, b -> b.issuedAt - a.doneAt }.take(5)
        val expected = listOf(2_000L, 5_000L, 10_000L, 30_000L, 60_000L)
        gaps.forEachIndexed { i, g -> assertTrue("gap #$i = $g, expected ~${expected[i]}", g in expected[i]..(expected[i] + 1_500)) }
    }

    // ---------------------------------------------------------------- network-wide detector fed by dead servers
    /** STEP2 (finding): many dead servers failing in lock-step trip the network-wide detector, which resets every node. */
    @Test
    fun manyDeadServersRaiseNetworkWideDegradation_STEP2() {
        val r = simulate(12, 10)
        assertTrue("raised=${r.c.globalDegradationRaised}", r.c.globalDegradationRaised >= 3)     // observed 12 in 2 h
        assertTrue("clear-path resets=${r.c.globalDegradationOther}", r.c.globalDegradationOther >= 1)
    }

    @Test
    fun noDeadServersNeverRaiseNetworkWideDegradation() {
        val r = simulate(45, 0)
        assertEquals(0L, r.c.globalDegradationRaised)
        assertEquals(0L, r.c.globalDegradationOther)
    }
}
