package app.grandvisor

import org.json.JSONObject
import org.json.JSONArray

internal fun PlanA2ActivationEvidence.snapshot(session:PlanA2ActivationEvidence.Session):JSONObject=JSONObject()
    .put("scope","PROCESS_EVENTS_NOT_OWNER_OR_SCANOUT_PROOF")
    .put("startMonoNs",session.startMonoNs).put("sampleMonoNs",System.nanoTime())
    .put("counts",JSONObject().also { json ->
        PlanA2ActivationEvidence.Event.entries.forEach { json.put(it.name,session.counts.get(it.ordinal)) }
    })
    .put("boundaryMetricsScope","ATTEMPTED_HUD_WRAPPER_CALLS_AND_PAYLOAD_BYTES_NOT_ACTUAL_JNI_OR_TOTAL_MEMORY")
    .put("boundaryMetrics",JSONObject().also { json ->
        PlanA2ActivationEvidence.Metric.entries.forEach { json.put(it.name,session.metrics.get(it.ordinal)) }
    })
    .put("boundaryClockScope","THREAD_BOUNDARY_ATTEMPTS_DECLARED_PAYLOAD_AND_WALL_NS_NOT_TOTAL_COPIES_OR_LOCK_ATTRIBUTION")
    .put("boundaryDroppedThreadCalls",session.droppedBoundaryCalls.get())
    .put("boundaryThreads",JSONArray().also{out->
        session.boundaryRows().forEach{r->out.put(JSONObject().put("threadId",r.threadId)
            .put("operation",r.op.name).put("calls",r.calls).put("accepted",r.accepted)
            .put("declaredInputBytes",r.inputBytes).put("acceptedOutputBytes",r.outputBytes).put("wallNs",r.wallNs))}
    })


internal fun PlanA2ActivationEvidence.WindowResult.json():JSONObject=JSONObject()
    .put("scope","ATOMIC_COUNTER_ENDPOINTS_WITHIN_PLAYBACK_WINDOW_NOT_SCANOUT")
    .put("startMonoNs",startMonoNs).put("endMonoNs",endMonoNs)
    .put("counts",JSONObject().also{out->
        PlanA2ActivationEvidence.Event.entries.forEach{out.put(it.name,counts[it.ordinal])}
    })
