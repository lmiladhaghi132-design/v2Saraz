package com.v2ray.ang.handler

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Makes geo files "smart": every subscription may bring its own geoip/geosite file, and a config
 * may use categories (`geoip:ir`, `geosite:whitelist`, ...) that the shared default file does not
 * have. Before the core starts, each `geosite:X` / `geoip:X` in the config is checked against the
 * installed files:
 *  - present in the default file: left alone (a working config is never touched);
 *  - present in another file (the subscription's own one first): rewritten to `ext:<file>:X`;
 *  - present nowhere: dropped, instead of letting the core refuse to start.
 */
object GeoResolver {
    private const val SITE = "geosite"
    private const val IP = "geoip"

    private class Index(val stamp: String, val codes: Set<String>)

    private val cache = ConcurrentHashMap<String, Index>()
    private val gson: Gson = GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create()

    /** File name under which a subscription's own geo file is kept (never the shared default). */
    fun subFileName(kind: String, subId: String): String = "${kind}_sub_${shortHash(subId)}.dat"

    private fun shortHash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(8)

    // ---------------------------------------------------------------------------------------
    // Reading category codes out of a .dat file
    // ---------------------------------------------------------------------------------------

    /**
     * geosite.dat and geoip.dat are protobuf lists: field 1 repeats, each entry starting with its
     * country_code string. Only that code is read; the payload of each entry is skipped, so even a
     * big file is indexed in a few milliseconds. Returns null if the file cannot be understood.
     */
    private fun codesOf(file: File): Set<String>? {
        if (!file.isFile || file.length() < 16) return null
        val stamp = "${file.length()}:${file.lastModified()}"
        cache[file.absolutePath]?.let { if (it.stamp == stamp) return it.codes }

        val codes = HashSet<String>()
        try {
            RandomAccessFile(file, "r").use { raf ->
                val size = raf.length()
                while (raf.filePointer < size) {
                    val tag = readVarint(raf)
                    val wire = (tag and 7).toInt()
                    if (wire != 2) return null // not a geo list
                    val len = readVarint(raf)
                    val start = raf.filePointer
                    if (len < 0 || start + len > size) return null
                    if ((tag ushr 3).toInt() == 1 && len >= 2) {
                        val head = ByteArray(minOf(len, 128L).toInt())
                        raf.readFully(head)
                        if ((head[0].toInt() and 0xFF) == 0x0A) { // field 1, string
                            val l = head[1].toInt() and 0x7F
                            if (l > 0 && 2 + l <= head.size) {
                                codes += String(head, 2, l, Charsets.UTF_8).uppercase()
                            }
                        }
                    }
                    raf.seek(start + len)
                }
            }
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "GeoResolver: cannot index ${file.name}: ${e.message}")
            return null
        }
        if (codes.isEmpty()) return null
        cache[file.absolutePath] = Index(stamp, codes)
        return codes
    }

    private fun readVarint(raf: RandomAccessFile): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            val b = raf.read()
            if (b < 0) throw java.io.EOFException()
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
        throw java.io.IOException("bad varint")
    }

    // ---------------------------------------------------------------------------------------
    // Fixing a config
    // ---------------------------------------------------------------------------------------

    /** Returns [content] unchanged unless some geo category it uses is missing from the default file. */
    fun fix(content: String, subscriptionId: String?): String {
        return try {
            val root = JsonUtil.parseString(content)?.takeIf { it.isJsonObject }?.asJsonObject ?: return content
            val dir = File(Utils.userAssetPath(AngApplication.application))
            if (!dir.isDirectory) return content

            val site = Candidates(SITE, dir, subscriptionId)
            val ip = Candidates(IP, dir, subscriptionId)
            var changed = false

            // routing.rules
            val rules = root.getAsJsonObject("routing")?.get("rules")?.takeIf { it.isJsonArray }?.asJsonArray
            if (rules != null) {
                val kept = JsonArray()
                for (e in rules) {
                    val rule = e.takeIf { it.isJsonObject }?.asJsonObject
                    if (rule == null) { kept.add(e); continue }
                    val before = rule.toString()
                    // An emptied domain/ip list would turn a narrow rule into a broad one: drop the rule.
                    val dropped = !fixList(rule, "domain", site, dropIfEmpty = true) ||
                        !fixList(rule, "ip", ip, dropIfEmpty = true)
                    if (dropped) { changed = true; continue }
                    if (rule.toString() != before) changed = true
                    kept.add(rule)
                }
                if (changed) root.getAsJsonObject("routing").add("rules", kept)
            }

            // dns.servers[]
            val servers = root.getAsJsonObject("dns")?.get("servers")?.takeIf { it.isJsonArray }?.asJsonArray
            if (servers != null) {
                val kept = JsonArray()
                var dnsChanged = false
                for (e in servers) {
                    val srv = e.takeIf { it.isJsonObject }?.asJsonObject
                    if (srv == null) { kept.add(e); continue }
                    val before = srv.toString()
                    // A DNS server that lost its whole domain list would answer everything: drop it.
                    val dropped = !fixList(srv, "domains", site, dropIfEmpty = true)
                    fixList(srv, "expectIPs", ip, dropIfEmpty = false)
                    fixList(srv, "unexpectedIPs", ip, dropIfEmpty = false)
                    if (dropped) { dnsChanged = true; continue }
                    if (srv.toString() != before) dnsChanged = true
                    kept.add(srv)
                }
                if (dnsChanged) { root.getAsJsonObject("dns").add("servers", kept); changed = true }
            }

            // dns.hosts
            val hosts = root.getAsJsonObject("dns")?.get("hosts")?.takeIf { it.isJsonObject }?.asJsonObject
            if (hosts != null && fixHosts(hosts, site)) changed = true

            if (changed) gson.toJson(root) else content
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "GeoResolver: fix failed, using config as is", e)
            content
        }
    }

    /** Candidate files for one kind, in lookup order. */
    private class Candidates(kind: String, dir: File, subId: String?) {
        private val prefix = if (kind == SITE) "geosite" else "geoip"
        private val defaultName = if (kind == SITE) AppConfig.GEOSITE_DAT else AppConfig.GEOIP_DAT
        val default: File = File(dir, defaultName)
        val others: List<File> = buildList {
            subId?.takeIf { it.isNotEmpty() }?.let { add(File(dir, subFileName(prefix, it))) }
            dir.listFiles { f ->
                f.isFile && f.name.endsWith(".dat", ignoreCase = true) &&
                    f.name.startsWith(prefix, ignoreCase = true) && f.name != defaultName
            }?.sortedBy { it.name }?.forEach { if (it !in this) add(it) }
        }
    }

    /**
     * Resolves one `geosite:X` / `geoip:X` (or `ext:<file>:X`) token. Returns the token to use,
     * or null when the category exists nowhere and the token must be dropped.
     */
    private fun resolveToken(token: String, prefix: String, c: Candidates, defaultCodes: Set<String>?): String? {
        var t = token
        val dir = c.default.parentFile
        // `ext:<file>:<code>` pointing at a file that is not installed would stop the core:
        // fall back to the plain `geoip:`/`geosite:` form and resolve that instead.
        if (t.startsWith("ext:", ignoreCase = true) && dir != null) {
            val rest = t.substring(4)
            val file = rest.substringBefore(':')
            val code = rest.substringAfter(':', "")
            val kind = if (prefix == "geosite:") "geosite" else "geoip"
            if (code.isNotEmpty() && file.startsWith(kind, ignoreCase = true) && !File(dir, file).isFile) {
                LogUtil.w(AppConfig.TAG, "GeoResolver: $t refers to a missing file, using $prefix$code")
                t = "$prefix$code"
            }
        }
        if (defaultCodes == null || !t.startsWith(prefix, ignoreCase = true)) return t

        val body = t.substring(prefix.length)
        val negated = body.startsWith("!")
        val code = body.removePrefix("!").substringBefore('@').trim().uppercase()
        if (code.isEmpty() || code in defaultCodes) return t

        val file = c.others.firstOrNull { codesOf(it)?.contains(code) == true }
        return if (file != null && !negated) {
            LogUtil.i(AppConfig.TAG, "GeoResolver: $t -> ext:${file.name}")
            "ext:${file.name}:$body"
        } else {
            LogUtil.w(AppConfig.TAG, "GeoResolver: $t not found in any geo file, dropped")
            null
        }
    }

    private fun prefixOf(c: Candidates) = if (c.default.name == AppConfig.GEOSITE_DAT) "geosite:" else "geoip:"

    /**
     * Rewrites the `geosite:`/`geoip:` entries of `obj[key]`. Returns false when the list ended up
     * empty although it had entries and [dropIfEmpty] is set (the caller then drops the owner).
     */
    private fun fixList(obj: JsonObject, key: String, c: Candidates, dropIfEmpty: Boolean): Boolean {
        val list = obj.get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: return true
        if (list.size() == 0) return true
        val prefix = prefixOf(c)
        val defaultCodes = codesOf(c.default) // null: unknown, leave everything alone
        val out = JsonArray()
        var touched = false
        for (el in list) {
            val token = el.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            if (token == null) { out.add(el); continue }
            val resolved = resolveToken(token, prefix, c, defaultCodes)
            when {
                resolved == null -> touched = true
                resolved != token -> { touched = true; out.add(com.google.gson.JsonPrimitive(resolved)) }
                else -> out.add(el)
            }
        }
        if (!touched) return true
        if (out.size() == 0) {
            return if (dropIfEmpty) false else { obj.remove(key); true }
        }
        obj.add(key, out)
        return true
    }

    /** `dns.hosts` keys may be `geosite:X`; same treatment. Returns true when something changed. */
    private fun fixHosts(hosts: JsonObject, c: Candidates): Boolean {
        val prefix = prefixOf(c)
        val defaultCodes = codesOf(c.default)
        val entries = hosts.entrySet().map { it.key to it.value }
        val rebuilt = JsonObject()
        var changed = false
        for ((k, v) in entries) {
            val resolved = resolveToken(k, prefix, c, defaultCodes)
            when {
                resolved == null -> changed = true
                resolved != k -> { changed = true; rebuilt.add(resolved, v) }
                else -> rebuilt.add(k, v)
            }
        }
        if (!changed) return false
        entries.forEach { hosts.remove(it.first) }
        rebuilt.entrySet().forEach { hosts.add(it.key, it.value) }
        return true
    }
}
