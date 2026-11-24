package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.Fixtures.ctx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Step 1 characterization: pins the CURRENT probe-interval table of ProbeScheduler.intervalFor()
 * (jitter disabled so numbers are exact) and AdaptiveProbing.factor().
 *
 * Rows tagged STEP2 describe behavior that Step 2 deliberately changes; Step 2 must edit exactly those
 * rows (and nothing else) in the same commit that changes the behavior.
 */
class ProbeIntervalTableTest {

    // Step 4c pinned OFF here: this table documents the "any recent byte = carrying" rule (Step 4c has its own tests)
    private val cfg = HealthCheckConfig(jitterFraction = 0.0, screenOffCarryingByRateEnabled = false)
    private val sched = ProbeScheduler(cfg, Random(1))

    // n0 PRIMARY, n1 HOT_STANDBY, n2/n3 WARM, n4/n5 COLD (ranked by rtt), plus special states.
    private val n0 = Fixtures.healthy("n0", 40)
    private val n1 = Fixtures.healthy("n1", 50)
    private val n2 = Fixtures.healthy("n2", 60)
    private val n3 = Fixtures.healthy("n3", 70)
    private val n4 = Fixtures.healthy("n4", 80)
    private val n5 = Fixtures.healthy("n5", 90)
    private val unk = Fixtures.unknown("unk")
    private val deg = Fixtures.degraded("deg")
    private val cool = Fixtures.cooldown("cool")
    private val unh = Fixtures.unhealthy("unh")
    private val rec = Fixtures.recovering("rec")
    private val all = listOf(n0, n1, n2, n3, n4, n5, unk, deg, cool, unh, rec)
    private val pool = Fixtures.poolOf(all, best = "n0")

    private fun iv(n: AutoNode, c: ProbeContext) = sched.intervalFor(n, pool, c)

    @Test
    fun fixtureRolesAreAsAssumed() {
        assertEquals(NodeRole.PRIMARY, pool.roleOf("n0"))
        assertEquals(NodeRole.HOT_STANDBY, pool.roleOf("n1"))
        assertEquals(NodeRole.WARM_STANDBY, pool.roleOf("n2"))
        assertEquals(NodeRole.WARM_STANDBY, pool.roleOf("n3"))
        assertEquals(NodeRole.COLD, pool.roleOf("n4"))
        assertEquals(NodeRole.COLD, pool.roleOf("n5"))
        assertEquals(NodeRole.COLD, pool.roleOf("deg"))
        assertEquals(NodeRole.EXCLUDED, pool.roleOf("unh"))
    }

    // ---------------------------------------------------------------- factor()
    @Test
    fun adaptiveFactorTable() {
        val f = AdaptiveProbing::factor
        assertEquals(2.5, f(true, false, 0.0, 10_000_000), 0.0)      // global degradation wins over everything
        assertEquals(2.5, f(true, true, 0.9, 0), 0.0)
        assertEquals(0.5, f(false, true, 0.9, 0), 0.0)                // change grace
        assertEquals(0.75, f(false, false, 0.15, 10_000_000), 0.0)    // failure ratio >= 0.15
    }

    @Test
    fun adaptiveFactorStabilityLadder() {
        val f = AdaptiveProbing::factor
        assertEquals(0.75, f(false, false, 0.0, 0), 0.0)
        assertEquals(0.75, f(false, false, 0.0, 29_999), 0.0)
        assertEquals(1.0, f(false, false, 0.0, 30_000), 0.0)
        assertEquals(1.0, f(false, false, 0.0, 59_999), 0.0)
        assertEquals(1.5, f(false, false, 0.0, 60_000), 0.0)
        assertEquals(1.5, f(false, false, 0.0, 179_999), 0.0)
        assertEquals(2.0, f(false, false, 0.0, 180_000), 0.0)
        assertEquals(2.0, f(false, false, 0.0, 599_999), 0.0)
        assertEquals(3.0, f(false, false, 0.0, 600_000), 0.0)
        assertEquals(0.75, f(false, false, 0.15, 700_000), 0.0)
    }

    // ---------------------------------------------------------------- ACTIVE tier (PRIMARY)
    @Test
    fun activeCalmScreenOnCarrying() {
        assertEquals(6_000, iv(n0, ctx(1.0, true, setOf("n0"))))
        assertEquals(9_000, iv(n0, ctx(1.5, true, setOf("n0"))))
        assertEquals(9_000, iv(n0, ctx(2.0, true, setOf("n0"))))   // stable slow-down capped at 1.5 while carrying
        assertEquals(9_000, iv(n0, ctx(3.0, true, setOf("n0"))))
    }

    @Test
    fun activeCalmScreenOnIdle() {
        assertEquals(12_000, iv(n0, ctx(1.0, true)))                // x idleActiveMultiplier 2.0
        assertEquals(18_000, iv(n0, ctx(1.5, true)))
        assertEquals(24_000, iv(n0, ctx(3.0, true)))                // factor capped at 2.0 when idle, screen on
    }

    @Test
    fun activeCalmScreenOff() {
        assertEquals(15_000, iv(n0, ctx(1.0, false, setOf("n0"))))  // x screenOffActiveMultiplier 2.5
        assertEquals(48_000, iv(n0, ctx(1.0, false)))               // x screenOffIdleActiveMultiplier 8.0
        assertEquals(45_000, iv(n0, ctx(3.0, false, setOf("n0"))))
        assertEquals(90_000, iv(n0, ctx(3.0, false)))               // 144 s clamped to maxActiveMs
    }

    @Test
    fun activePowerSaveDoublesWhenCalm() {
        assertEquals(12_000, iv(n0, ctx(1.0, true, setOf("n0"), powerSave = true)))
        assertEquals(90_000, iv(n0, ctx(1.0, false, powerSave = true)))  // 96 s clamped
    }

    @Test
    fun activeGlobalDegradedSkipsStableCap() {
        assertEquals(15_000, iv(n0, ctx(2.5, true, setOf("n0"), degraded = true)))
        assertEquals(30_000, iv(n0, ctx(2.5, true, degraded = true)))
        assertEquals(37_500, iv(n0, ctx(2.5, false, setOf("n0"), degraded = true)))
        assertEquals(90_000, iv(n0, ctx(2.5, false, degraded = true)))
    }

    /** Step 2a: with the screen on, or while the node carries traffic, "unstable" keeps the tight 4.5 s leash. */
    @Test
    fun activeUnstableScreenOnOrCarryingStaysTight() {
        for (ps in listOf(true, false)) {
            assertEquals(4_500, iv(n0, ctx(0.75, true, setOf("n0"), powerSave = ps)))
            assertEquals(4_500, iv(n0, ctx(0.75, true, emptySet(), powerSave = ps)))
            assertEquals(4_500, iv(n0, ctx(0.75, false, setOf("n0"), powerSave = ps)))   // screen off but carrying real traffic
        }
    }

    /** Step 2a: screen off + idle + unstable: never below base (factor floored at 1.0), x screenOffIdleUnstableActiveMultiplier (4.0). */
    @Test
    fun activeUnstableScreenOffIdleIsStretchedFromBase() {
        assertEquals(4.0, cfg.screenOffIdleUnstableActiveMultiplier, 0.0)
        for (ps in listOf(true, false)) assertEquals("ps=$ps", 24_000, iv(n0, ctx(0.75, false, emptySet(), powerSave = ps)))
        assertTrue("never shorter than the 6 s base", iv(n0, ctx(0.75, false)) >= cfg.activeIntervalMs)
        // the 0.5 change-grace factor is NOT "unstable": re-validation after a network change stays aggressive
        assertEquals(3_000, iv(n0, ctx(0.5, false)))
    }

    /** Step 2a: the stretch is clamped by the tier max like everything else. */
    @Test
    fun activeUnstableStretchRespectsTierClamps() {
        val big = ProbeScheduler(HealthCheckConfig(jitterFraction = 0.0, screenOffIdleUnstableActiveMultiplier = 20.0), Random(1))
        assertEquals(90_000, big.intervalFor(n0, pool, ctx(0.75, false)))   // 120 s clamped to maxActiveMs
    }

    @Test
    fun activeChangeGraceClampsToMin() {
        assertEquals(3_000, iv(n0, ctx(0.5, true, setOf("n0"))))
        assertEquals(3_000, iv(n0, ctx(0.5, false)))
    }

    // ---------------------------------------------------------------- STANDBY / WARM / COLD
    @Test
    fun hotStandbyTier() {
        assertEquals(20_000, iv(n1, ctx(1.0)))
        assertEquals(60_000, iv(n1, ctx(3.0)))
        assertEquals(60_000, iv(n1, ctx(1.0, screenOn = false)))      // x screenOffMultiplier 3.0
        assertEquals(180_000, iv(n1, ctx(3.0, screenOn = false)))
        assertEquals(40_000, iv(n1, ctx(1.0, powerSave = true)))
        assertEquals(120_000, iv(n1, ctx(1.0, screenOn = false, powerSave = true)))
        assertEquals(50_000, iv(n1, ctx(2.5, degraded = true)))
    }

    @Test
    fun hotStandbyUnstableIgnoresScreenOffAndPowerSave() {
        assertEquals(15_000, iv(n1, ctx(0.75)))
        assertEquals(15_000, iv(n1, ctx(0.75, screenOn = false)))
        assertEquals(15_000, iv(n1, ctx(0.75, powerSave = true)))
        assertEquals(10_000, iv(n1, ctx(0.5)))
    }

    @Test
    fun warmTier() {
        assertEquals(60_000, iv(n2, ctx(1.0)))
        assertEquals(180_000, iv(n2, ctx(1.0, screenOn = false)))
        assertEquals(300_000, iv(n2, ctx(3.0, screenOn = false)))   // 540 s clamped to maxWarmMs
        assertEquals(45_000, iv(n2, ctx(0.75)))
        assertEquals(30_000, iv(n2, ctx(0.5)))
    }

    @Test
    fun coldTier() {
        assertEquals(120_000, iv(n4, ctx(1.0)))
        assertEquals(360_000, iv(n4, ctx(1.0, screenOn = false)))
        assertEquals(360_000, iv(n4, ctx(3.0)))
        assertEquals(900_000, iv(n4, ctx(3.0, screenOn = false)))   // clamped to maxColdMs
        assertEquals(90_000, iv(n4, ctx(0.75)))
        assertEquals(60_000, iv(n4, ctx(0.5)))
    }

    @Test
    fun coldNodeCarryingTrafficOrDegradedUsesStandbyTier() {
        assertEquals(20_000, iv(n4, ctx(1.0, carrying = setOf("n4"))))
        assertEquals(20_000, iv(deg, ctx(1.0)))
    }

    @Test
    fun recoveringNodeUsesStandbyTier() {
        assertEquals(20_000, iv(rec, ctx(1.0)))
    }

    // ---------------------------------------------------------------- CHECKING / COOLDOWN / UNHEALTHY
    @Test
    fun unprovenNodeCheckingTier() {
        assertEquals(3_000, iv(unk, ctx(1.0)))
        assertEquals(3_000, iv(unk, ctx(3.0)))                        // not slowed down just because the net was quiet
        assertEquals(9_000, iv(unk, ctx(3.0, screenOn = false)))      // but screen off still x3
        assertEquals(3_000, iv(unk, ctx(0.75)))                       // 2.25 s clamped up to minActiveMs
        assertEquals(7_500, iv(unk, ctx(2.5, degraded = true)))
        assertEquals(22_500, iv(unk, ctx(2.5, screenOn = false, degraded = true)))
        assertEquals(6_000, iv(unk, ctx(1.0, powerSave = true)))
    }

    /** Step 2c(ii): COOLDOWN is due as soon as its wait is over while the screen is on / the node carries traffic ... */
    @Test
    fun cooldownIntervalIsZeroWithScreenOnOrCarrying() {
        for (ps in listOf(true, false)) for (f in listOf(0.5, 0.75, 1.0, 3.0)) {
            assertEquals(0, iv(cool, ctx(f, true, powerSave = ps)))
            assertEquals(0, iv(cool, ctx(f, false, setOf("cool"), powerSave = ps)))
        }
    }

    /** ... and deferred by the cold-tier screen-off stretch (120 s x 3.0) when the screen is off and the node idle. */
    @Test
    fun cooldownIsDeferredByTheColdScreenOffStretch() {
        for (ps in listOf(true, false)) for (f in listOf(0.5, 0.75, 1.0, 3.0)) {
            assertEquals("f=$f ps=$ps", 360_000, iv(cool, ctx(f, false, powerSave = ps)))
        }
        val j = ProbeScheduler(HealthCheckConfig(), Random(42)).intervalFor(cool, pool, ctx(1.0, false))
        assertTrue("$j within 360 s +/- 10%", j in 324_000L..396_000L)
    }

    @Test
    fun unhealthyNodeFallsIntoColdTierBut_pollDueSkipsOpenCircuits() {
        assertEquals(120_000, iv(unh, ctx(1.0)))
        val due = sched.pollDue(1_000_000, listOf(unh), pool, ctx(1.0), slots = 2)
        assertTrue("open circuit must never be probed", due.isEmpty())
    }

    // ---------------------------------------------------------------- jitter
    @Test
    fun jitterIsFixedPerNodeAndBoundedToTenPercent() {
        val s = ProbeScheduler(HealthCheckConfig(), Random(42))
        val c = ctx(1.0, true, setOf("n0"))
        val first = s.intervalFor(n0, pool, c)
        assertEquals(first, s.intervalFor(n0, pool, c))
        assertEquals(first, s.intervalFor(n0, pool, c))
        assertTrue("$first within 6000 +/- 10%", first in 5_400L..6_600L)
        val seen = all.filter { it.state != NodeState.COOLDOWN }.map { s.intervalFor(it, pool, ctx(1.0)) }
        assertTrue(seen.size > 1)
    }
}
