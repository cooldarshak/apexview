package app.grandvisor

import android.os.SystemClock
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

internal object PlanVPickerComparison {
    data class Input(val dwellMs:Long, val warm:Boolean, val invalidate:Boolean=false)
    internal fun warmUseProof(input:Input,fresh:Boolean,receipt:JSONObject?,used:Long,discarded:Long):String {
        val exact=receipt!=null&&receipt.optString("scope")=="EXACT_PROMOTED_PICKER_RECEIPT"&&
            receipt.optLong("cacheEpoch",0L)>0L&&
            (receipt.optInt("playlists",0)>0||receipt.optInt("initializations",0)>0)
        return when{
            !input.warm->"CONTROL_NO_SPECULATIVE_PICKER_WARMUP"
            input.invalidate&&discarded>0&&used==0L->"GLOBAL_DISCARD_COUNTER_ONLY_NOT_SOURCE_PROOF"
            input.invalidate->"EXPLICIT_INVALIDATION_NO_MATCHED_DISCARD_EVIDENCE"
            fresh&&exact->"EXACT_PROMOTED_PICKER_RECEIPT_USED"
            fresh&&used>0->"UNSCOPED_CACHE_COUNTERS_ONLY_NOT_CONSUMPTION_PROOF"
            else->"NO_VERIFIED_WARM_HIT"
        }
    }
    suspend fun run(app:AppState,guard:()->Unit,channels:List<Channel>,anchor:Long,actions:JSONArray,seek:suspend(Long,String)->Unit,
                    select:suspend(List<Channel>,String,Input)->Unit) {
        if(channels.size<2){actions.put(JSONObject().put("action","PICKER").put("result","INAPPLICABLE_CHANNELS"));return}
        val sequence=listOf(Input(0,false),Input(0,true),Input(250,true),Input(1000,true),Input(2500,true),Input(2500,true,true))
        suspend fun selection(chosen:List<Channel>,name:String,input:Input) {
            val index=actions.length()
            select(chosen,name,input)
            if(index>=actions.length())return
            val row=actions.getJSONObject(index)
            val before=row.optJSONObject("before")
            val after=row.optJSONObject("after")
            var trace=after?.optJSONObject("latestFeedSelection")
            val fresh=trace!=null && trace.optLong("id",-1)>0 &&
                trace.optLong("id")!=before?.optJSONObject("latestFeedSelection")?.optLong("id")
            if (fresh && after?.optString("route")=="CLEAR_FINITE") {
                val expected=trace?.optLong("id")
                val deadline=SystemClock.elapsedRealtime()+4_000L
                while(trace?.optBoolean("hasMovingRequestedEglEdge")!=true && SystemClock.elapsedRealtime()<deadline){
                    guard()
                    val current=app.planVLatestSelectionTrace()
                    if(current==null || current.optLong("id")!=expected)break
                    trace=current
                    if(trace.optBoolean("hasMovingRequestedEglEdge") || trace.optString("outcome")!="IN_PROGRESS")break
                    delay(100L)
                }
            }
            val cacheA=before?.optJSONObject("finiteReplayCacheLifetimeTotals")
            val cacheB=after?.optJSONObject("finiteReplayCacheLifetimeTotals")
            fun delta(key:String):Long?=if(cacheA!=null && cacheB!=null && cacheA.has(key)&&cacheB.has(key))
                cacheB.getLong(key)-cacheA.getLong(key) else null
            val used=listOfNotNull(delta("WARMED_PLAYLIST_USED"),delta("WARMED_INIT_USED")).sum()
            val discarded=listOfNotNull(delta("WARMED_PLAYLIST_DISCARDED"),delta("WARMED_INIT_DISCARDED")).sum()
            val receipt=trace?.optJSONObject("warmedMetadataConsumption")
            row.put("pickerWarmRequested",input.warm).put("pickerDwellMs",input.dwellMs)
                .put("pickerExplicitInvalidation",input.invalidate).put("actualOutputRoute",after?.optString("route") ?: JSONObject.NULL)
                .put("pickerWarmProof",warmUseProof(input,fresh,receipt,used,discarded))
                .put("exactWarmReceipt",receipt?:JSONObject.NULL)
                .put("warmedPlaylistUses",delta("WARMED_PLAYLIST_USED") ?: JSONObject.NULL)
                .put("warmedInitUses",delta("WARMED_INIT_USED") ?: JSONObject.NULL)
                .put("newSelectionTrace",fresh).put("watchToMovingRequestedAtlasMs",
                    if(fresh)trace?.opt("firstMovingRequestedAtlasEglMs") ?: JSONObject.NULL else JSONObject.NULL)
                .put("longestObservedEglGapMs",if(fresh)trace?.opt("longestObservedEglGapWithinInteractionMs") ?: JSONObject.NULL else JSONObject.NULL)
        }
        for((i,input) in sequence.withIndex()){
            seek(anchor,"PICKER_MATCH_ANCHOR_$i")
            selection(channels.take(2),"PICKER_ADD_$i",input)
            if(channels.size>=3){
                selection(listOf(channels.first(),channels[2]),"PICKER_REPLACE_$i",input)
            }
            selection(channels.take(1),"PICKER_REMOVE_$i",Input(0,false))
        }
    }
}
