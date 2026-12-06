package app.apexview

import org.junit.Assert.*
import org.junit.Test

class PlanRBenchmarkQualificationTest {
    @Test fun frozenAndMissingCountersAreNotQualified(){
        assertEquals("STALL_OBSERVED",PlanRBenchmarkQualification.playbackStatus(60_000,0,0))
        assertEquals("STALL_OBSERVED",PlanRBenchmarkQualification.playbackStatus(60_000,60_000,0))
        assertEquals("INCONCLUSIVE_DECODER_COUNTER",PlanRBenchmarkQualification.playbackStatus(60_000,60_000,-1))
        assertEquals("INCOMPLETE_WINDOW",PlanRBenchmarkQualification.playbackStatus(100,100,1))
        assertNull(PlanRBenchmarkQualification.playbackStatus(60_000,32_000,1_600))
    }
    @Test fun evidenceCannotComeFromLaterSeek(){
        assertEquals("MEASURED",PlanRBenchmarkQualification.evidenceStatus(1,0,"ABSENT"))
        assertEquals("MEASURED_STARTUP_ONLY",PlanRBenchmarkQualification.evidenceStatus(0,1,"ABSENT"))
        assertEquals("ABSENT",PlanRBenchmarkQualification.evidenceStatus(0,0,"ABSENT"))
    }
}
