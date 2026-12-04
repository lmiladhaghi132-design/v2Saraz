package com.v2ray.ang.core.auto

import java.util.concurrent.CompletionService
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Pure planning for the connect-time TCP sweep used when Auto keeps only N live members (no Android/MMKV,
 * so it is unit tested). The caller supplies the actual probing as a lambda.
 *
 * The sweep walks the ranked candidates batch by batch until [limit] of them answered, and stops at the
 * first of: enough reachable nodes, the time cap, the batch cap, or the end of the list.
 */
object BootstrapSweep {

    /** Result of a node that did not answer (or was still pending when the batch budget ended). */
    const val FAILED = -1L

    enum class Stop { ENOUGH, TIME, BATCHES, EXHAUSTED }

    /**
     * @param tcp one entry per node that ANSWERED: connect time in ms, or [FAILED]. Nodes without an entry
     *   (not testable, not reached, or still pending when a batch was closed early) are "untested".
     */
    class Outcome(val tcp: Map<String, Long>, val batches: Int, val stop: Stop)

    /**
     * @param ranked candidates, best first.
     * @param isTestable false for nodes TCP cannot judge (complex, WireGuard, h3, bad port). They are skipped
     *   for free: they never enter a batch, never cost time and never count towards [maxBatches].
     * @param sweep probes one batch within `budgetMs` and may return as soon as `need` of the batch answered
     *   (`need` = limit - reachable so far); see [collect]. Entries missing from its result stay untested.
     * @param clock monotonic milliseconds.
     */
    fun run(
        ranked: List<String>,
        limit: Int,
        batchSize: Int,
        maxBatches: Int,
        totalBudgetMs: Long,
        batchBudgetMs: Long,
        minBatchMs: Long,
        clock: () -> Long,
        isTestable: (String) -> Boolean,
        sweep: (batch: List<String>, budgetMs: Long, need: Int) -> Map<String, Long>,
    ): Outcome {
        val tcp = HashMap<String, Long>()
        if (limit <= 0) return Outcome(tcp, 0, Stop.ENOUGH)
        val size = batchSize.coerceAtLeast(1)
        val start = clock()
        var reachable = 0
        var cursor = 0
        var batches = 0
        while (true) {
            if (reachable >= limit) return Outcome(tcp, batches, Stop.ENOUGH)
            if (batches >= maxBatches) return Outcome(tcp, batches, Stop.BATCHES)
            val remaining = totalBudgetMs - (clock() - start)
            if (remaining < minBatchMs) return Outcome(tcp, batches, Stop.TIME)

            val batch = ArrayList<String>(size)
            while (cursor < ranked.size && batch.size < size) {
                val g = ranked[cursor++]
                if (isTestable(g)) batch.add(g)
            }
            if (batch.isEmpty()) return Outcome(tcp, batches, Stop.EXHAUSTED)

            val result = sweep(batch, minOf(batchBudgetMs, remaining), limit - reachable)
            batches++
            for (g in batch) {
                val v = result[g] ?: continue
                tcp[g] = v
                if (v >= 0) reachable++
            }
        }
    }

    /**
     * @param answers one entry per node that answered. When the batch was NOT closed early, nodes still pending
     *   at the end of the budget are included as [FAILED] (tried, no answer). When it was closed early they are
     *   absent, i.e. untested.
     */
    class Collected(val answers: Map<String, Long>, val closedEarly: Boolean)

    /**
     * Collects the answers of one batch whose tasks were already submitted to [completion] (one `Pair(guid, ms)`
     * each; tasks must not throw). Returns as soon as [need] reachable answers arrived, or the budget ended, or
     * everything answered; whatever is still pending is cancelled, so a silent node never holds the batch back.
     * Answers that are already finished when it closes early are still kept.
     *
     * Cancelling interrupts the task thread; a blocking socket connect ignores that and ends at its own
     * timeout, so the executor owner must shut it down afterwards (the threads then exit by themselves).
     */
    fun collect(
        batch: List<String>,
        completion: CompletionService<Pair<String, Long>>,
        futures: List<Future<*>>,
        need: Int,
        budgetMs: Long,
        nanoTime: () -> Long = System::nanoTime,
    ): Collected {
        val answers = HashMap<String, Long>()
        val wanted = need.coerceAtLeast(1)
        val deadline = nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMs)
        var reachable = 0
        var closedEarly = false

        fun record(f: Future<Pair<String, Long>>): Long? {
            val (guid, ms) = runCatching { f.get() }.getOrNull() ?: return null
            answers[guid] = ms
            return ms
        }

        var received = 0
        while (received < batch.size) {
            val left = (deadline - nanoTime()).coerceAtLeast(0L)
            val f = try {
                completion.poll(left, TimeUnit.NANOSECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            } ?: break
            received++
            val ms = record(f) ?: continue
            if (ms >= 0 && ++reachable >= wanted) {
                closedEarly = true
                break
            }
        }
        if (closedEarly) {
            while (true) record(completion.poll() ?: break)
        }
        for (f in futures) if (!f.isDone) f.cancel(true)
        if (!closedEarly) for (g in batch) answers.putIfAbsent(g, FAILED)
        return Collected(answers, closedEarly)
    }

    /**
     * Final member order: reachable nodes (fastest first), then untested ones, then nodes that failed TCP.
     * Each group keeps the order of [base]. [knownRtt] (a stored real RTT) wins over the TCP time, as before.
     * Every node of [base] appears exactly once.
     */
    fun order(base: List<String>, tcp: Map<String, Long>, knownRtt: (String) -> Double? = { null }): List<String> {
        val reachable = ArrayList<String>()
        val untested = ArrayList<String>()
        val failed = ArrayList<String>()
        for (g in base) {
            val v = tcp[g]
            when {
                v == null -> untested.add(g)
                v >= 0 -> reachable.add(g)
                else -> failed.add(g)
            }
        }
        reachable.sortBy { knownRtt(it) ?: tcp.getValue(it).toDouble() }
        return reachable + untested + failed
    }
}
