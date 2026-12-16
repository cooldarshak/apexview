package app.grandvisor

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlanA401Test {
    private val remove = PlanA401.Step("REMOVE", listOf(0))
    private fun trace(ms: Double) = JSONObject()
        .put("id", 7).put("tapMonotonicNs", 11_000_000L)
        .put("input", JSONObject().put("handlerNs", 1_000_000L)
            .put("source", "APP_SCRIPTED_HANDLER").put("result", "ACCEPTED")
            .put("feedbackFrameCommitNs", 15_000_000L))
        .put("cameraQueue", JSONObject().put("armedFromTapNs", 20_000_000L)
            .put("submittedFromTapNs", 55_000_000L))
        .put("requestedSources", JSONArray(listOf("main")))
        .put("firstMovingRequestedAtlasEglMs", ms)
        .put("hasMovingRequestedEglEdge", true)
        .put("eglMotionEvidence", "MATCHED_ATLAS_MOTION")

    @Test fun preservesProgrammeAndRestoresItForEveryCapacity() {
        assertTrue(PlanA401.steps(1).isEmpty())
        for (capacity in 2..8) {
            val steps = PlanA401.steps(capacity)
            assertTrue(steps.all { it.slots.first()==0 && it.slots.all { slot -> slot < capacity } })
            assertEquals(listOf(0), steps.last().slots)
            assertEquals(capacity>=3, steps.any { it.operation=="REPLACE" })
            assertEquals(capacity>=4, steps.any { it.slots.size==4 })
            assertEquals(if(capacity>=8) 2 else 0, steps.count { it.slots.size==8 })
            assertEquals(1000L, steps.single { it.operation=="READD" }.dwellMs)
        }
    }

    @Test fun countsTimeBeforeTraceAndSeparatesCodecFromEgl() {
        fun measure(ms:Double) = PlanA401.measure(remove,6,trace(ms),setOf("main"),true)
        val row = measure(90.0)
        assertEquals(14.0,row.getDouble("handlerToFeedbackSubmissionMs"),0.0)
        assertEquals(30.0,row.getDouble("handlerToArmMs"),0.0)
        assertEquals(35.0,row.getDouble("armToCodecCallbackMs"),0.0)
        assertEquals(100.0,row.getDouble("handlerToMovingLayoutSubmissionMs"),0.0)
        assertEquals("WITHIN_INTERNAL_LIMIT",row.getString("verdict"))
        assertEquals("UNVERIFIED",row.getString("physicalPresentation"))
        assertTrue(row.isNull("visibleAcknowledgementNs"))
        assertEquals("SLOW",measure(90.1).getString("verdict"))
        assertEquals("1/4 within timing limits · 1 slow · 2 unverified",
            PlanA401.summary(JSONArray().put(row).put(measure(91.0)).put(JSONObject()),4))
    }

    @Test fun directCodecCallbackIsReportedButDoesNotProveMotion() {
        val sample = trace(10.0).put("hasMovingRequestedEglEdge",false)
            .put("firstRequestedDirectCodecCallbackMs",52)
        val row = PlanA401.measure(remove,6,sample,setOf("main"),true)
        assertEquals(62.0,row.getDouble("handlerToDirectCodecCallbackMs"),0.0)
        assertEquals("UNVERIFIED",row.getString("verdict"))
    }

    @Test fun coldLimitsAreStrictAndReaddDoesNotAssumePreparedMedia() {
        for ((count,limit) in listOf(2 to 1500,4 to 2000,8 to 2500)) {
            val slots = (0 until count).toList()
            val labels = slots.map { "camera-$it" }
            val step = PlanA401.Step(if(count==2) "READD" else "ADD", slots)
            fun result(ms:Double) = PlanA401.measure(step,6,
                trace(ms).put("requestedSources",JSONArray(labels)),labels.toSet(),true)
            assertEquals("SLOW",result(limit-10.0).getString("verdict"))
            assertEquals("WITHIN_INTERNAL_LIMIT",result(limit-11.0).getString("verdict"))
            assertEquals("UNKNOWN",result(480.0).getString("preparedAtActivation"))
            assertTrue(result(490.0).getBoolean("within500ms"))
        }
    }

    @Test fun missingOrUnrelatedEvidenceCannotPass() {
        for (sample in listOf(null, trace(10.0).put("id",6), trace(10.0).put("input",JSONObject()),
            trace(10.0).put("requestedSources",JSONArray(listOf("old"))),
            trace(10.0).put("hasMovingRequestedEglEdge",false),
            trace(10.0).put("eglMotionEvidence","SECOND_ADVANCING_FRAME_MISSING"))) {
            assertEquals("UNVERIFIED",PlanA401.measure(remove,6,sample,setOf("main"),true).getString("verdict"))
        }
        assertEquals("UNVERIFIED",PlanA401.measure(remove,6,trace(10.0),setOf("main"),false).getString("verdict"))
    }
}
