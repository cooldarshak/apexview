package app.grandvisor

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlanA22ResumeTest {
    private fun scope()=JSONObject().put("resumeScope",JSONObject().put("sourceSha","a".repeat(40))
        .put("apkSha256","b".repeat(64)).put("networkKey","route").put("content",3).put("anchor",400L))
    @Test fun exactScopeRequired() {
        assertTrue(PlanA22Resume.matches(scope(),scope()))
        for(key in listOf("sourceSha","apkSha256","networkKey","content","anchor")){
            val changed=scope()
            changed.getJSONObject("resumeScope").put(key,"changed")
            assertFalse(PlanA22Resume.matches(scope(),changed))
        }
        val invalid=scope().apply{getJSONObject("resumeScope").put("apkSha256",JSONObject.NULL)}
        assertFalse(PlanA22Resume.matches(invalid,invalid))
    }
    @Test fun mismatchReportsOnlyFieldNames() {
        val changed=scope().apply{getJSONObject("resumeScope").put("networkKey","different").put("extra","private")}
        assertEquals(listOf("extra","networkKey"),PlanA22Resume.mismatchKeys(scope(),changed))
        assertTrue(PlanA22Resume.mismatchKeys(scope(),scope()).isEmpty())
    }
    @Test fun persistedIntegralPlaybackSpeedMatchesLiveFloat() {
        val live=scope().apply{getJSONObject("resumeScope").put("speed",1f)}
        val persisted=JSONObject(live.toString()).apply{getJSONObject("resumeScope").put("speed",1)}
        assertTrue(PlanA22Resume.matches(persisted,live))
        persisted.getJSONObject("resumeScope").put("speed",1.5)
        assertEquals(listOf("speed"),PlanA22Resume.mismatchKeys(persisted,live))
        persisted.getJSONObject("resumeScope").put("speed","1")
        assertFalse(PlanA22Resume.matches(persisted,live))
    }
}
