package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 1 characterization of the CURRENT probe cost, from fake-clock simulations of the real AutoCore
 * (NOT device measurements). Bands are deliberately tolerant. The rows that pinned the pre-Step-2 behavior
 * (dead servers inflating probe volume) were rewritten in the Step 2 commit; observed old values are in the comments.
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

    // ---------------------------------------------------------------- dead servers (audit hypothesis, fixed in Step 2b)
    /** Step 2b: one dead server costs only its own (rare) trial probes. Before: 3x with screen on, 7x with screen off. */
    @Test
    fun oneDeadServerBarelyChangesProbeVolume() {
        val calmOn = simulate(12, 0).c.probes
        val deadOn = simulate(12, 1).c.probes
        val calmOff = simulate(12, 0, 60_000).c.probes
        val deadOff = simulate(12, 1, 60_000).c.probes
        // observed (2 h): 629 -> 648 and 174 -> 174
        assertTrue("screen on: $calmOn -> $deadOn", deadOn <= calmOn * 1.10)
        assertTrue("screen off: $calmOff -> $deadOff", deadOff <= calmOff * 1.10)
    }

    /** Step 2a+2b: the ACTIVE node is probed exactly as in a calm network, and the factor is not parked at 0.75. */
    @Test
    fun oneDeadServerNoLongerAffectsActiveNodeProbing() {
        val calm = simulate(12, 0, 60_000)
        val dead = simulate(12, 1, 60_000)
        val calmActive = calm.c.tierTotal(ProbeTier.ACTIVE)
        val deadActive = dead.c.tierTotal(ProbeTier.ACTIVE)
        val unstableMin = dead.c.factorTimeMs[1] / 60_000.0
        // observed active-tier probes 87 -> 87 (was 87 -> 799) and ~0.5 of 120 min at factor 0.75 (was ~57)
        assertTrue("active probes (screen off): $calmActive -> $deadActive", deadActive <= calmActive * 1.05)
        assertTrue("minutes at factor 0.75: $unstableMin of 120", unstableMin < 1.0)
    }

    /** Step 2b, required test 3: a single dead node no longer keeps the factor at 0.75. */
    @Test
    fun singleDeadNodeNoLongerKeepsTheFactorAtUnstable() {
        val sim = AutoSim()
        sim.model("n0", Models.ok(40)); sim.model("n1", Models.ok(60)); sim.model("dead", Models.dead())
        sim.start(listOf("n0", "n1", "dead"), "n0")
        sim.runFor(40 * 60_000L)
        val t = sim.core.counters.total
        val share = t.factorTimeMs[1].toDouble() / t.observedMs
        assertTrue("share of time at 0.75 with one dead node: $share (was > 0.3)", share < 0.02)   // only the 30 s after start
        assertTrue("it reached the stable buckets", t.factorTimeMs[AutoCounters.factorBucket(3.0)] > 20 * 60_000L)
    }

    // ---------------------------------------------------------------- COOLDOWN cadence (Step 2c)
    /** Step 2c: with the extended back-off a dead node is retried ~7-11x/hour with the screen on, a handful with it off. */
    @Test
    fun cooldownCadenceIsBounded() {
        val on = simulate(12, 1, hours = 6).perDeadNodePerHour(6.0)
        val off = simulate(12, 1, 60_000, hours = 6).perDeadNodePerHour(6.0)
        // observed (6 h): 7.5 / hour with the screen on (was 56.7), 0.5 / hour with the screen off (was 56.7)
        assertTrue("screen on: $on probes/h", on in 4.0..12.0)
        assertTrue("screen off: $off probes/h", off <= 4.0)
    }

    @Test
    fun cooldownProbesAreCountedAsTheirOwnKind() {
        val r = simulate(12, 1)
        val cooldown = r.c.probesByKind[ProbeKind.COOLDOWN.ordinal]
        assertTrue("cooldown probes $cooldown", cooldown in 12..30)    // observed 19 in 2 h (was 114)
        assertEquals(cooldown, r.c.tierTotal(ProbeTier.COOLDOWN))
    }

    /** Step 2c(i): after the first six trips the wait keeps doubling up to 10 min (screen on, so only the back-off acts). */
    @Test
    fun backoffExtendsAfterTheListUpToTheCap() {
        val sim = AutoSim()
        sim.model("n0", Models.ok(40)); sim.model("d", Models.dead())
        sim.start(listOf("n0", "d"), "n0")
        sim.runFor(2 * 3_600_000L)
        val trials = sim.probes.filter { it.guid == "d" && it.state == NodeState.COOLDOWN }
        val gaps = trials.zipWithNext { a, b -> b.issuedAt - a.doneAt }
        val expected = listOf(2_000L, 5_000L, 10_000L, 30_000L, 60_000L, 120_000L, 240_000L, 480_000L, 600_000L, 600_000L)
        expected.forEachIndexed { i, e -> assertTrue("gap #$i = ${gaps.getOrNull(i)}, expected ~$e", (gaps.getOrNull(i) ?: -1L) in e..(e + 1_500)) }
    }

    /** The first trips of the back-off ladder (the list itself). Unchanged by Step 2. */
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

    @Test
    fun noDeadServersNeverRaiseNetworkWideDegradation() {
        val r = simulate(45, 0)
        assertEquals(0L, r.c.globalDegradationRaised)
        assertEquals(0L, r.c.globalDegradationOther)
    }
}
