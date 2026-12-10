package app.grandvisor

import app.grandvisor.PlanA2ActivationEvidence.Event
import app.grandvisor.tiled.ArchiveLaneCandidate
import org.junit.Assert.*
import org.junit.Test

class PlanA2ActivationEvidenceTest {
    @Test fun staleSessionEndCannotRetireNextArmAndIdleEventsDiscarded() {
        val e=PlanA2ActivationEvidence
        e.mark(Event.DESCRIPTOR_CREATED)
        val first=e.begin()
        try {
            e.mark(Event.DESCRIPTOR_CREATED)
            assertEquals(1L,e.snapshot(first).getJSONObject("counts").getLong("DESCRIPTOR_CREATED"))
            assertThrows(IllegalStateException::class.java){e.begin()}
        } finally { e.end(first) }
        val next=e.begin()
        try {
            e.end(first)
            e.mark(Event.MAP_NATIVE_DRAW)
            val row=e.snapshot(next)
            assertEquals("PROCESS_EVENTS_NOT_OWNER_OR_SCANOUT_PROOF",row.getString("scope"))
            assertEquals(0L,row.getJSONObject("counts").getLong("DESCRIPTOR_CREATED"))
            assertEquals(1L,row.getJSONObject("counts").getLong("MAP_NATIVE_DRAW"))
            assertEquals(0L,e.snapshot(first).getJSONObject("counts").getLong("MAP_NATIVE_DRAW"))
        } finally { e.end(next) }
    }
    @Test fun actualLaneDecisionAndMismatchAreSeparateCounters() {
        val e=PlanA2ActivationEvidence
        val arm=e.begin()
        try {
            val lane=ArchiveLaneCandidate(4,{true},{1L},{_,op,_->if(op==1)1 else 0},{1},{})
            assertEquals(1,lane.decide(1,lane.ticket(),1))
            assertEquals(7,lane.decide(5,1L,7))
            val counts=e.snapshot(arm).getJSONObject("counts")
            assertEquals(1L,counts.getLong("LANE_APPLIED"))
            assertEquals(1L,counts.getLong("LANE_FALLBACK"))
        } finally { e.end(arm) }
    }
}
