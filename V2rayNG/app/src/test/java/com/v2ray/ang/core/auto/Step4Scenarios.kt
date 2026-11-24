package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import kotlin.math.exp
import kotlin.random.Random

/**
 * Deterministic scenarios shared by the Step 4 tests. They use ONLY APIs that exist in the Step 3b code too, so the very same
 * scenario can be replayed on the Step 3b tree to produce the golden fingerprints used by Step4EquivalenceTest.
 */
object Step4Scenarios {

    /** 39 servers, 30 good with noisy latencies (this is what makes 2-sample "winners" appear), 9 dead. */
    private fun noisyPool(sim: AutoSim, outages: List<LongRange>, noise: Double): List<String> {
        val ids = (0 until 39).map { "n$it" }
        ids.forEachIndexed { i, g ->
            if (i >= 30) { sim.model(g, Models.dead()); return@forEachIndexed }
            val rnd = Random(1_000 + i)
            val base = 40.0 + (i * 37) % 80
            sim.model(g, AutoSim.Model { _, issued, timeout ->
                if (outages.any { issued in it }) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT)
                else {
                    val rtt = (base * exp(noise * (rnd.nextDouble() + rnd.nextDouble() + rnd.nextDouble() - 1.5) * 2.0)).toLong().coerceAtLeast(5)
                    AutoSim.Resp(rtt, rtt, null)
                }
            })
        }
        return ids
    }

    private fun passiveBurst(sim: AutoSim, t: Long) {
        sim.at(t) { onPassive(PassiveEvent.ConnectionFailure(bestNode ?: "n0", FailureKind.RESET), t) }
        sim.at(t) { onPassive(PassiveEvent.ConnectionFailure(bestNode ?: "n0", FailureKind.RESET), t) }
    }

    /**
     * The device pattern: a big, noisy pool; screen off; a short total outage (the detector raises, later clears) every
     * [everyMs]; small background bursts through the active node.
     */
    fun churn(cfg: AutoConfig, hours: Long = 3, everyMs: Long = 7 * 60_000, outageMs: Long = 30_000, noise: Double = 0.45): AutoSim {
        val sim = AutoSim(cfg)
        val outages = ArrayList<LongRange>()
        var t = 12 * 60_000L
        while (t < hours * 3_600_000L) { outages.add(t until t + outageMs); t += everyMs }
        val ids = noisyPool(sim, outages, noise)
        sim.start(ids, "n0")
        sim.screen(5 * 60_000, false)
        sim.enableTrafficMonitor(0)
        for (o in outages) passiveBurst(sim, o.first + 1_000)
        var b = 10 * 60_000L + 3_700
        while (b < hours * 3_600_000L) { sim.at(b) { onTraffic(mapOf((bestNode ?: "n0") to TrafficDelta(1_000, 3_000)), 5_000, b) }; b += 40_000 }
        sim.runUntil(hours * 3_600_000L)
        return sim
    }

    /** One raise + one clear in a 39-server pool (30 good, 9 dead), screen off from minute 10, outage 25:00-25:30. */
    fun singleOutage(cfg: AutoConfig, runMs: Long = 2 * 3_600_000L, before: (AutoSim) -> Unit = {}): AutoSim {
        val sim = AutoSim(cfg)
        val ids = (0 until 39).map { "n$it" }
        val t0 = 25 * 60_000L
        ids.forEachIndexed { i, g ->
            sim.model(g, if (i >= 30) Models.dead() else AutoSim.Model { _, issued, timeout ->
                if (issued in t0 until t0 + 30_000) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT) else AutoSim.Resp(40L + i * 5, 40L + i * 5, null)
            })
        }
        sim.start(ids, "n0"); sim.screen(10 * 60_000, false)
        passiveBurst(sim, t0 + 1_000)
        before(sim)
        sim.runUntil(runMs)
        return sim
    }

    /** Fake time (ms) of the first log line containing [needle], or -1. */
    fun logTime(sim: AutoSim, needle: String): Long =
        sim.logLines.firstOrNull { needle in it }?.substringAfter("[")?.substringBefore("s]")?.toLong()?.times(1000) ?: -1L

    /** Background bursts through the active node, screen off, 1 h (wake-on-use path). */
    fun bursts(cfg: AutoConfig): AutoSim {
        val sim = AutoSim(cfg)
        val ids = (0 until 12).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, Models.ok(40L + i * 7)) }
        sim.start(ids, "n0"); sim.screen(60_000, false); sim.enableTrafficMonitor(0)
        var t = 10 * 60_000L + 3_700
        while (t < 3_600_000L) { sim.userFlow("n0", t, t + 1_000, 1_000, 3_000); t += 30_000 }
        sim.runUntil(3_600_000L)
        return sim
    }

    /**
     * 12 healthy nodes, real traffic through the active node n0. [pattern]: "trickle" = about 1 KB every 15 s, "sustained" = 32 KB/s
     * (2 KB up + 30 KB down per second), "none". Used by the Step 4c tests; uses only APIs that exist in the Step 4 code too.
     */
    fun traffic(cfg: AutoConfig, pattern: String, screenOff: Boolean = true, hours: Long = 2, killActiveAt: Long? = null): AutoSim {
        val sim = AutoSim(cfg)
        val ids = (0 until 12).map { "n$it" }
        ids.forEachIndexed { i, g -> sim.model(g, if (g == "n0" && killActiveAt != null) Models.deadFrom(killActiveAt, 40) else Models.ok(40L + i * 7)) }
        sim.start(ids, "n0")
        if (screenOff) sim.screen(60_000, false)
        sim.enableTrafficMonitor(0)
        val end = hours * 3_600_000L
        when (pattern) {
            "trickle" -> { var t = 10 * 60_000L + 3_700; while (t < end) { sim.userFlow("n0", t, t + 1_000, 200, 800); t += 15_000 } }
            "sustained" -> sim.userFlow("n0", 10 * 60_000L, end, 2_048, 30_720)
        }
        sim.runUntil(end)
        return sim
    }

    /** A failover on a small pool: the active node dies, standbys are stale. */
    fun failover(cfg: AutoConfig): AutoSim {
        val sim = AutoSim(cfg)
        sim.model("A", Models.ok(40)); sim.model("B", Models.ok(80)); sim.model("C", Models.ok(90))
        sim.start(listOf("A", "B", "C"), "A")
        sim.runFor(5 * 60_000)
        sim.model("A", Models.deadFrom(sim.now + 1, 40))
        passiveBurst(sim, sim.now + 1_000)
        sim.runFor(10 * 60_000)
        return sim
    }

    /** Best-node changes: INITIAL / PERFORMANCE / FAILOVER. */
    fun changes(sim: AutoSim, kind: SwitchKind? = null) = sim.applies.count { kind == null || it.action.kind == kind }

    /** A readable + hashed fingerprint of everything observable that the flags must not change when they are OFF. */
    fun fingerprint(sim: AutoSim, ids: List<String>): String {
        val t = sim.core.counters.total
        val applies = sim.applies.joinToString("|") { "${it.at}:${it.action.kind}:${it.action.from}>${it.action.guid}:${it.action.reason}" }
        val probes = sim.probes.joinToString("|") { "${it.issuedAt}:${it.guid}:${it.priority}:${it.ok}" }
        val states = ids.joinToString(",") { sim.core.stateOf(it)?.name ?: "-" }
        val counters = listOf(
            t.probes, t.probesScreenOff, t.probesDrewToken, t.dispatchSkipped, t.failoverTriggers, t.failoverApplied,
            t.globalDegradationRaised, t.globalDegradationOther, t.detectorClears, t.nodeResetsOnRaise, t.nodeResetsOnOther, t.burstRefillsAfterClear,
            t.ticksIgnoredProbeOnly, t.ticksProbeOverlapReal,
        ) + t.probesByKind.toList() + t.priorityProbesByCause.toList() + t.priorityRequestsByCause.toList() + t.outcomes.toList() + t.switchesByKind.toList() + t.probesByRole.toList()
        val logs = sim.logLines.joinToString("\n")
        return "applies=${sim.applies.size}/${applies.hashCode()} probes=${sim.probes.size}/${probes.hashCode()} states=${states.hashCode()} counters=${counters.joinToString(",")} logs=${sim.logLines.size}/${logs.hashCode()}"
    }

    /** Every scenario the equivalence test replays, with its fingerprint. Identical code runs on the Step 3b tree and on the new tree. */
    fun goldenRuns(cfg: AutoConfig): LinkedHashMap<String, String> {
        val ids39 = (0 until 39).map { "n$it" }
        val m = LinkedHashMap<String, String>()
        m["singleOutage"] = fingerprint(singleOutage(cfg), ids39)
        m["churn7min"] = fingerprint(churn(cfg, hours = 3, everyMs = 7 * 60_000), ids39)
        m["bursts"] = fingerprint(bursts(cfg), (0 until 12).map { "n$it" })
        m["failover"] = fingerprint(failover(cfg), listOf("A", "B", "C"))
        return m
    }

    /** Step 4c equivalence set: the four Step 4 scenarios plus screen-off / screen-on trickle and sustained traffic. */
    fun goldenRuns4c(cfg: AutoConfig): LinkedHashMap<String, String> {
        val m = goldenRuns(cfg)
        val ids12 = (0 until 12).map { "n$it" }
        m["trickleScreenOff"] = fingerprint(traffic(cfg, "trickle", screenOff = true), ids12)
        m["sustainedScreenOff"] = fingerprint(traffic(cfg, "sustained", screenOff = true), ids12)
        m["trickleScreenOn"] = fingerprint(traffic(cfg, "trickle", screenOff = false), ids12)
        m["sustainedScreenOn"] = fingerprint(traffic(cfg, "sustained", screenOff = false), ids12)
        return m
    }
}
