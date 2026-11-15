package com.v2ray.ang.core.auto.runtime

import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.auto.NodeSnapshot
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.isGroupType
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Owns the per-subscription Auto policy-group and its persisted best-first ordering. */
object AutoGroupManager {
    const val REMARKS = "SMART"
    const val MEMBER_TAG_PREFIX = "${AppConfig.TAG_PROXY}-${AppConfig.TAG_PROXY}-"
    private const val SNAPSHOT_FRESH_MS = 30 * 60_000L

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

    fun isEligible(p: ProfileItem): Boolean {
        val server = p.server
        return server.isNotNullEmpty() &&
            (Utils.isPureIpAddress(server!!) || Utils.isValidUrl(server)) &&
            !p.configType.isGroupType()
    }

    fun memberGuids(p: ProfileItem): List<String> =
        p.policyGroupMemberGuids?.split(",")?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()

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
            inScope && isEligible(p)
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
        config.policyGroupMemberGuids = rankBySnapshots(pool).joinToString(",")

        val guid = MmkvManager.encodeServerConfig(existingGuid.orEmpty(), config)
        MmkvManager.pinServerConfig(guid)
        LogUtil.i(AppConfig.TAG, "Auto group ${if (existingGuid == null) "created" else "updated"} for $subRemarks with ${memberGuids(config).size} eligible nodes")
        return existingGuid == null
    }

    fun remove(subscriptionId: String) {
        val guid = find(subscriptionId) ?: return
        MmkvManager.removeServer(guid)
        LogUtil.i(AppConfig.TAG, "Auto group removed for subscription $subscriptionId")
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

    private fun rankBySnapshots(pool: List<String>): List<String> {
        val now = System.currentTimeMillis()
        return pool.sortedWith(compareBy<String> { g ->
            val s = MmkvManager.decodeAutoSnapshot(g)
            when {
                s == null || s.ewmaRttMs < 0 -> 1
                now - s.lastFailureMs in 0..10 * 60_000L -> 2
                else -> 0
            }
        }.thenBy { g ->
            MmkvManager.decodeAutoSnapshot(g)?.ewmaRttMs?.takeIf { it >= 0 } ?: Double.MAX_VALUE
        })
    }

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
