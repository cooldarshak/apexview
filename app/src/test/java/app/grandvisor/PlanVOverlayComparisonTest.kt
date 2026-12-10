package app.grandvisor

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlanVOverlayComparisonTest {
    private val original=PlanRScenarioSchedule.Overlay("CURRENT",true,true)
    @Test fun everyFeedCountHasFourBalancedBlocksAndAllDirectedOverlayPairs() {
        val schedule=PlanVOverlayComparison.schedule(PlanVOverlayConfig(),original,912)
        assertEquals(48,schedule.size)
        for(count in listOf(1,4,8)){
            val blocks=schedule.filter { it.cell.count==count }.groupBy { it.block }.values
            assertEquals(4,blocks.size)
            for(position in 0..3)
                assertEquals(4,blocks.map { it[position].cell.overlay }.distinct().size)
            assertEquals(12,blocks.flatMap{it.map { row->row.cell.overlay }.zipWithNext()}.distinct().size)
        }
        assertEquals(schedule,PlanVOverlayComparison.schedule(PlanVOverlayConfig(),original,912))
        assertEquals(48,schedule.map{it.id}.distinct().size)
    }
    @Test fun enduranceUsesOnlyRequestedConfiguration(){
        val config=PlanVOverlayConfig(8)
        val cell=PlanVOverlayComparison.schedule(config,original,12).single().cell
        assertEquals(8,cell.count);assertSame(original,cell.overlay)
        assertEquals(600_000L,config.windowMs)
        assertTrue(config.replayRequiredMs(1.5f)>915_000)
    }
    @Test fun countsKeepObservedDistinctFromQualifiedAndPhysicalUnknown(){
        val rows=JSONArray().put(JSONObject().put("result","OBSERVED").put("qualification","QUALIFIED_INTERNAL"))
            .put(JSONObject().put("result","OBSERVED").put("qualification","UNVERIFIED_GEOMETRY"))
            .put(JSONObject().put("result","NOT_RUN"))
        val counts=PlanVOverlayComparison.windowCounts(rows)
        assertEquals(2,counts.getInt("observedWindows"))
        assertEquals(1,counts.getInt("qualifiedInternalWindows"))
        assertEquals(2,counts.getInt("unqualifiedOrNotRun"))
        assertEquals("UNKNOWN",counts.getString("physicalPresentation"))
    }
    @Test fun matchedCpuEffectsRejectChangedRenditionThermalAndObserver(){
        fun row(map:Boolean,cpu:Double)=JSONObject().put("feeds",4).put("block",2).put("map",map).put("tower",false)
            .put("qualification","QUALIFIED_INTERNAL").put("routeEvidence","clear720").put("thermal",1)
            .put("displayEvidence","internal60").put("playbackSpeed",1.5).put("detailedObserver",false)
            .put("targetMeasurementStartMs",30000L).put("cpuPercentOneCore",cpu)
        val off=row(false,115.0);val map=row(true,126.0)
        fun comparison():JSONObject{
            val values=PlanVOverlayComparison.effects(JSONArray().put(off).put(map))
            return (0 until values.length()).map { values.getJSONObject(it) }.single {
                it.getInt("feeds")==4 && it.getInt("block")==2 && it.getString("overlay")=="MAP"
            }
        }
        assertEquals(11.0,comparison().getDouble("cpuPercentagePointDelta"),0.0)
        map.remove("displayEvidence")
        assertFalse(comparison().getBoolean("matched"))
        map.put("displayEvidence","internal60")
        map.put("thermal",2)
        assertFalse(comparison().getBoolean("matched"));assertTrue(comparison().isNull("cpuPercentagePointDelta"))
    }
}
