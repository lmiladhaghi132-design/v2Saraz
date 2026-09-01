package com.v2ray.ang.core.autoengine

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ServerHealthRecord
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Decides WHETHER a live Auto-mode session should be re-pinned to a new
 * SMART group membership, given a fresh [AutoEngine.Selection]. This is
 * deliberately just the decision — nothing here touches MMKV, the VPN
 * service, or coroutines, so it is trivially unit-testable with plain data
 * (see the assertions in the accompanying manual test run).
 *
 * Why this exists at all, and what it does NOT do:
 *  - Momentary latency spikes within one balancer are xray-core's own job
 *    (leastPing + observatory already handle that, live, on the real
 *    network path — see the architecture doc, section 2.5). Nothing here
 *    duplicates that.
 *  - There is still no confirmed Kotlin-side API for reading the balancer's
 *    live observatory results (which member is currently marked
 *    healthy/unhealthy) — that part of the original caveat still holds. What
 *    changed: real per-session throughput IS now reliably attributable
 *    (CoreServiceManager.sampleRecentThroughputKbps, fixed to match tags the
 *    same way NotificationManager already did), and [launchIn] uses it as a
 *    second, independent signal — "ping succeeds but no data flows" — folded
 *    into the currently-pinned top server's health record every tick, ahead
 *    of that tick's re-ranking. The periodic re-evaluation cadence itself is
 *    unchanged: this still is not a moment-to-moment failover mechanism, it
 *    just now has a better-informed opinion each time it wakes up.
 */
object AutoEngineSessionMonitor {

    data class MonitorConfig(
        /** How often the background loop wakes up to re-evaluate. This is
         *  cheap to call often: AutoEngine itself skips testing entirely
         *  when its own health cache is still fresh (see AutoEngine.Config
         *  .minFreshFraction), so a short interval here does not imply
         *  frequent network probing. */
        val reevaluationIntervalMillis: Long = 5L * 60_000L, // 5 minutes
        /** Minimum time between two actual reloads, regardless of how many
         *  re-evaluations happen in between. This is the hysteresis/cooldown
         *  the design doc calls for, to prevent any possibility of a
         *  reload/reconnect loop. */
        val cooldownMillis: Long = 3L * 60_000L, // 3 minutes
        /** The new top pick's score must beat the currently pinned top
         *  pick's score by at least this fraction to justify a switch.
         *  Without this, two servers with nearly identical, noisy scores
         *  could flip back and forth forever. */
        val improvementThreshold: Double = 0.15, // 15%
        val engineConfig: AutoEngine.Config = AutoEngine.Config(),
    )

    data class Decision(
        val shouldReload: Boolean,
        val reason: String,
        val newTopGuid: String?,
    )

    /**
     * @param pinnedMemberGuids The SMART group's currently pinned member
     *   list, best-first (i.e. `policyGroupMemberGuids.split(",")` from the
     *   live profile) — element 0 is treated as "what the balancer currently
     *   considers best", since AutoEngine always writes that list ranked.
     * @param selection A freshly computed [AutoEngine.Selection] for the
     *   same subscription.
     * @param lastReloadTime Epoch millis of the last time this monitor
     *   actually triggered a reload (0L if never).
     * @param now Epoch millis "now", passed in rather than read internally
     *   so this stays a pure, deterministic function for testing.
     */
    fun evaluate(
        pinnedMemberGuids: List<String>,
        selection: AutoEngine.Selection,
        lastReloadTime: Long,
        now: Long,
        config: MonitorConfig = MonitorConfig(),
    ): Decision {
        val newTopGuid = selection.members.firstOrNull()
            ?: return Decision(false, "no candidates available this round", null)

        val currentTopGuid = pinnedMemberGuids.firstOrNull()

        if (currentTopGuid == null) {
            // Nothing pinned yet (e.g. first evaluation after a manual edit) —
            // adopt the new selection, there is no "current" to protect against
            // flapping away from.
            return Decision(true, "no member currently pinned", newTopGuid)
        }

        if (newTopGuid == currentTopGuid) {
            return Decision(false, "top pick unchanged ($currentTopGuid)", newTopGuid)
        }

        val elapsedSinceLastReload = (now - lastReloadTime).coerceAtLeast(0L)
        if (lastReloadTime > 0L && elapsedSinceLastReload < config.cooldownMillis) {
            return Decision(
                false,
                "cooldown active (${elapsedSinceLastReload}ms < ${config.cooldownMillis}ms)",
                newTopGuid,
            )
        }

        val newTopScore = selection.ranked.firstOrNull { it.guid == newTopGuid }?.finalScore
        val currentTopScore = selection.ranked.firstOrNull { it.guid == currentTopGuid }?.finalScore

        if (newTopScore == null) {
            // Should not happen (newTopGuid came from selection.members, which
            // is derived from selection.ranked) but never trust that silently.
            return Decision(false, "new top pick has no score, refusing to switch blind", newTopGuid)
        }

        if (currentTopScore == null) {
            // The currently pinned server dropped out of this round's ranking
            // entirely (e.g. it was hard-excluded after repeated failures, or
            // removed from the pool) — nothing to compare against, so any
            // ranked alternative is strictly better than an unranked unknown.
            return Decision(true, "currently pinned server no longer ranked", newTopGuid)
        }

        val requiredScore = currentTopScore * (1.0 + config.improvementThreshold)
        if (newTopScore < requiredScore) {
            return Decision(
                false,
                "improvement too small (%.3f vs required %.3f)".format(newTopScore, requiredScore),
                newTopGuid,
            )
        }

        return Decision(
            true,
            "meaningful improvement (%.3f -> %.3f)".format(currentTopScore, newTopScore),
            newTopGuid,
        )
    }

    /**
     * Runs the periodic re-evaluation loop for one live Auto-mode session.
     * Callers own the lifecycle: launch this in whatever scope tracks the
     * VPN session (see CoreServiceManager's trafficMonitorJob for the
     * existing, identical pattern this mirrors) and cancel the returned
     * [kotlinx.coroutines.Job] on disconnect.
     *
     * Each tick is cheap by construction: [AutoEngine.selectCandidates]
     * itself skips network probing entirely when its own health cache is
     * still fresh, so waking up every [MonitorConfig.reevaluationIntervalMillis]
     * does not imply frequent testing — only [evaluate]'s cooldown/threshold
     * gate how often a reload can actually happen.
     *
     * @param resolveSubRemarks Supplies the subscription's display name for
     *   [com.v2ray.ang.handler.AngConfigManager.createOrUpdateSmartPolicyGroup]'s
     *   description field. Passed as a lambda rather than a fixed value so a
     *   subscription rename between ticks is picked up without restarting
     *   the monitor.
     * @param sampleThroughputKbps Real (download, upload) kbps measured for
     *   the session since the last call, given how many milliseconds
     *   elapsed since then — see CoreServiceManager.sampleRecentThroughputKbps.
     *   Defaults to always-null so callers that don't wire it up (e.g. tests)
     *   simply skip the throughput signal rather than needing a fake.
     * @param onReload Invoked after a new selection has been pinned, so the
     *   caller can actually make it take effect (e.g. CoreServiceManager's
     *   own core-restart). Not called on ticks that don't trigger a switch.
     */
    fun launchIn(
        scope: CoroutineScope,
        context: Context,
        subscriptionId: String,
        resolveSubRemarks: () -> String,
        config: MonitorConfig = MonitorConfig(),
        sampleThroughputKbps: (elapsedMillis: Long) -> Pair<Double, Double>? = { null },
        onReload: suspend () -> Unit,
    ): Job {
        return scope.launch {
            var lastReloadTime = 0L
            var lastTickTime = System.currentTimeMillis()
            while (isActive) {
                delay(config.reevaluationIntervalMillis)
                val now = System.currentTimeMillis()
                val elapsedMillis = (now - lastTickTime).coerceAtLeast(0L)
                lastTickTime = now
                try {
                    val smartGuid = AngConfigManager.findSmartPolicyGroupGuid(subscriptionId)
                    val smartConfig = smartGuid?.let { MmkvManager.decodeServerConfig(it) }
                    if (smartConfig == null) {
                        LogUtil.w(
                            AppConfig.TAG,
                            "AutoEngineSessionMonitor: no SMART group pinned for '$subscriptionId', skipping tick",
                        )
                        continue
                    }

                    val pinnedMembers = smartConfig.policyGroupMemberGuids
                        ?.split(",")
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        ?: emptyList()

                    // Fold in the real throughput signal for the currently-pinned
                    // top pick BEFORE this tick's re-ranking, so a "ping succeeds,
                    // no data flows" pattern can actually influence this same
                    // round's score rather than only the next one.
                    pinnedMembers.firstOrNull()?.let { topGuid ->
                        sampleThroughputKbps(elapsedMillis)?.let { (downloadKbps, uploadKbps) ->
                            val existing = MmkvManager.decodeServerHealthRecord(topGuid)
                                ?: ServerHealthRecord(guid = topGuid)
                            val recentPingSuccess = existing.consecutiveFailures == 0
                            var updated = HealthRecordUpdater.recordThroughput(existing, downloadKbps, uploadKbps, now)
                            updated = HealthRecordUpdater.recordThroughputAnomalySample(
                                record = updated,
                                downloadKbps = downloadKbps,
                                recentPingSuccess = recentPingSuccess,
                            )
                            MmkvManager.encodeServerHealthRecord(topGuid, updated)
                        }
                    }

                    val selection = AutoEngine.selectCandidates(context, subscriptionId, config.engineConfig)
                    val decision = evaluate(pinnedMembers, selection, lastReloadTime, now, config)

                    LogUtil.i(AppConfig.TAG, "AutoEngineSessionMonitor: ${decision.reason}")

                    if (decision.shouldReload) {
                        val subRemarks = resolveSubRemarks()
                        AngConfigManager.createOrUpdateSmartPolicyGroup(
                            subscriptionId,
                            subRemarks,
                            autoSelection = selection,
                        )
                        lastReloadTime = now
                        onReload()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "AutoEngineSessionMonitor: tick failed", e)
                }
            }
        }
    }
}
