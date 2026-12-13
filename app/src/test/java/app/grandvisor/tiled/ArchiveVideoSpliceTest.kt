package app.grandvisor.tiled

import org.junit.Assert.*
import org.junit.Test

class ArchiveVideoSpliceTest {
    private val candidate = Any()
    private val spec = ArchiveVideoSplice.Spec(candidate, 8, 8_000_000L, 9_000_000L, setOf(0, 2))

    @Test fun queueIntervalsRequireTheSameArmedGroupAndOrderedClocks() {
        var clock = 100L
        val route = ArchiveVideoSplice<Any> { clock }
        assertTrue(route.arm(spec.copy(adaptive=true)))
        clock = 150L
        assertSame(candidate,route.claimBoundary(8))
        route.opened(candidate,8,200)
        assertNull(route.timing(candidate))
        assertTrue(route.submitted(8_050_000,500))
        assertNull(route.timing(Any()))
        assertEquals(ArchiveVideoSplice.Timing(8,100,150,200,500,8_050_000),route.timing(candidate))
        route.publish(candidate)
        assertNull(route.timing(candidate))
    }

    @Test fun failedClaimFencesLateFramesAndKeepsBothSourcesUntilRetirement() {
        val route = ArchiveVideoSplice<Any>()
        val installed = Any()
        assertTrue(route.arm(spec.copy(source=installed,group=5,startUs=5_000_000,endUs=6_000_000)))
        assertSame(installed,route.sourceFor(5))
        route.opened(installed,5,1)
        assertTrue(route.submitted(5_000_000,2))
        assertNotNull(route.publish(installed))
        assertTrue(route.arm(spec.copy(adaptive=true)))
        assertFalse(route.rejectClaim(candidate))
        assertSame(candidate,route.claimBoundary(8))
        assertFalse(route.rejectClaim(installed))
        route.opened(candidate,8,3)
        assertTrue(route.submitted(8_000_000,4))
        assertTrue(route.rejectClaim(candidate))
        assertNull(route.firstSubmission(candidate))
        assertNull(route.publish(candidate))
        assertFalse(route.submitted(8_001_000,5))
        assertNull(route.sourceForSeekReset(0))
        assertThrows(java.io.IOException::class.java) { route.sourceFor(9) }
        assertEquals(listOf(installed,candidate),route.closeExcept(null))
        assertTrue(route.closeExcept(null).isEmpty())
    }

    @Test fun decoderClaimFailureTriggersRecoveryEvenWithoutDecoderRelease() = kotlinx.coroutines.runBlocking<Unit> {
        for (afterClaim in listOf(false,true)) {
            val route = ArchiveVideoSplice<Any>()
            val boundary = ClearHandoffBoundary()
            var recovery = 0
            try {
                ArchiveCompositionStartup().start(preflight={ candidate },releaseSources={
                    assertTrue(route.arm(spec))
                    if(afterClaim) route.sourceFor(8)
                    if(!route.cancelBeforeRead(candidate)) assertTrue(afterClaim)
                    throw java.io.IOException("injected output timeout")
                },replaceHost={ fail("late publication") },restoreSources={
                    if(route.rejectClaim(candidate)) boundary.rejectClaim()
                    if(boundary.requiresRecovery) recovery++
                },dispose={})
                fail("did not throw")
            } catch (e:java.io.IOException) { assertEquals("injected output timeout",e.message) }
            assertEquals(if(afterClaim) 1 else 0,recovery)
            assertFalse(boundary.decoderReleaseStarted)
            if(!afterClaim) assertNull(route.sourceFor(9))
        }
    }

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
