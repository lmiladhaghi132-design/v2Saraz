package com.v2ray.ang.core.auto

/** Parses durations such as "500ms", "2s", "1m", "1h" (used by the advanced JSON config). */
object Durations {
    private val pattern = Regex("^\\s*(\\d+(?:\\.\\d+)?)\\s*(ms|s|m|h)\\s*$", RegexOption.IGNORE_CASE)

    fun parseMs(text: String?): Long? {
        val m = pattern.matchEntire(text ?: return null) ?: return null
        val n = m.groupValues[1].toDouble()
        val unit = when (m.groupValues[2].lowercase()) {
            "ms" -> 1.0; "s" -> 1_000.0; "m" -> 60_000.0; else -> 3_600_000.0
        }
        return (n * unit).toLong()
    }
}
