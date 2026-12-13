package app.grandvisor

import org.json.JSONArray
import org.json.JSONObject

/** Do not infer scanout or audible output from EGL and Media3 callbacks. */
internal object PlanA31Continuity {
    private val change = Regex("""A22_CONTINUITY_(\d+)_TO_(\d+)""")

    fun review(arm: JSONObject, actions: JSONArray, planned: List<Int>, replacement: Boolean): JSONObject {
        val index = arm.getInt("index")
        val issues = JSONArray()
        val observed = mutableListOf<Int>()
        var replaced = false
        var restored = false
        var checked = 0
        fun issue(action: String, reason: String) {
            issues.put(JSONObject().put("action",action).put("reason",reason))
        }
        for (i in arm.getInt("actionStart") until actions.length()) {
            val row = actions.optJSONObject(i) ?: continue
            val name = row.optString("action")
            val match = change.matchEntire(name)
            val count = when {
                match != null && match.groupValues[1].toInt() == index ->
                    match.groupValues[2].toInt().also { observed.add(it) }
                name == "A22_REPLACE_$index" -> { replaced = true; 4 }
                name == "A22_RESTORE_AFTER_REPLACE_$index" -> { restored = true; 4 }
                else -> continue
            }
            checked++
            if (row.optString("result") != "READY") {
                issue(name,"SELECTION_NOT_READY")
                continue
            }
            val probe = row.optJSONObject("motionEvidence")
            if (probe?.optInt("peakActiveVideoDecoders") != 1 || probe.optInt("ownerChanges",-1) != 0)
                issue(name,"DECODER_OR_OWNER_UNVERIFIED")
            val egl = probe?.optJSONObject("eglWindowEvidence")
            val tiles = egl?.optJSONArray("windows")
            val windows = (0 until (tiles?.length() ?: 0)).mapNotNull { tiles?.optJSONObject(it) }
            if (egl?.optString("result") != "ADVANCING_SUBMISSIONS" || windows.size != count ||
                egl.optLong("sourceRevision",-1) <= 0 ||
                egl.optLong("sourceRevision") != egl.optLong("expectedRevision",-1) ||
                windows.map { it.optInt("tile",-1) }.toSet().size != count ||
                windows.map { it.optInt("source",-1) }.toSet().size != count ||
                windows.any { !it.has("tile") || it.optInt("submittedFrames") < 2 ||
                    it.optInt("source",-1)<0 || it.optInt("source")!=it.optInt("expectedSource",-1) ||
                    it.optLong("firstPtsUs",-1)<0 || it.optLong("secondPtsUs",-1)<=it.optLong("firstPtsUs") ||
                    (it.has("retainedSwitchGapUs") && (!it.optBoolean("retainedPtsAdvanced") || it.optLong("retainedSwitchGapUs")<=0)) ||
                    it.optLong("firstSwapUs",-1) < 0 || it.optLong("secondSwapUs",-1) <= it.optLong("firstSwapUs") ||
                    it.optLong("maxAdvancingGapUs",-1)+1 < it.optLong("secondSwapUs")-it.optLong("firstSwapUs") })
                issue(name,"WINDOW_MOTION_UNVERIFIED")
            if (windows.any { it.optLong("maxAdvancingGapUs") > 100_000L }) issue(name,"VIDEO_GAP_OVER_100_MS")
            if (row.optJSONObject("programmeAudioContinuity")?.optString("result") !=
                "NO_AUDIO_DISRUPTION_EVENT_OBSERVED") issue(name,"AUDIO_CHANGED_OR_UNVERIFIED")
            val ui = row.optJSONObject("uiVisibilityDurationMs")
            if (ui == null || ui.keys().asSequence().any { ui.optLong(it) > 0L })
                issue(name,"WAIT_INDICATOR_OR_UNKNOWN")
        }
        if (observed != planned || observed.isEmpty()) issue("A22_CONTINUITY_$index","INCOMPLETE_SEQUENCE")
        if (replacement && (!replaced || !restored)) issue("A22_REPLACE_$index","INCOMPLETE_REPLACEMENT")
        return JSONObject().put("scope","EGL_SUBMISSIONS_AND_PLATFORM_EVENTS_ONLY")
            .put("result",if (issues.length() == 0) "OBSERVED_INTERNAL_ONLY" else "PARTIAL_CONTINUITY_EVIDENCE")
            .put("checked",checked).put("issues",issues)
    }
}
