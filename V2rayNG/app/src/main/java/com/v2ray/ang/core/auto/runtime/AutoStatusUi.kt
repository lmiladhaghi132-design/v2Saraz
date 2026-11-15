package com.v2ray.ang.core.auto.runtime

/** What the UI shows (section 20). JSON-serialised by the runtime and sent to the UI process. */
data class AutoStatusUi(
    val phase: String = "",
    val current: String? = null,
    val standby: String? = null,
    val latencyMs: Long? = null,
    val jitterMs: Long? = null,
    val lossPercent: Double? = null,
    val health: String = "UNKNOWN",
    val failovers: Int = 0,
    /** Wall-clock epoch millis of the last switch, 0 = none yet. */
    val lastSwitchWallMs: Long = 0L,
    val lastSwitchFrom: String? = null,
    val lastSwitchTo: String? = null,
    val lastSwitchKind: String? = null,
    val lastSwitchReason: String? = null,
    val networkDegraded: Boolean = false,
    val healthyNodes: Int = 0,
    val poolSize: Int = 0,
    val strategy: String = "",
    val stableExit: Boolean = false,
    /** true = switches without restarting the core (existing connections survive). */
    val liveControl: Boolean = false,
)
