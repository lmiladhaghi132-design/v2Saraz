package com.v2ray.ang.core.autoengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [AutoEngineSessionMonitor.evaluate] — the pure hysteresis
 * decision logic that decides whether a live Auto-mode session should be
 * re-pinned. Only tests the pure function; [AutoEngineSessionMonitor.launchIn]
 * itself needs Android/MMKV/coroutines and is covered separately (see the
 * end-to-end scenarios run manually during development, documented in the
 * architecture doc).
 */
class AutoEngineSessionMonitorTest {

    private val now = 10_000_000L

    private fun score(guid: String, finalScore: Double) = HealthScoring.Score(
        guid = guid,
        normalizedLatency = 0.0,
        successRate = 0.0,
        stability = 0.0,
        confidence = 1.0,
        healthScore = finalScore,
        finalScore = finalScore
    )

    private fun selection(members: List<String>, ranked: List<HealthScoring.Score>) = AutoEngine.Selection(
        members = members,
        fallbackGuid = null,
        ranked = ranked,
        testedGuids = emptyList(),
        excludedGuids = emptyList()
    )

    private val defaultConfig = AutoEngineSessionMonitor.MonitorConfig(
        cooldownMillis = 180_000L,
        improvementThreshold = 0.15
    )

    @Test
    fun `unchanged top pick does not trigger a reload`() {
        val sel = selection(listOf("A", "B"), listOf(score("A", 0.9), score("B", 0.5)))
        val decision = AutoEngineSessionMonitor.evaluate(
            pinnedMemberGuids = listOf("A", "B"),
            selection = sel,
            lastReloadTime = 0L,
            now = now,
            config = defaultConfig
        )
        assertFalse(decision.shouldReload)
    }

    @Test
    fun `marginal improvement below threshold does not trigger a reload`() {
        // ~5.6% better: below the 15% threshold.
        val sel = selection(listOf("B", "A"), listOf(score("A", 0.90), score("B", 0.95)))
        val decision = AutoEngineSessionMonitor.evaluate(
            pinnedMemberGuids = listOf("A"),
            selection = sel,
            lastReloadTime = 0L,
            now = now,
            config = defaultConfig
        )
        assertFalse(decision.shouldReload)
    }

    @Test
    fun `meaningful improvement past cooldown triggers a reload`() {
        // 50% better: comfortably past the 15% threshold.
        val sel = selection(listOf("B", "A"), listOf(score("A", 0.60), score("B", 0.90)))
        val decision = AutoEngineSessionMonitor.evaluate(
            pinnedMemberGuids = listOf("A"),
            selection = sel,
            lastReloadTime = now - 200_000L, // past the 180s cooldown
            now = now,
            config = defaultConfig
        )
        assertTrue(decision.shouldReload)
        assertEquals("B", decision.newTopGuid)
    }

    @Test
    fun `same meaningful improvement within cooldown does not trigger a reload`() {
        val sel = selection(listOf("B", "A"), listOf(score("A", 0.60), score("B", 0.90)))
        val decision = AutoEngineSessionMonitor.evaluate(
            pinnedMemberGuids = listOf("A"),
            selection = sel,
            lastReloadTime = now - 60_000L, // inside the 180s cooldown
            now = now,
            config = defaultConfig
        )
        assertFalse(decision.shouldReload)
    }

    @Test
    fun `pinned server that dropped out of ranking triggers a reload regardless of cooldown math`() {
        // "A" is gone entirely from this round's ranking (e.g. hard-excluded).
        val sel = selection(listOf("B", "C"), listOf(score("B", 0.40), score("C", 0.35)))
        val decision = AutoEngineSessionMonitor.evaluate(
            pinnedMemberGuids = listOf("A"),
            selection = sel,
            lastReloadTime = now - 200_000L,
            now = now,
            config = defaultConfig
        )
        assertTrue(decision.shouldReload)
        assertEquals("B", decision.newTopGuid)
    }

    @Test
    fun `nothing pinned yet adopts the fresh selection immediately, ignoring cooldown`() {
        val sel = selection(listOf("A"), listOf(score("A", 0.5)))
        val decision = AutoEngineSessionMonitor.evaluate(
            pinnedMemberGuids = emptyList(),
            selection = sel,
            lastReloadTime = 0L,
            now = now,
            config = defaultConfig
        )
        assertTrue(decision.shouldReload)
        assertEquals("A", decision.newTopGuid)
    }

    @Test
    fun `empty selection never triggers a reload`() {
        val sel = selection(emptyList(), emptyList())
        val decision = AutoEngineSessionMonitor.evaluate(
            pinnedMemberGuids = listOf("A"),
            selection = sel,
            lastReloadTime = 0L,
            now = now,
            config = defaultConfig
        )
        assertFalse(decision.shouldReload)
    }

    @Test
    fun `first ever reload is not blocked by cooldown even though lastReloadTime is zero`() {
        // lastReloadTime = 0L is the "never reloaded before" sentinel, not a
        // real timestamp millions of seconds in the past — must not be
        // treated as "definitely past cooldown" via naive subtraction only;
        // evaluate() special-cases lastReloadTime > 0L for this reason.
        val sel = selection(listOf("B", "A"), listOf(score("A", 0.60), score("B", 0.90)))
        val decision = AutoEngineSessionMonitor.evaluate(
            pinnedMemberGuids = listOf("A"),
            selection = sel,
            lastReloadTime = 0L,
            now = now,
            config = defaultConfig
        )
        assertTrue(decision.shouldReload)
    }
}
