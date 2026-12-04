package com.v2ray.ang.core.auto

import com.v2ray.ang.core.auto.AutoSim.Models
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A member of the running Auto group is deleted. Before the fix the core kept the deleted guid as its best node:
 * the UI could not resolve its label ("selecting" forever) and, after a Core restart, the deleted node stayed UNKNOWN
 * (its probes can only end as LOCAL_ERROR, which is ignored) so no failover or switch ever happened.
 */
class MemberRemovalTest {

    private val ids = (0 until 6).map { "n$it" }

    /** n0 is clearly the best node, the others are slower; settled for 5 minutes with n0 active. */
    private fun settled(): AutoSim {
        val sim = AutoSim()
        ids.forEachIndexed { i, g -> sim.model(g, Models.ok(60L + i * 40L)) }
        sim.start(ids, "n0")
        sim.runFor(5 * 60_000L)
        assertEquals("precondition: n0 is the active best node", "n0", sim.core.bestNode)
        assertEquals(NodeState.HEALTHY, sim.core.stateOf("n0"))
        return sim
    }

    private fun assertSettledOnRemaining(sim: AutoSim, remaining: List<String>) {
        val best = sim.core.bestNode
        assertNotNull("a new best node exists", best)
        assertTrue("best $best is one of the remaining members", best in remaining)
        val st = sim.core.status(sim.now)
        assertEquals(best, st.currentGuid)
        assertFalse("not stuck selecting: ${st.phase}", st.phase == AutoPhase.SELECTING || st.phase == AutoPhase.PROBING || st.phase == AutoPhase.REVALIDATE)
        assertEquals("only the remaining members are tracked", remaining.toSet(), sim.core.nodeIds())
    }

    @Test
    fun removingTheActiveNodePicksANewBestQuickly() {
        val sim = settled()
        val t0 = sim.now
        val remaining = ids - "n0"
        sim.at(t0 + 1_000) { onMembersChanged(remaining, t0 + 1_000) }
        sim.runFor(10_000L)

        assertSettledOnRemaining(sim, remaining)
        assertEquals("the fastest remaining member wins", "n1", sim.core.bestNode)
        val apply = sim.applies.last { it.at >= t0 + 1_000 }
        assertEquals("n1", apply.action.guid)
        assertNull("no previous best to switch from", apply.action.from)
        assertTrue("re-selected within 5 s of the removal", apply.at - (t0 + 1_000) <= 5_000L)
        assertEquals("no probe of the removed node after in-flight ones ended", 0, sim.probesOf("n0", from = t0 + 1_000 + 10_000L))
    }

    @Test
    fun removingTheActiveNodeAfterACoreRestartDoesNotLeaveTheDeletedNodeAsBest() {
        // Path 2: the deletion was only noticed when the Core was rebuilt (the new Core has no n0).
        val sim = settled()
        val t0 = sim.now
        val remaining = ids - "n0"
        sim.at(t0 + 1_000) {
            reconcileMembers(remaining, t0 + 1_000)
            onCoreRestarted(t0 + 1_000)
        }
        sim.runFor(60_000L)

        assertSettledOnRemaining(sim, remaining)
        assertEquals("n1", sim.core.bestNode)
    }

    @Test
    fun removingAnInactiveNodeKeepsTheActiveNodeAndMakesNoSwitch() {
        val sim = settled()
        val t0 = sim.now
        val applied = sim.applies.size
        val remaining = ids - "n3"
        sim.at(t0 + 1_000) { onMembersChanged(remaining, t0 + 1_000) }
        sim.runFor(60_000L)

        assertEquals("n0", sim.core.bestNode)
        assertEquals("no switch was made", applied, sim.applies.size)
        assertEquals(remaining.toSet(), sim.core.nodeIds())
    }

    @Test
    fun removingTheActiveNodeWhileAFailoverIsRunningStillEndsOnAHealthyMember() {
        val sim = AutoSim()
        ids.forEachIndexed { i, g -> sim.model(g, Models.ok(60L + i * 40L)) }
        sim.model("n0", Models.deadFrom(5 * 60_000L, 60))
        sim.start(ids, "n0")
        sim.runUntil(5 * 60_000L + 2_000L)            // n0 has just started to fail
        val t0 = sim.now
        val remaining = ids - "n0"
        sim.at(t0 + 100) { onMembersChanged(remaining, t0 + 100) }
        sim.runFor(2 * 60_000L)

        assertSettledOnRemaining(sim, remaining)
    }

    @Test
    fun removingEveryMemberLeavesNoBestAndDoesNotCrash() {
        val sim = settled()
        val t0 = sim.now
        sim.at(t0 + 1_000) { onMembersChanged(emptyList(), t0 + 1_000) }
        sim.runFor(60_000L)

        assertNull(sim.core.bestNode)
        assertTrue(sim.core.nodeIds().isEmpty())
        assertEquals(0, sim.core.status(sim.now).poolSize)
    }
}
