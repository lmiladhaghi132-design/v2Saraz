package com.v2ray.ang.handler

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.dto.entities.PendingSubRouting
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.UUID

/**
 * Routing that travels with a subscription (the `routing` response header).
 *
 * The app never swaps its own routing silently: a routing offered by a subscription is parked
 * as a [PendingSubRouting] and the user is asked whether to use the subscription's routing or
 * keep the app's current one. The decision is remembered per routing hash, so the question
 * only comes back when the provider actually changes the routing.
 */
object SubscriptionRouting {

    private const val MAX_RAW_BYTES = 512 * 1024
    private const val MAX_RULES = 2000
    private const val MIN_GEO_BYTES = 10 * 1024L
    private const val GEO_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    private val ALLOWED_TAGS = setOf(AppConfig.TAG_PROXY, AppConfig.TAG_DIRECT, AppConfig.TAG_BLOCKED)
    private val DOMAIN_STRATEGIES = setOf("AsIs", "IPIfNonMatch", "IPOnDemand")

    private val _version = MutableStateFlow(0L)

    /** Bumped whenever the pending list changes inside this process (UI re-reads on change). */
    val version: StateFlow<Long> = _version.asStateFlow()

    private data class Resolved(
        val rulesJson: String,
        val ruleCount: Int,
        val domainStrategy: String?,
        val geoipUrl: String?,
        val geositeUrl: String?,
        val hash: String,
    )

    /** Outcome of [accept]. */
    enum class AcceptResult { OK, FAILED, GEO_FAILED }

    // ---------------------------------------------------------------------------------------
    // Called after a subscription was updated successfully
    // ---------------------------------------------------------------------------------------

    /**
     * @param rawHeader value of the `routing` response header, or null when the provider sent none.
     * Network work happens here, so call it from a background thread (the update flow already is).
     */
    fun onSubscriptionUpdated(
        subId: String,
        subscription: SubscriptionItem,
        rawHeader: String?,
        userAgent: String?,
        routingEnable: String? = null,
        body: String? = null,
        autorouting: String? = null,
    ) {
        try {
            // The header wins; otherwise a `happ://routing/...` line inside the subscription body.
            // Order: `routing` header, `happ://routing/...` line in the body, Incy `autorouting` header.
            val raw = rawHeader?.takeIf { it.isNotBlank() }
                ?: body?.let { extractFromBody(it) }
                ?: autorouting?.takeIf { it.isNotBlank() }

            // `routing-enable: 0` or `happ://routing/off`: the provider turned routing off.
            if (isRoutingDisabled(routingEnable, raw)) {
                if (MmkvManager.decodePendingSubRouting(subId) != null) {
                    MmkvManager.removePendingSubRouting(subId)
                    bump()
                }
                return
            }

            if (raw.isNullOrBlank()) {
                // The provider stopped offering routing: drop any stale offer.
                if (MmkvManager.decodePendingSubRouting(subId) != null) {
                    MmkvManager.removePendingSubRouting(subId)
                    bump()
                }
                return
            }

            val resolved = resolve(raw, subscription, userAgent) ?: run {
                LogUtil.w(AppConfig.TAG, "SubscriptionRouting: unusable routing from ${subscription.remarks}")
                return
            }

            if (resolved.hash == subscription.routingAppliedHash ||
                resolved.hash == subscription.routingDeclinedHash
            ) {
                // Already decided for exactly this routing.
                if (MmkvManager.decodePendingSubRouting(subId) != null) {
                    MmkvManager.removePendingSubRouting(subId)
                    bump()
                }
                return
            }

            MmkvManager.encodePendingSubRouting(
                PendingSubRouting(
                    subId = subId,
                    subRemarks = subscription.remarks,
                    hash = resolved.hash,
                    rulesJson = resolved.rulesJson,
                    ruleCount = resolved.ruleCount,
                    domainStrategy = resolved.domainStrategy,
                    geoipUrl = resolved.geoipUrl,
                    geositeUrl = resolved.geositeUrl,
                )
            )
            bump()
            LogUtil.i(AppConfig.TAG, "SubscriptionRouting: pending routing (${resolved.ruleCount} rules) from ${subscription.remarks}")
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "SubscriptionRouting: failed to process routing header", e)
        }
    }

    // ---------------------------------------------------------------------------------------
    // User decisions
    // ---------------------------------------------------------------------------------------

    /**
     * Replaces the app's routing with the subscription's one. When the routing ships its own
     * geoip/geosite files they are downloaded first; if that fails nothing is changed, because
     * rules pointing at categories missing from the installed geo files would stop the core.
     * Runs on [Dispatchers.IO].
     */
    suspend fun accept(subId: String): AcceptResult = withContext(Dispatchers.IO) {
        val pending = MmkvManager.decodePendingSubRouting(subId) ?: return@withContext AcceptResult.FAILED

        if (!installGeoFiles(pending, subId)) return@withContext AcceptResult.GEO_FAILED

        val ok = SettingsManager.resetRoutingRulesets(pending.rulesJson)
        if (!ok) return@withContext AcceptResult.FAILED

        pending.domainStrategy?.let {
            MmkvManager.encodeSettings(AppConfig.PREF_ROUTING_DOMAIN_STRATEGY, it)
        }
        remember(subId) { it.routingAppliedHash = pending.hash; it.routingDeclinedHash = null }
        MmkvManager.removePendingSubRouting(subId)
        SettingsChangeManager.makeRestartService()
        bump()
        AcceptResult.OK
    }

    /** Downloads the provider's geo files (both or none) and swaps them in. True when nothing failed. */
    private fun installGeoFiles(pending: PendingSubRouting, subId: String): Boolean {
        // Kept under the subscription's own names: the shared geosite.dat/geoip.dat are never
        // replaced, so configs of other subscriptions keep working. GeoResolver wires them in.
        val wanted = listOfNotNull(
            pending.geositeUrl?.let { GeoResolver.subFileName("geosite", subId) to it },
            pending.geoipUrl?.let { GeoResolver.subFileName("geoip", subId) to it },
        )
        if (wanted.isEmpty()) return true

        val dir = File(Utils.userAssetPath(AngApplication.application))
        if (!dir.isDirectory && !dir.mkdirs()) return false

        val temps = mutableListOf<Pair<File, File>>() // temp -> final
        try {
            for ((name, url) in wanted) {
                if (isGeoFresh(dir, name, url)) continue
                val temp = File(dir, "${name}.tmp")
                temps += temp to File(dir, name)
                if (!downloadGeo(url, temp)) return false
            }
            // All downloads are fine: swap them in together and remember where each came from.
            temps.forEach { (temp, target) ->
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                }
            }
            wanted.forEach { (name, url) -> runCatching { File(dir, "$name.url").writeText(url) } }
            return true
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "SubscriptionRouting: geo install failed", e)
            return false
        } finally {
            temps.forEach { (temp, _) -> runCatching { temp.delete() } }
        }
    }

    /** Same source URL as last time and downloaded recently: no need to fetch it again. */
    private fun isGeoFresh(dir: File, name: String, url: String): Boolean {
        val file = File(dir, name)
        if (!file.isFile || file.length() < MIN_GEO_BYTES) return false
        val source = runCatching { File(dir, "$name.url").readText().trim() }.getOrNull()
        if (source != url) return false
        return System.currentTimeMillis() - file.lastModified() < GEO_MAX_AGE_MS
    }

    private fun isPortOpen(port: Int): Boolean = runCatching {
        java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", port), 400); true }
    }.getOrDefault(false)

    private fun downloadGeo(url: String, target: File): Boolean {
        val httpPort = SettingsManager.getHttpPort()
        // Only go through the local proxy when something listens there (the VPN may be off).
        val ports = if (httpPort != 0 && isPortOpen(httpPort)) listOf(httpPort, 0) else listOf(0)
        for (port in ports) {
            val ok = runCatching {
                HttpUtil.downloadToFile(
                    UrlContentRequest(
                        url = url,
                        timeout = 30000,
                        httpPort = port,
                        proxyUsername = SettingsManager.getSocksUsername(),
                        proxyPassword = SettingsManager.getSocksPassword(),
                    ),
                    target
                )
            }.getOrDefault(false)
            // A real geo file is far bigger than this; guards against HTML error pages.
            if (ok && target.length() >= MIN_GEO_BYTES) return true
            runCatching { target.delete() }
        }
        return false
    }

    /** Keeps the app's current routing; the same subscription routing is not offered again. */
    fun decline(subId: String) {
        val pending = MmkvManager.decodePendingSubRouting(subId) ?: return
        remember(subId) { it.routingDeclinedHash = pending.hash }
        MmkvManager.removePendingSubRouting(subId)
        bump()
    }

    fun pending(): List<PendingSubRouting> = MmkvManager.decodePendingSubRoutings()

    private fun remember(subId: String, block: (SubscriptionItem) -> Unit) {
        val item = MmkvManager.decodeSubscription(subId) ?: return
        block(item)
        MmkvManager.encodeSubscription(subId, item)
    }

    private fun bump() {
        _version.value = _version.value + 1
    }

    // ---------------------------------------------------------------------------------------
    // Routing outside the header
    // ---------------------------------------------------------------------------------------

    private val BODY_ROUTING_REGEX = Regex("""happ://routing/\S+""", RegexOption.IGNORE_CASE)

    /** True when the provider says routing is off (`routing-enable: 0` or `happ://routing/off`). */
    private fun isRoutingDisabled(routingEnable: String?, raw: String?): Boolean {
        val flag = routingEnable?.trim()?.lowercase()
        if (flag == "0" || flag == "false" || flag == "off") return true
        val r = raw?.trim()?.trimEnd('/') ?: return false
        return r.equals("happ://routing/off", ignoreCase = true) ||
            r.equals("incy://autorouting/off", ignoreCase = true)
    }

    /**
     * Happ providers may put the routing as a plain line of the subscription body instead of a
     * header. Looks in the raw body and in its base64-decoded form.
     */
    private fun extractFromBody(body: String): String? {
        if (body.isBlank()) return null
        val candidates = sequence {
            yield(body)
            val decoded = runCatching { Utils.decode(body) }.getOrNull()
            if (!decoded.isNullOrBlank()) yield(decoded)
        }
        for (text in candidates) {
            // Pick the last match: if both off and add appear, the later line is the effective one.
            val match = BODY_ROUTING_REGEX.findAll(text).lastOrNull()?.value
            if (match != null) return match
        }
        return null
    }

    // ---------------------------------------------------------------------------------------
    // Resolving the header value
    // ---------------------------------------------------------------------------------------

    private fun resolve(raw: String, subscription: SubscriptionItem, userAgent: String?): Resolved? {
        var text = raw.trim()
        if (text.length > MAX_RAW_BYTES) return null

        // happ://routing/add/<base64 json>  (also onadd)
        if (text.startsWith("happ://routing/", ignoreCase = true)) {
            text = text.substringAfter("happ://routing/")
            text = text.substringAfter('/', missingDelimiterValue = text)
            // Percent-decode only: URLDecoder would turn base64's '+' into a space.
            if (text.contains('%')) {
                text = runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)
            }
        }

        // incy://autorouting/onadd/<url>  (also add): the rest is a link to a routing file
        if (text.startsWith("incy://autorouting/", ignoreCase = true)) {
            text = text.substringAfter("incy://autorouting/")
            for (p in listOf("onadd/", "add/")) {
                if (text.startsWith(p, ignoreCase = true)) { text = text.substring(p.length); break }
            }
        }

        // http(s) link to a routing file: download it
        if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
            if (text.startsWith("http://", ignoreCase = true) && !subscription.allowInsecureUrl) return null
            text = download(text, userAgent) ?: return null
        }

        val root = parseJsonLoose(text) ?: return null
        return normalize(root, subscription.allowInsecureUrl)
    }

    private fun download(url: String, userAgent: String?): String? {
        val withProxy = runCatching {
            HttpUtil.getUrlContent(
                UrlContentRequest(
                    url = url,
                    userAgent = userAgent,
                    timeout = 15000,
                    httpPort = SettingsManager.getHttpPort(),
                    proxyUsername = SettingsManager.getSocksUsername(),
                    proxyPassword = SettingsManager.getSocksPassword(),
                )
            )
        }.getOrNull()
        val body = withProxy?.takeIf { it.isNotBlank() } ?: runCatching {
            HttpUtil.getUrlContent(UrlContentRequest(url = url, userAgent = userAgent, timeout = 15000))
        }.getOrNull()
        return body?.takeIf { it.isNotBlank() && it.length <= MAX_RAW_BYTES }
    }

    private fun parseJsonLoose(text: String): JsonElement? {
        fun tryParse(s: String): JsonElement? = runCatching {
            JsonParser.parseString(s.trim()).takeIf { it.isJsonObject || it.isJsonArray }
        }.getOrNull()

        return tryParse(text) ?: Utils.decode(text).takeIf { it.isNotBlank() }?.let { tryParse(it) }
    }

    // ---------------------------------------------------------------------------------------
    // Normalizing to the app's own ruleset format
    // ---------------------------------------------------------------------------------------

    private fun normalize(root: JsonElement, allowInsecure: Boolean): Resolved? {
        var strategy: String? = null
        val rules: List<RulesetItem> = when {
            // App's own export: [ {RulesetItem}, ... ]
            root.isJsonArray -> fromRuleArray(root.asJsonArray)

            root.isJsonObject -> {
                val obj = root.asJsonObject
                when {
                    // Full Xray config: { "routing": { "rules": [...] } }
                    obj.get("routing")?.isJsonObject == true -> {
                        val routing = obj.getAsJsonObject("routing")
                        strategy = routing.get("domainStrategy")?.asStringOrNull()
                        fromRuleArray(routing.getAsJsonArray("rules"))
                    }
                    // Xray routing object: { "rules": [...] }
                    obj.get("rules")?.isJsonArray == true -> {
                        strategy = obj.get("domainStrategy")?.asStringOrNull()
                        fromRuleArray(obj.getAsJsonArray("rules"))
                    }
                    // Happ style: DirectSites / ProxySites / BlockSites ...
                    obj.has("DirectSites") || obj.has("ProxySites") || obj.has("BlockSites") ||
                        obj.has("DirectIp") || obj.has("ProxyIp") || obj.has("BlockIp") -> {
                        strategy = obj.get("DomainStrategy")?.asStringOrNull()
                        fromHapp(obj)
                    }
                    else -> emptyList()
                }
            }

            else -> emptyList()
        }

        val usable = rules.take(MAX_RULES)
        if (usable.isEmpty()) return null

        val domainStrategy = strategy?.takeIf { it in DOMAIN_STRATEGIES }
        // Only fetch a geo file when the rules need a category other than "private", which every
        // geo file has. Swapping the geo files for nothing could drop categories other rules use.
        fun needsGeo(prefix: String, pick: (RulesetItem) -> List<String>?): Boolean =
            usable.any { r ->
                pick(r).orEmpty().any {
                    it.startsWith(prefix, ignoreCase = true) &&
                        !it.substring(prefix.length).trim().equals("private", ignoreCase = true)
                }
            }
        val geoipUrl = if (needsGeo("geoip:") { it.ip }) geoUrl(root, "geoipurl", allowInsecure) else null
        val geositeUrl = if (needsGeo("geosite:") { it.domain }) geoUrl(root, "geositeurl", allowInsecure) else null
        val json = JsonUtil.toJson(usable)
        return Resolved(
            rulesJson = json,
            ruleCount = usable.size,
            domainStrategy = domainStrategy,
            geoipUrl = geoipUrl,
            geositeUrl = geositeUrl,
            // Rule ids are random (UUID) for provider rules, so they must not take part in the hash:
            // otherwise every update looks like "new routing" and asks the user again.
            hash = sha256(
                JsonUtil.toJson(usable.map { it.copy(id = "") }) + "|" + domainStrategy.orEmpty() +
                    "|" + geoipUrl.orEmpty() + "|" + geositeUrl.orEmpty()
            ),
        )
    }

    /** Happ's `Geoipurl` / `Geositeurl` (key matched case-insensitively); https only unless insecure is allowed. */
    private fun geoUrl(root: JsonElement, key: String, allowInsecure: Boolean): String? {
        if (!root.isJsonObject) return null
        val obj = root.asJsonObject
        val value = obj.entrySet().firstOrNull { it.key.equals(key, ignoreCase = true) }
            ?.value?.asStringOrNull()?.trim()
            ?: return null
        return when {
            value.startsWith("https://", ignoreCase = true) -> value
            allowInsecure && value.startsWith("http://", ignoreCase = true) -> value
            else -> null
        }
    }

    private fun fromRuleArray(arr: JsonArray?): List<RulesetItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<RulesetItem>()
        for (el in arr) {
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val tag = o.get("outboundTag")?.asStringOrNull() ?: continue
            if (tag !in ALLOWED_TAGS) continue // e.g. dns-out / balancers don't exist in the app
            val type = o.get("type")?.asStringOrNull()
            if (type != null && type != "field") continue

            val item = RulesetItem(
                id = o.get("id")?.asStringOrNull()?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                remarks = o.get("remarks")?.asStringOrNull(),
                ip = o.get("ip").asStringList(),
                domain = o.get("domain").asStringList(),
                process = o.get("process").asStringList(),
                outboundTag = tag,
                port = o.get("port")?.asStringOrNull(),
                network = o.get("network")?.asStringOrNull(),
                protocol = o.get("protocol").asStringList(),
                enabled = o.get("enabled")?.let { runCatching { it.asBoolean }.getOrNull() } ?: true,
                // Provider rules must never be "locked": a later reset has to be able to replace them.
                locked = false,
            )
            val empty = item.ip.isNullOrEmpty() && item.domain.isNullOrEmpty() && item.process.isNullOrEmpty() &&
                item.port.isNullOrBlank() && item.network.isNullOrBlank() && item.protocol.isNullOrEmpty()
            if (!empty) out += item
        }
        return out
    }

    private fun fromHapp(o: JsonObject): List<RulesetItem> {
        val out = mutableListOf<RulesetItem>()
        fun add(key: String, tag: String, isIp: Boolean) {
            val list = o.get(key).asStringList()?.filter { it.isNotBlank() }.orEmpty()
            if (list.isEmpty()) return
            out += RulesetItem(
                id = UUID.randomUUID().toString(),
                remarks = key,
                ip = if (isIp) list else null,
                domain = if (isIp) null else list,
                outboundTag = tag,
            )
        }
        // Block first, then direct, then proxy (first match wins).
        add("BlockSites", AppConfig.TAG_BLOCKED, false)
        add("BlockIp", AppConfig.TAG_BLOCKED, true)
        add("DirectSites", AppConfig.TAG_DIRECT, false)
        add("DirectIp", AppConfig.TAG_DIRECT, true)
        add("ProxySites", AppConfig.TAG_PROXY, false)
        add("ProxyIp", AppConfig.TAG_PROXY, true)

        // GlobalProxy=false means "everything else goes direct".
        val global = o.get("GlobalProxy")?.asStringOrNull()?.lowercase()
        if (global == "false") {
            out += RulesetItem(
                id = UUID.randomUUID().toString(),
                remarks = "Fallback",
                outboundTag = AppConfig.TAG_DIRECT,
                port = "0-65535",
            )
        }
        return out
    }

    // ---------------------------------------------------------------------------------------
    // Small JSON helpers
    // ---------------------------------------------------------------------------------------

    private fun JsonElement.asStringOrNull(): String? =
        if (isJsonPrimitive) asString else null

    private fun JsonElement?.asStringList(): List<String>? {
        if (this == null || isJsonNull) return null
        if (isJsonArray) return asJsonArray.mapNotNull { it.asStringOrNull() }.ifEmpty { null }
        if (isJsonPrimitive) return asString.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { null }
        return null
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
