package com.v2ray.ang.dto

data class UrlContentRequest(
    val url: String?,
    val timeout: Int = 15000,
    val httpPort: Int = 0,
    val proxyUsername: String? = null,
    val proxyPassword: String? = null,
    val userAgent: String? = null,
    val requestHeaders: String? = null
)

/** Body plus subscription metadata returned in the HTTP response headers. */
data class UrlContentResponse(
    val content: String,
    val subscriptionUserInfo: String? = null,
    /** Raw value of the `profile-update-interval` response header, if present. */
    val profileUpdateInterval: String? = null
)
