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

    fun completedContinuity(saved: JSONObject): Set<Int> {
        val rows = saved.optJSONArray("continuity") ?: return emptySet()
        return (0 until rows.length()).mapNotNull { index ->
            rows.optJSONObject(index)?.takeIf { it.optString("result") == "OBSERVED_INTERNAL_ONLY" }
                ?.optInt("index", -1)
        }.toSet()
    }

    fun completedHud(saved: JSONObject, names: List<String>): Boolean {
        val rows = saved.optJSONArray("baselineWindows") ?: return names.isEmpty()
        return names.all { name ->
            (0 until rows.length()).mapNotNull(rows::optJSONObject).any {
                it.optString("name") == name && it.optString("result") == "OBSERVED"
            }
        }
    }

    fun completedGeometry(saved: JSONObject): Boolean = saved.optJSONObject("mapGeometry")?.let {
        it.optString("result") == "PASS_INTERNAL_GEOMETRY" && it.optJSONArray("positions")?.length() == 108
    } == true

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
            if (eligible) completedContinuity(saved) else emptySet()
        val canvasProof = !previousBuild && (saved.optBoolean("adaptiveCanvasPreviouslyObserved") ||
            eligible && saved.optJSONObject("adaptiveCanvasSelection")?.optString("result") == "OBSERVED_INTERNAL_ONLY")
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
