package com.v2ray.ang.core.autoengine

import com.v2ray.ang.dto.entities.ServerHealthRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [HealthScoring]. Every scenario here mirrors a specific
 * design promise from the Auto Engine architecture doc (section 2.2/2.4):
 * lowest ping is not automatically the winner, a single lucky/unlucky
 * sample must not outrank a proven track record, and an untested server
 * never outranks one with any real evidence behind it.
 *
 * No mocking, no Android, no MMKV: [HealthScoring] is a pure function of a
 * [ServerHealthRecord], so every test here just builds records by hand.
 */
class HealthScoringTest {

    private val now = 1_000_000L

    @Test
    fun `stable higher-latency server outranks flaky lower-latency server`() {
        // Server A: best ping in the pool, but two recent failures.
        var a = ServerHealthRecord(guid = "A")
        a = HealthRecordUpdater.recordSuccess(a, 40, now - 50_000)
        a = HealthRecordUpdater.recordSuccess(a, 45, now - 40_000)
        a = HealthRecordUpdater.recordFailure(a, now - 30_000, timeout = true)
        a = HealthRecordUpdater.recordFailure(a, now - 20_000)
        a = HealthRecordUpdater.recordSuccess(a, 42, now - 10_000)
        a = HealthRecordUpdater.recordFailure(a, now - 5_000, timeout = true)

        // Server B: noticeably higher ping, but rock solid.
        var b = ServerHealthRecord(guid = "B")
        repeat(6) { i ->
            b = HealthRecordUpdater.recordSuccess(b, 90, now - (50_000 - i * 10_000))
        }

        val scoreA = HealthScoring.score(a, now)
        val scoreB = HealthScoring.score(b, now)

        assertTrue(
            "expected stable B (${scoreB.finalScore}) to outrank flaky low-ping A (${scoreA.finalScore})",
            scoreB.finalScore > scoreA.finalScore
        )
        // Sanity check on the premise itself: A really does have the better raw latency.
        assertTrue(scoreA.normalizedLatency > scoreB.normalizedLatency)
    }

    @Test
    fun `single lucky sample does not outrank a proven track record`() {
        var provenGood = ServerHealthRecord(guid = "proven")
        repeat(6) { i ->
            provenGood = HealthRecordUpdater.recordSuccess(provenGood, 90, now - (50_000 - i * 10_000))
        }

        var luckyOnce = ServerHealthRecord(guid = "lucky")
        luckyOnce = HealthRecordUpdater.recordSuccess(luckyOnce, 15, now - 1_000)

        val provenScore = HealthScoring.score(provenGood, now)
        val luckyScore = HealthScoring.score(luckyOnce, now)

        assertTrue(
            "a single lucky low-latency sample (${luckyScore.finalScore}) must not outrank " +
                "a proven track record (${provenScore.finalScore})",
            provenScore.finalScore > luckyScore.finalScore
        )
        // The lucky sample's raw health math looks better; only confidence should be holding it back.
        assertTrue(luckyScore.healthScore > provenScore.healthScore)
        assertTrue(luckyScore.confidence < provenScore.confidence)
    }

    @Test
    fun `never-tested server scores at the bottom without throwing`() {
        val untested = ServerHealthRecord(guid = "untested")
        val score = HealthScoring.score(untested, now)

        assertEquals(0.0, score.confidence, 0.0001)
        assertEquals(0.0, score.successRate, 0.0001)
        assertEquals(0.0, score.normalizedLatency, 0.0001)
        assertTrue(score.finalScore < 0.2)
    }

    @Test
    fun `rank sorts best-first`() {
        var good = ServerHealthRecord(guid = "good")
        repeat(5) { good = HealthRecordUpdater.recordSuccess(good, 50, now - 10_000) }

        var bad = ServerHealthRecord(guid = "bad")
        repeat(5) { bad = HealthRecordUpdater.recordFailure(bad, now - 10_000) }

        val ranked = HealthScoring.rank(listOf(bad, good), now)

        assertEquals(listOf("good", "bad"), ranked.map { it.guid })
    }

    @Test
    fun `handshake errors reduce stability even with otherwise clean history`() {
        var clean = ServerHealthRecord(guid = "clean")
        repeat(5) { clean = HealthRecordUpdater.recordSuccess(clean, 50, now - 10_000) }

        var withHandshakeError = ServerHealthRecord(guid = "handshake")
        repeat(5) { withHandshakeError = HealthRecordUpdater.recordSuccess(withHandshakeError, 50, now - 10_000) }
        withHandshakeError = HealthRecordUpdater.recordFailure(withHandshakeError, now - 1_000, handshakeError = true)

        val cleanScore = HealthScoring.score(clean, now)
        val handshakeScore = HealthScoring.score(withHandshakeError, now)

        assertTrue(cleanScore.stability > handshakeScore.stability)
    }

    @Test
    fun `throughput anomaly count lowers stability proportionally to its ceiling`() {
        val base = ServerHealthRecord(guid = "x").let {
            var r = it
            repeat(5) { r = HealthRecordUpdater.recordSuccess(r, 50, now - 10_000) }
            r
        }

        val mildAnomaly = base.copy(throughputAnomalyCount = 1)
        val maxAnomaly = base.copy(throughputAnomalyCount = 10) // above the default ceiling of 3

        val baseScore = HealthScoring.score(base, now)
        val mildScore = HealthScoring.score(mildAnomaly, now)
        val maxScore = HealthScoring.score(maxAnomaly, now)

        assertTrue(baseScore.stability > mildScore.stability)
        assertTrue(mildScore.stability > maxScore.stability)

        // Anomaly counts beyond the ceiling must not keep penalizing further —
        // the penalty term is meant to saturate, not grow unbounded.
        val wayAboveCeiling = base.copy(throughputAnomalyCount = 1000)
        val wayAboveScore = HealthScoring.score(wayAboveCeiling, now)
        assertEquals(maxScore.stability, wayAboveScore.stability, 0.0001)
    }

    @Test
    fun `confidence grows with sample count up to the ceiling`() {
        var record = ServerHealthRecord(guid = "x")
        val confidences = mutableListOf<Double>()
        repeat(9) {
            record = HealthRecordUpdater.recordSuccess(record, 50, now - 10_000)
            confidences.add(HealthScoring.score(record, now).confidence)
        }
        // Final sample timestamped exactly at the scoring instant, so this
        // last confidence reading isn't dinged by recency decay — isolating
        // "did sample count reach the ceiling" from "is the data fresh",
        // which are deliberately two separate factors in confidence().
        record = HealthRecordUpdater.recordSuccess(record, 50, now)
        confidences.add(HealthScoring.score(record, now).confidence)

        // Monotonically non-decreasing as samples accumulate toward the ceiling.
        for (i in 1 until confidences.size) {
            assertTrue(
                "confidence should not decrease as more samples accumulate: $confidences",
                confidences[i] >= confidences[i - 1] - 0.0001
            )
        }
        assertEquals(1.0, confidences.last(), 0.0001)
    }

    @Test
    fun `stale record has reduced confidence but is not zeroed out`() {
        var record = ServerHealthRecord(guid = "x")
        repeat(5) { record = HealthRecordUpdater.recordSuccess(record, 50, now - 10_000) }

        val freshScore = HealthScoring.score(record, now)
        val farFuture = now + HealthScoring.Params().staleAfterMillis * 10
        val staleScore = HealthScoring.score(record, farFuture)

        assertTrue(staleScore.confidence < freshScore.confidence)
        assertTrue(
            "a very stale record should still retain the minStaleConfidenceFactor floor, not hit zero",
            staleScore.confidence > 0.0
        )
    }
}
