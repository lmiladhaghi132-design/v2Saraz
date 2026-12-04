package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.BootstrapSweep.FAILED
import com.v2ray.ang.core.auto.BootstrapSweep.Stop
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BootstrapSweepTest {

    /**
     * Fake world with a manual clock. A dead node answers FAILED only after [deadCostMs] (a silent node); an
     * alive node answers after its latency. Like `collect`, a batch closes at the `need`-th reachable answer
     * (unfinished nodes stay absent) or at the budget (unfinished nodes are FAILED).
     */
    private class World(
        val dead: Set<String> = emptySet(),
        val untestable: Set<String> = emptySet(),
        val aliveMs: Map<String, Long> = emptyMap(),
        val deadCostMs: Long = 2_300,
    ) {
        var now = 0L
        val batches = ArrayList<List<String>>()
        val budgets = ArrayList<Long>()
        val needs = ArrayList<Int>()

        private fun finishAt(g: String) = if (g in dead) deadCostMs else (aliveMs[g] ?: 50L)

        fun run(
            ranked: List<String>,
            limit: Int,
            batchSize: Int = 20,
            maxBatches: Int = 4,
            totalMs: Long = 5_000,
            batchMs: Long = 2_500,
        ) = BootstrapSweep.run(
            ranked = ranked, limit = limit, batchSize = batchSize, maxBatches = maxBatches,
            totalBudgetMs = totalMs, batchBudgetMs = batchMs, minBatchMs = 300,
            clock = { now },
            isTestable = { it !in untestable },
        ) { batch, budget, need ->
            batches.add(batch); budgets.add(budget); needs.add(need)
            val inTime = batch.filter { finishAt(it) <= budget }
            val reachableByTime = inTime.filter { it !in dead }.sortedBy { finishAt(it) }
            val closeAt = reachableByTime.getOrNull(need - 1)?.let { finishAt(it) }
            if (closeAt != null) {
                now += closeAt
                batch.filter { finishAt(it) <= closeAt }.associateWith { if (it in dead) FAILED else finishAt(it) }
            } else {
                now += minOf(budget, batch.maxOf { finishAt(it) })
                batch.associateWith { g -> if (g in dead || finishAt(g) > budget) FAILED else finishAt(g) }
            }
        }
    }

    private fun nodes(from: Int, to: Int) = (from..to).map { "n$it" }

    // ---------- planner ----------

    @Test
    fun twentyDeadThenTwentyAliveReachesTheAliveOnes() {
        val ranked = nodes(1, 40)
        // n21 is the slowest alive node (200 ms), n40 the fastest (161 ms).
        val w = World(dead = nodes(1, 20).toSet(), aliveMs = nodes(21, 40).associateWith { 221L - it.removePrefix("n").toLong() })
        val out = w.run(ranked, limit = 10)

        assertEquals(Stop.ENOUGH, out.stop)
        assertEquals(2, out.batches)
        // batch 1: 2300 ms (all silent); batch 2 closes at the 10th fastest answer (n31 = 190 ms).
        assertEquals(2_300L + 190L, w.now)
        val ordered = BootstrapSweep.order(ranked, out.tcp)
        assertEquals(nodes(31, 40).reversed(), ordered.take(10))
        assertEquals(nodes(1, 20), ordered.takeLast(20))
        assertEquals(ranked.size, ordered.size)
    }

    @Test
    fun aBatchClosesAsSoonAsReachableReachesTheLimit() {
        // 20 nodes: 14 alive (10..140 ms) and 6 silent. need 10 -> closes at the 10th answer (100 ms), not at 2300.
        val batch = nodes(1, 20)
        val alive = nodes(1, 14).associateWith { it.removePrefix("n").toLong() * 10 }
        val w = World(dead = nodes(15, 20).toSet(), aliveMs = alive)
        val out = w.run(batch, limit = 10)

        assertEquals(Stop.ENOUGH, out.stop)
        assertEquals(1, out.batches)
        assertEquals(100L, w.now)
        assertEquals(10, out.tcp.size)
        assertTrue(out.tcp.values.all { it >= 0 })
    }

    @Test
    fun slowAndSilentNodesStayUntestedAfterAnEarlyClose() {
        val batch = nodes(1, 20)
        val alive = nodes(1, 14).associateWith { it.removePrefix("n").toLong() * 10 }
        val w = World(dead = nodes(15, 20).toSet(), aliveMs = alive)
        val out = w.run(batch, limit = 10)

        // n11..n14 answered later than the close, n15..n20 are silent: none of them is in tcp, none is FAILED.
        assertTrue(nodes(11, 20).all { it !in out.tcp })
        assertTrue(out.tcp.values.none { it == FAILED })
        val ordered = BootstrapSweep.order(batch, out.tcp)
        assertEquals(nodes(1, 10), ordered.take(10))
        assertEquals(nodes(11, 20), ordered.drop(10))
    }

    @Test
    fun untestedNodesRankBeforeFailedOnes() {
        // batch 1: 5 silent nodes that timed out (FAILED) + 15 alive -> closes early; the slow alive ones stay untested.
        val ranked = nodes(1, 20)
        val aliveMs = nodes(6, 20).associateWith { it.removePrefix("n").toLong() * 10 }
        val w = World(dead = nodes(1, 5).toSet(), aliveMs = aliveMs, deadCostMs = 10)
        val out = w.run(ranked, limit = 10)

        assertEquals(FAILED, out.tcp["n1"])
        val ordered = BootstrapSweep.order(ranked, out.tcp)
        val firstFailed = ordered.indexOfFirst { out.tcp[it] == FAILED }
        val lastUntested = ordered.indexOfLast { it !in out.tcp }
        assertTrue("untested must come before failed", lastUntested < firstFailed)
    }

    @Test
    fun theNextBatchNeedsOnlyTheRemainingShortfall() {
        // batch 1: 6 alive + 14 silent (no early close, 2300 ms); batch 2 must ask for 10 - 6 = 4.
        val ranked = nodes(1, 40)
        val w = World(dead = nodes(7, 20).toSet())
        val out = w.run(ranked, limit = 10)

        assertEquals(listOf(10, 4), w.needs)
        assertEquals(Stop.ENOUGH, out.stop)
        assertEquals(2, out.batches)
    }

    @Test
    fun stopsAtTheBatchCapWithFewerReachableThanLimit() {
        val ranked = nodes(1, 100)
        val w = World(dead = nodes(4, 100).toSet())
        val out = w.run(ranked, limit = 10, totalMs = 60_000)

        assertEquals(Stop.BATCHES, out.stop)
        assertEquals(4, out.batches)
        assertEquals(80, out.tcp.size)
        val live = BootstrapSweep.order(ranked, out.tcp).take(10)
        assertEquals(nodes(1, 3), live.take(3))
        assertTrue("the rest of live is untested nodes, not failed ones: $live", live.drop(3).all { it in nodes(81, 100) })
    }

    @Test
    fun stopsAtTheTimeCapAndShrinksTheLastBatchBudget() {
        val ranked = nodes(1, 200)
        val w = World(dead = ranked.toSet())
        val out = w.run(ranked, limit = 10, maxBatches = 99)

        assertEquals(Stop.TIME, out.stop)
        assertEquals(3, out.batches)
        assertEquals(listOf(2_500L, 2_500L, 400L), w.budgets)
        assertTrue(w.now <= 5_000L)
    }

    @Test
    fun allDeadEndsExhaustedAndKeepsTheOrder() {
        val ranked = nodes(1, 40)
        val w = World(dead = ranked.toSet())
        val out = w.run(ranked, limit = 10)

        assertEquals(Stop.EXHAUSTED, out.stop)
        assertEquals(2, out.batches)
        assertEquals(0, out.tcp.values.count { it >= 0 })
        assertEquals(ranked, BootstrapSweep.order(ranked, out.tcp))
    }

    @Test
    fun untestableNodesAreSkippedForFree() {
        val untestable = nodes(1, 15).toSet()
        val ranked = nodes(1, 40)
        val w = World(untestable = untestable)
        val out = w.run(ranked, limit = 10, batchSize = 20)

        assertEquals(Stop.ENOUGH, out.stop)
        assertEquals(1, out.batches)
        assertEquals(nodes(16, 35), w.batches[0])
        assertEquals(50L, w.now)
        assertTrue(out.tcp.keys.none { it in untestable })
        val ordered = BootstrapSweep.order(ranked, out.tcp)
        assertEquals(nodes(16, 35), ordered.take(20))
        assertEquals(nodes(1, 15), ordered.drop(20).take(15))
    }

    @Test
    fun aPoolOfOnlyUntestableNodesCostsNothing() {
        val ranked = nodes(1, 30)
        val w = World(untestable = ranked.toSet())
        val out = w.run(ranked, limit = 10)

        assertEquals(Stop.EXHAUSTED, out.stop)
        assertEquals(0, out.batches)
        assertEquals(0L, w.now)
        assertTrue(w.batches.isEmpty())
        assertEquals(ranked, BootstrapSweep.order(ranked, out.tcp))
    }

    @Test
    fun emptyBatchesDoNotCountTowardsTheBatchCap() {
        val ranked = nodes(1, 100)
        val w = World(untestable = nodes(1, 60).toSet())
        val out = w.run(ranked, limit = 40, batchSize = 20, maxBatches = 2)

        assertEquals(2, out.batches)
        assertEquals(40, out.tcp.size)
        assertEquals(Stop.ENOUGH, out.stop)
    }

    @Test
    fun enoughAnswersStopsBeforeTheNextBatch() {
        val ranked = nodes(1, 100)
        val w = World()
        val out = w.run(ranked, limit = 10, batchSize = 20)

        assertEquals(Stop.ENOUGH, out.stop)
        assertEquals(1, out.batches)
        assertEquals(20, out.tcp.size)
    }

    @Test
    fun nodesMissingFromABatchResultStayUntested() {
        val ranked = nodes(1, 5)
        val out = BootstrapSweep.run(
            ranked = ranked, limit = 3, batchSize = 5, maxBatches = 1, totalBudgetMs = 5_000, batchBudgetMs = 2_500,
            minBatchMs = 300, clock = { 0L }, isTestable = { true },
        ) { _, _, _ -> mapOf("n1" to 30L) }

        assertEquals(mapOf("n1" to 30L), out.tcp)
    }

    @Test
    fun aLimitOfZeroSweepsNothing() {
        val w = World()
        val out = w.run(nodes(1, 10), limit = 0)
        assertEquals(0, out.batches)
        assertTrue(w.batches.isEmpty())
    }

    // ---------- order ----------

    @Test
    fun orderPutsReachableFirstThenUntestedThenFailedAndKeepsEachGroupsOrder() {
        val base = listOf("a", "b", "c", "d", "e", "f")
        val tcp = mapOf("a" to FAILED, "b" to 80L, "d" to 20L, "e" to FAILED)
        assertEquals(listOf("d", "b", "c", "f", "a", "e"), BootstrapSweep.order(base, tcp))
    }

    @Test
    fun orderPrefersAKnownRealRttOverTheTcpTime() {
        val base = listOf("a", "b", "c")
        val tcp = mapOf("a" to 10L, "b" to 500L, "c" to 40L)
        val known = mapOf("b" to 5.0)
        assertEquals(listOf("b", "a", "c"), BootstrapSweep.order(base, tcp) { known[it] })
    }

    @Test
    fun orderKeepsEveryNodeExactlyOnce() {
        val base = nodes(1, 30)
        val tcp = base.take(10).associateWith { if (it.length % 2 == 0) FAILED else 7L }
        val ordered = BootstrapSweep.order(base, tcp)
        assertEquals(base.size, ordered.size)
        assertEquals(base.toSet(), ordered.toSet())
    }

    // ---------- collect (real threads) ----------

    private fun <T> withExecutor(block: (java.util.concurrent.ExecutorService) -> T): T {
        val ex = Executors.newFixedThreadPool(8)
        try {
            return block(ex)
        } finally {
            ex.shutdownNow()
            assertTrue("worker threads must exit after shutdownNow", ex.awaitTermination(3, TimeUnit.SECONDS))
        }
    }

    /** Submits one task per node: [ms] answers immediately, a null entry blocks until interrupted. */
    private fun submit(ex: java.util.concurrent.ExecutorService, plan: Map<String, Long?>): Triple<List<String>, ExecutorCompletionService<Pair<String, Long>>, List<java.util.concurrent.Future<Pair<String, Long>>>> {
        val batch = plan.keys.toList()
        val completion = ExecutorCompletionService<Pair<String, Long>>(ex)
        val never = CountDownLatch(1)
        val futures = batch.map { g ->
            completion.submit(Callable {
                val ms = plan.getValue(g)
                if (ms == null) { never.await(); g to FAILED } else g to ms
            })
        }
        return Triple(batch, completion, futures)
    }

    @Test
    fun collectReturnsEarlyAndLeavesPendingNodesUntested() = withExecutor { ex ->
        val (batch, completion, futures) = submit(ex, linkedMapOf("n1" to 10L, "n2" to 20L, "n3" to 30L, "n4" to null, "n5" to null, "n6" to null))
        val t0 = System.nanoTime()
        val r = BootstrapSweep.collect(batch, completion, futures, need = 3, budgetMs = 20_000)
        val tookMs = (System.nanoTime() - t0) / 1_000_000

        assertTrue("must not wait for the blocked nodes (took $tookMs ms)", tookMs < 5_000)
        assertTrue(r.closedEarly)
        assertEquals(setOf("n1", "n2", "n3"), r.answers.keys)
        assertTrue("pending tasks must be cancelled", futures.drop(3).all { it.isCancelled })
    }

    @Test
    fun collectMarksPendingNodesFailedWhenTheBudgetEnds() = withExecutor { ex ->
        val (batch, completion, futures) = submit(ex, linkedMapOf("n1" to 10L, "n2" to null, "n3" to null))
        val r = BootstrapSweep.collect(batch, completion, futures, need = 3, budgetMs = 300)

        assertFalse(r.closedEarly)
        assertEquals(10L, r.answers["n1"])
        assertEquals(FAILED, r.answers["n2"])
        assertEquals(FAILED, r.answers["n3"])
        assertTrue(futures.drop(1).all { it.isCancelled })
    }

    @Test
    fun collectReturnsWhenEverythingAnsweredBeforeTheNeedIsMet() = withExecutor { ex ->
        val (batch, completion, futures) = submit(ex, linkedMapOf("n1" to 10L, "n2" to FAILED, "n3" to 30L))
        val r = BootstrapSweep.collect(batch, completion, futures, need = 5, budgetMs = 5_000)

        assertFalse(r.closedEarly)
        assertEquals(mapOf("n1" to 10L, "n2" to FAILED, "n3" to 30L), r.answers)
    }

    @Test
    fun collectKeepsAnswersThatAreAlreadyFinishedWhenItClosesEarly() = withExecutor { ex ->
        val (batch, completion, futures) = submit(ex, linkedMapOf("n1" to 10L, "n2" to 20L, "n3" to FAILED, "n4" to 40L, "n5" to 50L, "n6" to 60L))
        futures.forEach { it.get() }
        val r = BootstrapSweep.collect(batch, completion, futures, need = 2, budgetMs = 5_000)

        assertTrue(r.closedEarly)
        assertEquals(6, r.answers.size)
        assertEquals(FAILED, r.answers["n3"])
    }

    @Test
    fun collectCountsOnlyReachableAnswersTowardsTheNeed() = withExecutor { ex ->
        val (batch, completion, futures) = submit(ex, linkedMapOf("n1" to FAILED, "n2" to FAILED, "n3" to 30L, "n4" to null))
        val r = BootstrapSweep.collect(batch, completion, futures, need = 2, budgetMs = 400)

        assertFalse("two failures are not two reachable nodes", r.closedEarly)
        assertEquals(FAILED, r.answers["n4"])
    }
}
