package app.grandvisor

import org.json.JSONArray
import org.json.JSONObject

/** Scripted picker input. EGL submission is an internal bound, never a scanout verdict. */
internal object PlanA401 {
    data class Step(val operation:String, val slots:List<Int>, val dwellMs:Long=0)

    fun steps(available:Int):List<Step> = buildList {
        if (available < 2) return@buildList
        add(Step("ADD",listOf(0,1)))
        if (available >= 3) add(Step("REPLACE",listOf(0,2)))
        add(Step("REMOVE",listOf(0)))
        add(Step("READD",listOf(0,if(available>=3) 2 else 1),1000))
        add(Step("REMOVE",listOf(0)))
        if (available>=4) {
            add(Step("ADD",listOf(0,1,2,3)))
            if (available>=8) {
                add(Step("ADD",(0..7).toList()))
                add(Step("REMOVE",listOf(0,1,2,3)))
            }
            add(Step("REMOVE",listOf(0,1)))
            add(Step("REMOVE",listOf(0)))
        }
        if (available>=8) {
            add(Step("ADD",(0..7).toList()))
            add(Step("REMOVE",listOf(0)))
        }
    }

    fun measure(step:Step, previous:Long, trace:JSONObject?, labels:Set<String>, ready:Boolean):JSONObject {
        val goal=when {
            step.operation=="REMOVE" -> 100
            step.slots.size==8 -> 2500
            step.slots.size==4 -> 2000
            else -> 1500
        }
        val row=JSONObject().put("operation",step.operation).put("targetFeeds",step.slots.size)
            .put("dwellMs",step.dwellMs).put("internalLimitMs",goal)
            .put("physicalPresentation","UNVERIFIED").put("preparedAtActivation","UNKNOWN")
            .put("inputKind","SCRIPTED_PICKER").put("touchDownNs",JSONObject.NULL)
            .put("visibleAcknowledgementNs",JSONObject.NULL)
        fun unknown(reason:String)=row.put("verdict","UNVERIFIED").put("reason",reason)
        if (!ready) return unknown("ACTION_FAILED")
        if (trace==null || trace.optLong("id")<=previous) return unknown("STALE_OR_MISSING_TRACE")
        val input=trace.optJSONObject("input") ?: return unknown("NO_INPUT_RECEIPT")
        val handler=input.optLong("handlerNs")
        val start=trace.optLong("tapMonotonicNs")
        if (input.optString("source")!="APP_SCRIPTED_HANDLER" || input.optString("result")!="ACCEPTED" ||
            handler<=0 || start<handler) return unknown("WRONG_INPUT")
        val sources=trace.optJSONArray("requestedSources") ?: return unknown("NO_REQUEST")
        if (labels.size!=step.slots.size || sources.length()!=labels.size ||
            (0 until sources.length()).map { sources.optString(it) }.toSet()!=labels)
            return unknown("WRONG_SOURCES")
        val commit=input.optLong("feedbackFrameCommitNs")
        row.put("traceId",trace.getLong("id")).put("handlerNs",handler)
            .put("handlerToFeedbackSubmissionMs",if(commit>=handler)(commit-handler)/1e6 else JSONObject.NULL)
            .put("cameraQueue",trace.opt("cameraQueue") ?: JSONObject.NULL)
            .put("firstMovingFrameByFeed",trace.opt("firstMovingFrameByFeed") ?: JSONObject.NULL)
        trace.optJSONObject("cameraQueue")?.let { queue ->
            val arm=queue.optLong("armedFromTapNs",-1)
            val callback=queue.optLong("submittedFromTapNs",-1)
            if(arm>=0) row.put("handlerToArmMs",(start-handler)/1e6+arm/1e6)
            if(arm>=0 && callback>=arm) row.put("armToCodecCallbackMs",(callback-arm)/1e6)
        }
        // A return to direct video can retire EGL. A codec callback is
        // useful for diagnosis but cannot substitute for a moving layout.
        val direct=trace.optDouble("firstRequestedDirectCodecCallbackMs",Double.NaN)
        if(step.slots.size==1 && direct.isFinite() && direct>=0)
            row.put("handlerToDirectCodecCallbackMs",(start-handler)/1e6+direct)
        for(key in listOf("cameraStartupPreparation","cameraPreparation","warmedMetadataConsumption",
            "retainedEglByFeed","longestObservedEglGapWithinInteractionMs","firstMovingAtlasGeneration",
            "firstMovingCodecEpoch","firstMovingCodecPtsUs","eglMotionEvidence"))
            if(trace.has(key)) row.put(key,trace.opt(key))
        val moving=trace.optDouble("firstMovingRequestedAtlasEglMs",Double.NaN)
        if (!trace.optBoolean("hasMovingRequestedEglEdge") || !moving.isFinite() || moving<0 ||
            trace.optString("eglMotionEvidence")!="MATCHED_ATLAS_MOTION")
            return unknown("NO_MATCHED_ADVANCING_ATLAS")
        val elapsed=(start-handler)/1e6+moving
        val within=if(step.operation=="REMOVE") elapsed<=goal else elapsed<goal
        return row.put("handlerToMovingLayoutSubmissionMs",elapsed)
            .put("within500ms",if(step.operation=="REMOVE") JSONObject.NULL else elapsed<=500)
            .put("verdict",if(within) "WITHIN_INTERNAL_LIMIT" else "SLOW")
    }

    fun summary(rows:JSONArray, planned:Int):String {
        val within=(0 until rows.length()).count { rows.optJSONObject(it)?.optString("verdict")=="WITHIN_INTERNAL_LIMIT" }
        val slow=(0 until rows.length()).count { rows.optJSONObject(it)?.optString("verdict")=="SLOW" }
        return "$within/$planned within timing limits · $slow slow · ${planned-within-slow} unverified"
    }
}
