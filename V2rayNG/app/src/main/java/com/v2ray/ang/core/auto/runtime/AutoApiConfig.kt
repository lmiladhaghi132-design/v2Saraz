package com.v2ray.ang.core.auto.runtime

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.security.SecureRandom

/** Generated local control/probe endpoints for one running Auto Core session. */
object AutoApiConfig {
    data class ProbeAuth(val username: String, val password: String)
    data class Injected(
        val content: String,
        val apiTag: String,
        val probeTag: String,
        val probeAuth: Map<String, ProbeAuth>,
    )

    private val random = SecureRandom()
    private fun token(): String = buildString {
        repeat(12) { append("0123456789abcdef"[random.nextInt(16)]) }
    }

    /**
     * Adds RoutingService and ONE loopback HTTP proxy inbound for all Auto probes. Each node gets
     * a unique username/password, and routing matches that authenticated user to exactly one
     * already-running Auto outbound. This removes the old one-listener-per-node overhead while
     * keeping probes isolated at the routing layer; no second Core is created for health checks.
     *
     * The API and probe listener are both loopback-only. Loopback is not treated as a trust
     * boundary; random per-session tags and credentials reduce accidental access but do not make
     * the local process boundary cryptographically strong.
     */
    fun inject(configJson: String, apiPort: Int, probePorts: Map<String, Int>): Injected? {
        if (apiPort <= 0 || probePorts.isEmpty()) return null
        val sharedProbePort = probePorts.values.firstOrNull { it > 0 } ?: return null
        return try {
            val root = JsonParser.parseString(configJson).asJsonObject
        val session = token()
        val apiTag = "auto-api-$session"
        val probeTag = "auto-probe-$session"

        val api = root.getAsJsonObject("api") ?: JsonObject().also { root.add("api", it) }
        api.addProperty("tag", apiTag)
        val services = api.getAsJsonArray("services") ?: JsonArray().also { api.add("services", it) }
        if (services.none { it.isJsonPrimitive && it.asString == "RoutingService" }) {
            services.add("RoutingService")
        }

        val inbounds = root.getAsJsonArray("inbounds") ?: JsonArray().also { root.add("inbounds", it) }
        inbounds.add(JsonObject().apply {
            addProperty("tag", apiTag)
            addProperty("listen", "127.0.0.1")
            addProperty("port", apiPort)
            addProperty("protocol", "dokodemo-door")
            add("settings", JsonObject().apply { addProperty("address", "127.0.0.1") })
        })

        val probeAuth = LinkedHashMap<String, ProbeAuth>()
        val probeInbound = JsonObject().apply {
            addProperty("tag", probeTag)
            addProperty("listen", "127.0.0.1")
            addProperty("port", sharedProbePort)
            addProperty("protocol", "http")
            add("settings", JsonObject().apply {
                add("accounts", JsonArray().apply {
                    for (guid in probePorts.keys) {
                        val auth = ProbeAuth("auto-${token()}", token())
                        probeAuth[guid] = auth
                        add(JsonObject().apply {
                            addProperty("user", auth.username)
                            addProperty("pass", auth.password)
                        })
                    }
                })
            })
        }
        inbounds.add(probeInbound)

        val routing = root.getAsJsonObject("routing") ?: JsonObject().also { root.add("routing", it) }
        val oldRules = routing.getAsJsonArray("rules") ?: JsonArray()
        val rules = JsonArray()
        rules.add(JsonObject().apply {
            addProperty("type", "field")
            add("inboundTag", JsonArray().apply { add(apiTag) })
            addProperty("outboundTag", apiTag)
        })
        for ((guid, auth) in probeAuth) {
            rules.add(JsonObject().apply {
                addProperty("type", "field")
                add("inboundTag", JsonArray().apply { add(probeTag) })
                add("user", JsonArray().apply { add(auth.username) })
                addProperty("outboundTag", AutoGroupManager.memberTag(guid))
            })
        }
        oldRules.forEach(rules::add)
        routing.add("rules", rules)

            Injected(root.toString(), apiTag, probeTag, probeAuth)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Used only when the live control surface is unavailable (plain Core start). A `random`
     * balancer would then spread new connections over every server and change the exit IP
     * constantly, so the balancer is pinned to one deterministic member instead.
     * Returns null if the config could not be rewritten (caller keeps the original).
     */
    fun pinBalancer(configJson: String, balancerTag: String, memberTag: String): String? = try {
        val root = JsonParser.parseString(configJson).asJsonObject
        val balancers = root.getAsJsonObject("routing")?.getAsJsonArray("balancers")
        var changed = false
        balancers?.forEach { el ->
            val b = el.asJsonObject
            if (b.get("tag")?.asString == balancerTag) {
                b.add("selector", JsonArray().apply { add(memberTag) })
                changed = true
            }
        }
        if (changed) root.toString() else null
    } catch (_: Exception) {
        null
    }
}
