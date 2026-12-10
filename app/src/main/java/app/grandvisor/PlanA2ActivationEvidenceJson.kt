package app.grandvisor

import org.json.JSONObject

internal fun PlanA2ActivationEvidence.snapshot(session:PlanA2ActivationEvidence.Session):JSONObject=JSONObject()
    .put("scope","PROCESS_EVENTS_NOT_OWNER_OR_SCANOUT_PROOF")
    .put("startMonoNs",session.startMonoNs).put("sampleMonoNs",System.nanoTime())
    .put("counts",JSONObject().also { json ->
        PlanA2ActivationEvidence.Event.entries.forEach { json.put(it.name,session.counts.get(it.ordinal)) }
    })
    .put("boundaryMetricsScope","OBSERVED_HUD_CALLS_AND_PAYLOAD_BYTES_ONLY_NOT_TOTAL_JNI_OR_MEMORY")
    .put("boundaryMetrics",JSONObject().also { json ->
        PlanA2ActivationEvidence.Metric.entries.forEach { json.put(it.name,session.metrics.get(it.ordinal)) }
    })
