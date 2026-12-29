package com.v2ray.ang.core.auto.runtime

import android.app.Service
import android.os.SystemClock
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.core.auto.*
import com.v2ray.ang.dto.OutboundTrafficStat
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

/** Android/Xray I/O shell around the pure AutoCore. */
object AutoRuntime {
    class LiveInfo(
        val apiPort: Int,
        val liveGuids: List<String>,
        val balancerTag: String,
        val probePorts: Map<String, Int>,
        val probeAuth: Map<String, AutoApiConfig.ProbeAuth>,
    )

    private sealed class Event {
        data class ProbeDone(val r: ProbeResult) : Event()
        data class Traffic(val map: Map<String, TrafficDelta>, val tickMs: Long) : Event()
        object NetworkChanged : Event()
        data class Offline(val offline: Boolean) : Event()
        data class Screen(val on: Boolean) : Event()
        data class CoreRestarted(val info: LiveInfo?) : Event()
        data class PowerSave(val on: Boolean) : Event()
        object Republish : Event()
        data class MembersChanged(val members: List<String>) : Event()
        object ProbeSlotFreed : Event()
    }

    private class Session(
        val service: Service,
        val groupGuid: String,
        val core: AutoCore,
        val prober: NodeProber,
        val publishLabel: (String?) -> Unit,
    ) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val channel = Channel<Event>(Channel.UNLIMITED)
        val probeJobs = HashMap<String, Job>()
        var job: Job? = null
        @Volatile var info: LiveInfo? = null
        var controller: LiveBalancerController? = null
        var liveOk = false
        var lastPublishKey = ""
        var switchAtMs = -1L
        var switchWallMs = 0L
        var loggedDegraded = false
        var lastPublishAt = 0L
        var lastPersistAt = 0L
        var lastDiagAt = 0L
        var probesDone = 0
        var probesOk = 0
        var lastVerifyAt = 0L
        var lastLiveRecoveryAt = 0L
        var lastLabel: String? = null
        /** True between a Core stop and the next start: no API calls / probes can succeed. */
        @Volatile var coreDown = false
    }

    @Volatile private var session: Session? = null

    const val BUILD = "auto-lowload-r5"

    fun now(): Long = SystemClock.elapsedRealtime()
    fun currentBestGuid(): String? = session?.core?.bestNode
    fun isOffline(): Boolean = session?.core?.isOffline() == true

    /** Live members of the running Auto session for [groupGuid], or null when there is none. Read-only. */
    fun liveGuidsOf(groupGuid: String): List<String>? = session?.takeIf { it.groupGuid == groupGuid }?.info?.liveGuids

    /**
     * Debug dump of the probe/failover counters (since session start + per day), or null when Auto is not
     * running. Safe to call from any thread; values are diagnostic and may be a tick stale.
     */
    fun debugCounters(): String? = session?.let { it.core.counters.report(now()) }

    @Synchronized
    fun onCoreStarted(service: Service, groupGuid: String, info: LiveInfo?, publishLabel: (String?) -> Unit) {
        val s = session
        if (s != null && s.groupGuid == groupGuid) {
            if (info == null || info.liveGuids.isEmpty()) {
                // The new Core has no Auto surface at all: never keep talking to the old one.
                LogUtil.w(AppConfig.TAG, "Auto: restarted Core has no live members; Auto runtime stopped")
                stop()
                return
            }
            // Update the endpoint SYNCHRONOUSLY, not only via the event queue: recovery code reads
            // s.info and must never keep calling the API port of the previous Core.
            LogUtil.w(AppConfig.TAG, "Auto[$BUILD]: Core restarted, API port ${s.info?.apiPort} -> ${info.apiPort}, ${info.liveGuids.size} members")
            s.info = info
            s.prober.setEndpoints(info.probePorts, info.probeAuth)
            s.lastLiveRecoveryAt = 0L
            s.coreDown = false
            s.channel.trySend(Event.CoreRestarted(info))
            return
        }
        stop()
        val cfg = AutoPrefs.load()
        if (!cfg.enabled || info == null || info.liveGuids.isEmpty() || info.apiPort <= 0 || info.probePorts.isEmpty()) {
            if (info != null && info.liveGuids.isNotEmpty()) {
                LogUtil.w(AppConfig.TAG, "Auto: live control/probe surface unavailable; Auto runtime not started")
            }
            return
        }
        val ns = Session(service, groupGuid, AutoCore(cfg), NodeProber(service, cfg.health.probeMode == ProbeMode.WARM), publishLabel)
        ns.info = info
        LogUtil.w(AppConfig.TAG, "Auto[$BUILD]: probeMode=${cfg.health.probeMode}")
        // Step 3b: best-node changes, detector raise/clear reasons and budget refills go to the same Auto log tag (observability only).
        ns.core.logSink = { LogUtil.w(AppConfig.TAG, "Auto[$BUILD]: $it") }
        ns.prober.setEndpoints(info.probePorts, info.probeAuth)
        session = ns
        // Real device state at session start (the pure core assumes screen on / no battery saver).
        runCatching {
            val pm = service.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
            if (pm != null) {
                if (!pm.isInteractive) ns.channel.trySend(Event.Screen(false))
                if (pm.isPowerSaveMode) ns.channel.trySend(Event.PowerSave(true))
            }
        }
        LogUtil.w(AppConfig.TAG, "Auto[$BUILD]: new session, apiPort=${info.apiPort}, ${info.liveGuids.size} members")
        ns.job = ns.scope.launch { run(ns) }
        LogUtil.i(AppConfig.TAG, "Auto: started with ${info.liveGuids.size} eligible nodes, strategy=${cfg.strategy}, stableExit=${cfg.stableExit}")
    }

    @Synchronized
    fun stop() {
        val s = session ?: return
        session = null
        cancelProbes(s)
        // Not counted: stop() runs on a caller thread, and the counters are single-writer (Auto actor only).
        runCatching { persistSnapshots(s, count = false) }
        s.scope.cancel()
        s.prober.shutdown()
        s.publishLabel(null)
        MessageHelper.sendMsg2UI(s.service, AppConfig.MSG_AUTO_STATUS_UPDATE, "")
    }

    fun onTraffic(stats: List<OutboundTrafficStat>, tickMs: Long) {
        val s = session ?: return
        val up = HashMap<String, Long>()
        val down = HashMap<String, Long>()
        for (st in stats) {
            val g = AutoGroupManager.guidFromTag(st.tag) ?: continue
            if (st.direction == AppConfig.UPLINK) up.merge(g, st.value, Long::plus)
            else if (st.direction == AppConfig.DOWNLINK) down.merge(g, st.value, Long::plus)
        }
        val keys = (up.keys + down.keys).distinct()
        if (keys.isNotEmpty()) s.channel.trySend(Event.Traffic(keys.associateWith { TrafficDelta(up[it] ?: 0, down[it] ?: 0) }, tickMs))
    }

    fun onNetworkChanged() { session?.channel?.trySend(Event.NetworkChanged) }
    fun onNetworkOffline(offline: Boolean) { session?.channel?.trySend(Event.Offline(offline)) }
    fun onScreen(on: Boolean) { session?.channel?.trySend(Event.Screen(on)) }
    fun onPowerSave(on: Boolean) { session?.channel?.trySend(Event.PowerSave(on)) }

    /** The Core is being stopped for a reload: its API/probe ports are about to disappear. */
    fun onCoreStopping() {
        val s = session ?: return
        s.coreDown = true
        s.liveOk = false
        s.controller = null
    }
    fun republish() { session?.channel?.trySend(Event.Republish) }

    /**
     * The members of [groupGuid] changed in storage (a node was deleted). Runs in the service process, called from the
     * service's message receiver. Re-reads the group; the Auto actor then forgets removed nodes and, when the active
     * one was among them, selects a new best. A group with no members left ends the session (same as a restarted Core
     * without live members).
     */
    fun onGroupMembersChanged(groupGuid: String) {
        val s = session?.takeIf { it.groupGuid == groupGuid } ?: return
        val members = MmkvManager.decodeServerConfig(groupGuid)?.let(AutoGroupManager::memberGuids).orEmpty()
        if (members.isEmpty()) {
            LogUtil.w(AppConfig.TAG, "Auto[$BUILD]: the group has no members left; Auto runtime stopped")
            stop()
            return
        }
        s.channel.trySend(Event.MembersChanged(members))
    }

    private suspend fun run(s: Session) {
        setupLive(s)
        val liveGuids = s.info!!.liveGuids
        val wallNow = System.currentTimeMillis()
        val snaps = liveGuids.mapNotNull { g -> MmkvManager.decodeAutoSnapshot(g)?.let { g to it } }.toMap()
        dispatch(s, s.core.start(liveGuids, liveGuids.first(), snaps, now(), wallNow))
        publish(s, true)

        while (s.scope.isActive) {
            val wait = s.core.nextWakeInMs(now())
            // Queued events always win over timers. withTimeoutOrNull(0) returns null WITHOUT looking
            // at the channel, so a scheduler that keeps asking for "wake now" would starve probe
            // results forever (card stuck on "Checking", CPU spinning). The 25ms floor also bounds
            // the worst case to 40 wake-ups per second.
            val event = s.channel.tryReceive().getOrNull() ?: if (wait >= Long.MAX_VALUE / 8) {
                s.channel.receive()
            } else {
                kotlinx.coroutines.withTimeoutOrNull(wait.coerceAtLeast(25L)) { s.channel.receive() }
            }
            val t = now()
            val actions = when (event) {
                null -> s.core.tick(t)
                is Event.ProbeDone -> {
                    s.probesDone++
                    if (event.r.failure == null) s.probesOk++
                    s.core.onProbeResult(event.r)
                }
                is Event.Traffic -> s.core.onTraffic(event.map, event.tickMs, t)
                is Event.NetworkChanged -> {
                    cancelProbes(s)
                    s.prober.invalidateConfigs()
                    s.core.onNetworkChanged(t)
                }
                is Event.Offline -> {
                    if (event.offline) cancelProbes(s)
                    s.core.setOffline(event.offline, t)
                }
                is Event.Screen -> s.core.setScreenOn(event.on, t)
                is Event.PowerSave -> s.core.setPowerSave(event.on, t)
                is Event.ProbeSlotFreed -> s.core.tick(t)
                is Event.Republish -> { s.lastPublishKey = ""; s.lastLabel = null; s.core.tick(t) }
                is Event.MembersChanged -> s.core.onMembersChanged(event.members, t)
                is Event.CoreRestarted -> {
                    cancelProbes(s)
                    s.info = event.info ?: s.info
                    // Before setupLive(): the balancer must not be pinned to a member that is no longer in the new Core.
                    s.info?.let { s.core.reconcileMembers(it.liveGuids, t) }
                    s.prober.setEndpoints(s.info?.probePorts.orEmpty(), s.info?.probeAuth.orEmpty())
                    setupLive(s)
                    LogUtil.w(AppConfig.TAG, "Auto[$BUILD]: CoreRestarted handled, apiPort=${s.info?.apiPort} liveControl=${s.liveOk}")
                    s.core.onCoreRestarted(t)
                }
            }
            dispatch(s, actions)
            recoverOrVerifyLiveControl(s, t)
            publish(s, false)
            if (t - s.lastDiagAt >= 30_000L) {
                s.lastDiagAt = t
                val st = s.core.status(t)
                LogUtil.w(
                    AppConfig.TAG,
                    "Auto[$BUILD]: status phase=${st.phase} best=${st.currentGuid?.take(6)} state=${st.currentState} " +
                        "lat=${st.latencyMs} healthy=${st.healthyCount}/${st.poolSize} failovers=${st.failovers} " +
                        "liveControl=${s.liveOk} probes=${s.probesOk}/${s.probesDone} api=${s.info?.apiPort}",
                )
                LogUtil.w(AppConfig.TAG, "Auto[$BUILD]: ${s.core.counters.summaryLine(t)}")
            }
            if (t - s.lastPersistAt > 30_000L) {
                persistSnapshots(s)
                s.lastPersistAt = t
            }
        }
    }

    private suspend fun dispatch(s: Session, first: List<AutoAction>) {
        val queue = ArrayDeque(first)
        while (queue.isNotEmpty()) {
            when (val action = queue.removeFirst()) {
                is AutoAction.Probe -> {
                    if (s.coreDown) {
                        s.core.onProbeDispatchSkipped(action.guid, action.generation, now())
                        continue
                    }
                    if (s.probeJobs.containsKey(action.guid)) {
                        s.core.onProbeDispatchSkipped(action.guid, action.generation, now())
                        continue
                    }
                    val job = s.scope.launch {
                        try {
                            val r = s.prober.probe(action.guid, action.timeoutMs, action.generation)
                            s.channel.trySend(Event.ProbeDone(r))
                        } catch (_: kotlinx.coroutines.CancellationException) {
                            // The core/network generation was invalidated. Do not synthesize a server failure.
                        } finally {
                            val current = coroutineContext[Job]
                            if (s.probeJobs[action.guid] === current) {
                                s.probeJobs.remove(action.guid)
                                s.channel.trySend(Event.ProbeSlotFreed)
                            }
                        }
                    }
                    s.probeJobs[action.guid] = job
                }
                is AutoAction.ApplyBest -> {
                    val ok = apply(s, action.guid)
                    LogUtil.i(AppConfig.TAG, "Auto: ${action.kind} -> ${label(action.guid)} ok=$ok (${action.reason})")
                    queue.addAll(s.core.onSwitchApplied(action.guid, ok, now()))
                    if (ok) AutoGroupManager.persistBestFirst(s.groupGuid, action.guid)
                }
            }
        }
    }

    private fun cancelProbes(s: Session) {
        // Keep canceled jobs in the map until their finally block runs. This prevents a
        // replacement probe for the same node from overlapping a still-canceling old call.
        s.probeJobs.values.toList().forEach { it.cancel() }
    }

    private fun setupLive(s: Session) {
        val info = s.info
        s.controller = null
        s.liveOk = false
        if (info != null && info.apiPort > 0) {
            val controller = LiveBalancerController(info.apiPort, info.balancerTag)
            val initial = s.core.bestNode ?: info.liveGuids.first()
            if (controller.selfTest(AutoGroupManager.memberTag(initial))) {
                s.controller = controller
                s.liveOk = true
            } else {
                LogUtil.w(AppConfig.TAG, "Auto: live RoutingService is not reachable in this Core session")
            }
        }
        s.core.setDisruptiveSwitching(!s.liveOk)
    }

    private fun recoverOrVerifyLiveControl(s: Session, t: Long) {
        if (s.core.isOffline() || s.coreDown) return
        if (s.liveOk) {
            if (t - s.lastVerifyAt >= 15_000L) {
                s.lastVerifyAt = t
                val best = s.core.bestNode
                if (best != null && s.controller?.currentOverrideTarget() != AutoGroupManager.memberTag(best)) {
                    val ok = s.controller?.overrideTarget(AutoGroupManager.memberTag(best)) == true
                    if (!ok) { s.liveOk = false; s.controller = null; s.core.setDisruptiveSwitching(true) }
                }
            }
            return
        }
        val info = s.info ?: return
        if (info.apiPort <= 0 || t - s.lastLiveRecoveryAt < 5_000L) return
        s.lastLiveRecoveryAt = t
        val controller = LiveBalancerController(info.apiPort, info.balancerTag)
        val best = s.core.bestNode ?: info.liveGuids.first()
        if (controller.selfTest(AutoGroupManager.memberTag(best))) {
            s.controller = controller
            s.liveOk = true
            s.lastVerifyAt = t
            s.core.setDisruptiveSwitching(false)
            LogUtil.i(AppConfig.TAG, "Auto: live RoutingService recovered")
        }
    }

    private fun apply(s: Session, guid: String): Boolean {
        val info = s.info
        val controller = s.controller
        if (s.liveOk && controller != null && info != null && guid in info.liveGuids) {
            if (controller.overrideTarget(AutoGroupManager.memberTag(guid))) return true
            s.liveOk = false
            s.controller = null
            s.core.setDisruptiveSwitching(true)
        }
        AutoGroupManager.persistBestFirst(s.groupGuid, guid)
        return CoreServiceManager.reloadForAuto()
    }

    private fun label(guid: String?): String? = guid?.let { MmkvManager.decodeServerConfig(it)?.remarks?.takeIf(String::isNotBlank) }

    private fun publish(s: Session, force: Boolean) {
        val t = now()
        val st = s.core.status(t)
        val key = listOf(st.phase, st.currentGuid, st.currentState, (st.latencyMs ?: -1) / 10, st.health, st.standbyGuid, st.failovers, st.globalDegraded, st.healthyCount, s.liveOk).joinToString("|")
        if (!force && key == s.lastPublishKey && t - s.lastPublishAt < 5_000L) return
        if (!force && t - s.lastPublishAt < 700L) return
        s.lastPublishKey = key
        s.lastPublishAt = t

        val ev = st.lastSwitch
        val wallNow = System.currentTimeMillis()
        // Stamp each switch once: recomputing the wall time on every publish shifted it by a few
        // milliseconds, which the UI read as a new switch (exit-IP re-check on each update).
        if (ev != null && ev.atMs != s.switchAtMs) {
            s.switchAtMs = ev.atMs
            s.switchWallMs = wallNow - (t - ev.atMs)
            LogUtil.w(AppConfig.TAG, "Auto[$BUILD]: switch kind=${ev.kind.name} from=${label(ev.from)} to=${label(ev.to)} reason=${ev.reason}")
        }
        if (st.globalDegraded != s.loggedDegraded) {
            s.loggedDegraded = st.globalDegraded
            LogUtil.w(AppConfig.TAG, "Auto[$BUILD]: " + if (st.globalDegraded) "network weak, keeping current server" else "network recovered")
        }
        val ui = AutoStatusUi(
            phase = st.phase.name,
            current = label(st.currentGuid),
            standby = label(st.standbyGuid),
            latencyMs = st.latencyMs,
            jitterMs = st.jitterMs,
            lossPercent = st.lossPercent,
            health = st.health.name,
            failovers = st.failovers,
            lastSwitchWallMs = if (ev != null) s.switchWallMs else 0L,
            lastSwitchFrom = label(ev?.from),
            lastSwitchTo = label(ev?.to),
            lastSwitchKind = ev?.kind?.name,
            lastSwitchReason = ev?.reason,
            networkDegraded = st.globalDegraded,
            healthyNodes = st.healthyCount,
            poolSize = st.poolSize,
            strategy = st.strategy.name,
            stableExit = st.stableExit,
            liveControl = s.liveOk,
        )
        if (ui.current != s.lastLabel) { s.lastLabel = ui.current; s.publishLabel(ui.current) }
        MessageHelper.sendMsg2UI(s.service, AppConfig.MSG_AUTO_STATUS_UPDATE, JsonUtil.toJson(ui))
    }

    private fun persistSnapshots(s: Session, count: Boolean = true) {
        val snaps = s.core.snapshots(now(), System.currentTimeMillis())
        snaps.forEach { (g, snap) -> MmkvManager.encodeAutoSnapshot(g, snap) }
        if (count) s.core.counters.onSnapshotWrite(now(), snaps.size)
    }
}
