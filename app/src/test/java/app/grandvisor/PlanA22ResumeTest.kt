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

    @Test fun geometryNeedsEveryDistinctPositionAndItsOwnEdgeAndLockEvidence() {
        val positions=JSONArray()
        for (x in listOf(0,.5,1)) for (y in listOf(0,.5,1))
            for (s in listOf(.5,1,1.5)) for (r in listOf(0,45,90,180))
                positions.put(JSONObject().put("x",x).put("y",y).put("scale",s).put("turn",r)
                    .put("inside",true).put("edgeReached",true).put("result","GEOMETRY_PASS"))
        val geometry=JSONObject().put("result","PASS_INTERNAL_GEOMETRY").put("lockPreserved",true)
            .put("snapshotRoundTrip",true).put("positions",positions)
        geometry.put("referenceCanvases",PlanA31MapGeometry.run(floatArrayOf(0f,0f,120f,30f,99f,80f,0f,0f),
            androidx.compose.ui.unit.Density(2f),12f,1280f,600f,480f,330f))
        val report=JSONObject().put("mapGeometry",geometry)
        assertTrue(PlanA22Resume.completedGeometry(JSONObject(report.toString())))
        geometry.put("lockPreserved",false)
        assertFalse(PlanA22Resume.completedGeometry(report))
        geometry.put("lockPreserved",true)
        positions.getJSONObject(77).put("edgeReached",false)
        assertFalse(PlanA22Resume.completedGeometry(report))
        positions.getJSONObject(77).put("edgeReached",true)
        positions.put(107,positions.getJSONObject(0))
        assertFalse(PlanA22Resume.completedGeometry(report))
    }

    @Test fun observedHudLabelsCannotReplaceFullMatchedWindows() {
        val names=PlanA22CampaignMode.hudWindows.map { it.first }
        val windows=JSONArray()
        PlanA22CampaignMode.hudWindows.forEachIndexed { i,(name,flags) ->
            windows.put(JSONObject().put("name",name).put("result","OBSERVED").put("feeds",4)
                .put("map",flags.first).put("tower",flags.second).put("renderedBuffers",580)
                .put("requestedWindowMs",12000).put("windowStartElapsedMs",13000*i)
                .put("windowEndElapsedMs",13000*i+12000).put("durationMs",12000)
                .put("cpuObservationMs",12000).put("cpuMs",700).put("advancedMs",11990))
        }
        val report=JSONObject().put("baselineWindows",windows)
        assertTrue(PlanA22Resume.completedHud(report,names))
        val row=windows.getJSONObject(1)
        for ((key,value) in mapOf("durationMs" to 11999,"windowStartElapsedMs" to 200,
            "cpuObservationMs" to 0,"renderedBuffers" to 0,"feeds" to 1,"tower" to false,"name" to "AA_FIRST")) {
            val original=row.get(key)
            row.put(key,value)
            assertFalse(key,PlanA22Resume.completedHud(report,names))
            row.put(key,original)
        }
    }

    private fun recordedCanvas():JSONObject {
        val counts=PlanA22CampaignMode.adaptiveProofCounts(8)
        val entries=JSONArray()
        counts.forEachIndexed { index,n ->
            entries.put(JSONObject().put("feeds",n).put("decodedSources",n).put("codedWidth",1920*n)
                .put("codedHeight",1088).put("exact1080And540Requested",index<3)
                .put("graphAndOutputsRetained",true).put("activeSourceHeights",JSONArray(
                    List(n){ if(it==0)1080 else 540 })))
        }
        return JSONObject().put("result","OBSERVED_INTERNAL_ONLY").put("actions",entries)
            .put("plannedCounts",JSONArray(listOf(1)+counts))
    }

    private fun action(name:String,count:Int,kept:Int):JSONObject {
        val windows=JSONArray()
        repeat(count) { index ->
            windows.put(JSONObject().put("source",index).put("expectedSource",index).put("tile",index)
                .put("retained",index<kept).apply {
                    if (index<kept) put("previousSource",index).put("previousTile",index)
                        .put("preCommandSwapUs",-5).put("previousSwapUs",10).put("previousPtsUs",90)
                        .put("retainedPtsAdvanced",true).put("retainedSwitchGapUs",90)
                }.put("firstPtsUs",100).put("secondPtsUs",200).put("firstSwapUs",100)
                .put("secondSwapUs",200).put("maxAdvancingGapUs",100).put("submittedFrames",2))
        }
        return JSONObject().put("result","READY").put("action",name)
            .put("uiVisibilityDurationMs",JSONObject(PlanA22UiVisibility.waitRoles.associateWith { 0 }))
            .put("programmeAudioContinuity",JSONObject().put("result","NO_AUDIO_DISRUPTION_EVENT_OBSERVED"))
            .put("motionEvidence",JSONObject().put("peakActiveVideoDecoders",1).put("ownerChanges",0)
                .put("eglWindowEvidence",JSONObject().put("sourceRevision",1).put("expectedRevision",1)
                    .put("result","ADVANCING_SUBMISSIONS").put("windows",windows)))
    }

    @Test fun followupRechecksChangedPlaybackAndKeepsSameBuildReceipts() {
        val prior=scope().put("networkRouteStable",true).put("artifactIdentityVerified",true)
            .put("adaptiveCanvasSelection",recordedCanvas())
            .put("exactRenditionTransition",JSONObject().put("result","READY"))
            .put("continuity",JSONArray().put(JSONObject().put("index",0).put("result","OBSERVED_INTERNAL_ONLY"))
                .put(JSONObject().put("index",1).put("result","OBSERVED_INTERNAL_ONLY"))
                .put(JSONObject().put("index",2).put("result","NOT_RUN_BUDGET")))
        val actions=JSONArray()
        prior.put("actions",actions)
        for (index in 0..1) {
            val arm=prior.getJSONArray("continuity").getJSONObject(index)
            arm.put("actionStart",actions.length()).put("adaptiveStartReady",true)
                .put("candidate",index==1).put("unsupportedCounts",JSONArray())
                .put("rapidSupersession",JSONObject().put("seekDispatchObserved",true))
            val canvas=if(index==0) PlanA22CampaignMode.adaptiveProofCounts(8) else emptyList()
            var previous=1
            PlanA22CampaignMode.continuityCounts(canvas).forEachIndexed { ordinal,n ->
                actions.put(action("A22_CONTINUITY_${index}_TO_$n",n,minOf(n,previous)))
                previous=n
                if (ordinal==canvas.size) {
                    actions.put(action("A22_REPLACE_$index",4,3)).put(action("A22_RESTORE_AFTER_REPLACE_$index",4,3))
                }
            }
            arm.put("actionEnd",actions.length())
        }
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
        prior.getJSONObject("adaptiveCanvasSelection").getJSONArray("actions").getJSONObject(0)
            .getJSONArray("activeSourceHeights").put(1,1080)
        assertFalse(PlanA22Resume.completedCanvas(prior))
        assertEquals(setOf(1),PlanA22Resume.completedContinuity(prior,PlanA22CampaignMode.COMPLETE))
        actions.getJSONObject(actions.length()-1).getJSONObject("motionEvidence").put("ownerChanges",1)
        assertTrue(PlanA22Resume.completedContinuity(prior,PlanA22CampaignMode.COMPLETE).isEmpty())
    }
}
