package com.v2ray.ang.dto.entities

data class SubscriptionItem(
    var remarks: String = "",
    var url: String = "",
    var enabled: Boolean = true,
    val addedTime: Long = System.currentTimeMillis(),
    var lastUpdated: Long = -1,
    var autoUpdate: Boolean = false,
    var updateInterval: Long = 1440, // in minutes, default to 24 hours
    var prevProfile: String? = null,
    var nextProfile: String? = null,
    var filter: String? = null,
    var allowInsecureUrl: Boolean = false,
    var userAgent: String? = null,
    var requestHeaders: String? = null,
    /** Values from the standard subscription-userinfo response header. */
    var subscriptionUserInfoAvailable: Boolean = false,
    var trafficUploadBytes: Long = -1,
    var trafficDownloadBytes: Long = -1,
    var trafficTotalBytes: Long = -1,
    var expireEpochSeconds: Long = -1,
    /**
     * Update interval (in minutes) suggested by the subscription provider itself,
     * parsed from response headers/metadata such as `profile-update-interval`
     * (interpreted in hours, per the de-facto convention used by providers).
     * -1 means the provider did not advertise a valid interval; in that case the
     * user-configured [updateInterval] above is used as-is (existing fallback
     * behavior is preserved).
     */
    var providerUpdateIntervalMinutes: Long = -1,
    /** Hash of the provider routing the user chose to apply (so we don't ask again for the same one). */
    var routingAppliedHash: String? = null,
    /** Hash of the provider routing the user chose to ignore (so we don't ask again for the same one). */
    var routingDeclinedHash: String? = null,
)
