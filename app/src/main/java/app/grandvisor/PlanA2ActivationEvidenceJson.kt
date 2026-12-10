package app.grandvisor

import org.json.JSONObject

internal fun PlanA2ActivationEvidence.snapshot(session:PlanA2ActivationEvidence.Session):JSONObject=JSONObject()
    .put("scope","PROCESS_EVENTS_NOT_OWNER_OR_SCANOUT_PROOF")
    .put("startMonoNs",session.startMonoNs).put("sampleMonoNs",System.nanoTime())
    .put("counts",JSONObject().also { json ->
        PlanA2ActivationEvidence.Event.entries.forEach { json.put(it.name,session.counts.get(it.ordinal)) }
    })
