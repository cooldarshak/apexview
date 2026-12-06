package app.apexview

import org.junit.Assert.*
import org.junit.Test

class PlanRProductionProfileTest {
    @Test fun rustAndAndroidTransportProfilesAreDistinct(){
        val rust=PlanRProductionProfile.entries.filter{it.rustProtocol>0}
        assertEquals(listOf(1,2,3),rust.map{it.rustProtocol})
        assertTrue(rust.all{it.transportTrial})
        assertEquals(6,PlanRProductionProfile.entries.count{it.transportTrial})
        assertFalse(PlanRProductionProfile.STANDARD.transportTrial)
        assertFalse(PlanRProductionProfile.PROGRESSIVE_NATIVE.transportTrial)
    }
}
