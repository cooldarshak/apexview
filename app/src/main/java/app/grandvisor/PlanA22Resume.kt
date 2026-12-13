package app.grandvisor

import org.json.JSONArray
import org.json.JSONObject

/** Reuse only atomically sealed whole pairs, never a single arm, inferred
 * activation, or incomplete window. Different runs remain separate evidence. */
internal object PlanA22Resume {
    private val qualified=setOf("MATCHED_SCREENING_ONLY","MATCHED_TRANSITION_SCREEN_ONLY")
    // Android JSON serializes integral Float/Double values as integers.
    // A live 1.0f speed and its persisted 1 must be the same scope,
    // while strings, nulls and genuinely different numbers stay distinct.
    private fun sameValue(a:Any?,b:Any?):Boolean=when{
        a is Number&&b is Number->runCatching{a.toString().toBigDecimal().compareTo(b.toString().toBigDecimal())==0}.getOrDefault(false)
        a is JSONArray&&b is JSONArray->a.length()==b.length()&&(0 until a.length()).all{sameValue(a.opt(it),b.opt(it))}
        a is JSONObject&&b is JSONObject->a.keys().asSequence().toSet()==b.keys().asSequence().toSet()&&
            a.keys().asSequence().all{sameValue(a.opt(it),b.opt(it))}
        else->a==b
    }
    fun mismatchKeys(saved:JSONObject,current:JSONObject):List<String> {
        val a=saved.optJSONObject("resumeScope")?:return listOf("savedScope")
        val b=current.optJSONObject("resumeScope")?:return listOf("currentScope")
        return (a.keys().asSequence().toSet()+b.keys().asSequence().toSet()).filter{key->
            a.isNull(key)||b.isNull(key)||!sameValue(a.opt(key),b.opt(key))
        }.sorted()
    }
    fun matches(saved:JSONObject,current:JSONObject):Boolean {
        if(saved.optJSONObject("resumeScope")==null)return false
        val b=current.optJSONObject("resumeScope")?:return false
        return mismatchKeys(saved,current).isEmpty()&&b.optString("apkSha256").matches(Regex("[a-f0-9]{64}"))&&
            b.optString("sourceSha").matches(Regex("[a-f0-9]{40}"))&&b.optString("networkKey").isNotEmpty()
    }
    /** APK upgrades may carry completed cases forward for scheduling only. */
    fun followsPreviousBuild(saved: JSONObject, current: JSONObject): Boolean {
        val savedScope = saved.optJSONObject("resumeScope") ?: return false
        val currentScope = current.optJSONObject("resumeScope") ?: return false
        val differences = mismatchKeys(saved, current)
        val buildKeys = setOf("apkSha256", "sourceSha")
        return saved.optString("campaignMode") == PlanA22CampaignMode.COMPLETE.name &&
            differences.any { it in buildKeys } && differences.all { it in buildKeys || it == "networkKey" } &&
            listOf(savedScope, currentScope).all { scope ->
                scope.optString("apkSha256").matches(Regex("[a-f0-9]{64}")) &&
                    scope.optString("sourceSha").matches(Regex("[a-f0-9]{40}")) &&
                    scope.optString("networkKey").isNotBlank()
            }
    }

    // Re-read the measured data when deciding which work can be skipped.
    // A summary label alone cannot stand in for a completed scenario.
    fun completedContinuity(saved: JSONObject, mode: PlanA22CampaignMode): Set<Int> {
        val rows = saved.optJSONArray("continuity") ?: return emptySet()
        val actions = saved.optJSONArray("actions") ?: return emptySet()
        val order = mode.timelineOrder()
        val canvas = saved.optJSONObject("adaptiveCanvasSelection")?.optJSONArray("plannedCounts")
        val canvasCounts = (1 until (canvas?.length() ?: 0)).map { canvas?.optInt(it,-1) ?: -1 }
        return order.indices.filter { index ->
            val row = (0 until rows.length()).mapNotNull(rows::optJSONObject)
                .singleOrNull { it.optInt("index",-1)==index } ?: return@filter false
            val start = row.optInt("actionStart",-1)
            val end = row.optInt("actionEnd",-1)
            if (row.optString("result")!="OBSERVED_INTERNAL_ONLY" || row.opt("candidate")!=order[index] ||
                row.opt("adaptiveStartReady")!=true || row.optJSONArray("unsupportedCounts")?.length()!=0 ||
                row.optJSONObject("rapidSupersession")?.opt("seekDispatchObserved")!=true ||
                start<0 || end<=start || end>actions.length()) return@filter false
            if (index==0 && !completedCanvas(saved)) return@filter false
            val counts=PlanA22CampaignMode.continuityCounts(if(index==0) canvasCounts else emptyList())
            val slice=JSONArray()
            for (i in start until end) slice.put(actions.opt(i))
            // Include replacement and return to the original four on every full round.
            val snapshot=JSONObject().put("index",index).put("actionStart",0)
            val expected=mutableListOf<String>()
            val restoreAt=if(index==0) canvasCounts.size else 0
            for ((ordinal,n) in counts.withIndex()) {
                expected.add("A22_CONTINUITY_${index}_TO_$n")
                if (ordinal==restoreAt) {
                    expected.add("A22_REPLACE_$index")
                    expected.add("A22_RESTORE_AFTER_REPLACE_$index")
                }
            }
            val actual=(0 until slice.length()).mapNotNull { slice.optJSONObject(it)?.optString("action") }
                .filter { it.startsWith("A22_CONTINUITY_") || it.startsWith("A22_REPLACE_") ||
                    it.startsWith("A22_RESTORE_AFTER_REPLACE_") }
            if (expected!=actual) return@filter false
            val evidence=PlanA31Continuity.review(snapshot,slice,counts,true)
            evidence.optString("result")=="OBSERVED_INTERNAL_ONLY" && evidence.optInt("checked")==counts.size+2
        }.toSet()
    }

    fun completedHud(saved: JSONObject, names: List<String>): Boolean {
        val rows = saved.optJSONArray("baselineWindows") ?: return names.isEmpty()
        if (rows.length()!=names.size || names.distinct().size!=names.size) return false
        val flags=PlanA22CampaignMode.hudWindows.toMap()
        var previousEnd=-1L
        var feeds=0
        for ((index,name) in names.withIndex()) {
            val row=rows.optJSONObject(index) ?: return false
            val expected=flags[name] ?: return false
            val start=row.optLong("windowStartElapsedMs",-1)
            val end=row.optLong("windowEndElapsedMs",-1)
            if (index==0) feeds=row.optInt("feeds")
            if (row.optString("name")!=name || row.optString("result")!="OBSERVED" ||
                feeds !in setOf(1,4) || row.optInt("feeds")!=feeds ||
                row.opt("map")!=expected.first || row.opt("tower")!=expected.second ||
                row.optLong("requestedWindowMs")!=PlanA2AutomaticSchedule.WINDOW_MS ||
                start<0 || start<previousEnd || end-start<PlanA2AutomaticSchedule.WINDOW_MS ||
                row.optLong("durationMs")!=end-start || row.optLong("cpuObservationMs")!=end-start ||
                row.optLong("cpuMs",-1)<0 || row.optLong("advancedMs")<=0 ||
                row.optInt("renderedBuffers")<=0) return false
            previousEnd=end
        }
        return true
    }

    fun completedGeometry(saved: JSONObject): Boolean {
        val geometry = saved.optJSONObject("mapGeometry") ?: return false
        val rows = geometry.optJSONArray("positions") ?: return false
        if (!PlanA31MapGeometry.complete(geometry.optJSONObject("referenceCanvases")) ||
            geometry.optString("result")!="PASS_INTERNAL_GEOMETRY" || rows.length()!=108 ||
            geometry.opt("lockPreserved")!=true || geometry.opt("snapshotRoundTrip")!=true) return false
        val seen = mutableSetOf<List<Double>>()
        for (i in 0 until rows.length()) {
            val row=rows.optJSONObject(i) ?: return false
            fun value(key:String)=(row.opt(key) as? Number)?.toDouble() ?: Double.NaN
            val pose=listOf(value("x"),value("y"),value("scale"),value("turn"))
            if (row.optString("result")!="GEOMETRY_PASS" || row.opt("inside")!=true || row.opt("edgeReached")!=true ||
                pose[0] !in anchors || pose[1] !in anchors || pose[2] !in scales || pose[3] !in turns ||
                !seen.add(pose)) return false
        }
        return true
    }

    private val anchors=setOf(0.0,0.5,1.0)
    private val scales=setOf(0.5,1.0,1.5)
    private val turns=setOf(0.0,45.0,90.0,180.0)

    fun completedCanvas(saved:JSONObject):Boolean {
        val proof=saved.optJSONObject("adaptiveCanvasSelection") ?: return false
        val actions=proof.optJSONArray("actions") ?: return false
        val planned=proof.optJSONArray("plannedCounts") ?: return false
        val counts=PlanA22CampaignMode.adaptiveProofCounts(8)
        if (proof.optString("result")!="OBSERVED_INTERNAL_ONLY" || planned.length()!=counts.size+1 ||
            planned.optInt(0)!=1 || actions.length()!=counts.size) return false
        return counts.withIndex().all { (index,count) ->
            val row=actions.optJSONObject(index) ?: return@all false
            val heights=row.optJSONArray("activeSourceHeights") ?: return@all false
            val mixed=index<3
            row.opt("graphAndOutputsRetained")==true && row.opt("exact1080And540Requested")==mixed &&
                planned.optInt(index+1)==count && row.optInt("feeds")==count && row.optInt("decodedSources")==count &&
                row.optInt("codedWidth")>0 && row.optInt("codedHeight")>0 && row.isNull("failure") &&
                heights.length()==count && (0 until count).all { heights.optInt(it)>0 } &&
                (!mixed || PlanA26CanvasEvidence.exactMainAndCamera(row,count))
        }
    }

    fun historicalPairs(saved: JSONObject, pairs: List<PlanA2AutomaticSchedule.Pairing>): Set<String> {
        // The new bitmap upload path changes the work measured in these arms.
        val changed = setOf(PlanA2AutomaticSchedule.Factor.ATLAS,
            PlanA2AutomaticSchedule.Factor.INSTANCING,
            PlanA2AutomaticSchedule.Factor.A3_RUST_RETAINED_HUD,
            PlanA2AutomaticSchedule.Factor.A3_RUST_RETAINED_TOWER,
            PlanA2AutomaticSchedule.Factor.A2_1_SOURCE_TIMELINE,
            PlanA2AutomaticSchedule.Factor.DESCRIPTOR_ONLY,
            PlanA2AutomaticSchedule.Factor.A3_METADATA_PAYLOAD)
        return ids(validReceipts(saved, pairs.filterNot { it.factor in changed }))
    }

    fun inheritPhases(saved: JSONObject, current: JSONObject, mode: PlanA22CampaignMode, previousBuild: Boolean) {
        val eligible = saved.optBoolean("networkRouteStable") && saved.optBoolean("artifactIdentityVerified")
        val prior = saved.optJSONArray("previouslyObservedContinuity") ?: JSONArray()
        val observed = (0 until prior.length()).map { prior.optInt(it, -1) }.toSet() +
            if (eligible) completedContinuity(saved,mode) else emptySet()
        val canvasProof = !previousBuild && (saved.optBoolean("adaptiveCanvasPreviouslyObserved") ||
            eligible && completedCanvas(saved))
        val exactRendition = saved.optJSONObject("exactRenditionTransition").takeUnless { previousBuild }
        current.put("previouslyObservedContinuity", JSONArray(mode.timelineOrder().indices.filter {
            !previousBuild && it in observed && (it != 0 || canvasProof) && (it != 1 || saved.optBoolean("renditionPreviouslyObserved") ||
                eligible && exactRendition?.optString("result") in setOf("READY", "INAPPLICABLE_NO_EXACT_1080_TO_540"))
        })).put("adaptiveCanvasPreviouslyObserved", canvasProof)
            .put("hudPreviouslyObserved", !previousBuild && (saved.optBoolean("hudPreviouslyObserved") ||
                eligible && completedHud(saved, PlanA22CampaignMode.hudWindows.map { it.first })))
            .put("geometryPreviouslyObserved", !previousBuild &&
                (saved.optBoolean("geometryPreviouslyObserved") || eligible && completedGeometry(saved)))
            .put("renditionPreviouslyObserved", !previousBuild && saved.optBoolean("renditionPreviouslyObserved") ||
                eligible && exactRendition?.optString("result") in setOf("READY", "INAPPLICABLE_NO_EXACT_1080_TO_540"))
    }
    fun validReceipts(saved:JSONObject,pairs:List<PlanA2AutomaticSchedule.Pairing>):JSONArray {
        val out=JSONArray()
        val receipts=saved.optJSONArray("sealedPairReceipts")?:return out
        for(pair in pairs){
            val candidates=(0 until receipts.length()).mapNotNull{receipts.optJSONObject(it)}
                .filter{it.optString("pair")==pair.id}
            val receipt=candidates.singleOrNull()?:continue
            val rows=receipt.optJSONArray("arms")?:continue
            if(rows.length()!=2||receipt.optLong("run",-1)<0||!receipt.optBoolean("networkStable")||
                !receipt.optBoolean("artifactVerified"))continue
            val comparison=PlanA2AutomaticRunner.comparisons(rows,listOf(pair),true,true).optJSONObject(0)?:continue
            if(comparison.optString("status") in qualified)out.put(receipt)
        }
        return out
    }
    fun ids(receipts:JSONArray)=(0 until receipts.length()).mapNotNull{receipts.optJSONObject(it)?.optString("pair")}.toSet()
    fun seal(receipts:JSONArray,rows:JSONArray,pair:PlanA2AutomaticSchedule.Pairing,run:Long,stable:Boolean,verified:Boolean){
        if(!stable||!verified||pair.id in ids(receipts))return
        val arms=JSONArray()
        for(i in 0 until rows.length()){
            val row=rows.optJSONObject(i)?:continue
            if(row.optString("cell") in setOf(pair.armId(false),pair.armId(true)))arms.put(row)
        }
        if(arms.length()!=2)return
        val comparison=PlanA2AutomaticRunner.comparisons(arms,listOf(pair),stable,verified).optJSONObject(0)?:return
        if(comparison.optString("status") !in qualified)return
        receipts.put(JSONObject().put("pair",pair.id).put("run",run).put("networkStable",stable)
            .put("artifactVerified",verified).put("arms",arms).put("comparison",comparison))
    }
}
