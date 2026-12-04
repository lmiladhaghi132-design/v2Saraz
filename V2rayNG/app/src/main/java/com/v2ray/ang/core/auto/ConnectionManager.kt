package com.v2ray.ang.core.auto

/**
 * The two independent tables of section 9:
 *
 *   BestNode          where NEW connections go
 *   Activity table    which nodes still carry EXISTING traffic
 *
 * They are deliberately decoupled: changing [bestNode] never touches the activity table,
 * and nothing here migrates an existing connection (section 8, 17). A TCP connection stays
 * on the node it was created on until it ends; when that node dies the connection fails and
 * the application reconnects to the (new) best node.
 *
 * Note: through the xray bridge only per-outbound byte counters are observable, so
 * "existing connections" are tracked per node, not per socket.
 */
class ConnectionManager {

    private val rate = HashMap<String, ArrayDeque<LongArray>>()

    private class Activity {
        var lastActiveAt = 0L
        var upBytes = 0L
        var downBytes = 0L
    }

    data class ActivityView(val guid: String, val lastActiveAt: Long, val upBytes: Long, val downBytes: Long)

    var bestNode: String? = null
        private set
    var bestSince: Long = 0L
        private set
    var epoch: Int = 0
        private set

    private val activity = HashMap<String, Activity>()

    /** Returns the previous best node. Existing traffic on it is left alone. */
    fun setBest(guid: String, now: Long): String? {
        val prev = bestNode
        if (prev != guid) {
            bestNode = guid
            bestSince = now
            epoch++
        }
        return prev
    }

    /** The best node left the group: no selection until a new one is applied. Activity is left alone (see class doc). */
    fun clearBest() {
        if (bestNode == null) return
        bestNode = null
        bestSince = 0L
        epoch++
    }

    /** Reset selection/activity when a new Core session is created. */
    fun reset(initialBest: String?, now: Long) {
        bestNode = null
        bestSince = 0L
        epoch++
        activity.clear()
        if (!initialBest.isNullOrBlank()) setBest(initialBest, now)
    }

    fun recordTraffic(guid: String, d: TrafficDelta, now: Long) {
        if (d.upBytes <= 0 && d.downBytes <= 0) return
        val a = activity.getOrPut(guid) { Activity() }
        a.lastActiveAt = now
        a.upBytes += d.upBytes
        a.downBytes += d.downBytes
        // Step 4c: remember (time, bytes) so the average RATE over a window can be asked for (diagnostic for the screen-off interval rule).
        val q = rate.getOrPut(guid) { ArrayDeque() }
        q.addLast(longArrayOf(now, d.upBytes + d.downBytes))
        while (q.isNotEmpty() && now - q.first()[0] > RATE_RETENTION_MS) q.removeFirst()
    }

    /** Real bytes (up + down) recorded for [guid] in the last [windowMs]. Only ticks that were recorded as activity are in here (probe-only ticks are not). */
    fun bytesIn(guid: String, now: Long, windowMs: Long): Long {
        val q = rate[guid] ?: return 0L
        var sum = 0L
        for (e in q) if (now - e[0] <= windowMs) sum += e[1]
        return sum
    }

    /** Nodes whose average real traffic over [windowMs] is at least [minBytesPerSec]. */
    fun rateCarrying(now: Long, windowMs: Long, minBytesPerSec: Long): Set<String> {
        if (rate.isEmpty()) return emptySet()
        val need = minBytesPerSec * windowMs / 1000
        var out: MutableSet<String>? = null
        for (g in rate.keys) if (bytesIn(g, now, windowMs) >= need) { if (out == null) out = HashSet(); out.add(g) }
        return out ?: emptySet()
    }

    fun carrying(now: Long, withinMs: Long = 15_000): Set<String> =
        activity.filterValues { now - it.lastActiveAt <= withinMs }.keys

    /** Nodes that still carry traffic but are no longer the best node (old sessions). */
    fun legacyCarrying(now: Long): Set<String> = carrying(now) - setOfNotNull(bestNode)

    fun isIdle(now: Long, idleMs: Long = 8_000): Boolean = carrying(now, idleMs).isEmpty()

    fun table(now: Long): List<ActivityView> =
        activity.filterValues { now - it.lastActiveAt <= 15_000 }
            .map { (g, a) -> ActivityView(g, a.lastActiveAt, a.upBytes, a.downBytes) }

    fun clearActivity() { activity.clear(); rate.clear() }

    companion object {
        /** How long (time, bytes) samples are kept: the largest window the config may ask for (AutoPrefs.sanitize). */
        const val RATE_RETENTION_MS = 300_000L
    }
}

/**
 * Passive observation of real traffic (section 3). From per-node byte counters it derives
 *  - a throughput sample while a node is really busy, and
 *  - a STALL suspicion: data keeps going up but nothing comes back (black-holed node).
 *
 * A stall is only a SUSPICION: a legitimate one-way upload looks the same. The core answers
 * it with an immediate priority probe and only the probe's verdict counts.
 */
class PassiveMonitor(private val cfg: PassiveConfig = PassiveConfig()) {

    data class PassiveConfig(
        val stallWindowMs: Long = 6_000,
        val minCoverage: Double = 0.8,
        val minUpBytes: Long = 512,
        val maxDownBytes: Long = 64,
        val maxUpKbps: Double = 512.0,
        val suspicionSpacingMs: Long = 5_000,
        val throughputMinBytes: Long = 16 * 1024,
    )

    data class Observation(val stallSuspected: Boolean, val throughputKbps: Double?)

    private class Sample(val at: Long, val tickMs: Long, val up: Long, val down: Long)

    private val windows = HashMap<String, ArrayDeque<Sample>>()
    private val lastSuspicion = HashMap<String, Long>()

    fun observe(guid: String, d: TrafficDelta, tickMs: Long, now: Long): Observation {
        val w = windows.getOrPut(guid) { ArrayDeque() }
        w.add(Sample(now, tickMs, d.upBytes, d.downBytes))
        while (w.isNotEmpty() && now - w.first().at > cfg.stallWindowMs) w.removeFirst()

        val total = d.upBytes + d.downBytes
        val throughput = if (tickMs > 0 && total >= cfg.throughputMinBytes) total * 8.0 / 1000.0 / (tickMs / 1000.0) else null

        val coverage = w.sumOf { it.tickMs }
        val up = w.sumOf { it.up }
        val down = w.sumOf { it.down }
        val upKbps = if (coverage > 0) up * 8.0 / 1000.0 / (coverage / 1000.0) else 0.0
        val suspicious = coverage >= cfg.stallWindowMs * cfg.minCoverage &&
            up >= cfg.minUpBytes && down <= cfg.maxDownBytes && upKbps <= cfg.maxUpKbps
        val last = lastSuspicion[guid] ?: Long.MIN_VALUE / 4
        val fire = suspicious && now - last >= cfg.suspicionSpacingMs
        if (fire) lastSuspicion[guid] = now
        return Observation(fire, throughput)
    }

    fun reset() {
        windows.clear()
        lastSuspicion.clear()
    }
}
