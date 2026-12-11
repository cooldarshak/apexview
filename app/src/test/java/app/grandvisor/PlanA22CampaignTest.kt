package app.grandvisor

import org.junit.Assert.*
import org.junit.Test

class PlanA22CampaignTest {
    @Test fun completeHasAllRequestedUniquePairs() {
        assertEquals(20*60_000L,PlanA22CampaignMode.COMPLETE.budgetMs)
        val pairs=PlanA22CampaignMode.COMPLETE.pairs(123)
        assertEquals(15,pairs.size)
        assertEquals(PlanA2AutomaticSchedule.Factor.A2_1_SOURCE_TIMELINE,pairs.first().factor)
        assertEquals(15,pairs.map{it.id}.distinct().size)
        assertTrue(pairs.any{it.factor==PlanA2AutomaticSchedule.Factor.SCHEDULER_SHADOW&&it.count==8})
        assertTrue(pairs.any{it.factor==PlanA2AutomaticSchedule.Factor.MAP_POSE&&it.count==1})
    }
    @Test fun sequenceIncludesOriginalContinuityAndFiveToOne() {
        val counts=PlanA22CampaignMode.selectionCounts
        assertEquals(listOf(4,2,4,8,4,1),counts.take(6))
        assertTrue(counts.zipWithNext().contains(5 to 1))
    }
    @Test fun timelinePairsBalanceOrder() {
        assertEquals(listOf(false,true,true,false,false,true),PlanA22CampaignMode.COMPLETE.timelineOrder())
    }
    @Test fun extendedRepeatsAreUniqueAndBalanced() {
        val pairs=PlanA22CampaignMode.EXTENDED.pairs(123)
        assertEquals(45,pairs.size)
        assertEquals(45,pairs.map{it.id}.distinct().size)
        assertEquals(!pairs[0].comparisonFirst,pairs[15].comparisonFirst)
        assertEquals(pairs[0].comparisonFirst,pairs[30].comparisonFirst)
    }
}
