package app.grandvisor

import org.junit.Assert.*
import org.junit.Test

class NativeSeekCandidateTest {
    @Test fun candidateRunsBeforeMutationAndUsesLatestTarget() {
        val batch=ControlSeekBatch()
        val prior=mutableListOf<Long?>()
        val commands=mutableListOf<Pair<Int,NativeSeekResult>>()
        batch.setCandidate { op, _, expected ->
            prior.add(batch.targetMs)
            commands.add(op to expected)
            expected.copy()
        }
        assertTrue(batch.offer(-20L))
        assertFalse(batch.offer(Long.MAX_VALUE))
        assertEquals(Long.MAX_VALUE,batch.take())
        assertNull(batch.take())
        batch.offer(7L)
        batch.clear()
        assertNull(batch.targetMs)
        assertEquals(listOf(null,0L,Long.MAX_VALUE,null,null,7L),prior)
        assertEquals(listOf(
            1 to NativeSeekResult(1,-1L,0L),
            1 to NativeSeekResult(2,-1L,Long.MAX_VALUE),
            2 to NativeSeekResult(3,Long.MAX_VALUE,-1L),
            2 to NativeSeekResult(3,-1L,-1L),
            1 to NativeSeekResult(1,-1L,7L),
            3 to NativeSeekResult(4,-1L,-1L),
        ),commands)
    }

    @Test fun wrongEffectOrTargetDisablesCandidateAndPreservesKotlinBehavior() {
        for(wrong in listOf(NativeSeekResult(2,-1L,12L),NativeSeekResult(1,12L,12L),NativeSeekResult(1,-1L,13L))) {
            val batch=ControlSeekBatch()
            var calls=0
            batch.setCandidate { _, _, _ -> calls++;wrong }
            assertTrue(batch.offer(12L))
            assertFalse(batch.offer(13L))
            assertEquals(13L,batch.take())
            assertEquals(1,calls)
        }
    }

    @Test fun unavailableOrThrowingCandidateFallsBackOnceAndDoesNotRecur() {
        val candidates=listOf<(Int,Long,NativeSeekResult)->NativeSeekResult?>(
            { _,_,_->null }, { _,_,_->throw IllegalStateException("unavailable") },
            { _,_,_->throw UnsatisfiedLinkError("unavailable") },
        )
        for(candidate in candidates) {
            val batch=ControlSeekBatch()
            var calls=0
            batch.setCandidate { op,arg,expected->calls++;candidate(op,arg,expected) }
            assertTrue(batch.offer(12L))
            assertFalse(batch.offer(13L))
            assertEquals(13L,batch.take())
            assertNull(batch.take())
            assertEquals(1,calls)
        }
    }

    @Test fun switchingModesRequiresIdleAndDisablingClearsEitherMode() {
        val batch=ControlSeekBatch()
        var observed=0
        var candidateCalls=0
        batch.setObserver { _,_,_,pending,_->
            observed++
            assertEquals(batch.targetMs?:-1L,pending)
        }
        batch.offer(1L)
        assertThrows(IllegalStateException::class.java){ batch.setCandidate { _,_,r->r } }
        batch.take()
        batch.setCandidate { _,_,r->candidateCalls++;r }
        batch.offer(2L)
        assertThrows(IllegalStateException::class.java){batch.setObserver { _,_,_,_,_-> }}
        batch.setObserver(null)
        batch.take()
        assertEquals(1,candidateCalls)
        assertEquals(2,observed)
        batch.setObserver { _,_,_,_,_->observed++ }
        batch.setCandidate(null)
        batch.offer(3L)
        assertEquals(3L,batch.take())
        assertEquals(2,observed)
    }

    @Test fun candidateCanDisableItselfBeforeReturningWithoutLosingFinalSeek() {
        val batch=ControlSeekBatch()
        var calls=0
        batch.setCandidate { _,_,expected->calls++;batch.setCandidate(null);expected }
        assertTrue(batch.offer(1L))
        assertFalse(batch.offer(2L))
        assertEquals(2L,batch.take())
        assertEquals(1,calls)
    }
}
