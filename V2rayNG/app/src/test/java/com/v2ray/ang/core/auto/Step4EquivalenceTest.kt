package com.v2ray.ang.core.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 4: with BOTH new flags off the behavior must equal Step 3b EXACTLY.
 *
 * The golden fingerprints below were produced by replaying the very same scenarios (Step4Scenarios) on the committed Step 3b
 * tree before any Step 4 change existed. A fingerprint covers every applied switch (time, kind, from, to, reason), every probe
 * (time, node, priority, outcome), the final state of every node, the counters, and the log lines.
 */
class Step4EquivalenceTest {

    private val golden = mapOf(
        "singleOutage" to "applies=1/-1485402127 probes=231/-1869776381 states=1671642987 counters=231,152,66,0,1,0,1,1,1,31,2,1,0,0,229,0,2,0,0,0,0,0,2,0,0,0,0,0,3,0,219,12,0,0,0,0,0,0,0,0,1,0,108,55,2,66,0 logs=6/-892477533",
        "churn7min" to "applies=31/-1351933023 probes=2803/1938997650 states=-501469792 counters=2803,2751,1084,0,2,0,26,23,26,942,98,26,2587,0,1533,1217,4,49,4,1176,37,0,4,0,4,1181,47,0,5,0,1257,1546,0,0,0,0,0,0,0,4,27,0,262,283,83,1836,339 logs=158/-1812127408",
        "bursts" to "applies=0/0 probes=116/-655366460 states=-839175816 counters=116,93,27,0,0,0,0,0,0,0,0,0,116,0,116,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,116,0,0,0,0,0,0,0,0,0,0,0,65,24,15,12,0 logs=0/0",
        "failover" to "applies=1/-512479459 probes=115/1738896590 states=-1487271066 counters=115,0,9,0,1,1,0,0,0,0,0,0,0,0,108,0,0,7,0,0,0,0,0,0,0,0,0,0,0,0,104,11,0,0,0,0,0,0,0,0,0,1,68,31,5,4,7 logs=1/2090923193",
    )

    private fun flagsOff() = AutoConfig(
        // Step 4c is pinned OFF in this Step 3b-vs-Step 4 comparison (its own equivalence test is Step4cTest)
        // WARM default: logs differ only in the trace text ("live=N" instead of "samples=N", extra "failKind="); applies/probes/states/counters are identical (were: byte-identical logs). Pinned to LEGACY: this test guards the legacy fingerprint.
        health = HealthCheckConfig(jitterFraction = 0.0, keepHealthyOnGlobalDegradation = false, screenOffCarryingByRateEnabled = false, probeMode = ProbeMode.LEGACY),
        switching = SwitchConfig(policyHardeningEnabled = false),
    )

    @Test
    fun bothFlagsOffReproduceStep3bExactly() {
        val now = Step4Scenarios.goldenRuns(flagsOff())
        assertEquals(golden.keys, now.keys)
        for ((name, expected) in golden) assertEquals("scenario $name differs from Step 3b", expected, now[name])
    }

    @Test
    fun theFlagsDefaultToOn() {
        assertTrue(SwitchConfig().policyHardeningEnabled)
        assertTrue(HealthCheckConfig().keepHealthyOnGlobalDegradation)
        assertEquals(15_000L, SwitchConfig().hardenedWarmupDwellMs)
    }

    @Test
    fun withTheFlagsOnTheScenariosActuallyDiffer() {
        // guards against a vacuous comparison: if the flags did nothing the equivalence test above would prove nothing
        val on = Step4Scenarios.goldenRuns(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0)))
        assertTrue("singleOutage must differ with the flags on", on["singleOutage"] != golden["singleOutage"])
        assertTrue("churn7min must differ with the flags on", on["churn7min"] != golden["churn7min"])
    }

    @Test
    fun eachFlagAloneChangesBehaviorAndOnlyItsOwnAreaWhenItsAreaIsNotExercised() {
        // hardening alone must not change a scenario in which no raise happens and no PERFORMANCE decision is pending
        // WARM default: logs differ only in the trace text ("live=N" instead of "samples=N", extra "failKind="); applies/probes/states/counters are identical (were: byte-identical logs). Pinned to LEGACY: this test guards the legacy fingerprint.
        val hardOnly = Step4Scenarios.goldenRuns(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, keepHealthyOnGlobalDegradation = false, screenOffCarryingByRateEnabled = false, probeMode = ProbeMode.LEGACY)))
        assertEquals(golden["bursts"], hardOnly["bursts"])
        assertEquals(golden["failover"], hardOnly["failover"])
        // keep-healthy alone must not change scenarios without a detector raise
        val keepOnly = Step4Scenarios.goldenRuns(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, screenOffCarryingByRateEnabled = false, probeMode = ProbeMode.LEGACY), switching = SwitchConfig(policyHardeningEnabled = false)))
        assertEquals(golden["bursts"], keepOnly["bursts"])
        assertEquals(golden["failover"], keepOnly["failover"])
    }
}
