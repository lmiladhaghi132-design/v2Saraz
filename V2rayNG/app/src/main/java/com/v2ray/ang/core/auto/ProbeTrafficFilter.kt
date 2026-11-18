package com.v2ray.ang.core.auto

/**
 * Step 3: keeps the bytes of our own health probes from being mistaken for user activity.
 *
 * Why it exists: a probe travels through the local probe inbound into the node's OWN outbound, so the per-outbound
 * byte counters the traffic monitor reads every tick (1 s screen on / 5 s off, read-and-reset) contain probe bytes.
 * Without a filter every probe made its node look "carrying" (15 s) and "not idle" (8 s), which tightened the
 * probe intervals and suppressed wake-on-use; the probes then kept each other alive.
 *
 * What it can and cannot do: the native API exposes only per-outbound totals, so the probe's share cannot be
 * measured per tick. Instead the core records when probes ran and, for a tick that overlaps a probe of that node,
 * compares the node's total bytes with a conservative probe-only ceiling:
 *
 *      ceiling = probesOverlapping x estimatedProbeBytes x probeTrafficMarginFactor + probeTrafficExtraBytes
 *
 * Ticks with no probe nearby are never touched (NO_PROBE_NEARBY), so with no probe running behavior is identical to before.
 *
 *  - false positive (probe bytes still counted as activity): a probe much larger than ceiling, or a real tick;
 *    outcome = the old behavior for that tick.
 *  - false negative (real bytes ignored): real traffic <= ceiling that happens to overlap a probe, e.g. a tiny
 *    keep-alive or the first packets after idle. Bounded in time to ticks that overlap a probe and, for ongoing
 *    traffic, repaired by the very next tick (traffic that matters lasts more than one tick).
 *
 * Pure and clock-free: every method takes `now`.
 */
class ProbeTrafficFilter(private val cfg: HealthCheckConfig) {

    enum class Verdict { NO_PROBE_NEARBY, PROBE_ONLY, REAL }

    private class Span(val start: Long) {
        var end: Long = Long.MAX_VALUE
    }

    private val spans = HashMap<String, ArrayDeque<Span>>()

    /** Number of probes that overlapped the window of the last [classify] call (valid for PROBE_ONLY / REAL). */
    var lastProbeCount: Int = 0
        private set

    /** Longest a probe can run: spans of probes whose result never arrives (cancelled jobs) end here. */
    private val maxProbeMs: Long get() = maxOf(cfg.probeTimeoutMs, cfg.priorityProbeTimeoutMs)

    fun onIssued(guid: String, now: Long) {
        val q = spans.getOrPut(guid) { ArrayDeque() }
        while (q.isNotEmpty() && effectiveEnd(q.first()) < now - TRIM_AFTER_MS) q.removeFirst()
        q.addLast(Span(now))
    }

    /** The probe finished (result, timeout, or never launched). Closes the oldest open span of that node. */
    fun onCompleted(guid: String, now: Long) {
        val q = spans[guid] ?: return
        for (s in q) if (s.end == Long.MAX_VALUE) { s.end = now.coerceAtLeast(s.start); break }
    }

    fun clear() = spans.clear()

    private fun effectiveEnd(s: Span): Long = if (s.end != Long.MAX_VALUE) s.end else s.start + maxProbeMs

    fun overlapping(guid: String, tickMs: Long, now: Long): Int {
        val q = spans[guid] ?: return 0
        val from = now - tickMs - cfg.probeTrafficOverlapSlackMs
        val to = now + cfg.probeTrafficOverlapSlackMs
        var n = 0
        val it = q.iterator()
        while (it.hasNext()) {
            val s = it.next()
            val e = effectiveEnd(s)
            if (e < now - TRIM_AFTER_MS) { it.remove(); continue }      // long gone: keep the list tiny
            if (s.start <= to && e >= from) n++
        }
        return n
    }

    fun ceilingBytes(probes: Int): Long =
        (probes * cfg.estimatedProbeBytes * cfg.probeTrafficMarginFactor).toLong() + cfg.probeTrafficExtraBytes

    /** Classifies one node's bytes of one stats tick that ended at [now] and lasted [tickMs]. */
    fun classify(guid: String, d: TrafficDelta, tickMs: Long, now: Long): Verdict {
        lastProbeCount = 0
        val total = d.upBytes + d.downBytes
        if (total <= 0L) return Verdict.NO_PROBE_NEARBY
        val n = overlapping(guid, tickMs, now)
        if (n == 0) return Verdict.NO_PROBE_NEARBY
        lastProbeCount = n
        return if (total <= ceilingBytes(n)) Verdict.PROBE_ONLY else Verdict.REAL
    }

    private companion object {
        const val TRIM_AFTER_MS = 60_000L
    }
}
