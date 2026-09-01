package com.v2ray.ang.core.autoengine

import android.content.Context
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.dto.RealPingEvent
import com.v2ray.ang.dto.entities.ServerHealthRecord
import com.v2ray.ang.extension.isGroupType
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.service.RealPingWorkerService
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import com.v2ray.ang.AppConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Multi-stage candidate selection for the Auto Mode SMART group.
 *
 * This is deliberately the ONLY new decision-making layer. It never talks to
 * the VPN tunnel, never decides "which server handles this packet right
 * now" — that stays xray-core's job via the existing balancer/observatory
 * pipeline (see CoreConfigContextBuilder/CoreConfigManager). AutoEngine only
 * decides which subset of servers is worth handing to that balancer, and
 * keeps a lightweight health history so that decision improves over time.
 *
 * Algorithm (matches the design doc, section 2.3):
 *  1. Build the candidate pool (servers of one subscription, filtered the
 *     same way CoreConfigContextBuilder.resolvePolicyGroupProfiles filters
 *     policy-group members, so nothing enters that couldn't be used anyway).
 *  2. Hard-exclude servers that just failed repeatedly, but only for a
 *     cooldown window — never permanently, and never all of them at once
 *     (a fully excluded pool falls back to the full pool; a degraded
 *     candidate beats no candidate).
 *  3. If most of the remaining pool has fresh health data, skip testing
 *     entirely and rank from cache.
 *  4. Otherwise, take the top-K candidates by best *known* (possibly stale)
 *     score and run exactly one RealPingWorkerService batch against just
 *     those K — never the whole pool — using the existing isolated
 *     speedtest path that does not touch the live tunnel.
 *  5. Merge fresh results into the health store (EMA via HealthRecordUpdater)
 *     and produce the final ranking.
 */
object AutoEngine {

    data class Config(
        /** How many top-ranked servers become balancer members. */
        val maxGroupMembers: Int = 6,
        /** How many candidates get a fresh test when cache is insufficient. */
        val topKForFreshTest: Int = 8,
        /** Consecutive failures at/above this trigger a temporary hard-exclude. */
        val hardExcludeConsecutiveFailures: Int = 3,
        /** How long a hard-exclude lasts before the server is eligible again. */
        val hardExcludeCooldownMillis: Long = 5L * 60_000L,
        /** If at least this fraction of the pool already has fresh data,
         *  skip the fresh-test round entirely and rank straight from cache. */
        val minFreshFraction: Double = 0.6,
        val scoringParams: HealthScoring.Params = HealthScoring.Params(),
    )

    data class Selection(
        /** Best-first ranked guids chosen as SMART/Auto group members. */
        val members: List<String>,
        /** Best-ranked candidate outside [members], for policyGroupFallbackTag
         *  resolution — a genuinely different server than balancer members,
         *  used only when the whole balancer is unreachable. Null when the
         *  pool has no candidate beyond the selected members. */
        val fallbackGuid: String?,
        /** Full ranking of the pool that was actually scored, for logging/UI. */
        val ranked: List<HealthScoring.Score>,
        /** Guids that received a fresh test this round (empty when the cache
         *  was fresh enough and no test was needed). */
        val testedGuids: List<String>,
        /** Guids temporarily hard-excluded this round (still exist, just not
         *  considered — see [Config.hardExcludeCooldownMillis]). */
        val excludedGuids: List<String>,
    )

    private val emptySelection = Selection(
        members = emptyList(),
        fallbackGuid = null,
        ranked = emptyList(),
        testedGuids = emptyList(),
        excludedGuids = emptyList(),
    )

    /**
     * Run the full multi-stage selection for one subscription.
     *
     * Safe to call while a VPN session is already running: the fresh-test
     * stage (if triggered) only ever uses RealPingWorkerService's isolated
     * speedtest configs, exactly like the existing "test all" UI action.
     */
    suspend fun selectCandidates(
        context: Context,
        subscriptionId: String,
        config: Config = Config(),
    ): Selection {
        val now = System.currentTimeMillis()

        val pool = candidatePool(subscriptionId)
        if (pool.isEmpty()) {
            LogUtil.w(AppConfig.TAG, "AutoEngine: empty candidate pool for subscription '$subscriptionId'")
            return emptySelection
        }

        val (eligible, excluded) = hardExclude(pool, now, config)
        // A fully excluded pool is a graceful-fallback case, not a dead end:
        // a degraded server the balancer can still route around beats no
        // server at all, and the balancer's own observatory will keep
        // avoiding a truly dead member regardless.
        val poolToRank = eligible.ifEmpty { pool }

        var records: Map<String, ServerHealthRecord> = poolToRank.associateWith { guid ->
            MmkvManager.decodeServerHealthRecord(guid) ?: ServerHealthRecord(guid = guid)
        }

        val freshFraction = records.values.count { isFresh(it, now, config) }.toDouble() / records.size
        val testedGuids: List<String>

        if (freshFraction >= config.minFreshFraction) {
            testedGuids = emptyList()
        } else {
            val preRanked = HealthScoring.rank(records.values.toList(), now, config.scoringParams)
            val topK = preRanked.take(config.topKForFreshTest.coerceAtMost(poolToRank.size)).map { it.guid }

            val results = runFreshTestBatch(context, topK)

            val updated = records.toMutableMap()
            results.forEach { (guid, delayMillis) ->
                val existing = updated[guid] ?: ServerHealthRecord(guid = guid)
                val next = if (delayMillis != null && delayMillis >= 0L) {
                    HealthRecordUpdater.recordSuccess(existing, delayMillis, now)
                } else {
                    // RealPingWorkerService collapses every failure mode (timeout,
                    // TCP reachability failure, handshake failure) into the same
                    // sentinel -1L; we don't get enough signal here to split
                    // timeout vs handshake, so this counts as a generic failure.
                    // Distinguishing those requires a lower-level hook into
                    // RealPingWorkerService, which is a possible future refinement,
                    // not something worth widening this contract for right now.
                    HealthRecordUpdater.recordFailure(existing, now)
                }
                updated[guid] = next
                MmkvManager.encodeServerHealthRecord(guid, next)
            }
            records = updated
            testedGuids = topK
        }

        val ranked = HealthScoring.rank(records.values.toList(), now, config.scoringParams)
        val members = ranked.take(config.maxGroupMembers).map { it.guid }
        val fallbackGuid = ranked.getOrNull(members.size)?.guid

        LogUtil.i(
            AppConfig.TAG,
            "AutoEngine: pool=${pool.size} eligible=${eligible.size} tested=${testedGuids.size} " +
                "members=${members.size} fallback=${fallbackGuid ?: "none"}",
        )

        return Selection(
            members = members,
            fallbackGuid = fallbackGuid,
            ranked = ranked,
            testedGuids = testedGuids,
            excludedGuids = excluded,
        )
    }

    /**
     * Same filtering CoreConfigContextBuilder.resolvePolicyGroupProfiles
     * applies to policy-group members, kept in sync deliberately: there is
     * no point ranking a candidate the balancer-building step would drop
     * anyway (nested groups, missing or invalid server address). CUSTOM
     * ("Custom Tag") profiles are allowed through — they resolve to a
     * single concrete outbound just like any other protocol type (see
     * CoreOutboundBuilder), so Auto can test, rank, and select them exactly
     * like normal profiles.
     */
    private fun candidatePool(subscriptionId: String): List<String> {
        return MmkvManager.decodeAllServerList()
            .asSequence()
            .mapNotNull { guid -> MmkvManager.decodeServerConfig(guid)?.let { guid to it } }
            .filter { (_, profile) -> subscriptionId.isBlank() || profile.subscriptionId == subscriptionId }
            .filter { (_, profile) -> profile.server.isNotNullEmpty() }
            .filter { (_, profile) -> Utils.isPureIpAddress(profile.server!!) || Utils.isValidUrl(profile.server!!) }
            .filter { (_, profile) -> !profile.configType.isGroupType() }
            .map { (guid, _) -> guid }
            .toList()
    }

    /**
     * Temporarily drop servers with a recent streak of consecutive failures.
     * This is a cooldown, not a ban: once [Config.hardExcludeCooldownMillis]
     * has passed since the last failure, the server re-enters the pool and
     * gets a chance to earn its way back up via [HealthScoring].
     */
    private fun hardExclude(pool: List<String>, now: Long, config: Config): Pair<List<String>, List<String>> {
        val eligible = mutableListOf<String>()
        val excluded = mutableListOf<String>()
        pool.forEach { guid ->
            val record = MmkvManager.decodeServerHealthRecord(guid)
            val withinCooldown = record != null &&
                record.consecutiveFailures >= config.hardExcludeConsecutiveFailures &&
                (now - record.lastFailureTime) < config.hardExcludeCooldownMillis
            if (withinCooldown) excluded.add(guid) else eligible.add(guid)
        }
        return eligible to excluded
    }

    private fun isFresh(record: ServerHealthRecord, now: Long, config: Config): Boolean {
        if (record.sampleCount <= 0) return false
        val lastSignal = maxOf(record.lastTestTime, record.lastConnectedTime)
        if (lastSignal <= 0L) return false
        return (now - lastSignal) < config.scoringParams.staleAfterMillis
    }

    /**
     * Run one RealPingWorkerService batch over [guids] and suspend until it
     * finishes, collecting each guid's raw delay (-1L on failure) along the
     * way. This is the "cheap, isolated, non-disruptive test" mechanism the
     * design doc calls for — it already existed in the project for the
     * manual "test all" UI action; AutoEngine just calls it with a small,
     * ranked subset instead of the whole subscription.
     */
    private suspend fun runFreshTestBatch(context: Context, guids: List<String>): Map<String, Long?> {
        if (guids.isEmpty()) return emptyMap()

        CoreNativeManager.initCoreEnv(context)

        return suspendCancellableCoroutine { continuation ->
            val results = LinkedHashMap<String, Long?>(guids.size)
            lateinit var worker: RealPingWorkerService
            worker = RealPingWorkerService(
                context = context,
                guids = guids,
                onlyTcp = false,
                onEvent = { event ->
                    when (event) {
                        is RealPingEvent.Result -> {
                            results[event.guid] = if (event.delayMillis >= 0L) event.delayMillis else null
                        }

                        is RealPingEvent.Finish -> {
                            if (continuation.isActive) {
                                // Guids that never produced a Result (e.g. the batch
                                // was cancelled mid-flight) still count as failures
                                // rather than being silently dropped from bookkeeping.
                                guids.forEach { guid -> results.putIfAbsent(guid, null) }
                                continuation.resume(results)
                            }
                        }

                        is RealPingEvent.Progress -> Unit
                    }
                },
            )
            continuation.invokeOnCancellation { worker.cancel() }
            try {
                worker.start()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "AutoEngine: fresh-test batch failed to start", e)
                if (continuation.isActive) {
                    continuation.resume(guids.associateWith { null })
                }
            }
        }
    }
}
