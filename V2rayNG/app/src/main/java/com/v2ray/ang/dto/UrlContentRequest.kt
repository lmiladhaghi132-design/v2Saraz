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
    val profileUpdateInterval: String? = null,
    /**
     * Raw value of the `routing` response header, if present. It may be an http(s) URL of a
     * routing file, a `happ://routing/...` link, a JSON document or a base64 of one.
     */
    val routing: String? = null,
    /**
     * Raw value of the `routing-enable` response header (Happ convention): `0`/`false` means the
     * provider switched routing off, so any routing it offered earlier must not be proposed.
     */
    val routingEnable: String? = null,
    /** Raw `autorouting` header (Incy style: `incy://autorouting/onadd/<url>`); used when `routing` is absent. */
    val autorouting: String? = null
)
