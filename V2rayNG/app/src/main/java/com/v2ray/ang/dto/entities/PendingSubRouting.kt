package com.v2ray.ang.dto.entities

/**
 * A routing offered by a subscription provider that the user has not decided on yet.
 * [rulesJson] is already normalized to the app's own ruleset format (`Array<RulesetItem>`).
 */
data class PendingSubRouting(
    val subId: String = "",
    val subRemarks: String = "",
    val hash: String = "",
    val rulesJson: String = "",
    val ruleCount: Int = 0,
    val domainStrategy: String? = null,
    /** https link to a geoip.dat the routing was written for (Happ `Geoipurl`), if any. */
    val geoipUrl: String? = null,
    /** https link to a geosite.dat the routing was written for (Happ `Geositeurl`), if any. */
    val geositeUrl: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)
