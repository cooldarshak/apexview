package app.grandvisor

import org.junit.Assert.assertEquals
import org.junit.Test

class PlanA22SelectionOutcomeTest {
    @Test fun terminalFailureStopsWithoutWaitingForTimeout() {
        assertEquals(PlanA22SelectionOutcome.TERMINAL_COMPOSITION_FAILURE,
            PlanA22SelectionOutcome.observe(false,true,true,false))
    }
    @Test fun retryInProgressIsNotTerminal() {
        assertEquals(PlanA22SelectionOutcome.WAITING,
            PlanA22SelectionOutcome.observe(false,true,false,false))
    }
    @Test fun timeoutAndReadyAreDistinct() {
        assertEquals(PlanA22SelectionOutcome.SELECTION_TIMEOUT,
            PlanA22SelectionOutcome.observe(false,false,false,true))
        assertEquals(PlanA22SelectionOutcome.READY,
            PlanA22SelectionOutcome.observe(true,false,true,true))
    }
}
