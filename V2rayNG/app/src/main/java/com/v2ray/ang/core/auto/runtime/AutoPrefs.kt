package com.v2ray.ang.core.auto.runtime

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.auto.*
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil

/**
 * Parses the documented Auto JSON surface and validates it before it reaches the decision core.
 * Unknown keys are intentionally ignored so newer configs remain forward-compatible.
 */
object AutoPrefs {

    fun load(): AutoConfig {
        // Probe mode: the Settings switch (key pref_auto_warm_probe: true = WARM, false = LEGACY) wins once the user has set it;
        // while it is unset the advanced JSON "probeMode" applies, and without that the default (WARM).
        val warmPref = MmkvManager.decodeSettingsBool(AppConfig.PREF_AUTO_WARM_PROBE, false)
        val warmPrefStored = warmPref == MmkvManager.decodeSettingsBool(AppConfig.PREF_AUTO_WARM_PROBE, true)
        var cfg = AutoConfig(
            strategy = StrategyType.from(MmkvManager.decodeSettingsString(AppConfig.PREF_AUTO_STRATEGY, "balanced")),
            stableExit = MmkvManager.decodeSettingsBool(AppConfig.PREF_AUTO_STABLE_EXIT, false),
        )
        val json = MmkvManager.decodeSettingsString(AppConfig.PREF_AUTO_CONFIG_JSON, "")?.trim().orEmpty()
        if (json.isNotEmpty()) {
            cfg = try {
                val root = JsonParser.parseString(json).asJsonObject
                applyJson(cfg, root.getAsJsonObject("auto") ?: root)
            } catch (e: Exception) {
                LogUtil.w(AppConfig.TAG, "Auto: advanced config ignored (invalid JSON): ${e.message}")
                cfg
            }
        }
        if (warmPrefStored) {
            cfg = cfg.copy(health = cfg.health.copy(probeMode = if (warmPref) ProbeMode.WARM else ProbeMode.LEGACY))
        }
        return sanitize(cfg)
    }

    fun applyJson(base: AutoConfig, o: JsonObject): AutoConfig {
        fun obj(k: String): JsonObject? = o.get(k)?.takeIf { it.isJsonObject }?.asJsonObject
        fun JsonObject?.raw(k: String) = this?.get(k)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
        fun JsonObject?.ms(k: String): Long? = raw(k)?.let { p ->
            if (p.isNumber) p.asLong else p.asString.let(Durations::parseMs)
        }
        fun JsonObject?.dbl(k: String): Double? = raw(k)?.let { p -> runCatching { p.asDouble }.getOrNull()?.takeIf(Double::isFinite) }
        fun JsonObject?.int(k: String): Int? = raw(k)?.let { p -> runCatching { p.asInt }.getOrNull() }
        fun JsonObject?.bool(k: String): Boolean? = raw(k)?.let { p -> runCatching { p.asBoolean }.getOrNull() }
        fun JsonObject?.str(k: String): String? = raw(k)?.let { p -> runCatching { p.asString }.getOrNull() }
        fun readDurationList(parent: JsonObject?, key: String): List<Long>? = parent?.get(key)
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray
            ?.mapNotNull { element ->
                if (!element.isJsonPrimitive) null
                else if (element.asJsonPrimitive.isNumber) element.asLong
                else Durations.parseMs(element.asString)
            }
            ?.filter { it > 0L }
            ?.distinct()
            ?.sorted()
            ?.takeIf { it.isNotEmpty() }

        var c = base
        o.bool("enabled")?.let { c = c.copy(enabled = it) }
        o.str("strategy")?.let { c = c.copy(strategy = StrategyType.from(it)) }
        o.bool("stableExit")?.let { c = c.copy(stableExit = it) }
        o.int("bootstrapSampleCount")?.let { c = c.copy(bootstrapSampleCount = it.coerceIn(1, 64)) }
        obj("discovery")?.int("bootstrapSampleCount")?.let { c = c.copy(bootstrapSampleCount = it.coerceIn(1, 64)) }

        obj("healthCheck")?.let { h ->
            c = c.copy(health = c.health.copy(
                activeIntervalMs = h.ms("activeInterval") ?: c.health.activeIntervalMs,
                standbyIntervalMs = h.ms("standbyInterval") ?: c.health.standbyIntervalMs,
                warmIntervalMs = h.ms("warmInterval") ?: c.health.warmIntervalMs,
                coldIntervalMs = h.ms("coldInterval") ?: c.health.coldIntervalMs,
                checkingIntervalMs = h.ms("checkingInterval") ?: c.health.checkingIntervalMs,
                probeTimeoutMs = h.ms("probeTimeout") ?: c.health.probeTimeoutMs,
                priorityProbeTimeoutMs = h.ms("priorityProbeTimeout") ?: c.health.priorityProbeTimeoutMs,
                minProbeTimeoutMs = h.ms("minProbeTimeout") ?: c.health.minProbeTimeoutMs,
                timeoutRttMultiple = h.dbl("timeoutRttMultiple") ?: c.health.timeoutRttMultiple,
                maxConcurrentProbes = h.int("maxConcurrentProbes") ?: c.health.maxConcurrentProbes,
                minActiveMs = h.ms("minActive") ?: c.health.minActiveMs,
                maxActiveMs = h.ms("maxActive") ?: c.health.maxActiveMs,
                minStandbyMs = h.ms("minStandby") ?: c.health.minStandbyMs,
                maxStandbyMs = h.ms("maxStandby") ?: c.health.maxStandbyMs,
                minWarmMs = h.ms("minWarm") ?: c.health.minWarmMs,
                maxWarmMs = h.ms("maxWarm") ?: c.health.maxWarmMs,
                minColdMs = h.ms("minCold") ?: c.health.minColdMs,
                maxColdMs = h.ms("maxCold") ?: c.health.maxColdMs,
                screenOffMultiplier = h.dbl("screenOffMultiplier") ?: c.health.screenOffMultiplier,
                powerSaveMultiplier = h.dbl("powerSaveMultiplier") ?: c.health.powerSaveMultiplier,
                carryingActiveMultiplier = h.dbl("carryingActiveMultiplier") ?: c.health.carryingActiveMultiplier,
                idleActiveMultiplier = h.dbl("idleActiveMultiplier") ?: c.health.idleActiveMultiplier,
                screenOffIdleActiveMultiplier = h.dbl("screenOffIdleActiveMultiplier") ?: c.health.screenOffIdleActiveMultiplier,
                screenOffIdleUnstableActiveMultiplier = h.dbl("screenOffIdleUnstableActiveMultiplier") ?: c.health.screenOffIdleUnstableActiveMultiplier,
                coldBudgetPerMin = h.dbl("coldBudgetPerMin") ?: c.health.coldBudgetPerMin,
                coldBudgetScreenOffPerMin = h.dbl("coldBudgetScreenOffPerMin") ?: c.health.coldBudgetScreenOffPerMin,
                coldBurst = h.int("coldBurst") ?: c.health.coldBurst,
                jitterFraction = h.dbl("jitterFraction") ?: c.health.jitterFraction,
                estimatedProbeBytes = h.dbl("estimatedProbeBytes")?.toLong() ?: c.health.estimatedProbeBytes,
                probeTrafficFilterEnabled = h.bool("probeTrafficFilterEnabled") ?: c.health.probeTrafficFilterEnabled,
                probeTrafficMarginFactor = h.dbl("probeTrafficMarginFactor") ?: c.health.probeTrafficMarginFactor,
                probeTrafficExtraBytes = h.dbl("probeTrafficExtraBytes")?.toLong() ?: c.health.probeTrafficExtraBytes,
                probeTrafficOverlapSlackMs = h.ms("probeTrafficOverlapSlack") ?: c.health.probeTrafficOverlapSlackMs,
                wakeOnUseMinSampleAgeScreenOffMs = h.ms("wakeOnUseMinSampleAgeScreenOff") ?: c.health.wakeOnUseMinSampleAgeScreenOffMs,
                refillBurstOnDetectorClear = h.bool("refillBurstOnDetectorClear") ?: c.health.refillBurstOnDetectorClear,
                keepHealthyOnGlobalDegradation = h.bool("keepHealthyOnGlobalDegradation") ?: c.health.keepHealthyOnGlobalDegradation,
                screenOffCarryingByRateEnabled = h.bool("screenOffCarryingByRateEnabled") ?: c.health.screenOffCarryingByRateEnabled,
                screenOffCarryingWindowMs = h.ms("screenOffCarryingWindow") ?: c.health.screenOffCarryingWindowMs,
                screenOffCarryingMinBytesPerSec = h.dbl("screenOffCarryingMinBytesPerSec")?.toLong() ?: c.health.screenOffCarryingMinBytesPerSec,
                probeMode = h.str("probeMode")?.let { v -> ProbeMode.entries.firstOrNull { it.name.equals(v.trim(), ignoreCase = true) } } ?: c.health.probeMode,
            ))
        }

        obj("state")?.let { s ->
            c = c.copy(state = c.state.copy(
                checkingSuccessesToHealthy = s.int("checkingSuccessesToHealthy") ?: c.state.checkingSuccessesToHealthy,
                checkingFailuresToUnhealthy = s.int("checkingFailuresToUnhealthy") ?: c.state.checkingFailuresToUnhealthy,
                degradeAfterFailures = s.int("degradeAfterFailures") ?: c.state.degradeAfterFailures,
                unhealthyAfterFailures = s.int("unhealthyAfterFailures") ?: c.state.unhealthyAfterFailures,
                degradedRecoverSuccesses = s.int("degradedRecoverSuccesses") ?: c.state.degradedRecoverSuccesses,
                recoveringSuccesses = s.int("recoveringSuccesses") ?: c.state.recoveringSuccesses,
                lossDegradeThreshold = s.dbl("lossDegradeThreshold") ?: c.state.lossDegradeThreshold,
                lossMinSamples = s.int("lossMinSamples") ?: c.state.lossMinSamples,
                backoffResetAfterHealthyMs = s.ms("backoffResetAfterHealthy") ?: c.state.backoffResetAfterHealthyMs,
                cooldownMs = readDurationList(s, "cooldown") ?: c.state.cooldownMs,
                cooldownCapMs = s.ms("cooldownCap") ?: c.state.cooldownCapMs,
                cooldownExtendFactor = s.dbl("cooldownExtendFactor") ?: c.state.cooldownExtendFactor,
            ))
        }

        obj("scoring")?.let { s ->
            c = c.copy(scoring = c.scoring.copy(
                latencyCeilingMs = s.dbl("latencyCeilingMs") ?: c.scoring.latencyCeilingMs,
                jitterCeilingMs = s.dbl("jitterCeilingMs") ?: c.scoring.jitterCeilingMs,
                lossCeiling = s.dbl("lossCeiling") ?: c.scoring.lossCeiling,
                failurePenaltyCeiling = s.dbl("failurePenaltyCeiling") ?: c.scoring.failurePenaltyCeiling,
                throughputCeilingKbps = s.dbl("throughputCeilingKbps") ?: c.scoring.throughputCeilingKbps,
                confidenceSamples = s.int("confidenceSamples") ?: c.scoring.confidenceSamples,
                degradedFactor = s.dbl("degradedFactor") ?: c.scoring.degradedFactor,
                recoveringFactor = s.dbl("recoveringFactor") ?: c.scoring.recoveringFactor,
                tailLatencyShare = s.dbl("tailLatencyShare") ?: c.scoring.tailLatencyShare,
                failureHalfLifeMs = s.ms("failureHalfLife") ?: c.scoring.failureHalfLifeMs,
                flapWindowMs = s.ms("flapWindow") ?: c.scoring.flapWindowMs,
            ))
        }

        // "loadWeight" (removed: servers never report load) is simply an unknown key and is ignored.
        obj("selection")?.let { s ->
            val d = c.customWeights ?: Strategies.weightsFor(c.strategy)
            c = c.copy(customWeights = Weights(
                latency = s.dbl("latencyWeight") ?: d.latency,
                loss = s.dbl("lossWeight") ?: d.loss,
                jitter = s.dbl("jitterWeight") ?: d.jitter,
                failures = s.dbl("failureWeight") ?: d.failures,
                stability = s.dbl("stabilityWeight") ?: d.stability,
                throughput = s.dbl("throughputWeight") ?: d.throughput,
            ))
        }

        obj("switching")?.let { s ->
            c = c.copy(
                stableExit = s.bool("stableExit") ?: c.stableExit,
                switching = c.switching.copy(
                    minImprovement = s.dbl("minImprovement") ?: c.switching.minImprovement,
                    minRttGainMs = s.dbl("minRttGainMs") ?: c.switching.minRttGainMs,
                    confirmations = s.int("confirmations") ?: c.switching.confirmations,
                    confirmSpacingMs = s.ms("confirmSpacing") ?: c.switching.confirmSpacingMs,
                    minDwellMs = s.ms("minDwell") ?: c.switching.minDwellMs,
                    minHealthyBeforePromoteMs = s.ms("minHealthyBeforePromote") ?: c.switching.minHealthyBeforePromoteMs,
                    minSamplesBeforePromote = s.int("minSamplesBeforePromote") ?: c.switching.minSamplesBeforePromote,
                    warmupMs = s.ms("warmup") ?: c.switching.warmupMs,
                    warmupConfirmations = s.int("warmupConfirmations") ?: c.switching.warmupConfirmations,
                    policyHardeningEnabled = s.bool("policyHardeningEnabled") ?: c.switching.policyHardeningEnabled,
                    hardenedWarmupDwellMs = s.ms("hardenedWarmupDwell") ?: c.switching.hardenedWarmupDwellMs,
                    disruptiveImprovementFactor = s.dbl("disruptiveImprovementFactor") ?: c.switching.disruptiveImprovementFactor,
                    disruptiveExtraConfirmations = s.int("disruptiveExtraConfirmations") ?: c.switching.disruptiveExtraConfirmations,
                    disruptiveDwellFactor = s.dbl("disruptiveDwellFactor") ?: c.switching.disruptiveDwellFactor,
                ),
            )
        }

        obj("failover")?.let { f ->
            c = c.copy(failover = c.failover.copy(
                enabled = f.bool("enabled") ?: c.failover.enabled,
                maxRecoveryTimeMs = f.ms("maxRecoveryTime") ?: c.failover.maxRecoveryTimeMs,
                standbyCount = f.int("standbyCount") ?: c.failover.standbyCount,
                freshSampleMs = f.ms("freshSample") ?: c.failover.freshSampleMs,
                staleSampleMaxMs = f.ms("staleSampleMax") ?: c.failover.staleSampleMaxMs,
                minSpacingMs = f.ms("minSpacing") ?: c.failover.minSpacingMs,
                stormWindowMs = f.ms("stormWindow") ?: c.failover.stormWindowMs,
                stormThreshold = f.int("stormThreshold") ?: c.failover.stormThreshold,
                retryWhenNoCandidateMs = f.ms("retryWhenNoCandidate") ?: c.failover.retryWhenNoCandidateMs,
                verifyFanout = f.int("verifyFanout") ?: c.failover.verifyFanout,
            ))
        }

        obj("network")?.let { n ->
            c = c.copy(network = c.network.copy(
                windowMs = n.ms("window") ?: c.network.windowMs,
                minNodes = n.int("minNodes") ?: c.network.minNodes,
                outageFailureRatio = n.dbl("outageFailureRatio") ?: c.network.outageFailureRatio,
                clearFailureRatio = n.dbl("clearFailureRatio") ?: c.network.clearFailureRatio,
                surgeFactor = n.dbl("surgeFactor") ?: c.network.surgeFactor,
                surgeMinExtraMs = n.dbl("surgeMinExtraMs") ?: c.network.surgeMinExtraMs,
                surgeNodeRatio = n.dbl("surgeNodeRatio") ?: c.network.surgeNodeRatio,
                maxHoldMs = n.ms("maxHold") ?: c.network.maxHoldMs,
                changeGraceMs = n.ms("changeGrace") ?: c.network.changeGraceMs,
                simultaneousWindowMs = n.ms("simultaneousWindow") ?: c.network.simultaneousWindowMs,
            ))
        }

        obj("recovery")?.let { r ->
            readDurationList(r, "cooldown")?.let { list -> c = c.copy(state = c.state.copy(cooldownMs = list)) }
        }
        return sanitize(c)
    }

    private fun sanitize(input: AutoConfig): AutoConfig {
        val h0 = input.health
        val h = h0.copy(
            activeIntervalMs = h0.activeIntervalMs.coerceIn(2_000L, 60_000L),
            standbyIntervalMs = h0.standbyIntervalMs.coerceIn(4_000L, 120_000L),
            warmIntervalMs = h0.warmIntervalMs.coerceIn(10_000L, 10 * 60_000L),
            coldIntervalMs = h0.coldIntervalMs.coerceIn(10_000L, 15 * 60_000L),
            checkingIntervalMs = h0.checkingIntervalMs.coerceIn(500L, 15_000L),
            probeTimeoutMs = h0.probeTimeoutMs.coerceIn(500L, 30_000L),
            priorityProbeTimeoutMs = h0.priorityProbeTimeoutMs.coerceIn(500L, 10_000L),
            minProbeTimeoutMs = h0.minProbeTimeoutMs.coerceIn(200L, h0.probeTimeoutMs.coerceAtLeast(200L)),
            timeoutRttMultiple = h0.timeoutRttMultiple.coerceIn(1.5, 10.0),
            maxConcurrentProbes = h0.maxConcurrentProbes.coerceIn(1, 4),
            minActiveMs = h0.minActiveMs.coerceIn(500L, 60_000L),
            maxActiveMs = h0.maxActiveMs.coerceAtLeast(h0.minActiveMs).coerceAtMost(120_000L),
            minStandbyMs = h0.minStandbyMs.coerceIn(1_000L, 120_000L),
            maxStandbyMs = h0.maxStandbyMs.coerceAtLeast(h0.minStandbyMs).coerceAtMost(300_000L),
            minWarmMs = h0.minWarmMs.coerceIn(2_000L, 300_000L),
            maxWarmMs = h0.maxWarmMs.coerceAtLeast(h0.minWarmMs).coerceAtMost(15 * 60_000L),
            minColdMs = h0.minColdMs.coerceIn(2_000L, 300_000L),
            maxColdMs = h0.maxColdMs.coerceAtLeast(h0.minColdMs).coerceAtMost(15 * 60_000L),
            screenOffMultiplier = h0.screenOffMultiplier.coerceIn(1.0, 6.0),
            powerSaveMultiplier = h0.powerSaveMultiplier.coerceIn(1.0, 6.0),
            carryingActiveMultiplier = h0.carryingActiveMultiplier.coerceIn(1.0, 8.0),
            idleActiveMultiplier = h0.idleActiveMultiplier.coerceIn(1.0, 10.0),
            screenOffIdleActiveMultiplier = h0.screenOffIdleActiveMultiplier.coerceIn(1.0, 20.0),
            screenOffIdleUnstableActiveMultiplier = h0.screenOffIdleUnstableActiveMultiplier.coerceIn(1.0, 20.0),
            coldBudgetPerMin = h0.coldBudgetPerMin.coerceIn(0.0, 30.0),
            coldBudgetScreenOffPerMin = h0.coldBudgetScreenOffPerMin.coerceIn(0.0, 10.0),
            coldBurst = h0.coldBurst.coerceIn(1, 64),
            jitterFraction = h0.jitterFraction.coerceIn(0.0, 0.35),
            estimatedProbeBytes = h0.estimatedProbeBytes.coerceIn(0L, 10_000_000L),
            probeTrafficMarginFactor = h0.probeTrafficMarginFactor.coerceIn(1.0, 10.0),
            probeTrafficExtraBytes = h0.probeTrafficExtraBytes.coerceIn(0L, 1_000_000L),
            probeTrafficOverlapSlackMs = h0.probeTrafficOverlapSlackMs.coerceIn(0L, 10_000L),
            wakeOnUseMinSampleAgeScreenOffMs = h0.wakeOnUseMinSampleAgeScreenOffMs.coerceIn(4_000L, 600_000L),
            screenOffCarryingWindowMs = h0.screenOffCarryingWindowMs.coerceIn(5_000L, ConnectionManager.RATE_RETENTION_MS),
            screenOffCarryingMinBytesPerSec = h0.screenOffCarryingMinBytesPerSec.coerceIn(0L, 10_000_000L),
        )
        val st0 = input.state
        val st = st0.copy(
            checkingSuccessesToHealthy = st0.checkingSuccessesToHealthy.coerceIn(1, 5),
            checkingFailuresToUnhealthy = st0.checkingFailuresToUnhealthy.coerceIn(1, 10),
            degradeAfterFailures = st0.degradeAfterFailures.coerceAtLeast(1).coerceAtMost(10),
            unhealthyAfterFailures = st0.unhealthyAfterFailures.coerceAtLeast(st0.degradeAfterFailures).coerceAtMost(20),
            degradedRecoverSuccesses = st0.degradedRecoverSuccesses.coerceIn(1, 10),
            recoveringSuccesses = st0.recoveringSuccesses.coerceIn(1, 10),
            lossDegradeThreshold = st0.lossDegradeThreshold.coerceIn(0.05, 1.0),
            lossMinSamples = st0.lossMinSamples.coerceIn(1, 100),
            cooldownMs = st0.cooldownMs.filter { it > 0 }.distinct().sorted().take(10).ifEmpty { StateConfig().cooldownMs },
            backoffResetAfterHealthyMs = st0.backoffResetAfterHealthyMs.coerceIn(5_000L, 24 * 60 * 60_000L),
            cooldownCapMs = st0.cooldownCapMs.coerceIn(60_000L, 24 * 60 * 60_000L),
            cooldownExtendFactor = st0.cooldownExtendFactor.coerceIn(1.0, 4.0),
        )
        val sc0 = input.scoring
        val sc = sc0.copy(
            latencyCeilingMs = sc0.latencyCeilingMs.coerceIn(50.0, 10_000.0),
            jitterCeilingMs = sc0.jitterCeilingMs.coerceIn(10.0, 5_000.0),
            lossCeiling = sc0.lossCeiling.coerceIn(0.01, 1.0),
            failurePenaltyCeiling = sc0.failurePenaltyCeiling.coerceIn(1.0, 100.0),
            throughputCeilingKbps = sc0.throughputCeilingKbps.coerceIn(100.0, 1_000_000.0),
            confidenceSamples = sc0.confidenceSamples.coerceIn(1, 100),
            degradedFactor = sc0.degradedFactor.coerceIn(0.0, 1.0),
            recoveringFactor = sc0.recoveringFactor.coerceIn(0.0, 1.0),
            tailLatencyShare = sc0.tailLatencyShare.coerceIn(0.0, 1.0),
            failureHalfLifeMs = sc0.failureHalfLifeMs.coerceIn(5_000L, 24 * 60 * 60_000L),
            flapWindowMs = sc0.flapWindowMs.coerceIn(10_000L, 24 * 60 * 60_000L),
        )
        val sw0 = input.switching
        val sw = sw0.copy(
            minImprovement = sw0.minImprovement.coerceIn(0.0, 0.95),
            minRttGainMs = sw0.minRttGainMs.coerceIn(0.0, 5_000.0),
            confirmations = sw0.confirmations.coerceIn(1, 10),
            confirmSpacingMs = sw0.confirmSpacingMs.coerceIn(250L, 30_000L),
            minDwellMs = sw0.minDwellMs.coerceIn(0L, 10 * 60_000L),
            minHealthyBeforePromoteMs = sw0.minHealthyBeforePromoteMs.coerceIn(0L, 10 * 60_000L),
            minSamplesBeforePromote = sw0.minSamplesBeforePromote.coerceIn(1, 50),
            warmupMs = sw0.warmupMs.coerceIn(0L, 5 * 60_000L),
            warmupConfirmations = sw0.warmupConfirmations.coerceIn(1, 10),
            hardenedWarmupDwellMs = sw0.hardenedWarmupDwellMs.coerceIn(0L, 10 * 60_000L),
            disruptiveImprovementFactor = sw0.disruptiveImprovementFactor.coerceIn(1.0, 5.0),
            disruptiveExtraConfirmations = sw0.disruptiveExtraConfirmations.coerceIn(0, 10),
            disruptiveDwellFactor = sw0.disruptiveDwellFactor.coerceIn(1.0, 10.0),
        )
        val fo0 = input.failover
        val fo = fo0.copy(
            maxRecoveryTimeMs = fo0.maxRecoveryTimeMs.coerceIn(500L, 30_000L),
            standbyCount = fo0.standbyCount.coerceIn(0, 8),
            freshSampleMs = fo0.freshSampleMs.coerceIn(500L, 60_000L),
            staleSampleMaxMs = fo0.staleSampleMaxMs.coerceAtLeast(fo0.freshSampleMs).coerceAtMost(10 * 60_000L),
            minSpacingMs = fo0.minSpacingMs.coerceIn(0L, 30_000L),
            stormWindowMs = fo0.stormWindowMs.coerceIn(10_000L, 10 * 60_000L),
            stormThreshold = fo0.stormThreshold.coerceIn(2, 20),
            retryWhenNoCandidateMs = fo0.retryWhenNoCandidateMs.coerceIn(250L, 30_000L),
            verifyFanout = fo0.verifyFanout.coerceIn(1, 4),
        )
        val net0 = input.network
        val outageFailureRatio = net0.outageFailureRatio.coerceIn(0.5, 1.0)
        val net = net0.copy(
            windowMs = net0.windowMs.coerceIn(1_000L, 120_000L),
            minNodes = net0.minNodes.coerceIn(2, 100),
            outageFailureRatio = outageFailureRatio,
            clearFailureRatio = net0.clearFailureRatio.coerceIn(0.0, 0.9).coerceAtMost((outageFailureRatio - 0.05).coerceAtLeast(0.0)),
            surgeFactor = net0.surgeFactor.coerceIn(1.25, 10.0),
            surgeMinExtraMs = net0.surgeMinExtraMs.coerceIn(25.0, 5_000.0),
            surgeNodeRatio = net0.surgeNodeRatio.coerceIn(0.5, 1.0),
            maxHoldMs = net0.maxHoldMs.coerceIn(5_000L, 10 * 60_000L),
            changeGraceMs = net0.changeGraceMs.coerceIn(1_000L, 120_000L),
            simultaneousWindowMs = net0.simultaneousWindowMs.coerceIn(500L, 30_000L),
        )
        val baseWeights = Strategies.weightsFor(input.strategy)
        val cw = input.customWeights?.let { w ->
            val clean = Weights(
                w.latency.coerceAtLeast(0.0), w.loss.coerceAtLeast(0.0), w.jitter.coerceAtLeast(0.0),
                w.failures.coerceAtLeast(0.0), w.stability.coerceAtLeast(0.0),
                w.throughput.coerceAtLeast(0.0)
            )
            if (clean.sum > 0.0) clean else baseWeights
        }
        return input.copy(
            health = h,
            state = st,
            scoring = sc,
            switching = sw,
            failover = fo,
            network = net,
            bootstrapSampleCount = input.bootstrapSampleCount.coerceIn(1, 64),
            customWeights = cw,
        )
    }
}
