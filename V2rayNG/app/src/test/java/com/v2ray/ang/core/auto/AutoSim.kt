package com.v2ray.ang.core.auto

import java.util.PriorityQueue
import kotlin.random.Random

/**
 * Deterministic discrete-event harness around the real [AutoCore], mirroring what AutoRuntime does
 * (see AutoRuntime.run): queued events always win over timers, timers fire at core.nextWakeInMs with a 25 ms
 * floor, every Probe action completes after a modelled delay, ApplyBest is answered via onSwitchApplied.
 * The fake clock is the Long [now]; nothing here touches wall time or sleeps.
 */
class AutoSim(
    val cfg: AutoConfig = AutoConfig(health = HealthCheckConfig(jitterFraction = 0.0)),
    seed: Int = 1,
    private val applyOk: Boolean = true,
) {
    /** What a node does when probed: how long the probe takes and how it ends. */
    data class Resp(val durationMs: Long, val rttMs: Long?, val failure: FailureKind?)
    fun interface Model { fun respond(guid: String, issuedAt: Long, timeoutMs: Long): Resp }

    object Models {
        fun ok(rtt: Long) = Model { _, _, timeout -> if (rtt >= timeout) Resp(timeout, null, FailureKind.TIMEOUT) else Resp(rtt, rtt, null) }
        /** Black hole: every probe runs into its timeout. */
        fun dead() = Model { _, _, timeout -> Resp(timeout, null, FailureKind.TIMEOUT) }
        fun refused(afterMs: Long = 50) = Model { _, _, _ -> Resp(afterMs, null, FailureKind.REFUSED) }
        fun deadFrom(t: Long, rtt: Long) = Model { _, issued, timeout -> if (issued >= t) Resp(timeout, null, FailureKind.TIMEOUT) else if (rtt >= timeout) Resp(timeout, null, FailureKind.TIMEOUT) else Resp(rtt, rtt, null) }
    }

    data class ProbeRec(val issuedAt: Long, val doneAt: Long, val guid: String, val priority: Boolean, val timeoutMs: Long, val ok: Boolean, val state: NodeState)
    data class ApplyRec(val at: Long, val action: AutoAction.ApplyBest)

    val core = AutoCore(cfg, Random(seed))
    var now = 0L
        private set
    val probes = ArrayList<ProbeRec>()
    val applies = ArrayList<ApplyRec>()
    private val models = HashMap<String, Model>()
    private var default: Model = Models.ok(80)

    private sealed class Ev(val at: Long, val seq: Long) {
        class ProbeDone(at: Long, seq: Long, val r: ProbeResult) : Ev(at, seq)
        class External(at: Long, seq: Long, val f: () -> List<AutoAction>) : Ev(at, seq)
    }
    private var seq = 0L
    private val queue = PriorityQueue<Ev>(compareBy<Ev>({ it.at }, { it.seq }))

    fun model(guid: String, m: Model) { models[guid] = m }
    fun defaultModel(m: Model) { default = m }

    fun start(guids: List<String>, best: String?, snapshots: Map<String, NodeSnapshot> = emptyMap()) {
        dispatch(core.start(guids, best, snapshots, now))
    }

    /** Schedule an external stimulus (screen, traffic, passive evidence, network change ...) at an absolute time. */
    fun at(t: Long, f: AutoCore.() -> List<AutoAction>) { queue.add(Ev.External(t, seq++) { core.f() }) }
    fun screen(t: Long, on: Boolean) = at(t) { setScreenOn(on, t) }
    fun powerSave(t: Long, on: Boolean) = at(t) { setPowerSave(on, t) }
    fun passiveFailure(t: Long, guid: String, kind: FailureKind = FailureKind.RESET) = at(t) { onPassive(PassiveEvent.ConnectionFailure(guid, kind), t) }
    fun networkChanged(t: Long) = at(t) { onNetworkChanged(t) }
    fun traffic(t: Long, guid: String, up: Long, down: Long, tickMs: Long = 1_000) = at(t) { onTraffic(mapOf(guid to TrafficDelta(up, down)), tickMs, t) }
    fun trafficEvery(from: Long, to: Long, periodMs: Long, guid: String, up: Long, down: Long) {
        var t = from
        while (t <= to) { traffic(t, guid, up, down, periodMs); t += periodMs }
    }

    fun runFor(ms: Long) = runUntil(now + ms)

    fun runUntil(end: Long) {
        while (true) {
            val wake = core.nextWakeInMs(now)
            val timerAt = if (wake >= Long.MAX_VALUE / 8) Long.MAX_VALUE else now + wake.coerceAtLeast(25L)
            val evAt = queue.peek()?.at ?: Long.MAX_VALUE
            val t = minOf(timerAt, evAt)
            if (t > end) { now = end; return }
            now = maxOf(now, t)
            val actions = if (evAt <= timerAt) {
                when (val e = queue.poll()) {
                    is Ev.ProbeDone -> core.onProbeResult(e.r)
                    is Ev.External -> e.f()
                    null -> emptyList()
                }
            } else core.tick(now)
            dispatch(actions)
        }
    }

    private fun dispatch(first: List<AutoAction>) {
        val q = ArrayDeque(first)
        while (q.isNotEmpty()) {
            when (val a = q.removeFirst()) {
                is AutoAction.Probe -> {
                    val r = (models[a.guid] ?: default).respond(a.guid, now, a.timeoutMs)
                    val done = now + r.durationMs
                    probes.add(ProbeRec(now, done, a.guid, a.priority, a.timeoutMs, r.failure == null, core.stateOf(a.guid) ?: NodeState.UNKNOWN))
                    queue.add(Ev.ProbeDone(done, seq++, ProbeResult(a.guid, done, r.rttMs, r.failure, a.generation)))
                }
                is AutoAction.ApplyBest -> {
                    applies.add(ApplyRec(now, a))
                    q.addAll(core.onSwitchApplied(a.guid, applyOk, now))
                }
            }
        }
    }

    // ------------------------------------------------------------------ queries
    fun probesOf(guid: String, from: Long = 0, to: Long = Long.MAX_VALUE) = probes.count { it.guid == guid && it.issuedAt in from until to }
    fun probesIn(from: Long, to: Long) = probes.count { it.issuedAt in from until to }
    fun nodeIds(vararg g: String) = g.toList()
}
