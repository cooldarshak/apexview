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
