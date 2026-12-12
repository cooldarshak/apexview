package app.grandvisor.tiled

import org.junit.Assert.*
import org.junit.Test

class ArchiveVideoSpliceTest {
    private val candidate = Any()
    private val spec = ArchiveVideoSplice.Spec(candidate, 8, 8_000_000L, 9_000_000L, setOf(0, 2))

    @Test fun openedSegmentsCannotBeReassigned() {
        val route = ArchiveVideoSplice<Any>()
        assertNull(route.sourceFor(7))
        assertEquals(8, route.nextAfter(6))
        assertNull(route.sourceFor(8))
        assertFalse(route.arm(spec))
        assertEquals(9, route.nextAfter(6))
    }

    @Test fun onlyExactNewOutputCanPublishTheChangedSlots() {
        val route = ArchiveVideoSplice<Any>()
        assertTrue(route.arm(spec))
        assertEquals(setOf(0, 2), route.visibleOldSlots())
        assertNull(route.sourceFor(7))
        assertSame(candidate, route.sourceFor(8))
        assertFalse(route.cancelBeforeRead(candidate))
        assertSame(candidate, route.sourceForSeekReset(15_000_000L))
        route.opened(candidate, 8, 200)
        assertFalse(route.submitted(8_000_000L, 199))
        assertFalse(route.submitted(7_999_999L, 200))
        assertFalse(route.submitted(9_000_000L, 200))
        assertTrue(route.submitted(8_020_000L, 201))
        assertNotNull(route.publish(candidate))
        assertNull(route.visibleOldSlots())
        assertSame(candidate, route.active())
        assertSame(candidate, route.sourceForSeekReset(8_000_000L))
        assertSame(candidate, route.sourceForSeekReset(8_020_000L))
        assertNull(route.sourceForSeekReset(8_040_000L))
    }

    @Test fun consecutiveSwitchesKeepOnlyTheLatestPublishedCandidateAndFenceOlderGroups() {
        val route = ArchiveVideoSplice<Any>()
        assertTrue(route.arm(spec))
        assertSame(candidate, route.sourceFor(8))
        route.opened(candidate, 8, 200)
        assertTrue(route.submitted(8_020_000L, 201))
        assertNull(route.publish(candidate)?.retiredSource)

        val next = Any()
        val cutover = spec.copy(source = next, group = 10, startUs = 10_000_000, endUs = 11_000_000)
        assertEquals(10, route.nextAfter(9))
        assertTrue(route.arm(cutover))
        assertSame(candidate, route.sourceFor(9))
        assertSame(next, route.sourceFor(10))
        route.opened(next, 10, 300)
        assertFalse(route.submitted(10_020_000L, 299))
        assertTrue(route.submitted(10_020_000L, 301))
        assertSame(candidate, route.publish(next)?.retiredSource)
        assertSame(next, route.sourceFor(11))
        assertSame(next, route.sourceForSeekReset(9_000_000L))
        assertThrows(java.io.IOException::class.java) { route.sourceFor(9) }
        assertEquals(listOf(next), route.closeExcept(null))
    }

    @Test fun cancellationsBeforeReadLeaveTheOriginalGraphAvailable() {
        val route = ArchiveVideoSplice<Any>()
        assertTrue(route.arm(spec))
        assertTrue(route.cancelBeforeRead(candidate))
        assertNull(route.sourceFor(8))
        assertTrue(route.arm(spec.copy(group = 9)))
        assertTrue(route.closeExcept(candidate).isEmpty())
        assertNull(route.active())
        assertFalse(route.arm(spec.copy(group = 10)))
    }

    @Test fun preparedAdaptiveBoundaryReplacesOnlyTheExactUnreadGroup() {
        val route = ArchiveVideoSplice<Any>()
        route.sourceFor(19)
        assertTrue(route.arm(spec.copy(adaptive = true)))
        assertEquals(8, route.discardFrom())
        assertNull(route.claimBoundary(9))
        assertNull(route.claimBoundary(7))
        assertNull(route.visibleOldSlots())
        assertSame(candidate, route.claimBoundary(8))
        assertNull(route.discardFrom())
        assertFalse(route.cancelBeforeRead(candidate))
        assertFalse(route.submitted(8_000_000L, 100))
        route.opened(candidate, 8, 120)
        assertTrue(route.submitted(8_000_000L, 150))
        assertNotNull(route.publish(candidate))
        assertSame(candidate, route.active())
    }
}
