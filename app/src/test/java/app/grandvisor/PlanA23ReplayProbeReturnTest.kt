package app.grandvisor

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlanA23ReplayProbeReturnTest {
    private fun report(result:String)=JSONObject().put("token","current").put("result",result)
    @Test fun successAndUnqualifiedAreDistinct() {
        assertEquals("Replay player A/B test complete",PlanA23ReplayProbeReturn.resultMessage("current",report("COMPLETE_SCREEN_ONLY")))
        assertTrue(PlanA23ReplayProbeReturn.resultMessage("current",report("COMPLETE_WITH_UNVERIFIED_PAIRS")).contains("unverified"))
    }
    @Test fun missingStalePartialAndInProgressAreNeverSuccess() {
        for(r in listOf(null,report("IN_PROGRESS"),report("INCOMPLETE"),report("COMPLETE_SCREEN_ONLY").put("token","stale")))
            assertTrue(PlanA23ReplayProbeReturn.resultMessage("current",r).contains("failed"))
    }
}
