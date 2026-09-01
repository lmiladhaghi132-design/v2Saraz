package com.v2ray.ang.core.autoengine

import com.v2ray.ang.dto.entities.ServerHealthRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [HealthRecordUpdater]: the pure EMA/counter update logic
 * that turns raw test/connection results into a [ServerHealthRecord].
 */
class HealthRecordUpdaterTest {

    private val now = 1_000_000L

    @Test
    fun `first success sets latency directly with no history to blend`() {
        val record = HealthRecordUpdater.recordSuccess(ServerHealthRecord(guid = "x"), 100, now)

        assertEquals(100.0, record.latencyMs, 0.0001)
        assertEquals(0.0, record.latencyJitterMs, 0.0001)
        assertEquals(1, record.successCount)
        assertEquals(0, record.consecutiveFailures)
        assertEquals(now, record.lastTestTime)
        assertEquals(1, record.sampleCount)
    }

    @Test
    fun `subsequent success blends latency via EMA rather than overwriting`() {
        var record = ServerHealthRecord(guid = "x")
        record = HealthRecordUpdater.recordSuccess(record, 100, now)
        record = HealthRecordUpdater.recordSuccess(record, 200, now + 1_000)

        // EMA alpha is 0.35, so the new sample should pull the average up but
        // not replace it outright: strictly between the old and new samples.
        assertTrue(record.latencyMs > 100.0)
        assertTrue(record.latencyMs < 200.0)
        assertEquals(2, record.sampleCount)
        assertEquals(2, record.successCount)
    }

    @Test
    fun `jitter reflects the gap between consecutive samples`() {
        var record = ServerHealthRecord(guid = "x")
        record = HealthRecordUpdater.recordSuccess(record, 50, now)
        assertEquals(0.0, record.latencyJitterMs, 0.0001) // no prior sample to diff against

        record = HealthRecordUpdater.recordSuccess(record, 150, now + 1_000)
        assertTrue("a 100ms jump should register as nonzero jitter", record.latencyJitterMs > 0.0)
    }

    @Test
    fun `success resets consecutive failure streak`() {
        var record = ServerHealthRecord(guid = "x")
        record = HealthRecordUpdater.recordFailure(record, now)
        record = HealthRecordUpdater.recordFailure(record, now + 1_000)
        assertEquals(2, record.consecutiveFailures)

        record = HealthRecordUpdater.recordSuccess(record, 50, now + 2_000)
        assertEquals(0, record.consecutiveFailures)
        // Failures already recorded stay on the books; only the streak resets.
        assertEquals(2, record.failureCount)
    }

    @Test
    fun `timeout and generic failure increment separate counters`() {
        var record = ServerHealthRecord(guid = "x")
        record = HealthRecordUpdater.recordFailure(record, now, timeout = true)
        record = HealthRecordUpdater.recordFailure(record, now + 1_000, timeout = false)

        assertEquals(1, record.timeoutCount)
        assertEquals(1, record.failureCount)
        assertEquals(2, record.consecutiveFailures)
        assertEquals(2, record.sampleCount)
    }

    @Test
    fun `handshake error increments its own counter alongside failure bookkeeping`() {
        var record = ServerHealthRecord(guid = "x")
        record = HealthRecordUpdater.recordFailure(record, now, handshakeError = true)

        assertEquals(1, record.handshakeErrorCount)
        assertEquals(1, record.failureCount)
        assertEquals(now, record.lastFailureTime)
    }

    @Test
    fun `live connection success updates lastConnectedTime, idle probe does not`() {
        var record = ServerHealthRecord(guid = "x")
        record = HealthRecordUpdater.recordSuccess(record, 50, now, isLiveConnection = false)
        assertEquals(0L, record.lastConnectedTime)

        record = HealthRecordUpdater.recordSuccess(record, 50, now + 1_000, isLiveConnection = true)
        assertEquals(now + 1_000, record.lastConnectedTime)
    }

    @Test
    fun `throughput sample sets value directly on first call then blends`() {
        var record = ServerHealthRecord(guid = "x")
        assertNull(record.downloadKbps)

        record = HealthRecordUpdater.recordThroughput(record, downloadKbps = 500.0, uploadKbps = 100.0, now = now)
        assertEquals(500.0, record.downloadKbps!!, 0.0001)
        assertEquals(100.0, record.uploadKbps!!, 0.0001)

        record = HealthRecordUpdater.recordThroughput(record, downloadKbps = 100.0, uploadKbps = 20.0, now = now + 1_000)
        // Blended, not overwritten: strictly between old and new.
        assertTrue(record.downloadKbps!! < 500.0)
        assertTrue(record.downloadKbps!! > 100.0)
    }

    @Test
    fun `throughput anomaly count rises only when pings look healthy and rate is near zero`() {
        val record = ServerHealthRecord(guid = "x")

        val stillHealthyPing = HealthRecordUpdater.recordThroughputAnomalySample(
            record, downloadKbps = 500.0, recentPingSuccess = true
        )
        assertEquals(0, stillHealthyPing.throughputAnomalyCount)

        val anomalous = HealthRecordUpdater.recordThroughputAnomalySample(
            record, downloadKbps = 0.1, recentPingSuccess = true
        )
        assertEquals(1, anomalous.throughputAnomalyCount)

        // Low throughput while pings are ALSO failing isn't an "anomaly" in
        // this narrow sense — that's just a server that's down, already
        // covered by consecutiveFailures/successRate elsewhere.
        val downServer = HealthRecordUpdater.recordThroughputAnomalySample(
            record, downloadKbps = 0.1, recentPingSuccess = false
        )
        assertEquals(0, downServer.throughputAnomalyCount)
    }

    @Test
    fun `throughput anomaly count decays on a good sample and saturates at the max`() {
        var record = ServerHealthRecord(guid = "x", throughputAnomalyCount = 2)

        val decayed = HealthRecordUpdater.recordThroughputAnomalySample(
            record, downloadKbps = 500.0, recentPingSuccess = true
        )
        assertEquals(1, decayed.throughputAnomalyCount)

        record = ServerHealthRecord(guid = "x", throughputAnomalyCount = 0)
        repeat(10) {
            record = HealthRecordUpdater.recordThroughputAnomalySample(
                record, downloadKbps = 0.1, recentPingSuccess = true, maxAnomalyCount = 5
            )
        }
        assertEquals(5, record.throughputAnomalyCount)

        val decayedFromZero = HealthRecordUpdater.recordThroughputAnomalySample(
            ServerHealthRecord(guid = "x", throughputAnomalyCount = 0), downloadKbps = 500.0, recentPingSuccess = true
        )
        assertEquals(0, decayedFromZero.throughputAnomalyCount) // never goes negative
    }
}
