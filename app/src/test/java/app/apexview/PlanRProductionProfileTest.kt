package app.apexview

import org.junit.Assert.*
import org.junit.Test

class PlanRProductionProfileTest {
    @Test fun allFifteenProfilesRemainExplicitAndProgressiveIsNotFiniteOnly(){
        assertEquals(15,PlanRProductionProfile.entries.size)
        assertEquals(setOf(PlanRProductionProfile.NO_PREFETCH,PlanRProductionProfile.NO_REUSE,
            PlanRProductionProfile.SOURCE_ORDER,PlanRProductionProfile.FULL_RUST_PROOF,
            PlanRProductionProfile.RANGE_2,PlanRProductionProfile.RANGE_4),
            PlanRProductionProfile.entries.filter{it.requiresFiniteClear}.toSet())
        assertFalse(PlanRProductionProfile.PROGRESSIVE_NATIVE.requiresFiniteClear)
        assertFalse(PlanRProductionProfile.NO_EARLY_INSPECTION.requiresFiniteClear)
    }
    @Test fun transportTrialIsBoundToExactSourceOwner(){
        try {
            val first=PlanRProduction.select(PlanRProductionProfile.HTTP1)
            assertSame(first,PlanRProduction.mediaTrial(first))
            assertNull(PlanRProduction.mediaTrial(null))
            val replacement=PlanRProduction.select(PlanRProductionProfile.RUST_HTTP1)
            assertNull(PlanRProduction.mediaTrial(first))
            assertSame(replacement,PlanRProduction.mediaTrial(replacement))
            val standard=PlanRProduction.select(PlanRProductionProfile.STANDARD)
            assertSame(standard,PlanRProduction.mediaTrial(first))
        }finally{PlanRProduction.reset()}
    }
    @Test fun onlyBeforeRequestAdmissionErrorsPermitOrdinaryFallback(){
        for(code in -8L..0L)assertEquals(code == -4L || code == -7L,PlanRProduction.canUseNativeAdmissionFallback(code))
    }
    @Test fun rustAndAndroidTransportProfilesAreDistinct(){
        val rust=PlanRProductionProfile.entries.filter{it.rustProtocol>0}
        assertEquals(listOf(1,2,3),rust.map{it.rustProtocol})
        assertTrue(rust.all{it.transportTrial})
        assertEquals(6,PlanRProductionProfile.entries.count{it.transportTrial})
        assertFalse(PlanRProductionProfile.STANDARD.transportTrial)
        assertFalse(PlanRProductionProfile.PROGRESSIVE_NATIVE.transportTrial)
    }
}
