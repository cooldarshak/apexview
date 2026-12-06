package app.apexview

import org.junit.Assert.*
import org.junit.Test

class PlanRScenarioScheduleTest {
    @Test fun coversEachRealOverlayAndFeedCountExactlyOnce(){
        val cells=PlanRScenarioSchedule.cells
        assertEquals(12,cells.size)
        assertEquals(12,cells.map{it.id}.distinct().size)
        assertEquals(setOf(true to true,true to false,false to true,false to false),
            cells.map{it.overlay.map to it.overlay.tower}.toSet())
        PlanRScenarioSchedule.overlays.forEach { overlay ->
            assertEquals(listOf(1,4,8),cells.filter{it.overlay==overlay}.map{it.count})
        }
    }
}
