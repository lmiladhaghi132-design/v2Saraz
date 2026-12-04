package com.v2ray.ang.core.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LiveMemberSelectorTest {

    private val ordered = listOf("a", "b", "c", "d", "e", "f")

    @Test
    fun limitZeroOrNegativeReturnsTheSameList() {
        assertSame(ordered, LiveMemberSelector.selectLive(ordered, setOf("a", "b"), 0))
        assertSame(ordered, LiveMemberSelector.selectLive(ordered, setOf("a", "b"), -5))
    }

    @Test
    fun limitNotBelowPoolSizeReturnsTheSameList() {
        assertSame(ordered, LiveMemberSelector.selectLive(ordered, setOf("a"), ordered.size))
        assertSame(ordered, LiveMemberSelector.selectLive(ordered, setOf("a"), 100))
    }

    @Test
    fun cutsToLimitKeepingBestFirstOrder() {
        assertEquals(listOf("a", "b", "c"), LiveMemberSelector.selectLive(ordered, emptySet(), 3))
    }

    @Test
    fun recentlyFailedNodesRankAfterTheOthers() {
        assertEquals(listOf("c", "d", "e"), LiveMemberSelector.selectLive(ordered, setOf("a", "b"), 3))
    }

    @Test
    fun failedNodesFillTheListWhenTooFewAreHealthy() {
        val r = LiveMemberSelector.selectLive(listOf("a", "b", "c", "d"), setOf("a", "b", "c"), 2)
        assertEquals(listOf("d", "a"), r)
    }

    @Test
    fun resultIsNeverShorterThanMinOfLimitAndPool() {
        for (limit in 1..8) {
            val r = LiveMemberSelector.selectLive(ordered, ordered.toSet(), limit)
            assertEquals(minOf(limit, ordered.size), r.size)
            assertEquals(r.size, r.toSet().size)
        }
    }

    @Test
    fun unknownFailedGuidsAreIgnored() {
        assertEquals(listOf("a", "b"), LiveMemberSelector.selectLive(ordered, setOf("zzz"), 2))
    }

    @Test
    fun emptyPoolStaysEmpty() {
        assertEquals(emptyList<String>(), LiveMemberSelector.selectLive(emptyList(), emptySet(), 10))
    }
}
