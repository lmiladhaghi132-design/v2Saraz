package com.v2ray.ang.dto.entities

/**
 * Lightweight, per-server health history used by the Auto Engine to rank
 * candidates before they are handed to the native xray balancer/observatory.
 *
 * This record is intentionally a plain, deterministic data bag: every field
 * is either a raw counter or an exponential-moving-average (EMA) of a raw
 * measurement. No field here is itself a "score" — scores are always derived
 * on read by [com.v2ray.ang.core.autoengine.HealthScoring], never stored,
 * so the weighting formula can change without invalidating persisted data.
 *
 * All timestamps are epoch millis ([System.currentTimeMillis]).
 */
data class ServerHealthRecord(
    /** GUID of the server this record belongs to. Redundant with the storage
     *  key but kept inline so a record is self-describing once deserialized. */
    var guid: String = "",

    /** Last time any test (idle real-ping/tcping) or live-connection signal
     *  updated this record. Used to compute staleness/expiry. */
    var lastTestTime: Long = 0L,

    /** Last time a live VPN session actually used this server (as opposed to
     *  an idle background probe). Live signals are trusted more than probes. */
    var lastConnectedTime: Long = 0L,

    /** EMA of measured latency in milliseconds. -1 means "never successfully
     *  measured". */
    var latencyMs: Double = -1.0,

    /** EMA of the absolute difference between consecutive latency samples,
     *  used as a cheap proxy for jitter/instability. */
    var latencyJitterMs: Double = 0.0,

    var successCount: Int = 0,
    var failureCount: Int = 0,
    var timeoutCount: Int = 0,

    /** Handshake-level errors (TLS/protocol handshake failures), tracked
     *  separately from generic connection failures because they usually
     *  indicate a dead/blocked server rather than transient network noise. */
    var handshakeErrorCount: Int = 0,

    /** Consecutive failures since the last success. Reset to 0 on any
     *  success. Used for short-lived exclusion, never permanent removal. */
    var consecutiveFailures: Int = 0,

    /** Epoch millis of the most recent failure, or 0 if none recorded yet. */
    var lastFailureTime: Long = 0L,

    /** Optional real-world throughput sample (kbps) taken from
     *  CoreServiceManager.queryAllOutboundTrafficStats() while this server
     *  was the one actually carrying traffic. Null when never measured this
     *  way (most candidates only ever get synthetic ping tests). */
    var downloadKbps: Double? = null,
    var uploadKbps: Double? = null,

    /** Count of recent samples where this server's health data looked fine
     *  (recent ping successes, no reason to suspect it was down) but real
     *  measured throughput while it was actively carrying traffic was
     *  effectively zero — the "ping works, no data flows" pattern typical of
     *  throttling or selective blocking that latency/handshake checks alone
     *  would never catch. A soft, decaying counter (not a hard flag): one bad
     *  window nudges this up, one good window nudges it back down, so a
     *  single idle-user false positive cannot permanently poison the score
     *  (see HealthRecordUpdater.recordThroughputAnomalySample). */
    var throughputAnomalyCount: Int = 0,

    /** Total number of samples that have ever contributed to this record.
     *  Drives [confidence] — a record with 1 sample should never outrank a
     *  record with 20 samples purely on a lucky/unlucky latency draw. */
    var sampleCount: Int = 0,
)
