package app.grandvisor

/** One-click campaign inventory; never counts an unsupported test as a pass. */
internal enum class PlanA22CampaignMode(val label:String,val budgetMs:Long,val continuityRepetitions:Int) {
    QUICK("Quick",10*60_000L,1),
    COMPLETE("Complete",60*60_000L,3),
    EXTENDED("Extended",120*60_000L,3);

    fun pairs(seed:Long):List<PlanA2AutomaticSchedule.Pairing> {
        val rng=java.util.Random(seed)
        val all=(PlanA2AutomaticSchedule.focusedA3Factors.map{it to 4}+
            PlanA2AutomaticSchedule.residualA2Pairs).distinct()
        val selected=if(this==QUICK)all.filter { it.first in setOf(
            PlanA2AutomaticSchedule.Factor.SELECTION_CANDIDATE,
            PlanA2AutomaticSchedule.Factor.SCHEDULER_SHADOW,
            PlanA2AutomaticSchedule.Factor.A2_1_SOURCE_TIMELINE) } else all
        return selected.map{(factor,count)->PlanA2AutomaticSchedule.Pairing(factor,count,rng.nextBoolean())}
    }

    fun timelineOrder():List<Boolean> = (0 until continuityRepetitions).flatMap{
        if(it%2==0)listOf(false,true) else listOf(true,false)
    }
    companion object {
        val selectionCounts = listOf(4,2,4,8,4,1)
    }
}

/** Split out from the very large legacy scenario coroutine: avoids JVM's
 * 64 KiB method limit and keeps expected transition failures as values. */
internal object PlanA22ContinuityRunner {
    suspend fun run(mode:PlanA22CampaignMode,app:AppState,channels:List<Channel>,anchor:Long,
        originalVisual:Triple<LayoutMode,MapMode,Boolean>,report:org.json.JSONObject,actions:org.json.JSONArray,
        guard:()->Unit,configure:suspend(PlanA2AutomaticSchedule.Factor?,Boolean)->Unit,
        select:suspend(List<Channel>,String)->String?,
        visuals:suspend(Triple<LayoutMode,MapMode,Boolean>,String)->Unit,
        seek:suspend(Long,String)->Unit,checkpoint:suspend(Int)->Unit):String? {
        configure(null,false)
        visuals(Triple(originalVisual.first,MapMode.TRACK,true),"A22_REQUIRED_HUD")
        report.put("mapGeometry",app.planA22MapGeometry())
        val continuity=report.getJSONArray("continuity")
        for((index,candidate) in mode.timelineOrder().withIndex()){
            configure(null,false)
            select(channels.take(1),"A22_RESET_$index")?.let{return it}
            seek(anchor,"A22_ANCHOR_$index")
            configure(PlanA2AutomaticSchedule.Factor.A2_1_SOURCE_TIMELINE,candidate)
            val arm=org.json.JSONObject().put("candidate",candidate).put("index",index).put("actionStart",actions.length())
            continuity.put(arm)
            val until=android.os.SystemClock.elapsedRealtime()+15_000
            while(android.os.SystemClock.elapsedRealtime()<until){guard();kotlinx.coroutines.delay(250)}
            var failed:String?=null
            val unsupported=org.json.JSONArray()
            for(n in PlanA22CampaignMode.selectionCounts){
                if(n>channels.size||n>app.feedSelectionLimit){unsupported.put(n);continue}
                val failure=select(channels.take(n),"A22_CONTINUITY_${index}_TO_$n")
                if(failure!=null){failed=failure;break}
            }
            arm.put("result",failed?:if(unsupported.length()>0)"PARTIAL_UNSUPPORTED_COUNT" else "OBSERVED_INTERNAL_ONLY")
                .put("unsupportedCounts",unsupported).put("actionEnd",actions.length())
            checkpoint(index)
            if(failed!=null&&failed!="TERMINAL_COMPOSITION_FAILURE_RECOVERABLE")return failed
        }
        configure(null,false)
        return null
    }
}
