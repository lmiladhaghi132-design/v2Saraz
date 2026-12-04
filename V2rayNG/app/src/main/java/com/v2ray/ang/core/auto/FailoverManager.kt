package com.v2ray.ang.core.auto

/** Fast failover controller with a hard verification budget and stale-sample guard. */
class FailoverManager(private val cfg: FailoverConfig = FailoverConfig()) {
    class Attempt(
        val failed: String,
        val reason: String,
        val startedAt: Long,
        var deadline: Long,
    ) {
        val verifying = LinkedHashSet<String>()
        val failedCandidates = LinkedHashSet<String>()
        var retryAt: Long = 0L
    }

    sealed class Step {
        object None : Step()
        object Wait : Step()
        data class Verify(val guids: List<String>) : Step()
        data class Switch(val to: String, val reason: String) : Step()
        data class Exhausted(val failedCandidates: Int) : Step()
    }

    var attempt: Attempt? = null
        private set
    private val failoverTimes = ArrayDeque<Long>()
    private var lastFailoverAt = Long.MIN_VALUE / 4

    fun canStart(now: Long): Boolean = cfg.enabled && attempt == null && now - lastFailoverAt >= cfg.minSpacingMs

    fun begin(failed: String, reason: String, now: Long) {
        attempt = Attempt(failed, reason, now, now + cfg.maxRecoveryTimeMs)
        lastFailoverAt = now
        failoverTimes.add(now)
        while (failoverTimes.isNotEmpty() && now - failoverTimes.first() > cfg.stormWindowMs) failoverTimes.removeFirst()
    }

    fun cancel() { attempt = null }

    fun onCandidateFailed(guid: String) {
        attempt?.let {
            it.verifying.remove(guid)
            it.failedCandidates.add(guid)
        }
    }

    fun onCandidateVerified(guid: String) { attempt?.verifying?.remove(guid) }

    fun onFinished(now: Long) {
        attempt = null
        lastFailoverAt = now
        while (failoverTimes.isNotEmpty() && now - failoverTimes.first() > cfg.stormWindowMs) failoverTimes.removeFirst()
    }

    fun inStorm(now: Long): Boolean {
        while (failoverTimes.isNotEmpty() && now - failoverTimes.first() > cfg.stormWindowMs) failoverTimes.removeFirst()
        return failoverTimes.size >= cfg.stormThreshold
    }

    fun rearm(now: Long) {
        val a = attempt ?: return
        a.verifying.clear()
        val stormDelay = if (inStorm(now)) maxOf(cfg.retryWhenNoCandidateMs, 5_000L) else cfg.retryWhenNoCandidateMs
        a.retryAt = now + stormDelay
        a.deadline = a.retryAt + cfg.maxRecoveryTimeMs
    }

    fun nextWakeInMs(now: Long): Long = attempt?.let {
        when {
            now < it.retryAt -> it.retryAt - now
            it.verifying.isNotEmpty() -> maxOf(0L, it.deadline - now)
            else -> 0L
        }
    } ?: Long.MAX_VALUE

    fun step(now: Long, candidates: List<RankedNode>): Step {
        val a = attempt ?: return Step.None
        if (now < a.retryAt) return Step.Wait

        val usable = candidates.filter { it.guid != a.failed && it.guid !in a.failedCandidates }
        if (usable.isEmpty()) return Step.Exhausted(a.failedCandidates.size)

        fun fresh(n: RankedNode) = n.state == NodeState.HEALTHY && n.lastOutcomeOk && n.liveSamples >= 2 && now - n.lastSampleAt <= cfg.freshSampleMs
        fun usableStale(n: RankedNode) = n.state == NodeState.HEALTHY && n.lastOutcomeOk && now - n.lastSampleAt <= cfg.staleSampleMaxMs

        val top = usable.first()
        if (fresh(top)) return Step.Switch(top.guid, "fresh healthy standby (score %.0f)".format(top.score))

        if (now >= a.deadline) {
            val stale = usable.firstOrNull(::usableStale)
            if (stale != null) return Step.Switch(stale.guid, "verification budget exhausted; most recent healthy candidate (score %.0f)".format(stale.score))
            return Step.Exhausted(a.failedCandidates.size)
        }

        val room = cfg.verifyFanout.coerceAtLeast(1) - a.verifying.count { it in usable.map { n -> n.guid } }
        val toVerify = usable
            .filter { !fresh(it) && it.guid !in a.verifying }
            .take(room.coerceAtLeast(0))
        if (toVerify.isNotEmpty()) {
            a.verifying.addAll(toVerify.map { it.guid })
            return Step.Verify(toVerify.map { it.guid })
        }
        return Step.Wait
    }
}
