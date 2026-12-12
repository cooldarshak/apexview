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
        assertTrue(route.publish(candidate))
        assertNull(route.visibleOldSlots())
        assertSame(candidate, route.active())
        assertSame(candidate, route.sourceForSeekReset(8_000_000L))
        assertSame(candidate, route.sourceForSeekReset(8_020_000L))
        assertNull(route.sourceForSeekReset(8_040_000L))
    }

    @Test fun cancellationsBeforeReadLeaveTheOriginalGraphAvailable() {
        val route = ArchiveVideoSplice<Any>()
        assertTrue(route.arm(spec))
        assertTrue(route.cancelBeforeRead(candidate))
        assertNull(route.sourceFor(8))
        assertTrue(route.arm(spec.copy(group = 9)))
        assertNull(route.closeExcept(candidate))
        assertNull(route.active())
        assertFalse(route.arm(spec.copy(group = 10)))
    }
}
