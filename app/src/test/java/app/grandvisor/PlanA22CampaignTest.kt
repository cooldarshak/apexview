package app.grandvisor

import org.junit.Assert.*
import org.junit.Test

class PlanA22CampaignTest {
    @Test fun completeHasAllRequestedUniquePairs() {
        val pairs=PlanA22CampaignMode.COMPLETE.pairs(123)
        assertEquals(15,pairs.size)
        assertEquals(15,pairs.map{it.id}.distinct().size)
        assertTrue(pairs.any{it.factor==PlanA2AutomaticSchedule.Factor.SCHEDULER_SHADOW&&it.count==8})
        assertTrue(pairs.any{it.factor==PlanA2AutomaticSchedule.Factor.MAP_POSE&&it.count==1})
    }
    @Test fun timelinePairsBalanceOrder() {
        assertEquals(listOf(false,true,true,false,false,true),PlanA22CampaignMode.COMPLETE.timelineOrder())
    }
}
