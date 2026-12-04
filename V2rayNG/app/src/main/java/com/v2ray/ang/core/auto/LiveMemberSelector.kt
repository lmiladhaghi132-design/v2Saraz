package com.v2ray.ang.core.auto

/**
 * Picks which Auto members are built into the live Core config. Pure Kotlin (no Android/MMKV) so it can be unit tested.
 *
 * The stored member list is never trimmed; this only decides what a Core build contains.
 */
object LiveMemberSelector {

    /**
     * @param ordered best-first member guids (as persisted in the Auto group).
     * @param recentlyFailed guids with a recent failure; they rank after the others but still fill the list
     *   up to [limit], so the result is never shorter than min(limit, ordered.size).
     * @param limit maximum live members; `<= 0` or `>= ordered.size` returns [ordered] unchanged (same instance).
     */
    fun selectLive(ordered: List<String>, recentlyFailed: Set<String>, limit: Int): List<String> {
        if (limit <= 0 || limit >= ordered.size) return ordered
        val preferred = ArrayList<String>(limit)
        val deferred = ArrayList<String>()
        for (g in ordered) {
            if (g in recentlyFailed) deferred.add(g) else preferred.add(g)
        }
        return (preferred + deferred).take(limit)
    }
}
