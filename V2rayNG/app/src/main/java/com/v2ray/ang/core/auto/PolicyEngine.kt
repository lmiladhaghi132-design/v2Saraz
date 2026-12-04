package com.v2ray.ang.core.auto

import kotlin.math.max

/** Hysteresis/promotion policy for performance switches. Failover is handled separately. */
class PolicyEngine(private val cfg: SwitchConfig = SwitchConfig()) {
    sealed class Verdict {
        data class Switch(val to: String, val reason: String, val initial: Boolean) : Verdict()
        data class Hold(val reason: String) : Verdict()
    }

    data class Input(
        val now: Long,
        val best: RankedNode?,
        val challenger: RankedNode?,
        val frozen: Boolean,
        val stableExit: Boolean,
        val disruptive: Boolean,
        val idle: Boolean,
    )

    private var pending: String? = null
    private var confirmations = 0
    private var lastConfirmAt = Long.MIN_VALUE / 4
    private var lastSwitchAt = Long.MIN_VALUE / 4
    private var warmupUntil = 0L

    /** Observability only: confirmations counted for the current challenger. */
    val confirmationCount: Int get() = confirmations

    fun startWarmup(now: Long) { warmupUntil = now + cfg.warmupMs }
    fun onSwitched(now: Long) { lastSwitchAt = now; clearPending() }
    fun reset() {
        clearPending()
        lastSwitchAt = Long.MIN_VALUE / 4
        warmupUntil = 0L
    }
    fun isWarmup(now: Long): Boolean = now < warmupUntil

    fun evaluate(i: Input): Verdict {
        val c = i.challenger
        val b = i.best
        val warm = i.now < warmupUntil

        if (b == null || b.state == NodeState.UNKNOWN || b.state == NodeState.CHECKING) {
            if (c == null) return Verdict.Hold("no healthy node yet")
            if (b == null) return Verdict.Switch(c.guid, "initial selection", true)
            if (b.state == NodeState.CHECKING && b.failedFirstChecks >= 1) return Verdict.Switch(c.guid, "current pick failed its first check", true)
            return Verdict.Hold("waiting for the first check of the current pick")
        }
        if (i.stableExit) return hold("stable exit: performance switching disabled", true)
        if (i.frozen) return hold("network/failover storm: performance switching frozen", true)
        if (b.state != NodeState.HEALTHY || !b.lastOutcomeOk) return hold("current node is in the failover domain", true)
        if (c == null || c.guid == b.guid) return hold("current node is already the best", false)

        val factor = if (i.disruptive) cfg.disruptiveImprovementFactor else 1.0
        val rel = cfg.minImprovement * factor
        val absGain = cfg.minRttGainMs * factor
        val minHealthy = if (warm) 0L else cfg.minHealthyBeforePromoteMs
        val minSamples = if (warm) minOf(cfg.minSamplesBeforePromote, 2) else cfg.minSamplesBeforePromote
        if (c.state != NodeState.HEALTHY || c.healthyForMs < minHealthy || c.liveSamples < minSamples) {
            return hold("challenger not yet proven stable", true)
        }

        val rttGain = b.effLatencyMs - c.effLatencyMs
        val latencyPath = c.score >= b.score && rttGain >= max(rel * b.effLatencyMs, absGain)
        val qualityPath = b.score > 0 && c.score - b.score >= rel * b.score
        if (!latencyPath && !qualityPath) return hold("advantage too small", false)

        val hardened = cfg.policyHardeningEnabled
        var waitingForSamples = false
        if (pending != c.guid) {
            pending = c.guid
            confirmations = 1
            lastConfirmAt = i.now
        } else if (i.now - lastConfirmAt >= cfg.confirmSpacingMs) {
            // Step 4a: a confirmation is a MEASUREMENT, not a clock tick: both nodes must have a sample newer than the previous one.
            if (!hardened || (b.lastSampleAt > lastConfirmAt && c.lastSampleAt > lastConfirmAt)) {
                confirmations++
                lastConfirmAt = i.now
            } else waitingForSamples = true
        }

        val needed = (if (warm) cfg.warmupConfirmations else cfg.confirmations) +
            (if (i.disruptive) cfg.disruptiveExtraConfirmations else 0)
        if (confirmations < needed) return Verdict.Hold("confirming $confirmations/$needed" + if (waitingForSamples) " (waiting for fresh samples of both nodes)" else "")

        // Step 4a: outside warmup the normal dwell already applies; during warmup a PERFORMANCE switch may not follow another switch
        // (e.g. an INITIAL one) by less than hardenedWarmupDwellMs. INITIAL / FAILOVER switches never reach this line.
        val dwellFactor = if (i.disruptive) cfg.disruptiveDwellFactor else 1.0
        val dwell = if (warm) (if (hardened) (cfg.hardenedWarmupDwellMs * dwellFactor).toLong() else 0L) else (cfg.minDwellMs * dwellFactor).toLong()
        if (i.now - lastSwitchAt < dwell) return hold("minimum dwell time not reached", true)
        if (i.disruptive && !i.idle) return hold("waiting for idle: switching would cut live connections", true)

        val why = if (latencyPath) {
            "sustained advantage over $confirmations checks: %.0fms vs %.0fms (-%.0fms), score %.0f vs %.0f".format(
                c.effLatencyMs, b.effLatencyMs, rttGain, c.score, b.score
            )
        } else {
            "sustained quality advantage over $confirmations checks: score %.0f vs %.0f".format(c.score, b.score)
        }
        return Verdict.Switch(c.guid, why, false)
    }

    private fun hold(reason: String, preserve: Boolean): Verdict {
        if (!preserve) clearPending()
        return Verdict.Hold(reason)
    }

    private fun clearPending() {
        pending = null
        confirmations = 0
        lastConfirmAt = Long.MIN_VALUE / 4
    }
}
