package com.v2ray.ang.core.auto.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.auto.AutoLiveFreeze
import com.v2ray.ang.core.auto.BootstrapSweep
import com.v2ray.ang.core.auto.LiveMemberSelector
import com.v2ray.ang.core.auto.NodeSnapshot
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.isGroupType
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Owns the per-subscription Auto policy-group and its persisted best-first ordering. */
object AutoGroupManager {
    const val REMARKS = "SMART"
    const val MEMBER_TAG_PREFIX = "${AppConfig.TAG_PROXY}-${AppConfig.TAG_PROXY}-"
    private const val SNAPSHOT_FRESH_MS = 30 * 60_000L

    /** Selectable "max live members" values; 0 = all (default, behaviour unchanged). */
    val ALLOWED_LIVE_LIMITS = listOf(0, 10, 20, 50, 100)
    private const val RECENT_FAILURE_MS = 10 * 60_000L
    private const val WIDE_SWEEP_BUDGET_MS = 2_500L // per batch
    private const val WIDE_SWEEP_THREADS = 32
    private const val WIDE_SWEEP_TOTAL_MS = 5_000L
    private const val WIDE_SWEEP_MAX_BATCHES = 4
    private const val WIDE_SWEEP_MIN_BATCH_MS = 300L

    /**
     * Live-member limit of the CURRENT session. Set once by CoreServiceManager when a session starts (not on
     * reload), so a change made in Settings while connected only applies to the next connection, even though
     * network handovers rebuild the Core config. 0 = all.
     */
    @Volatile var sessionLiveLimit: Int = 0

    /** Persisted user choice; anything unknown or malformed means 0 (all). */
    fun savedLiveLimit(): Int {
        val v = MmkvManager.decodeSettingsString(AppConfig.PREF_AUTO_LIVE_LIMIT, "0")?.trim()?.toIntOrNull() ?: 0
        return if (v in ALLOWED_LIVE_LIMITS) v else 0
    }

    fun memberTag(guid: String) = MEMBER_TAG_PREFIX + guid
    fun guidFromTag(tag: String): String? =
        if (tag.startsWith(MEMBER_TAG_PREFIX)) tag.removePrefix(MEMBER_TAG_PREFIX).takeIf { it.isNotBlank() } else null

    fun isAutoManaged(p: ProfileItem): Boolean =
        p.configType == EConfigType.POLICYGROUP && p.autoManaged == true

    private fun isLegacyAutoShape(p: ProfileItem): Boolean =
        p.configType == EConfigType.POLICYGROUP &&
            p.autoManaged != false &&
            p.remarks == REMARKS &&
            !p.policyGroupSubscriptionId.isNullOrBlank() &&
            p.policyGroupType.orEmpty().isBlank() &&
            p.policyGroupFilter.orEmpty().isBlank() &&
            p.policyGroupTestOutbounds == false &&
            !p.policyGroupMemberGuids.isNullOrBlank()

    /**
     * True when this profile would generate TLS `allowInsecure: true`, which current
     * Xray-core rejects outright ("The feature \"allowInsecure\" has been removed..."),
     * failing the whole Auto config. Such nodes are kept in the user's list (and can
     * still be tried individually) but never enter the Auto pool/group.
     */
    fun wouldEmitAllowInsecure(p: ProfileItem): Boolean =
        p.insecure == true && p.pinnedCA256.isNullOrEmpty() &&
            !p.security.isNullOrBlank()

    /**
     * True when this XHTTP profile's `extra` carries a downloadSettings the core
     * cannot build (not an object, no usable address/port, or combined with
     * stream-one mode, which the core rejects). Type mismatches inside extra
     * (e.g. string-typed scMaxBufferedPosts) are converted during config
     * generation and do not exclude a node; only structurally broken
     * downloadSettings do. Such nodes stay in the user's list but never enter
     * the Auto pool/group, so one bad node can't fail the whole Auto config.
     */
    fun hasBrokenXhttpDownload(p: ProfileItem): Boolean {
        if (!p.network.equals("xhttp", ignoreCase = true) || p.xhttpExtra.isNullOrBlank()) return false
        val extra = JsonUtil.parseString(p.xhttpExtra) ?: return false
        val download = extra.get("downloadSettings") ?: return false
        if (!download.isJsonObject) return true
        if (p.xhttpMode.equals("stream-one", ignoreCase = true)) return true
        val obj = download.asJsonObject
        val address = obj.get("address")?.takeIf { it.isJsonPrimitive }?.asString
        val port = obj.get("port")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.toIntOrNull()
        return address.isNullOrBlank() || port == null || port !in 1..65535
    }

    fun isEligible(p: ProfileItem): Boolean {
        val server = p.server
        return server.isNotNullEmpty() &&
            (Utils.isPureIpAddress(server!!) || Utils.isValidUrl(server)) &&
            !p.configType.isGroupType() &&
            !wouldEmitAllowInsecure(p) &&
            !hasBrokenXhttpDownload(p)
    }

    // ---- Core-rejected cache: the one general Auto rule ----
    // Xray-core has no offline validate API in the stock libv2ray AAR, and one
    // build-invalid outbound fails the WHOLE config start. So instead of a
    // hand-written rule per problem (allowInsecure, broken XHTTP, ...), any
    // member the core itself rejects at Auto start is dropped from the pool
    // and remembered here, keyed by a hash of its stored profile: editing the
    // config or a subscription update changing it invalidates the entry and
    // the node gets a fresh chance. The stored config is never deleted and
    // stays usable individually. Validation is the start attempt itself, so
    // it costs no network data and never blocks the UI.
    private const val PREF_CORE_REJECTED = "pref_auto_core_rejected"

    private fun profileHash(p: ProfileItem): String {
        val json = JsonUtil.toJson(p).orEmpty()
        return MessageDigest.getInstance("SHA-256").digest(json.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** guid -> profile hash at rejection time. Reason is logged, not stored. */
    private fun coreRejected(): MutableMap<String, String> {
        val raw = MmkvManager.decodeSettingsString(PREF_CORE_REJECTED).orEmpty()
        val map = mutableMapOf<String, String>()
        for (line in raw.lineSequence()) {
            val parts = line.split("|", limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank()) map[parts[0]] = parts[1]
        }
        return map
    }

    fun isCoreRejected(guid: String, p: ProfileItem): Boolean {
        val hash = coreRejected()[guid] ?: return false
        return hash == profileHash(p)
    }

    fun coreRejectedCount(): Int = coreRejected().size

    /** Records [guid] as rejected by the core; returns true if newly recorded. */
    fun markCoreRejected(guid: String, reason: String?): Boolean {
        val profile = MmkvManager.decodeServerConfig(guid) ?: return false
        val map = coreRejected()
        val hash = profileHash(profile)
        if (map[guid] == hash) return false
        map[guid] = hash
        MmkvManager.encodeSettings(PREF_CORE_REJECTED, map.entries.joinToString("\n") { "${it.key}|${it.value}" })
        LogUtil.w(AppConfig.TAG, "Auto: core rejected ${profile.remarks} ($guid), excluded from Auto pool: ${reason?.take(300)}")
        return true
    }

    /**
     * The member guid named in a core start error, e.g.
     * "failed to build outbound config with tag proxy-proxy-<guid>".
     * Only guids actually in [candidates] match, longest first so a guid that
     * is a prefix of another cannot steal the match.
     */
    fun rejectedGuidFromError(error: String?, candidates: Collection<String>): String? {
        if (error.isNullOrBlank() || candidates.isEmpty()) return null
        return candidates.sortedByDescending { it.length }
            .firstOrNull { error.contains(memberTag(it)) }
    }

    fun memberGuids(p: ProfileItem): List<String> =
        p.policyGroupMemberGuids?.split(",")?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()

    /**
     * Members that go into the live Core config. With [sessionLiveLimit] = 0 (or a limit not smaller than the
     * list) this is exactly [memberGuids]. Otherwise the best-first list is cut to the limit, nodes with a
     * recent failure ranking last. The stored list is never changed.
     *
     * On a reload inside a running limited session ([AutoLiveFreeze.current] set by CoreServiceManager) the set
     * the Auto session already tracks is kept: only members that left the pool are dropped, none are added.
     * If none of them is left, the normal selection applies.
     */
    fun liveMembers(p: ProfileItem): List<String> {
        // Drop stale members that would emit allowInsecure or carry a broken XHTTP
        // downloadSettings (stored before they were excluded from the pool), so an
        // old group can never crash the core either.
        val raw = memberGuids(p).filter { guid ->
            val member = MmkvManager.decodeServerConfig(guid)
            member == null || (!wouldEmitAllowInsecure(member) && !hasBrokenXhttpDownload(member) && !isCoreRejected(guid, member))
        }
        val limit = sessionLiveLimit
        if (limit <= 0) return raw
        AutoLiveFreeze.current()?.let { frozen ->
            val kept = AutoLiveFreeze.restrictTo(frozen, raw)
            if (kept.isNotEmpty()) {
                if (kept.size != frozen.size) {
                    LogUtil.w(AppConfig.TAG, "Auto: reload keeps ${kept.size}/${frozen.size} live members (the rest left the pool)")
                }
                return kept
            }
            LogUtil.w(AppConfig.TAG, "Auto: running live set is no longer in the pool; selecting a new one")
        }
        if (limit >= raw.size) return raw
        val all = raw.distinct()
        val now = System.currentTimeMillis()
        val failed = all.filterTo(HashSet()) { g ->
            MmkvManager.decodeAutoSnapshot(g)?.let { now - it.lastFailureMs in 0..RECENT_FAILURE_MS } == true
        }
        return LiveMemberSelector.selectLive(all, failed, limit)
    }

    /**
     * Number of Auto-eligible servers in the subscription the user is looking at: the one selected on the main
     * screen, else the subscription of the selected Auto group. 0 = unknown (the current subscription has no
     * Auto pool, e.g. the "All" tab). Decodes profiles: call off the main thread.
     */
    fun currentPoolSize(): Int {
        val tabId = MmkvManager.decodeSettingsString(AppConfig.CACHE_SUBSCRIPTION_ID, "").orEmpty()
        if (tabId.isNotBlank()) {
            val n = poolGuids(tabId).size
            if (n > 0) return n
        }
        val selected = MmkvManager.getSelectServer()?.let(MmkvManager::decodeServerConfig)
        if (selected != null && isAutoManaged(selected)) {
            val subId = selected.policyGroupSubscriptionId.orEmpty()
            if (subId.isNotBlank()) return poolGuids(subId).size
        }
        return 0
    }

    fun poolGuids(subscriptionId: String): List<String> =
        MmkvManager.decodeAllServerList().filter { guid ->
            val p = MmkvManager.decodeServerConfig(guid) ?: return@filter false
            val inScope = when {
                subscriptionId.isBlank() -> true
                // Servers without a subscription are stored with an empty subscriptionId and live in
                // the default group.
                subscriptionId == AppConfig.DEFAULT_SUBSCRIPTION_ID ->
                    p.subscriptionId.isBlank() || p.subscriptionId == AppConfig.DEFAULT_SUBSCRIPTION_ID
                else -> p.subscriptionId == subscriptionId
            }
            inScope && isEligible(p) && !isCoreRejected(guid, p)
        }

    fun find(subscriptionId: String): String? {
        val candidates = (MmkvManager.decodeServerList(subscriptionId) + MmkvManager.decodeServerList("")).distinct()
        candidates.firstOrNull { guid ->
            val c = MmkvManager.decodeServerConfig(guid)
            c != null && isAutoManaged(c) && c.policyGroupSubscriptionId == subscriptionId
        }?.let { return it }

        // One-time adoption of groups created by the pre-autoManaged implementation. The
        // additional shape checks avoid treating an arbitrary policy group merely named SMART
        // as an Auto group. Once adopted, the stable autoManaged flag is the only identity.
        for (guid in candidates) {
            val c = MmkvManager.decodeServerConfig(guid) ?: continue
            if (!isLegacyAutoShape(c) || c.policyGroupSubscriptionId != subscriptionId) continue
            c.autoManaged = true
            MmkvManager.encodeServerConfig(guid, c)
            LogUtil.i(AppConfig.TAG, "Auto group legacy SMART profile adopted as auto-managed: $guid")
            return guid
        }
        return null
    }

    fun refresh(subscriptionId: String, subRemarks: String): Boolean {
        if (subscriptionId.isBlank()) return false
        if (!MmkvManager.decodeSettingsBool("pref_smart_group_enabled", true)) {
            remove(subscriptionId)
            return false
        }
        val pool = poolGuids(subscriptionId)
        val existingGuid = find(subscriptionId)
        if (pool.isEmpty()) {
            // An Auto group without eligible nodes is unusable; it is created as soon as the
            // first node arrives (import, manual add or subscription update).
            if (existingGuid != null) remove(subscriptionId)
            return false
        }
        val config = existingGuid?.let(MmkvManager::decodeServerConfig) ?: ProfileItem.create(EConfigType.POLICYGROUP)
        config.remarks = REMARKS
        config.policyGroupType = ""
        config.policyGroupSubscriptionId = subscriptionId
        config.policyGroupFilter = ""
        config.policyGroupTestOutbounds = false
        config.policyGroupFallbackTag = null
        config.subscriptionId = subscriptionId
        config.autoManaged = true
        config.description = "Auto - $subRemarks"
        val previousMembers = existingGuid?.let { memberGuids(config) }.orEmpty()
        config.policyGroupMemberGuids = rankBySnapshots(pool).joinToString(",")

        val guid = MmkvManager.encodeServerConfig(existingGuid.orEmpty(), config)
        MmkvManager.pinServerConfig(guid)
        // A running Auto session still tracks the old members: tell it when some are gone.
        if (existingGuid != null && previousMembers.any { it !in pool }) notifyMembersRemoved(guid)
        LogUtil.i(AppConfig.TAG, "Auto group ${if (existingGuid == null) "created" else "updated"} for $subRemarks with ${memberGuids(config).size} eligible nodes")
        return existingGuid == null
    }

    fun remove(subscriptionId: String) {
        val guid = find(subscriptionId) ?: return
        MmkvManager.removeServer(guid, forceAutoRemoval = true)
        LogUtil.i(AppConfig.TAG, "Auto group removed for subscription $subscriptionId")
        notifyMembersRemoved(guid)
    }

    /** Tells the Auto runtime (service process) to re-read the group's members. A no-op when no session runs. */
    private fun notifyMembersRemoved(groupGuid: String) {
        runCatching { MessageHelper.sendMsg2Service(AngApplication.application, AppConfig.MSG_AUTO_MEMBERS_CHANGED, groupGuid) }
            .onFailure { LogUtil.w(AppConfig.TAG, "Auto: could not notify the runtime about removed members: ${it.message}") }
    }

    fun persistBestFirst(groupGuid: String, bestGuid: String) {
        val cfg = MmkvManager.decodeServerConfig(groupGuid) ?: return
        val members = memberGuids(cfg)
        if (bestGuid !in members || members.first() == bestGuid) return
        cfg.policyGroupMemberGuids = (listOf(bestGuid) + members.filter { it != bestGuid }).joinToString(",")
        MmkvManager.encodeServerConfig(groupGuid, cfg)
    }

    /**
     * Keep ALL eligible nodes in the Auto group. A bounded TCP sweep only changes ordering of
     * a small bootstrap sample; it never removes nodes from the live Core pool.
     */
    fun prepareForConnect(groupGuid: String, budgetMs: Long = 1_500) {
        val cfg = MmkvManager.decodeServerConfig(groupGuid) ?: return
        val subId = cfg.policyGroupSubscriptionId.orEmpty()
        val pool = poolGuids(subId)
        if (pool.isEmpty()) return
        val limit = sessionLiveLimit
        val widen = limit in 1 until pool.size
        val sampleCount = AutoPrefs.load().bootstrapSampleCount.coerceIn(1, pool.size)
        val now = System.currentTimeMillis()
        val members = memberGuids(cfg)
        val uniqueMembers = members.distinct()
        val fresh = uniqueMembers.count { g ->
            MmkvManager.decodeAutoSnapshot(g)?.let { now - it.lastSeenMs in 0..SNAPSHOT_FRESH_MS && it.ewmaRttMs >= 0 } == true
        }
        val membersValid = uniqueMembers.size == pool.size && pool.all { it in uniqueMembers }
        val requiredFresh = ((uniqueMembers.size + 1) / 2).coerceAtLeast(1)
        if (membersValid && fresh >= requiredFresh) return

        // A live limit smaller than the pool: "the N fastest" needs a sweep that goes on until N nodes answer.
        if (widen) {
            prepareLimited(cfg, groupGuid, pool, members, membersValid, limit, budgetMs)
            return
        }

        val bootstrap = rankBySnapshots(pool).take(sampleCount)
        val tcp = tcpSweep(bootstrap, budgetMs)
        val rankedBootstrap = bootstrap.sortedWith(compareBy<String> { g ->
            when {
                tcp[g] != null && tcp[g]!! >= 0 -> 0
                tcp.containsKey(g) -> 2
                MmkvManager.decodeAutoSnapshot(g)?.let { s -> s.ewmaRttMs >= 0 && s.lastFailureMs <= s.lastSeenMs } == true -> 1
                else -> 3
            }
        }.thenBy { g ->
            val s = MmkvManager.decodeAutoSnapshot(g)
            s?.ewmaRttMs?.takeIf { it >= 0 } ?: tcp[g]?.takeIf { it >= 0 }?.toDouble() ?: Double.MAX_VALUE
        })
        val ordered = rankedBootstrap + pool.filterNot { it in bootstrap }
        cfg.policyGroupMemberGuids = ordered.distinct().joinToString(",")
        MmkvManager.encodeServerConfig(groupGuid, cfg)
        LogUtil.i(AppConfig.TAG, "Auto: kept all ${ordered.size} eligible members; bootstrap-tested ${bootstrap.size}")
    }

    private fun rankBySnapshots(pool: List<String>, tieBreak: Map<String, Int>? = null): List<String> {
        val now = System.currentTimeMillis()
        val byQuality = compareBy<String> { g ->
            val s = MmkvManager.decodeAutoSnapshot(g)
            when {
                s == null || s.ewmaRttMs < 0 -> 1
                now - s.lastFailureMs in 0..10 * 60_000L -> 2
                else -> 0
            }
        }.thenBy { g ->
            MmkvManager.decodeAutoSnapshot(g)?.ewmaRttMs?.takeIf { it >= 0 } ?: Double.MAX_VALUE
        }
        // Optional: equal quality keeps the position stored in the group (limited-live mode only).
        return pool.sortedWith(if (tieBreak == null) byQuality else byQuality.thenBy { g -> tieBreak[g] ?: Int.MAX_VALUE })
    }

    /**
     * Limited-live mode ([sessionLiveLimit] < pool): sweep the ranked nodes batch by batch until `limit` of them
     * answer, within a time and a batch cap, on one shared executor. The stored order becomes reachable
     * (fastest first), untested, TCP-failed; the next connect starts from that order, so dead nodes stay behind.
     * Without an underlying network nothing is swept and the stored order is kept.
     */
    private fun prepareLimited(
        cfg: ProfileItem,
        groupGuid: String,
        pool: List<String>,
        members: List<String>,
        membersValid: Boolean,
        limit: Int,
        budgetMs: Long,
    ) {
        val position = members.distinct().withIndex().associate { it.value to it.index }
        val ranked = rankBySnapshots(pool, position)
        if (!hasUnderlyingNetwork()) {
            LogUtil.w(AppConfig.TAG, "Auto: no underlying network; sweep skipped, member order kept (limit $limit)")
            if (!membersValid) {
                cfg.policyGroupMemberGuids = ranked.joinToString(",")
                MmkvManager.encodeServerConfig(groupGuid, cfg)
            }
            return
        }

        val profiles = HashMap<String, ProfileItem>()
        fun profileOf(g: String): ProfileItem? = profiles[g] ?: MmkvManager.decodeServerConfig(g)?.also { profiles[g] = it }
        val perBatchMs = maxOf(budgetMs, WIDE_SWEEP_BUDGET_MS)
        val batchSize = maxOf(AutoPrefs.load().bootstrapSampleCount, limit * 2).coerceIn(1, WIDE_SWEEP_THREADS)
        val startedAt = System.nanoTime()
        val executor = Executors.newFixedThreadPool(WIDE_SWEEP_THREADS)
        val outcome = try {
            BootstrapSweep.run(
                ranked = ranked,
                limit = limit,
                batchSize = batchSize,
                maxBatches = WIDE_SWEEP_MAX_BATCHES,
                totalBudgetMs = maxOf(WIDE_SWEEP_TOTAL_MS, perBatchMs),
                batchBudgetMs = perBatchMs,
                minBatchMs = WIDE_SWEEP_MIN_BATCH_MS,
                clock = { System.nanoTime() / 1_000_000L },
                isTestable = { g -> profileOf(g)?.let { isTcpTestable(it) } == true },
            ) { batch, batchBudgetMs, need ->
                val timeoutMs = (batchBudgetMs - 200).toInt().coerceAtLeast(300)
                val completion = ExecutorCompletionService<Pair<String, Long>>(executor)
                val futures = batch.map { g ->
                    val p = profileOf(g)
                    completion.submit(Callable {
                        g to if (p == null) BootstrapSweep.FAILED
                        else runCatching {
                            SpeedtestManager.socketConnectTime(p.server.orEmpty(), p.serverPort.orEmpty().toInt(), timeoutMs)
                        }.getOrDefault(BootstrapSweep.FAILED)
                    })
                }
                // Returns as soon as `need` nodes answered; the rest are cancelled and stay untested.
                val t0 = System.nanoTime()
                val collected = BootstrapSweep.collect(batch, completion, futures, need, batchBudgetMs)
                LogUtil.d(
                    AppConfig.TAG,
                    "Auto: sweep batch of ${batch.size}: ${collected.answers.size} answered, " +
                        "${collected.answers.values.count { it >= 0 }} reachable, early=${collected.closedEarly}, " +
                        "${(System.nanoTime() - t0) / 1_000_000L} ms"
                )
                collected.answers
            }
        } finally {
            executor.shutdownNow()
        }

        val ordered = BootstrapSweep.order(ranked, outcome.tcp) { g ->
            MmkvManager.decodeAutoSnapshot(g)?.ewmaRttMs?.takeIf { it >= 0 }
        }
        cfg.policyGroupMemberGuids = ordered.distinct().joinToString(",")
        MmkvManager.encodeServerConfig(groupGuid, cfg)
        val reachable = outcome.tcp.values.count { it >= 0 }
        LogUtil.i(
            AppConfig.TAG,
            "Auto: kept all ${ordered.size} eligible members; limit $limit sweep: ${outcome.tcp.size} tested in " +
                "${outcome.batches} batch(es), $reachable reachable, stop=${outcome.stop}, ${(System.nanoTime() - startedAt) / 1_000_000L} ms"
        )
    }

    /** Same rules as [tcpSweep]: what a plain TCP connect can judge. */
    private fun isTcpTestable(p: ProfileItem): Boolean =
        !p.configType.isComplexType() &&
            p.configType != EConfigType.WIREGUARD &&
            p.alpn?.startsWith("h3") != true &&
            p.server.isNotNullEmpty() &&
            p.serverPort?.toIntOrNull() != null

    /**
     * False only when it is certain that no non-VPN network with Internet capability exists. It does not
     * require VALIDATED (captive-portal checks often fail where the Internet works) and fails open: any
     * error means "assume there is a network".
     */
    private fun hasUnderlyingNetwork(): Boolean = runCatching {
        val cm = AngApplication.application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching true
        @Suppress("DEPRECATION")
        cm.allNetworks.any { n ->
            val caps = cm.getNetworkCapabilities(n)
            caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
    }.getOrDefault(true)

    private fun tcpSweep(pool: List<String>, budgetMs: Long): Map<String, Long> {
        if (pool.isEmpty()) return emptyMap()
        val executor = Executors.newFixedThreadPool(minOf(8, pool.size))
        try {
            val tasks = pool.mapNotNull { g ->
                val p = MmkvManager.decodeServerConfig(g) ?: return@mapNotNull null
                val testable = !p.configType.isComplexType() &&
                    p.configType != EConfigType.WIREGUARD &&
                    p.alpn?.startsWith("h3") != true &&
                    p.server.isNotNullEmpty() &&
                    p.serverPort?.toIntOrNull() != null
                if (!testable) null else Callable {
                    g to SpeedtestManager.socketConnectTime(
                        p.server.orEmpty(),
                        p.serverPort.orEmpty().toInt(),
                        (budgetMs - 200).toInt().coerceAtLeast(300),
                    )
                }
            }
            val out = HashMap<String, Long>()
            executor.invokeAll(tasks, budgetMs, TimeUnit.MILLISECONDS).forEach { f ->
                if (f.isDone && !f.isCancelled) runCatching { f.get() }.getOrNull()?.let { out[it.first] = it.second }
            }
            return out
        } finally {
            executor.shutdownNow()
        }
    }
}

object AutoBuildInfo {
    class Info(val liveGuids: List<String>, val balancerTag: String)
    private val holder = ThreadLocal<Info?>()
    fun clear() = holder.remove()
    fun publish(info: Info) = holder.set(info)
    fun take(): Info? = holder.get().also { holder.remove() }
}
