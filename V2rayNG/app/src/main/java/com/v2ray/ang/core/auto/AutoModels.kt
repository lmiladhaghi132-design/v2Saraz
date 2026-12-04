package com.v2ray.ang.core.auto

/**
 * Shared vocabulary for the Auto decision layer. The package is pure Kotlin so the policy,
 * health and state logic can be exercised without Android/Xray.
 */

enum class NodeState {
    UNKNOWN, CHECKING, HEALTHY, DEGRADED, UNHEALTHY, COOLDOWN, RECOVERING
}

enum class NodeRole { PRIMARY, HOT_STANDBY, WARM_STANDBY, COLD, EXCLUDED }

enum class FailureKind(val weight: Double) {
    TIMEOUT(5.0),
    REFUSED(8.0),
    RESET(6.0),
    HANDSHAKE(5.0),
    LOSS_SPIKE(4.0),
    /** The local/core lifecycle aborted the measurement; never blame the node. */
    ABORTED(0.0),
    /** Test harness / local proxy / malformed-response failure; never blame the node. */
    LOCAL_ERROR(0.0),
}

/** LEGACY = every probe is a cold, one-shot chain (old behavior). WARM = per-node keep-alive pool, see NodeProber. */
enum class ProbeMode { LEGACY, WARM }

/** A single failure of this kind is strong evidence that the node itself is broken (not just slow). */
val FailureKind.isDefinitive: Boolean
    get() = this == FailureKind.REFUSED || this == FailureKind.RESET || this == FailureKind.HANDSHAKE

data class ProbeResult(
    val guid: String,
    val atMs: Long,
    val rttMs: Long?,
    val failure: FailureKind? = null,
    val generation: Long = 0L,
    /** Cold (fresh connection chain) round trip, when this probe was a cold one in WARM mode. */
    val coldMs: Long? = null,
    /** True when the probe reused an already-open connection (warm RTT). */
    val warm: Boolean = false,
) {
    val ok: Boolean get() = rttMs != null && failure == null
}

sealed class PassiveEvent {
    abstract val guid: String
    data class ConnectionSuccess(override val guid: String, val handshakeMs: Long? = null) : PassiveEvent()
    data class ConnectionFailure(override val guid: String, val kind: FailureKind) : PassiveEvent()
}

enum class StrategyType {
    BALANCED, GAMING, STREAMING, DOWNLOAD;
    companion object {
        fun from(value: String?): StrategyType =
            entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: BALANCED
    }
}

enum class AutoPhase {
    IDLE, DISCOVERING, PROBING, SELECTING, CONNECTED, MONITORING,
    DEGRADED, FAILOVER, RECONNECTING, NETWORK_CHANGED, REVALIDATE,
}

enum class SwitchKind { INITIAL, PERFORMANCE, FAILOVER }
enum class HealthGrade { EXCELLENT, GOOD, FAIR, POOR, DOWN, UNKNOWN }

sealed class AutoAction {
    data class Probe(
        val guid: String,
        val priority: Boolean = false,
        val timeoutMs: Long = 6_000,
        val generation: Long = 0L,
    ) : AutoAction()

    data class ApplyBest(
        val guid: String,
        val from: String?,
        val kind: SwitchKind,
        val reason: String,
    ) : AutoAction()
}

data class SwitchEvent(
    val atMs: Long,
    val kind: SwitchKind,
    val from: String?,
    val to: String,
    val reason: String,
)

data class TrafficDelta(val upBytes: Long, val downBytes: Long)

data class AutoStatus(
    val phase: AutoPhase,
    val currentGuid: String?,
    val currentState: NodeState?,
    val latencyMs: Long?,
    val jitterMs: Long?,
    val lossPercent: Double?,
    val health: HealthGrade,
    val standbyGuid: String?,
    val failovers: Int,
    val lastSwitchAtMs: Long,
    val lastSwitch: SwitchEvent?,
    val globalDegraded: Boolean,
    val poolSize: Int,
    val healthyCount: Int,
    val strategy: StrategyType,
    val stableExit: Boolean,
    val events: List<SwitchEvent>,
)

/** Persisted timestamps are WALL CLOCK milliseconds. Runtime timers use elapsedRealtime. */
data class NodeSnapshot(
    var guid: String = "",
    var ewmaRttMs: Double = -1.0,
    var jitterMs: Double = 0.0,
    var lossRatio: Double = 0.0,
    var lastSeenMs: Long = 0L,
    var lastFailureMs: Long = 0L,
    var sampleCount: Int = 0,
    var throughputKbps: Double? = null,
    var throughputLastMs: Long = 0L,
    /** Cold-chain RTT EWMA (-1 = none). */
    var ewmaColdMs: Double = -1.0,
    /** Records written before this field existed read as 1 (the default) and are ignored by NodeMetrics.seed(). */
    var schemaVersion: Int = 1,
)

/**
 * Probe load policy ("budgeted, traffic-aware, screen-aware").
 *
 *  - The active node is mostly judged by the REAL traffic it carries (passive stall detection);
 *    active probes are only a slow safety net while traffic flows or while idle.
 *  - Hot standby is kept fresh at a modest rate, warm standby slowly.
 *  - Everything else (cold pool, discovery) draws from a small global token bucket, so the number
 *    of probes per minute does not grow with the number of servers.
 *  - Screen off / battery saver stretch everything; screen on revalidates the active node at once.
 */
data class HealthCheckConfig(
    val activeIntervalMs: Long = 6_000,
    val standbyIntervalMs: Long = 20_000,
    val warmIntervalMs: Long = 60_000,
    val coldIntervalMs: Long = 120_000,
    val checkingIntervalMs: Long = 3_000,
    val probeTimeoutMs: Long = 4_500,
    val priorityProbeTimeoutMs: Long = 3_000,
    val minProbeTimeoutMs: Long = 1_200,
    val timeoutRttMultiple: Double = 4.0,
    val maxConcurrentProbes: Int = 2,
    val minActiveMs: Long = 3_000,
    val maxActiveMs: Long = 90_000,
    val minStandbyMs: Long = 8_000,
    val maxStandbyMs: Long = 180_000,
    val minWarmMs: Long = 30_000,
    val maxWarmMs: Long = 300_000,
    val minColdMs: Long = 60_000,
    val maxColdMs: Long = 900_000,
    /**
     * Active node, screen on, real traffic flowing. New connections to a dead node produce no
     * bytes, so traffic alone cannot prove health: keep the safety-net probe fairly tight here.
     */
    val carryingActiveMultiplier: Double = 1.0,
    /** Active node, screen on, no traffic: nobody is hurt by slower detection (wake-on-use probe covers it). */
    val idleActiveMultiplier: Double = 2.0,
    /** Active node, screen off, traffic flowing (background apps). */
    val screenOffActiveMultiplier: Double = 2.5,
    /** Active node, screen off and idle: nothing needs verifying until the screen comes on. */
    val screenOffIdleActiveMultiplier: Double = 8.0,
    /**
     * Step 2a: multiplier for the ACTIVE node when the screen is off, the node carries no traffic and the
     * adaptive factor is "unstable" (0.75, i.e. not calm). The factor is floored at 1.0 there, so the interval is
     * base(6 s) x 1.0 x 4.0 = 24 s instead of 4.5 s. Screen on / carrying traffic keeps the old, tight interval.
     */
    val screenOffIdleUnstableActiveMultiplier: Double = 4.0,
    /** Upper bound of the "network has been stable" slow-down for the active node while the screen is on. */
    val activeStableCap: Double = 1.5,
    val screenOffMultiplier: Double = 3.0,
    val powerSaveMultiplier: Double = 2.0,
    /** Global budget for non-priority probes of warm/cold/unproven nodes (probes per minute). */
    val coldBudgetPerMin: Double = 3.0,
    val coldBudgetScreenOffPerMin: Double = 0.5,
    /** Token bucket capacity; also the size of the start-up discovery burst. */
    val coldBurst: Int = 10,
    val jitterFraction: Double = 0.10,
    /**
     * ESTIMATE of the traffic one probe puts through the node's outbound (default probe URL is https:
     * CONNECT + TLS handshake with the test host + the 204; a fresh connection every time). Used only to
     * turn probe counts into a clearly-labelled byte estimate in the debug counters. Never measured.
     */
    val estimatedProbeBytes: Long = 6_000L,
    /**
     * Step 3: probe traffic goes through the node's own outbound, so the outbound byte counters include it. The
     * native API only exposes per-outbound totals (no per-user / per-inbound counters), so a stats tick of a node that
     * had a probe in flight or finished during the tick is treated as "probe only" - NOT user activity - when
     * its total bytes are at most  probes x [estimatedProbeBytes] x [probeTrafficMarginFactor] + [probeTrafficExtraBytes].
     * Ticks without a probe nearby are never filtered. Set [probeTrafficFilterEnabled] = false to restore the old behavior.
     */
    val probeTrafficFilterEnabled: Boolean = true,
    /** Probe size varies (cert chain, TLS version): bytes up to this multiple of the estimate still count as "just the probe". */
    val probeTrafficMarginFactor: Double = 2.0,
    /** Real traffic must exceed the probe-only ceiling by at least this much to count as activity in a probe tick. */
    val probeTrafficExtraBytes: Long = 2_048L,
    /** A probe "overlaps" a stats tick if it ran within this slack of the tick window (query/queue delay, split transfers). */
    val probeTrafficOverlapSlackMs: Long = 1_000L,
    /**
     * Step 3b: wake-on-use (real traffic after idle) asks for a priority probe of the active node only if its last sample is
     * older than this. Screen ON keeps the fixed 4 s rule. Screen OFF uses this value (default 90 s = the longest calm
     * screen-off active interval), so background chatter (DoT, push keep-alives) does not trigger a probe per burst.
     * Failure re-checks, stall suspicion, screen-on and failover verification are not affected.
     */
    val wakeOnUseMinSampleAgeScreenOffMs: Long = 90_000L,
    /** Step 3b: when the network-wide detector CLEARS, refill the probe budget once (up to coldBurst nodes get re-checked at once). */
    val refillBurstOnDetectorClear: Boolean = true,
    /**
     * Step 4b: on a network-wide detector RAISE, nodes that were HEALTHY keep their state and metrics but are marked
     * "needs revalidation" (their samples do not count as fresh: failover verifies them, the policy does not promote them
     * until they produced a new sample, and their first failed probe demotes them at once). Nodes in any other state are
     * reset to UNKNOWN as before. The handler also no longer resets nodes a second time when the detector clears via the
     * max-hold / no-evidence path. false = exactly the previous behavior.
     */
    val keepHealthyOnGlobalDegradation: Boolean = true,
    /**
     * Step 4c: with the screen OFF a node counts as "carrying" for the ACTIVE-tier interval only if its REAL traffic (probe-only ticks
     * excluded) reached [screenOffCarryingMinBytesPerSec] on average over the last [screenOffCarryingWindowMs]; otherwise the
     * screen-off idle multiplier applies. Before, any byte within 15 s made the node "carrying" (x2.5 instead of x8), so a trickle of
     * background traffic (DoT, push keep-alives) kept the active node on a ~2-3x tighter leash. Screen ON is unchanged; wake-on-use,
     * stall suspicion, failure re-checks and failover do not use this rule. false = exactly the previous behavior.
     */
    val screenOffCarryingByRateEnabled: Boolean = true,
    val screenOffCarryingWindowMs: Long = 30_000L,
    val screenOffCarryingMinBytesPerSec: Long = 4_096L,
    /**
     * LEGACY = unchanged behavior. WARM = warm keep-alive probes (NodeProber), cold-based timeouts, live-sample gates and the
     * stricter single-failure failover rules. Default stays LEGACY until the AutoSim tests have been run on a build machine.
     */
    val probeMode: ProbeMode = ProbeMode.WARM,
)

data class SwitchConfig(
    val minImprovement: Double = 0.15,
    val minRttGainMs: Double = 15.0,
    val confirmations: Int = 3,
    val confirmSpacingMs: Long = 900,
    val minDwellMs: Long = 30_000,
    val minHealthyBeforePromoteMs: Long = 30_000,
    val minSamplesBeforePromote: Int = 5,
    val warmupMs: Long = 20_000,
    val warmupConfirmations: Int = 2,
    val disruptiveImprovementFactor: Double = 2.0,
    val disruptiveExtraConfirmations: Int = 2,
    val disruptiveDwellFactor: Double = 3.0,
    /**
     * Step 4a: policy hardening. (1) a confirmation counts only if BOTH the active node and the challenger produced a
     * sample after the previous confirmation (event time alone never advances it); (2) during warmup a PERFORMANCE
     * switch needs at least [hardenedWarmupDwellMs] since the previous switch (INITIAL and FAILOVER switches themselves stay
     * immediate). All thresholds and counts above are unchanged. false = exactly the previous behavior.
     */
    val policyHardeningEnabled: Boolean = true,
    val hardenedWarmupDwellMs: Long = 15_000,
)

data class FailoverConfig(
    val enabled: Boolean = true,
    val maxRecoveryTimeMs: Long = 2_000,
    val standbyCount: Int = 1,
    val freshSampleMs: Long = 20_000,
    val staleSampleMaxMs: Long = 150_000,
    val minSpacingMs: Long = 1_500,
    val stormWindowMs: Long = 60_000,
    val stormThreshold: Int = 5,
    val retryWhenNoCandidateMs: Long = 2_000,
    val verifyFanout: Int = 2,
)

data class StateConfig(
    val checkingSuccessesToHealthy: Int = 1,
    val checkingFailuresToUnhealthy: Int = 3,
    val degradeAfterFailures: Int = 3,
    val unhealthyAfterFailures: Int = 5,
    val degradedRecoverSuccesses: Int = 3,
    val recoveringSuccesses: Int = 3,
    val lossDegradeThreshold: Double = 0.35,
    val lossMinSamples: Int = 8,
    val cooldownMs: List<Long> = listOf(1_000, 2_000, 5_000, 10_000, 30_000, 60_000),
    val backoffResetAfterHealthyMs: Long = 60_000,
    /**
     * Step 2c(i): once the [cooldownMs] list is exhausted, every further trip of the same node multiplies the
     * circuit-open wait by [cooldownExtendFactor], up to [cooldownCapMs] (60 s -> 120 -> 240 -> 480 -> 600 s).
     * The first trips (the list itself) are unchanged.
     */
    val cooldownCapMs: Long = 600_000,
    val cooldownExtendFactor: Double = 2.0,
)

data class ScoringParams(
    val latencyCeilingMs: Double = 1_200.0,
    val jitterCeilingMs: Double = 200.0,
    val lossCeiling: Double = 0.10,
    val failurePenaltyCeiling: Double = 20.0,
    val throughputCeilingKbps: Double = 20_000.0,
    val confidenceSamples: Int = 8,
    val degradedFactor: Double = 0.6,
    val recoveringFactor: Double = 0.8,
    val tailLatencyShare: Double = 0.4,
    val failureHalfLifeMs: Long = 90_000,
    val flapWindowMs: Long = 300_000,
)

data class NetworkConfig(
    val windowMs: Long = 8_000,
    val minNodes: Int = 3,
    val outageFailureRatio: Double = 0.8,
    val clearFailureRatio: Double = 0.4,
    val surgeFactor: Double = 2.5,
    val surgeMinExtraMs: Double = 150.0,
    val surgeNodeRatio: Double = 0.7,
    val maxHoldMs: Long = 45_000,
    val changeGraceMs: Long = 15_000,
    val simultaneousWindowMs: Long = 2_500,
)

data class AutoConfig(
    val enabled: Boolean = true,
    val strategy: StrategyType = StrategyType.BALANCED,
    val stableExit: Boolean = false,
    val health: HealthCheckConfig = HealthCheckConfig(),
    val state: StateConfig = StateConfig(),
    val scoring: ScoringParams = ScoringParams(),
    val switching: SwitchConfig = SwitchConfig(),
    val failover: FailoverConfig = FailoverConfig(),
    val network: NetworkConfig = NetworkConfig(),
    /** Number of nodes to TCP seed at start; ALL eligible subscription nodes remain in Core. */
    val bootstrapSampleCount: Int = 12,
    val customWeights: Weights? = null,
) {
    /** Backward-compatible name for old JSON/code; it no longer limits the live pool. */
    val maxLiveMembers: Int get() = bootstrapSampleCount
}
