package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** WARM mode: the card shows latency/jitter only from a warm sample, and the active node gets one immediate follow-up probe after its first cold one. */
class WarmLatencyDisplayTest {

    private fun run(warm: Boolean, ms: Long = 30_000L): AutoSim {
        val sim = AutoSim(AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0, probeMode = ProbeMode.WARM)), warm = warm)
        val ids = listOf("n0", "n1", "n2")
        ids.forEachIndexed { i, g -> sim.model(g, Models.ok(60L + i * 40L)) }
        sim.start(ids, "n0")
        sim.runFor(ms)
        return sim
    }

    @Test
    fun latencyIsNullAfterColdSamplesAndSetAfterTheFirstWarmSample() {
        val cold = run(warm = false).core.status(30_000L)
        assertNull("cold-only samples must not be shown", cold.latencyMs)
        assertNull(cold.jitterMs)
        val warm = run(warm = true).core.status(30_000L)
        assertNotNull("a warm sample is shown", warm.latencyMs)
        assertNotNull(warm.jitterMs)
    }

    @Test
    fun theFollowUpProbeOfTheActiveNodeIsRequestedExactlyOnce() {
        val sim = run(warm = false, ms = 10 * 60_000L)
        val c = sim.core.counters.total
        assertEquals(1L, c.priorityRequestsByCause[PriorityCause.WAKE_ON_USE.ordinal])
        val firstDone = sim.probes.filter { it.guid == "n0" && it.ok }.minOf { it.doneAt }
        assertTrue("priority probe of n0 right after its first cold sample", sim.probes.any { it.priority && it.guid == "n0" && it.issuedAt in firstDone..(firstDone + 1_000L) })
        assertEquals("no follow-up once a warm sample exists", 0L, run(warm = true).core.counters.total.priorityRequestsByCause[PriorityCause.WAKE_ON_USE.ordinal])
    }
}
