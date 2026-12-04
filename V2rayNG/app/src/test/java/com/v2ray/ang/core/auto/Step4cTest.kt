package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Step 4c: with the screen OFF a node is "carrying" for the ACTIVE-tier interval only if its real traffic RATE over the last window reaches
 * a threshold. Screen on, wake-on-use, stall suspicion, failure re-checks and failover do not use the rule.
 */
class Step4cTest {

    private fun cfg(on: Boolean = true) = AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, screenOffCarryingByRateEnabled = on))
    private fun hc(on: Boolean = true) = HealthCheckConfig(jitterFraction = 0.0, screenOffCarryingByRateEnabled = on)

    // ---------------------------------------------------------------- the interval rule itself (scheduler level)
    private val n0 = Fixtures.healthy("n0", 40)
    private val n1 = Fixtures.healthy("n1", 50)
    private val n4 = Fixtures.healthy("n4", 80)
    private val cool = Fixtures.cooldown("cool")
    private val nodes = listOf(n0, n1, Fixtures.healthy("n2", 60), Fixtures.healthy("n3", 70), n4, Fixtures.healthy("n5", 90), cool)
    private val pool = Fixtures.poolOf(nodes, best = "n0")

    private fun iv(on: Boolean, ctx: ProbeContext, n: AutoNode = n0) = ProbeScheduler(hc(on), Random(1)).intervalFor(n, pool, ctx)

    private fun off(f: Double, carrying: Boolean, rate: Boolean, degraded: Boolean = false, ps: Boolean = false) =
        ProbeContext(f, screenOn = false, carrying = if (carrying) setOf("n0") else emptySet(), offline = false, powerSave = ps, degraded = degraded,
            rateCarrying = if (rate) setOf("n0") else emptySet())

    @Test
    fun defaultsAndConstants() {
        val c = HealthCheckConfig()
        assertTrue(c.screenOffCarryingByRateEnabled)
        assertEquals(30_000L, c.screenOffCarryingWindowMs)
        assertEquals(4_096L, c.screenOffCarryingMinBytesPerSec)
    }

    /** Screen off, carrying by the old 15 s rule but NOT by rate -> the idle multiplier (x8 instead of x2.5). */
    @Test
    fun trickleIsIdleForTheActiveIntervalWhenTheScreenIsOff() {
        assertEquals(48_000, iv(true, off(1.0, carrying = true, rate = false)))
        assertEquals(90_000, iv(true, off(3.0, carrying = true, rate = false)))      // 144 s clamped
        assertEquals(90_000, iv(true, off(2.0, carrying = true, rate = false)))      // 96 s clamped
        assertEquals(72_000, iv(true, off(1.5, carrying = true, rate = false)))
    }

    /** A real rate keeps the carrying interval, exactly as before. */
    @Test
    fun aRealRateKeepsTheCarryingInterval() {
        assertEquals(15_000, iv(true, off(1.0, carrying = true, rate = true)))
        assertEquals(30_000, iv(true, off(2.0, carrying = true, rate = true)))
        assertEquals(45_000, iv(true, off(3.0, carrying = true, rate = true)))       // the ~37 s average on the device = a mix of 30 s and 45 s
    }

    @Test
    fun withTheFlagOffAnyRecentByteStillMeansCarrying() {
        for (f in listOf(1.0, 2.0, 3.0)) assertEquals(iv(true, off(f, true, true)), iv(false, off(f, carrying = true, rate = false)))
        assertEquals(15_000, iv(false, off(1.0, carrying = true, rate = false)))
        assertEquals(45_000, iv(false, off(3.0, carrying = true, rate = false)))
    }

    @Test
    fun notCarryingAtAllIsUnchanged() {
        for (on in listOf(true, false)) for (f in listOf(1.0, 3.0)) assertEquals(iv(on, off(f, false, false)), iv(!on, off(f, false, false)))
        assertEquals(48_000, iv(true, off(1.0, false, false)))
    }

    /** The unstable / degraded branches follow the same "carrying" definition. */
    @Test
    fun unstableAndDegradedBranchesUseTheRateDefinition() {
        assertEquals("unstable, trickle: the Step 2a dark-screen stretch", 24_000, iv(true, off(0.75, carrying = true, rate = false)))
        assertEquals("unstable, real rate: tight leash", 4_500, iv(true, off(0.75, carrying = true, rate = true)))
        assertEquals("unstable, flag off", 4_500, iv(false, off(0.75, carrying = true, rate = false)))
        assertEquals("degraded, trickle", 90_000, iv(true, off(2.5, carrying = true, rate = false, degraded = true)))
        assertEquals("degraded, real rate", 37_500, iv(true, off(2.5, carrying = true, rate = true, degraded = true)))
    }

    /** Screen ON is unchanged: the rate set is ignored. */
    @Test
    fun screenOnIsUnchanged() {
        fun on(carrying: Boolean, rate: Boolean, f: Double = 1.0) = ProbeContext(f, screenOn = true, carrying = if (carrying) setOf("n0") else emptySet(), offline = false,
            rateCarrying = if (rate) setOf("n0") else emptySet())
        for (flag in listOf(true, false)) {
            assertEquals(6_000, iv(flag, on(carrying = true, rate = false)))
            assertEquals(6_000, iv(flag, on(carrying = true, rate = true)))
            assertEquals(12_000, iv(flag, on(carrying = false, rate = false)))
            assertEquals(9_000, iv(flag, on(carrying = true, rate = false, f = 3.0)))
        }
    }

    /** Only the ACTIVE tier uses the rule: a standby / cold / cooldown node is classified exactly as before. */
    @Test
    fun otherTiersAreUnaffected() {
        val carrying1 = ProbeContext(1.0, screenOn = false, carrying = setOf("n4", "cool"), offline = false)
        for (n in listOf(n1, n4, cool)) assertEquals(n.guid, iv(false, carrying1, n), iv(true, carrying1, n))
        assertEquals("a cooldown node that carries traffic is still not deferred", 0, iv(true, carrying1, cool))
        assertEquals("a cold node carrying traffic is still probed on the standby tier", 60_000, iv(true, carrying1, n4))
    }

    // ---------------------------------------------------------------- the rate window (ConnectionManager)
    @Test
    fun rateWindowAveragesRealBytesOverTheWindow() {
        val cm = ConnectionManager()
        val need = 4_096L * 30                                                      // 122 880 bytes in 30 s
        cm.recordTraffic("a", TrafficDelta(10_000, 102_879), 100_000)                // 112 879 + 10 000? -> total 112 879
        assertEquals(112_879L, cm.bytesIn("a", 100_000, 30_000))
        assertTrue(cm.rateCarrying(100_000, 30_000, 4_096).isEmpty())
        cm.recordTraffic("a", TrafficDelta(0, need - 112_879 - 1), 105_000)         // one byte short of the threshold
        assertTrue(cm.rateCarrying(105_000, 30_000, 4_096).isEmpty())
        cm.recordTraffic("a", TrafficDelta(0, 1), 106_000)                          // exactly the threshold
        assertEquals(setOf("a"), cm.rateCarrying(106_000, 30_000, 4_096))
        assertTrue("samples leave the window", cm.rateCarrying(136_001, 30_000, 4_096).isEmpty())
    }

    @Test
    fun rateWindowIsPerNodeAndIgnoresNoise() {
        val cm = ConnectionManager()
        for (t in 0 until 30) cm.recordTraffic("quiet", TrafficDelta(100, 300), 1_000_000L + t * 1_000)     // 400 B/s
        for (t in 0 until 30) cm.recordTraffic("busy", TrafficDelta(2_000, 30_000), 1_000_000L + t * 1_000)  // 32 KB/s
        assertEquals(setOf("busy"), cm.rateCarrying(1_029_000, 30_000, 4_096))
        cm.clearActivity()
        assertTrue(cm.rateCarrying(1_029_000, 30_000, 4_096).isEmpty())
    }

    // ---------------------------------------------------------------- simulation: probes per hour (screen off)
    private class Steady(val sim: AutoSim) {
        val n0Probes = sim.probes.filter { it.guid == "n0" && it.issuedAt in (30 * 60_000L)..(120 * 60_000L) }
        val perHour = n0Probes.size / 1.5
        val gaps = n0Probes.zipWithNext { a, b -> (b.issuedAt - a.issuedAt) / 1000.0 }.sorted()
        val medianGap = gaps[gaps.size / 2]
    }

    private fun steady(pattern: String, on: Boolean, screenOff: Boolean = true) = Steady(Step4Scenarios.traffic(cfg(on), pattern, screenOff))

    @Test
    fun trickleGetsTheIdleActiveIntervalOnceTheRuleIsOn() {
        val old = steady("trickle", on = false); val new = steady("trickle", on = true); val idle = steady("none", on = true)
        assertEquals("flag off: carrying interval (45 s at factor 3)", 45.0, old.medianGap, 1.0)
        assertEquals("flag on: idle interval (90 s)", 90.0, new.medianGap, 1.0)
        assertTrue("active probes/h ${old.perHour} -> ${new.perHour}", old.perHour >= 75 && new.perHour <= 45)
        assertEquals("a trickle now costs exactly what an idle phone costs", idle.perHour, new.perHour, 0.5)
        val t = new.sim.core.counters.total
        assertEquals("no active probe was issued under the rate-carrying interval", 0L, t.activeProbesScreenOffRateCarrying)
        assertTrue("but the 15 s 'any byte' rule would have called most of them carrying: ${t.activeProbesScreenOffCarrying15s}/${t.activeProbesScreenOff}", t.activeProbesScreenOffCarrying15s * 10 >= t.activeProbesScreenOff * 7)
    }

    @Test
    fun aSustainedFlowKeepsTheCarryingIntervalExactlyAsBefore() {
        val old = steady("sustained", on = false); val new = steady("sustained", on = true)
        assertEquals(45.0, new.medianGap, 1.0)
        assertEquals(old.perHour, new.perHour, 0.0)
        val t = new.sim.core.counters.total
        assertTrue("most active probes were issued while the node carried a real rate: ${t.activeProbesScreenOffRateCarrying}/${t.activeProbesScreenOff}",
            t.activeProbesScreenOffRateCarrying * 10 >= t.activeProbesScreenOff * 8)
        // identical behavior, probe for probe, from the moment the flow has been running for a window
        assertEquals(old.n0Probes.map { it.issuedAt }, new.n0Probes.map { it.issuedAt })
    }

    @Test
    fun screenOnTrafficIsByteForByteUnchanged() {
        val ids = (0 until 12).map { "n$it" }
        for (pattern in listOf("trickle", "sustained")) {
            val on = Step4Scenarios.fingerprint(Step4Scenarios.traffic(cfg(true), pattern, screenOff = false), ids)
            val off = Step4Scenarios.fingerprint(Step4Scenarios.traffic(cfg(false), pattern, screenOff = false), ids)
            assertEquals("screen on, $pattern", off, on)
        }
    }

    // ---------------------------------------------------------------- what is NOT affected
    @Test
    fun wakeOnUseStallRecheckAndFailoverDoNotUseTheRule() {
        val ids = (0 until 12).map { "n$it" }
        // wake-on-use / screen-on / stall / failure re-check / verification counters are identical in the burst scenario
        val a = Step4Scenarios.bursts(cfg(true)).core.counters.total
        val b = Step4Scenarios.bursts(cfg(false)).core.counters.total
        assertEquals(b.priorityRequestsByCause.toList(), a.priorityRequestsByCause.toList())
        assertEquals(b.priorityProbesByCause.toList(), a.priorityProbesByCause.toList())
        // a dead active node is still failed over, by the same logic, with the screen off and a trickle of traffic
        for (on in listOf(true, false)) {
            val sim = Step4Scenarios.traffic(cfg(on), "trickle", screenOff = true, hours = 1, killActiveAt = 3_000_000L)
            val fo = sim.applies.filter { it.action.kind == SwitchKind.FAILOVER }
            assertEquals("flag=$on", 1, fo.size)
            assertEquals("n0", fo[0].action.from)
            assertTrue(sim.core.counters.total.priorityProbesByCause[PriorityCause.FAILURE_RECHECK.ordinal] >= 1)
        }
    }

    // ---------------------------------------------------------------- failure detection delay (probe-only detection, screen off)
    private fun detectionDelays(pattern: String, on: Boolean): List<Double> = (0..90 step 30).map { off ->
        val kill = 3_000_000L + off * 1_000L
        val sim = Step4Scenarios.traffic(cfg(on), pattern, screenOff = true, hours = 1, killActiveAt = kill)
        val fo = sim.applies.first { it.action.kind == SwitchKind.FAILOVER && it.at >= kill }
        (fo.at - kill) / 1000.0
    }

    @Test
    fun lightTrafficAddsFailureDetectionDelayAndSustainedTrafficDoesNot() {
        val tOff = detectionDelays("trickle", false); val tOn = detectionDelays("trickle", true)
        val sOff = detectionDelays("sustained", false); val sOn = detectionDelays("sustained", true)
        // observed over 10 kill phases: trickle mean 24.1 s (max 42.6) -> 45.2 s (max 86.2); sustained 24.1 -> 24.1
        assertTrue("flag off, trickle: $tOff", tOff.max() <= 46.0)
        assertTrue("flag on, trickle: $tOn", tOn.max() <= 92.0 && tOn.average() > tOff.average() + 10.0)
        assertEquals("sustained traffic: detection delay unchanged", sOff, sOn)
    }

    // ---------------------------------------------------------------- the 30 s counters line
    @Test
    fun countersLineShowsActiveProbesByTrafficState() {
        val line = Step4Scenarios.traffic(cfg(true), "trickle", screenOff = true, hours = 1).core.counters.summaryLine(3_600_000)
        assertTrue(line, Regex("act\\[total=[0-9]+ carry15s=[0-9]+ rate=[0-9]+ screenOff=[0-9]+/[0-9]+/[0-9]+\\]").containsMatchIn(line))
    }

    // ---------------------------------------------------------------- flag off == Step 4 exactly
    private val golden = mapOf(
        "singleOutage" to "applies=0/0 probes=231/-609093978 states=26595373 counters=231,152,66,0,2,0,1,0,1,1,0,1,0,0,227,0,4,0,0,0,0,0,4,0,0,0,0,0,5,0,197,34,0,0,0,0,0,0,0,0,0,0,106,56,9,60,0 logs=5/-899545310",
        "churn7min" to "applies=31/1408622384 probes=2492/2135734134 states=26595373 counters=2492,2440,725,0,2,0,31,0,31,258,0,31,2326,0,1263,1179,4,46,4,1152,23,0,4,0,4,1154,26,0,5,0,1009,1482,0,0,0,0,0,0,0,1,30,0,310,346,96,1436,304 logs=181/-1689354878",
        "bursts" to "applies=0/0 probes=116/-655366460 states=-839175816 counters=116,93,27,0,0,0,0,0,0,0,0,0,116,0,116,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,116,0,0,0,0,0,0,0,0,0,0,0,65,24,15,12,0 logs=0/0",
        "failover" to "applies=1/-512479459 probes=115/1738896590 states=-1487271066 counters=115,0,9,0,1,1,0,0,0,0,0,0,0,0,108,0,0,7,0,0,0,0,0,0,0,0,0,0,0,0,104,11,0,0,0,0,0,0,0,0,0,1,68,31,5,4,7 logs=1/2090923193",
        "trickleScreenOff" to "applies=0/0 probes=248/-1888360366 states=-839175816 counters=248,225,42,0,0,0,0,0,0,0,0,0,249,0,248,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,248,0,0,0,0,0,0,0,0,0,0,0,162,44,30,12,0 logs=0/0",
        "sustainedScreenOff" to "applies=0/0 probes=248/-1539037241 states=-839175816 counters=248,225,42,0,0,0,0,0,0,0,0,0,101,186,248,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,248,0,0,0,0,0,0,0,0,0,0,0,162,44,30,12,0 logs=0/0",
        "trickleScreenOn" to "applies=0/0 probes=1234/1614920296 states=-839175816 counters=1234,0,194,0,0,0,0,0,0,0,0,0,1234,0,794,440,0,0,440,0,0,0,0,0,440,0,0,0,0,0,1234,0,0,0,0,0,0,0,0,0,0,0,913,127,74,120,0 logs=0/0",
        "sustainedScreenOn" to "applies=0/0 probes=1084/-2114649392 states=-839175816 counters=1084,0,194,0,0,0,0,0,0,0,0,0,354,1489,1083,1,0,0,1,0,0,0,0,0,1,0,0,0,0,0,1084,0,0,0,0,0,0,0,0,0,0,0,763,127,74,120,0 logs=0/0",
    )

    /** Step 4 defaults (keep-healthy ON, hardening ON), only the 4c flag off. */
    @Test
    fun withTheFlagOffBehaviorEqualsStep4Exactly() {
        // WARM default: logs differ only in the trace text ("live=N" instead of "samples=N", extra "failKind="); applies/probes/states/counters are identical (were: byte-identical logs). Pinned to LEGACY: this test guards the legacy fingerprint.
        val now = Step4Scenarios.goldenRuns4c(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, screenOffCarryingByRateEnabled = false, probeMode = ProbeMode.LEGACY)))
        assertEquals(golden.keys, now.keys)
        for ((name, expected) in golden) assertEquals("scenario $name differs from Step 4", expected, now[name])
    }

    @Test
    fun withTheFlagOnTheScreenOffTrafficScenariosDifferButTheScreenOnOnesDoNot() {
        // WARM default: logs differ only in the trace text ("live=N" instead of "samples=N", extra "failKind="); applies/probes/states/counters are identical (were: byte-identical logs). Pinned to LEGACY: this test guards the legacy fingerprint.
        val now = Step4Scenarios.goldenRuns4c(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, probeMode = ProbeMode.LEGACY)))
        assertTrue(now["trickleScreenOff"] != golden["trickleScreenOff"])
        assertEquals(golden["sustainedScreenOff"], now["sustainedScreenOff"])      // a real rate: nothing changes
        assertEquals(golden["trickleScreenOn"], now["trickleScreenOn"])
        assertEquals(golden["sustainedScreenOn"], now["sustainedScreenOn"])
        assertEquals(golden["failover"], now["failover"])
    }
}
