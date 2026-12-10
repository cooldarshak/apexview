package app.grandvisor.tiled

import org.junit.Assert.*
import org.junit.Test

class ProgressiveReuseGateTest {
    @Test fun typedTimingReasonsRetainPermanentDeclinePolicy() {
        for (code in 9..14) assertTrue(permanentProgressiveDeliveryDecline(code))
        for (code in listOf(2,3,7,8)) assertTrue(permanentProgressiveDeliveryDecline(code))
        for (code in listOf(0,1,4,5,6,15)) assertFalse(permanentProgressiveDeliveryDecline(code))
    }

    @Test fun onlyUnqualifiedPermanentDeclineBeforeAnyLocalUnitRetiresOptionalWorker() {
        assertTrue(retireUnqualifiedProgressive(permanent = true, acceptedUnits = 0, previouslyQualified = false))
        for (permanent in listOf(false,true)) for (units in listOf(0,1,12)) for (prior in listOf(false,true)) {
            if (!permanent || units > 0 || prior)
                assertFalse(retireUnqualifiedProgressive(permanent,units,prior))
        }
    }

    @Test fun reservationDispositionTracksRetirementAndTransferExactly() {
        assertEquals("RELEASED_AFTER_RETIRE_CONFIRMATION",
            progressiveReservationDisposition(false,1024L,true))
        assertEquals("RETAINED_UNCONFIRMED",
            progressiveReservationDisposition(false,1024L,false))
        assertEquals("TRANSFERRED_TO_COMPLETED_RESULT",
            progressiveReservationDisposition(true,1024L,true))
        assertEquals("NO_CAPTURE_RESERVATION",
            progressiveReservationDisposition(false,0L,true))
    }

    @Test fun coldOwnerChangesFailuresAndPeriodicRechecks() {
        val gate = ProgressiveReuseGate(2)
        val owner = Any()
        assertFalse(gate.allows(owner,1,true))
        gate.compared(owner,1,true)
        assertFalse(gate.allows(owner,1,false))
        assertFalse(gate.allows(owner,2,true))
        assertFalse(gate.allows(Any(),1,true))
        repeat(2) { assertTrue(gate.allows(owner,1,true)); gate.direct() }
        assertFalse(gate.allows(owner,1,true))
        assertTrue(gate.previouslyQualified(owner,1)) // periodic independent comparison still needed
        gate.compared(owner,1,false)
        assertFalse(gate.allows(owner,1,true))
        gate.compared(owner,1,true)
        assertTrue(gate.allows(owner,1,true))
        gate.reset()
        assertFalse(gate.allows(owner,1,true))
    }
}
