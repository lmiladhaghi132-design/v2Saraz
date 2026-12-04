package com.v2ray.ang.core.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLiveFreezeTest {

    private val frozen = listOf("a", "b", "c")

    @Test
    fun nothingIsVisibleOutsideAround() {
        assertEquals(null, AutoLiveFreeze.current())
    }

    @Test
    fun freezeIsVisibleInsideAndGoneAfterNormalReturn() {
        val seen = AutoLiveFreeze.around(frozen) { AutoLiveFreeze.current() }
        assertSame(frozen, seen)
        assertEquals(null, AutoLiveFreeze.current())
    }

    @Test
    fun freezeIsGoneAfterAnException() {
        try {
            AutoLiveFreeze.around(frozen) { throw IllegalStateException("build failed") }
            assertTrue("must throw", false)
        } catch (e: IllegalStateException) {
            assertEquals("build failed", e.message)
        }
        assertEquals(null, AutoLiveFreeze.current())
    }

    @Test
    fun freezeIsGoneAfterAnError() {
        try {
            AutoLiveFreeze.around(frozen) { throw OutOfMemoryError("boom") }
        } catch (e: OutOfMemoryError) {
        }
        assertEquals(null, AutoLiveFreeze.current())
    }

    @Test
    fun nullFreezeRunsTheBlockAndTouchesNothing() {
        val seen = AutoLiveFreeze.around(null) { AutoLiveFreeze.current() }
        assertEquals(null, seen)
        assertEquals(null, AutoLiveFreeze.current())
    }

    @Test
    fun nestedCallsRestoreThePreviousValue() {
        val inner = listOf("z")
        AutoLiveFreeze.around(frozen) {
            AutoLiveFreeze.around(inner) { assertSame(inner, AutoLiveFreeze.current()) }
            assertSame(frozen, AutoLiveFreeze.current())
        }
        assertEquals(null, AutoLiveFreeze.current())
    }

    @Test
    fun otherThreadsNeverSeeTheFreeze() {
        var seenElsewhere: List<String>? = listOf("sentinel")
        AutoLiveFreeze.around(frozen) {
            val t = Thread { seenElsewhere = AutoLiveFreeze.current() }
            t.start(); t.join()
        }
        assertEquals(null, seenElsewhere)
    }

    @Test
    fun aFailedBuildDoesNotLeakIntoTheNextBuildOnTheSameThread() {
        runCatching { AutoLiveFreeze.around(frozen) { error("first build failed") } }
        val next = AutoLiveFreeze.around(null) { AutoLiveFreeze.current() }
        assertEquals(null, next)
        assertFalse(AutoLiveFreeze.current() != null)
    }

    @Test
    fun restrictToKeepsFrozenOrderAndNeverAddsMembers() {
        assertEquals(listOf("a", "c"), AutoLiveFreeze.restrictTo(frozen, setOf("c", "a", "x", "y")))
    }

    @Test
    fun restrictToIsEmptyWhenNothingIsLeft() {
        assertEquals(emptyList<String>(), AutoLiveFreeze.restrictTo(frozen, listOf("x", "y")))
        assertEquals(emptyList<String>(), AutoLiveFreeze.restrictTo(frozen, emptyList()))
    }
}
