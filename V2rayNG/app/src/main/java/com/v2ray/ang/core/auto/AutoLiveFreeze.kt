package com.v2ray.ang.core.auto

/**
 * One-build hand-over of the live member set that a RUNNING Auto session already tracks, so a Core reload
 * (network handover) rebuilds exactly that set instead of re-ranking. Pure Kotlin (no Android) so it is unit tested.
 *
 * Nothing is stored: the value exists only inside [around] and is removed in `finally`, on the same thread
 * that set it, so it cannot outlive one config build. The owner of the set is the running Auto session
 * (AutoRuntime), which lives only inside the service process.
 */
object AutoLiveFreeze {
    private val holder = ThreadLocal<List<String>?>()

    /** The set for the build running on THIS thread, or null (always null outside [around]). */
    fun current(): List<String>? = holder.get()

    /**
     * Runs [block] with [freeze] visible to [current] on this thread. A null [freeze] just runs [block]
     * and touches no state. The previous value is restored (or removed) on every exit path.
     */
    fun <T> around(freeze: List<String>?, block: () -> T): T {
        if (freeze == null) return block()
        val previous = holder.get()
        holder.set(freeze)
        try {
            return block()
        } finally {
            if (previous == null) holder.remove() else holder.set(previous)
        }
    }

    /**
     * The part of [frozen] that is still in [pool], in frozen order. Never adds members: a node the Auto
     * session does not know must not appear in a rebuilt config. Empty means the frozen set is unusable.
     */
    fun restrictTo(frozen: List<String>, pool: Collection<String>): List<String> {
        val set = pool.toHashSet()
        return frozen.filter { it in set }
    }
}
