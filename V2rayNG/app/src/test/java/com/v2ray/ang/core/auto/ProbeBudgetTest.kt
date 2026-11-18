package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.Fixtures.ctx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor
import kotlin.random.Random

/**
 * Step 1 characterization of the shared token bucket and of who is (not) subject to it.
 * Scheduler-level: probes complete instantly, time advances in 1 s steps (fake clock = a Long).
 */
class ProbeBudgetTest {

    private val cfg = HealthCheckConfig(jitterFraction = 0.0)

    /** Count probes the scheduler hands out in [seconds] for [nodes]; every probe completes immediately. */
    private fun run(
        sched: ProbeScheduler, nodes: List<AutoNode>, pool: CandidatePool, c: ProbeContext,
        seconds: Int, startMs: Long = 0L, onProbe: (Long, String) -> Unit = { _, _ -> },
    ): Int {
        var n = 0
        for (s in 0..seconds) {
            val now = startMs + s * 1_000L
            for ((g, _) in sched.pollDue(now, nodes, pool, c, slots = 2)) {
                sched.onIssued(g); sched.onCompleted(g, now); n++
                onProbe(now, g)
            }
        }
        return n
    }

    private fun coldPopulation(): Pair<List<AutoNode>, CandidatePool> {
        val nodes = (0 until 300).map { Fixtures.unknown("u$it") }
        return nodes to Fixtures.poolOf(nodes, best = null)
    }

    private fun assertBudget(label: String, perMin: Double, c: ProbeContext) {
        val (nodes, pool) = coldPopulation()
        val sched = ProbeScheduler(cfg, Random(1))
        val got = run(sched, nodes, pool, c, seconds = 600)
        val upper = (cfg.coldBurst + floor(perMin * 10.0)).toInt()
        assertTrue("$label: $got probes in 10 min, expected ${upper - 1}..$upper (burst ${cfg.coldBurst} + $perMin/min)", got in (upper - 1)..upper)
    }

    @Test fun screenOnRateIsThreePerMinute() = assertBudget("screen on", 3.0, ctx(1.0, true))
    @Test fun screenOffRateIsHalfPerMinute() = assertBudget("screen off", 0.5, ctx(1.0, false))
    @Test fun powerSaveHalvesTheRate() = assertBudget("power save", 1.5, ctx(1.0, true, powerSave = true))
    @Test fun stableFactorTwoHalvesTheRate() = assertBudget("factor 2.0", 1.5, ctx(2.0, true))
    @Test fun powerSaveAndStableFactorQuarterTheRate() = assertBudget("ps + factor 2.0", 0.75, ctx(2.0, true, powerSave = true))

    @Test
    fun burstIsConsumedImmediatelyThenRateLimited() {
        val (nodes, pool) = coldPopulation()
        val sched = ProbeScheduler(cfg, Random(1))
        val c = ctx(1.0, true)
        val times = ArrayList<Long>()
        run(sched, nodes, pool, c, 120) { t, _ -> times.add(t) }
        assertTrue("first ${cfg.coldBurst} probes within 5 polls (2 slots)", times.take(cfg.coldBurst).all { it <= 4_000L })
        assertTrue("then at most one per ~20 s", times.drop(cfg.coldBurst).zipWithNext { a, b -> b - a }.all { it >= 19_000L })
    }

    @Test
    fun budgetDoesNotGrowWithPoolSize() {
        val c = ctx(1.0, true)
        val counts = listOf(12, 45, 300).map { size ->
            val nodes = (0 until size).map { Fixtures.unknown("u$it") }
            val pool = Fixtures.poolOf(nodes, null)
            // 3 s CHECKING interval re-arms nodes, so the pool can always supply a candidate.
            run(ProbeScheduler(cfg, Random(1)), nodes, pool, c, 600)
        }
        assertTrue("12/45/300 nodes -> $counts must all be bucket-bound (~40)", counts.all { it in 39..41 })
    }

    @Test
    fun activeAndHotStandbyAreNotTokenLimited() {
        val n0 = Fixtures.healthy("n0", 40)
        val n1 = Fixtures.healthy("n1", 50)
        val cold = (0 until 50).map { Fixtures.unknown("u$it") }
        val nodes = listOf(n0, n1) + cold
        val pool = Fixtures.poolOf(nodes, "n0")
        val sched = ProbeScheduler(cfg, Random(1))
        val c = ctx(1.0, screenOn = false)      // 0.5 tokens/min: cold budget is exhausted almost at once
        val t0 = ArrayList<Long>(); val t1 = ArrayList<Long>()
        run(sched, nodes, pool, c, 1_200) { t, g -> if (g == "n0") t0.add(t) else if (g == "n1") t1.add(t) }
        // screen off, idle, calm: active 48 s, hot standby 60 s -> unaffected by the empty bucket
        assertTrue("active probed ${t0.size}x in 20 min", t0.size in 24..26)
        assertTrue("hot standby probed ${t1.size}x in 20 min", t1.size in 19..21)
        assertTrue(t0.zipWithNext { a, b -> b - a }.all { it in 48_000L..49_000L })
    }

    /** Screen ON: a COOLDOWN trial is outside the budget (unchanged). */
    @Test
    fun cooldownNodesIgnoreTheBucketWhileTheScreenIsOn() {
        val cool = (0 until 5).map { Fixtures.cooldown("c$it") }
        val cold = (0 until 100).map { Fixtures.unknown("u$it") }
        val nodes = cool + cold
        val pool = Fixtures.poolOf(nodes, null)
        val sched = ProbeScheduler(cfg, Random(1))
        val c = ctx(1.0, screenOn = true)
        run(sched, cold, pool, c, 600)                       // drain the bucket completely
        val perNode = HashMap<String, Int>()
        run(sched, nodes, pool, c, 100, startMs = 601_000) { _, g -> if (g.startsWith("c")) perNode.merge(g, 1, Int::plus) }
        // (this loop completes probes instantly, so the same two tied nodes win every poll; what matters is the total:)
        val served = perNode.values.sum()
        assertTrue("two cooldown trials per poll for 100 polls, no waiting for tokens: $perNode", served >= 190)
    }

    /** Step 2c(ii)+(iii): screen OFF: deferred by 360 s per node AND drawing from the shared bucket. */
    @Test
    fun cooldownNodesAreDeferredAndShareTheBucketWhileTheScreenIsOff() {
        val cool = (0 until 10).map { Fixtures.cooldown("c$it") }
        val nodes = cool
        val pool = Fixtures.poolOf(nodes, null)
        val sched = ProbeScheduler(cfg, Random(1))
        val c = ctx(1.0, screenOn = false)
        val times = HashMap<String, MutableList<Long>>()
        val total = run(sched, nodes, pool, c, 3_600) { t, g -> times.getOrPut(g) { ArrayList() }.add(t) }
        val gaps = times.values.flatMap { it.zipWithNext { a, b -> b - a } }
        assertTrue("per-node spacing >= 360 s, got min ${gaps.minOrNull()}", gaps.all { it >= 359_000L })
        // 10 nodes x (1 per 6 min) = 100/h would fit, but the shared bucket is 10 burst + 0.5/min = 40/h
        assertTrue("$total probes in 1 h must respect the shared bucket (<= 41)", total <= 41)
        assertTrue("and they were actually served: $total", total >= 30)
    }

    /** Step 2c(iii): with the screen off a COOLDOWN trial must not starve discovery of unproven nodes. */
    @Test
    fun cooldownIsServedLastWhileTheScreenIsOff() {
        val cool = Fixtures.cooldown("c0")
        val unk = Fixtures.unknown("u0")
        val nodes = listOf(cool, unk)
        val pool = Fixtures.poolOf(nodes, null)
        val off = ProbeScheduler(cfg, Random(1)).pollDue(10_000, nodes, pool, ctx(1.0, screenOn = false), slots = 1)
        assertEquals(listOf("u0" to false), off)
        val on = ProbeScheduler(cfg, Random(1)).pollDue(10_000, nodes, pool, ctx(1.0, screenOn = true), slots = 1)
        assertEquals(listOf("c0" to false), on)
    }

    @Test
    fun cooldownNodesAreServedBeforeEverythingElse() {
        val cool = Fixtures.cooldown("c0")
        val n0 = Fixtures.healthy("n0", 40)
        val nodes = listOf(n0, cool)
        val pool = Fixtures.poolOf(nodes, "n0")
        val sched = ProbeScheduler(cfg, Random(1))
        val first = sched.pollDue(10_000, nodes, pool, ctx(), slots = 1)
        assertEquals(listOf("c0" to false), first)
    }
}
