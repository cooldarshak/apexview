package app.apexview

import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlanVTransportComparisonTest {
    @Test fun screeningBalancesPositionAndDirectionAndConfirmationBalancesOrder() {
        val arms=PlanVTransportArm.entries.toList()
        val blocks=(0 until arms.size).map { PlanVTransportSchedule.block(42,arms,it) }
        for(i in arms.indices)assertEquals(arms.toSet(),blocks.map { it[i] }.toSet())
        val edges=blocks.flatMap { it.zipWithNext() }
        assertEquals(arms.size*(arms.size-1),edges.distinct().size)
        assertEquals(blocks.first(),PlanVTransportSchedule.block(42,arms,0))
        val pair=listOf(PlanVTransportArm.RUST_H2,PlanVTransportArm.RUST_H3)
        assertEquals(5,(0 until 10).count { PlanVTransportSchedule.block(999,pair,it).first()==pair.first() })
    }
    @Test fun independentPipelineAndIssueTimeOwnerSurviveSelectionChanges() {
        fun arm(a:PlanVTransportArm)=PlanVTransportAttempt(0,a,0,17,"private",AtomicLong())
        try {
            val t=PlanRProduction.compare(PlanRProductionProfile.PROGRESSIVE_NATIVE,arm(PlanVTransportArm.RUST_H3))
            assertEquals(PlanRProductionProfile.PROGRESSIVE_NATIVE,PlanRProduction.mode)
            assertEquals(PlanRProductionProfile.RUST_HTTP3,t.transportProfile)
            assertSame(t,PlanRProduction.mediaTrial(t));assertNull(PlanRProduction.mediaTrial(null))
            PlanRProduction.compare(PlanRProductionProfile.STANDARD,arm(PlanVTransportArm.CRONET_H2))
            assertNull(PlanRProduction.mediaTrial(t))
        }finally{PlanRProduction.reset()}
    }
    @Test fun phaseIsBoundAtIssueAndReportsNeverContainUris() {
        val arm=PlanVTransportAttempt(2,PlanVTransportArm.CRONET_H3,9,17,"private",AtomicLong())
        arm.phase=PlanVTransportAttempt.Phase.COLD_START
        val url="https://media.invalid/file?test=hidden"
        val cold=arm.issue(20,url,"segment.m4s","GET",0,100)
        arm.phase=PlanVTransportAttempt.Phase.WARM_START
        val warm=arm.issue(22,url,"segment.m4s","GET",0,100)
        warm.fallback="CRONET_UNAVAILABLE"
        arm.finish(cold,"h3",100,206,"COMPLETE",100,70)
        arm.finish(warm,"h3",100,206,"COMPLETE",100,72)
        val report=arm.snapshot()
        assertFalse(report.toString().contains("media.invalid"));assertFalse(report.toString().contains("hidden"))
        val phases=report.getJSONObject("phases")
        assertTrue(phases.getJSONObject("COLD_START").getBoolean("qualified"))
        assertFalse(phases.getJSONObject("WARM_START").getBoolean("qualified"))
        assertTrue(report.getJSONArray("requests").getJSONObject(0).isNull("responseHeadersNs"))
        assertEquals(0L,arm.unfinished())
    }
    @Test fun realPartialFailedUnknownUnmatchedAndUnfinishedAreIneligible() {
        for (bad in listOf("SHORT","PENDING","FAIL","EMPTY","UNKNOWN","H2")) {
            val arm=PlanVTransportAttempt(0,PlanVTransportArm.CRONET_H3,0,42,"private",AtomicLong())
            val phase=PlanVTransportAttempt.Phase.COLD_START
            arm.phase=phase
            val req=arm.issue(1,"https://example.invalid","item","GET",0,100)
            if(bad!="PENDING")arm.finish(req,when(bad){"UNKNOWN"->"unknown";"H2"->"h2";else->"h3"},
                when(bad){"EMPTY"->0L;"SHORT"->20L;else->100L},200,if(bad=="FAIL")"SOCKET_TIMEOUT" else "COMPLETE",100,2)
            assertFalse(bad,arm.snapshot().getJSONObject("phases").getJSONObject(phase.name).getBoolean("qualified"))
        }
    }
    @Test fun matchedPairsRequireIdenticalResourceAndGroupEvidence() {
        val cfg=PlanVTransportConfig(PlanVTransportArm.RUST_H2,PlanVTransportArm.RUST_H3)
        fun sample(arm:PlanVTransportArm,cohort:String)=JSONObject().put("block",0).put("arm",arm.name)
            .put("result","OBSERVED").put("route","direct-720").put("coldQualified",true)
            .put("coldEntityProof",true).put("coldCohort",cohort).put("coldGroups","").put("coldCodecMs",if(arm==cfg.reference)300L else 220L)
        val a=sample(cfg.reference,"same")
        val b=sample(cfg.candidate!!,"other")
        fun result()=PlanVTransportComparisonResults.compare(JSONArray().put(a).put(b),cfg)
            .getJSONObject(0).getJSONObject("coldCodecMs")
        assertEquals(0,result().getInt("pairs"))
        b.put("coldCohort","same")
        assertEquals(1,result().getInt("pairs"));assertEquals(-80.0,result().getDouble("median"),0.0)
        assertTrue(result().isNull("median95Low"))
    }
}
