package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models

/** Reusable failover timelines for the regression tests and for the counter tests. */
object FailoverScenarios {

    /** Standby/warm/cold nodes are re-probed only every ~10 min, so a standby sample's age is fully controlled by the test. */
    val slowStandbyCfg = AutoConfig(
        health = HealthCheckConfig(
            jitterFraction = 0.0,
            standbyIntervalMs = 600_000, maxStandbyMs = 600_000,
            warmIntervalMs = 600_000, maxWarmMs = 600_000,
            coldIntervalMs = 900_000, maxColdMs = 900_000,
        ),
    )

    class Run(val sim: AutoSim, val beginAt: Long, val candidateSampleAt: Long) {
        val applies get() = sim.applies
    }

    /**
     * A is the active node. After discovery every candidate is HEALTHY with one sample. At `beginAt` (sample age +
     * [ageAtBeginMs]) A fails twice at once (passive) and from then on every probe of A fails, so the failover starts
     * immediately and is not cancelled by a lucky A probe. If [candidatesHangAfterBegin], probes of the candidates
     * started at/after beginAt run into their timeout (verification cannot complete in the budget).
     */
    fun staleStandbys(
        ageAtBeginMs: Long,
        candidates: List<String> = listOf("B"),
        candidatesHangAfterBegin: Boolean = false,
        runAfterMs: Long = 20_000,
    ): Run {
        val sim = AutoSim(slowStandbyCfg)
        val ids = listOf("A") + candidates
        sim.model("A", Models.ok(40))
        candidates.forEachIndexed { i, g -> sim.model(g, Models.ok(80L + 10 * i)) }
        sim.start(ids, "A")
        sim.runFor(10_000)
        val sampleAt = candidates.maxOf { sim.core.metricsOf(it)!!.lastSampleAt }
        val begin = sampleAt + ageAtBeginMs
        sim.model("A", Models.deadFrom(begin, 40))
        if (candidatesHangAfterBegin) candidates.forEachIndexed { i, g ->
            val rtt = 80L + 10 * i
            sim.model(g, AutoSim.Model { _, issued, timeout -> if (issued >= begin) AutoSim.Resp(timeout, null, FailureKind.TIMEOUT) else AutoSim.Resp(rtt, rtt, null) })
        }
        sim.passiveFailure(begin, "A")
        sim.passiveFailure(begin, "A")
        sim.runUntil(begin + runAfterMs)
        return Run(sim, begin, sampleAt)
    }

    /** B is fresh (<20 s, >= 2 samples) when the active node fails ONCE: failover must be immediate. */
    fun freshStandby(): Run {
        val sim = AutoSim()
        sim.model("A", Models.ok(40))
        sim.model("B", Models.ok(80))
        sim.start(listOf("A", "B"), "A")
        sim.runFor(60_000)
        val m = sim.core.metricsOf("B")!!
        check(m.sampleCount >= 2) { "fixture: standby needs >=2 samples, has ${m.sampleCount}" }
        val failAt = maxOf(m.lastSampleAt + 5_000, sim.now + 1)
        sim.model("A", Models.deadFrom(failAt, 40))
        sim.passiveFailure(failAt, "A")
        sim.runUntil(failAt + 20_000)
        return Run(sim, failAt, m.lastSampleAt)
    }
}
