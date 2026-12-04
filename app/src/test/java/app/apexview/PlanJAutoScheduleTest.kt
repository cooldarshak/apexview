package app.apexview

import org.junit.Assert.*
import org.junit.Test

class PlanJAutoScheduleTest {
    @Test fun sevenNamedProfilesAndSevenStagesInExactOrder(){
        assertEquals((0..6).map{"J-MOB-0$it"},PlanJAutoSchedule.profiles.map{it.id})
        assertEquals(listOf("NATIVE","JAVA","SYSTEM","FUNCTIONAL","PERFORMANCE","ENDURANCE","SEEK"),PlanJAutoSchedule.steps.map{it.name})
        assertEquals(listOf(90,25,60,30,120,600,120),PlanJAutoSchedule.steps.map{it.seconds})
        assertEquals(49,PlanJAutoSchedule.profiles.size*PlanJAutoSchedule.steps.size)
        assertEquals(3_600_000L,PlanJAutoSchedule.ANCHOR_MS)
        assertEquals(4_290_000L,PlanJAutoSchedule.minimumReplayMs)
    }
}
