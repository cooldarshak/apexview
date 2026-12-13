package app.grandvisor

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class PlanA22ResumeTest {
    @Test fun publicationChecksEveryByteIncludingArchiveTail() {
        val bytes = ByteArray(200_000) { it.toByte() }
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        assertTrue(PlanA22Zip.verifyArchive(bytes.inputStream(),digest))
        assertFalse(PlanA22Zip.verifyArchive(bytes.copyOf(bytes.lastIndex).inputStream(),digest))
        bytes[180_000] = 1
        assertFalse(PlanA22Zip.verifyArchive(bytes.inputStream(),digest))
    }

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

    @Test fun apkUpgradeUsesPreviousReportOnlyForScheduling() {
        val prior=scope().put("campaignMode","COMPLETE")
        val current=scope()
        current.getJSONObject("resumeScope").put("sourceSha","c".repeat(40)).put("apkSha256","d".repeat(64))
        assertTrue(PlanA22Resume.followsPreviousBuild(prior,current))
        assertFalse(PlanA22Resume.matches(prior,current))
        current.getJSONObject("resumeScope").put("content",4)
        assertFalse(PlanA22Resume.followsPreviousBuild(prior,current))
    }

    @Test fun followupRechecksChangedPlaybackAndKeepsSameBuildReceipts() {
        val prior=scope().put("networkRouteStable",true).put("artifactIdentityVerified",true)
            .put("adaptiveCanvasSelection",JSONObject().put("result","OBSERVED_INTERNAL_ONLY"))
            .put("exactRenditionTransition",JSONObject().put("result","READY"))
            .put("continuity",JSONArray().put(JSONObject().put("index",0).put("result","OBSERVED_INTERNAL_ONLY"))
                .put(JSONObject().put("index",1).put("result","OBSERVED_INTERNAL_ONLY"))
                .put(JSONObject().put("index",2).put("result","NOT_RUN_BUDGET")))
        prior.put("geometryPreviouslyObserved",true)
        val upgraded=scope()
        PlanA22Resume.inheritPhases(prior,upgraded,PlanA22CampaignMode.COMPLETE,true)
        assertFalse(upgraded.getBoolean("geometryPreviouslyObserved"))
        assertFalse(upgraded.getBoolean("adaptiveCanvasPreviouslyObserved"))
        assertEquals("[]",upgraded.getJSONArray("previouslyObservedContinuity").toString())
        val sameBuild=scope()
        PlanA22Resume.inheritPhases(prior,sameBuild,PlanA22CampaignMode.COMPLETE,false)
        assertTrue(sameBuild.getBoolean("adaptiveCanvasPreviouslyObserved"))
        assertEquals("[0,1]",sameBuild.getJSONArray("previouslyObservedContinuity").toString())
    }
}
