package com.v2ray.ang.core

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.CoreConfigContext
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.BalancerStrategyType
import com.v2ray.ang.enums.CoreResolvedType
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.isGroupType
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils

/**
 * Build runtime context from the selected profile.
 *
 * All outbound type analysis is completed here for both the selected profile
 * and routing targets. A CUSTOM ("Custom Tag") profile selected directly as
 * the active profile is returned immediately without entering the normal
 * analysis flow — CoreConfigManager builds its runtime config straight from
 * its raw JSON. When a CUSTOM profile instead appears as a member of a
 * policy group / routing target / fallback target, it is resolved like any
 * other single-node profile (see [resolveOutbound]) since CoreOutboundBuilder
 * can turn its raw config into one concrete outbound.
 */
object CoreConfigContextBuilder {

    /**
     * Load one profile and produce a fully analyzed context.
     *
     * Null is returned only when the selected profile cannot be loaded.
     */
    fun build(context: Context, guid: String): CoreConfigContext? {
        val config = MmkvManager.decodeServerConfig(guid) ?: return null

        // CUSTOM: return immediately — CoreConfigManager handles this path on its own.
        if (config.configType == EConfigType.CUSTOM) {
            return CoreConfigContext(context = context, guid = guid, isCustom = true)
        }

        // Step 1: Resolve the main outbound (always tag = TAG_PROXY).
        val primaryResolvedOutbound = resolveOutbound(AppConfig.TAG_PROXY, config)

        // Step 2: Resolve all non-builtin routing outbound tags.
        val routingResolvedOutbounds = resolveRoutingOutbounds()
        val resolvedOutbounds = listOf(primaryResolvedOutbound) + routingResolvedOutbounds
        val fallbackResolvedOutbounds = resolveFallbackOutbounds(resolvedOutbounds)
        val routingDomainRules = collectRoutingDomainRulesForDns()
        val routingRegion = calculateRoutingRegionForDns()

        return CoreConfigContext(
            context = context,
            guid = guid,
            resolvedOutbounds = resolvedOutbounds + fallbackResolvedOutbounds,
            routingRegion = routingRegion,
            routingDomainRules = routingDomainRules,
        )
    }

    /**
     * Resolve one outbound target into a normalized outbound entry.
     *
     * A CUSTOM ("Custom Tag") profile only skips the group/chain resolution
     * below — its own raw config is still a single concrete outbound
     * (CoreOutboundBuilder builds it from the profile's stored raw JSON), so
     * it resolves as NORMAL with itself as its one member. This lets a
     * Custom Tag profile be used anywhere a routing/fallback/policy-group
     * target can be used, the same as any other protocol type.
     */
    private fun resolveOutbound(tag: String, profile: ProfileItem): CoreConfigContext.ResolvedOutbound {
        val (resolvedProfiles, resolvedType) = when (profile.configType) {
            EConfigType.CUSTOM -> Pair(listOf(profile), CoreResolvedType.NORMAL)

            EConfigType.POLICYGROUP -> Pair(
                resolvePolicyGroupProfiles(profile),
                CoreResolvedType.POLICYGROUP,
            )

            EConfigType.PROXYCHAIN -> {
                val chainProfiles = resolveProxyChainProfiles(profile)
                val type = if (chainProfiles.size <= 1) CoreResolvedType.NORMAL else CoreResolvedType.PROXYCHAIN
                Pair(chainProfiles, type)
            }

            else -> {
                val chainProfiles = resolveProxyChainProfilesFromGroup(profile)
                val type = if (chainProfiles.size <= 1) CoreResolvedType.NORMAL else CoreResolvedType.PROXYCHAIN
                Pair(chainProfiles, type)
            }
        }

        return CoreConfigContext.ResolvedOutbound(
            tag = tag,
            profile = profile,
            resolvedProfiles = resolvedProfiles,
            resolvedType = resolvedType,
        )
    }

    /**
     * Collect and resolve non-builtin routing targets from enabled rules.
     *
     * Invalid or empty targets are skipped and handled by fallback logic later.
     */
    private fun resolveRoutingOutbounds(): List<CoreConfigContext.ResolvedOutbound> {
        val rulesetItems = MmkvManager.decodeRoutingRulesets() ?: return emptyList()
        val resolvedOutbounds = mutableListOf<CoreConfigContext.ResolvedOutbound>()
        val processedTags = mutableSetOf<String>()

        try {
            rulesetItems
                .filter { it.enabled }
                .mapNotNull { it.outboundTag.takeIf { tag -> tag.isNotBlank() } }
                .filter { tag -> tag !in AppConfig.BUILTIN_OUTBOUND_TAGS }
                .distinct()
                .forEach { tag ->
                    if (tag in processedTags) {
                        return@forEach
                    }
                    processedTags.add(tag)

                    try {
                        val profile = SettingsManager.getServerViaRemarks(tag) ?: run {
                            LogUtil.w(AppConfig.TAG, "Routing tag '$tag' has no matching profile — will fall back to proxy at routing time")
                            return@forEach
                        }
                        val resolvedOutbound = resolveOutbound(tag, profile)
                        if (resolvedOutbound.resolvedProfiles.isEmpty()) {
                            LogUtil.w(AppConfig.TAG, "Routing outbound '$tag' resolved to empty list, skipping")
                            return@forEach
                        }
                        resolvedOutbounds.add(resolvedOutbound)
                        LogUtil.d(AppConfig.TAG, "Resolved routing outbound: tag='$tag', type='${resolvedOutbound.resolvedType}', profiles=${resolvedOutbound.resolvedProfiles.size}")
                    } catch (e: Exception) {
                        LogUtil.e(AppConfig.TAG, "Failed to resolve routing outbound for tag '$tag', skipping", e)
                    }
                }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to resolve routing outbounds from rulesets", e)
        }

        return resolvedOutbounds
    }

    private fun resolvePolicyGroupProfiles(config: ProfileItem): List<ProfileItem> {
        try {
            val serverList = MmkvManager.decodeAllServerList()

            // AutoEngine-selected membership (Auto mode) overrides the legacy
            // subscription+filter scan below. This is intentionally read as a
            // snapshot: if every listed guid has since become invalid/removed,
            // memberFilteredIds falls through to empty and the code below
            // gracefully reverts to the legacy scan rather than producing a
            // policy group with zero members.
            val explicitMemberIds = config.policyGroupMemberGuids
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()

            val memberFilteredIds = if (explicitMemberIds.isNullOrEmpty()) {
                null
            } else {
                serverList.filter { it in explicitMemberIds }
            }

            val candidateIds = if (memberFilteredIds.isNullOrEmpty()) serverList else memberFilteredIds
            val usingExplicitMembers = !memberFilteredIds.isNullOrEmpty()

            return candidateIds
                .asSequence()
                .mapNotNull { id -> MmkvManager.decodeServerConfig(id) }
                .filter { profile ->
                    // Legacy subscription/filter matching only applies when we
                    // fell back to the full scan; an explicit AutoEngine member
                    // list is authoritative on its own.
                    usingExplicitMembers ||
                            config.policyGroupSubscriptionId.let { it.isNullOrBlank() || profile.subscriptionId == it }
                }
                .filter { profile ->
                    usingExplicitMembers ||
                            config.policyGroupFilter.let { filter ->
                                filter.isNullOrBlank() || try {
                                    Regex(filter).containsMatchIn(profile.remarks)
                                } catch (_: Exception) {
                                    profile.remarks.contains(filter)
                                }
                            }
                }
                .filter { it.server.isNotNullEmpty() }
                .filter { Utils.isPureIpAddress(it.server!!) || Utils.isValidUrl(it.server!!) }
                // Nested groups (POLICYGROUP/PROXYCHAIN) are excluded — a group
                // member must resolve to a single concrete outbound. CUSTOM
                // ("Custom Tag") profiles are single concrete outbounds too
                // (CoreOutboundBuilder resolves them via their raw config's
                // proxy outbound), so they are allowed through here.
                .filter { !it.configType.isGroupType() }
                .toList()
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to resolve policy group profiles for '${config.remarks}'", e)
            return listOf(config)
        }
    }

    private fun resolveProxyChainProfiles(config: ProfileItem): List<ProfileItem> {
        if (config.proxyChainProfiles.isNullOrBlank()) {
            return listOf(config)
        }

        try {
            return config.proxyChainProfiles.orEmpty().split(",")
                .asSequence()
                .mapNotNull { remark -> SettingsManager.getServerViaRemarks(remark) }
                .filter { it.server.isNotNullEmpty() }
                .filter { Utils.isPureIpAddress(it.server!!) || Utils.isValidUrl(it.server!!) }
                .filter { !it.configType.isComplexType() }
                .toList()
                .reversed()
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to resolve proxy chain profiles for '${config.remarks}'", e)
            return listOf(config)
        }
    }

    /**
     * Resolve chain nodes from subscription neighbors in order: next, current, prev.
     *
     * When no chain is available, return a single-node result.
     */
    private fun resolveProxyChainProfilesFromGroup(config: ProfileItem): List<ProfileItem> {
        if (config.subscriptionId.isEmpty()) {
            return listOf(config)
        }

        try {
            val subItem = MmkvManager.decodeSubscription(config.subscriptionId) ?: return listOf(config)
            val resolved = mutableListOf<ProfileItem>()
            SettingsManager.getServerViaRemarks(subItem.nextProfile)?.let { resolved.add(it) }
            resolved.add(config)
            SettingsManager.getServerViaRemarks(subItem.prevProfile)?.let { resolved.add(it) }
            return resolved
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to resolve proxy chain from group for '${config.remarks}'", e)
            return listOf(config)
        }
    }

    /**
     * Collect enabled routing domain rules in original order for DNS segmentation.
     *
     * outbounds are normalized into three tags only: proxy / direct / block.
     */
    private fun collectRoutingDomainRulesForDns(): List<CoreConfigContext.RoutingDomainRule> {
        val rulesetItems = MmkvManager.decodeRoutingRulesets() ?: return emptyList()
        val result = mutableListOf<CoreConfigContext.RoutingDomainRule>()

        rulesetItems
            .asSequence()
            .filter { it.enabled }
            .filter { !it.domain.isNullOrEmpty() }
            .forEach { rule ->
                val normalizedOutboundTag = when (rule.outboundTag) {
                    AppConfig.TAG_DIRECT -> AppConfig.TAG_DIRECT
                    AppConfig.TAG_BLOCKED -> AppConfig.TAG_BLOCKED
                    else -> AppConfig.TAG_PROXY
                }
                result.add(
                    CoreConfigContext.RoutingDomainRule(
                        domain = rule.domain.orEmpty(),
                        outboundTag = normalizedOutboundTag
                    )
                )
            }

        return result
    }

    /**
     * Region (e.g. "cn", "ir") implied by the routing rulesets, for DNS region
     * validation: the last two enabled rulesets are both direct, the second-last
     * is a single `geoip:<region>` IP rule and the last is a single
     * `geosite:<region>` domain rule for the same region. Null otherwise.
     */
    private fun calculateRoutingRegionForDns(): String? {
        val rulesetItems = MmkvManager.decodeRoutingRulesets()?.filter { it.enabled } ?: return null
        if (rulesetItems.size < 2) {
            return null
        }
        val (secondLast, last) = rulesetItems.takeLast(2).let {
            it.getOrNull(0) to it.getOrNull(1)
        }
        if (secondLast?.outboundTag != AppConfig.TAG_DIRECT
            || last?.outboundTag != AppConfig.TAG_DIRECT
        ) {
            return null
        }
        val secondLastValue = secondLast.ip?.takeIf { it.size == 1 && it[0].startsWith("geoip:") }?.get(0)?.substringAfter("geoip:")
        val lastValue = last.domain?.takeIf { it.size == 1 && it[0].startsWith("geosite:") }?.get(0)?.substringAfter("geosite:")
        return if (secondLastValue != null && secondLastValue == lastValue) secondLastValue else null
    }

    /**
     * Resolve and collect fallback outbounds from all POLICYGROUP nodes.
     *
     * Fallback targets must not overlap with already resolved tags or builtin tags.
     */
    private fun resolveFallbackOutbounds(resolvedOutbounds: List<CoreConfigContext.ResolvedOutbound>): List<CoreConfigContext.ResolvedOutbound> {
        return resolvedOutbounds
            .asSequence()
            .filter { it.resolvedType == CoreResolvedType.POLICYGROUP }
            .filter { BalancerStrategyType.from(it.profile.policyGroupType).supportsObservatory && it.profile.policyGroupTestOutbounds != false }
            .mapNotNull { it.profile.policyGroupFallbackTag }
            .filter { it !in AppConfig.BUILTIN_OUTBOUND_TAGS && resolvedOutbounds.none { outbound -> outbound.tag == it } }
            .distinct()
            .mapNotNull { tag ->
                SettingsManager.getServerViaRemarks(tag)
                    ?.takeUnless { it.configType == EConfigType.POLICYGROUP }
                    ?.let { resolveOutbound(tag, it) }
            }
            .toList()
    }
}