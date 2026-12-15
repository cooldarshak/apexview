package app.grandvisor

import org.json.JSONArray
import org.json.JSONObject

/** The short campaign visits all checkpoints. The checks below describe what this run can prove. */
internal object PlanA31Qualification {
    fun evaluate(campaign: JSONObject, pairs: List<PlanA2AutomaticSchedule.Pairing>): JSONObject {
        val mode = PlanA22CampaignMode.QUALIFICATION
        val identified = campaign.opt("artifactIdentityVerified") == true &&
            campaign.opt("networkRouteStable") == true
        val requiredPairs = pairs.map { it.id }
        val paired = PlanA22Resume.ids(PlanA22Resume.validReceipts(campaign, pairs))
        val missingPairs = requiredPairs.filterNot(paired::contains)
        val previous = campaign.optJSONArray("previouslyObservedContinuity") ?: JSONArray()
        val observedRounds = PlanA22Resume.completedContinuity(campaign, mode) +
            (0 until previous.length()).map { previous.optInt(it, -1) }
        val missingRounds = mode.timelineOrder().indices.filterNot(observedRounds::contains)
        val geometry = campaign.optBoolean("geometryPreviouslyObserved") ||
            PlanA22Resume.completedGeometry(campaign)
        val hud = campaign.optBoolean("hudPreviouslyObserved") ||
            (PlanA22Resume.completedHud(campaign, PlanA22CampaignMode.hudWindows.map { it.first }) &&
                campaign.optJSONArray("baselineWindows")?.optJSONObject(0)?.optInt("feeds") == 4)
        val canvas = campaign.optBoolean("adaptiveCanvasPreviouslyObserved") ||
            PlanA22Resume.completedCanvas(campaign)
        val rendition = campaign.optBoolean("renditionPreviouslyObserved") ||
            PlanA22Resume.completedRendition(campaign)
        val protected = PlanA22Resume.protectedVideo(campaign)
        val covered = identified && missingRounds.isEmpty() && (canvas || protected)
        val casesComplete = identified && missingPairs.isEmpty() && missingRounds.isEmpty() &&
            geometry && hud && rendition && (canvas || protected)
        val rows = JSONArray()
        fun row(number: Int, name: String, observed: Boolean, evidence: String, pending: String) {
            rows.put(JSONObject().put("id", "A3.1-%02d".format(java.util.Locale.ROOT, number))
                .put("name", name).put("status", if (observed) "SCREENED" else "UNVERIFIED")
                .put("evidence", if (observed) evidence else JSONObject.NULL).put("pending", pending))
        }
        row(1, "Production ownership", false, "", "Ordinary-route invocation, JNI acceptance and consumption")
        row(2, "Duplicate execution", false, "", "Operation and generation correlation on the installed app")
        row(3, "Camera continuity", covered,
            if (protected) "Protected route internal continuity only" else "Clear route internal continuity and canvas",
            "Independent motion, audio and the other protection route")
        row(4, "Touch and presentation", false, "", "Physical tap-to-acknowledgement and advancing feed latency")
        row(5, "Map", identified && geometry, "108 validated internal geometry cases",
            "Device map interaction, incremental CPU and retained Rust pose")
        row(6, "Timing tower", identified && hud, "Matched HUD windows include tower-only and both overlays",
            "Accepted native render work and sustained matched CPU")
        row(7, "Rust session ownership", false, "", "Ordinary decisions and effect receipts per generation")
        row(8, "Media recovery", false, "", "Cache consumption and programme refill after a controlled origin fault")
        rows.put(JSONObject().put("id","A3.1-09").put("name","Rust NDK player")
            .put("status","ON_HOLD").put("pending","Media3 is the production player"))
        row(10, "Campaign and resume", casesComplete, "Short campaign cases verified within their run scope",
            "Fresh full diagnostic and interrupted resume on the candidate")
        row(11, "Resource use", identified && hud, "Short CPU and resource screen",
            "Matched sustained CPU, PSS, energy and thermal evidence")
        row(12, "Device parity", false, "", "Physical phone and TV, protected playback, lifecycle and endurance")
        row(13, "Candidate acceptance", identified, "Current APK and source identity recorded",
            "Fresh build verification, re-audit and independent review")
        return JSONObject().put("schema", 1).put("activeCount", 12).put("checkpoints", rows)
            .put("scheduledPairs", JSONArray(requiredPairs)).put("missingPairs", JSONArray(missingPairs))
            .put("missingContinuityRounds", JSONArray(missingRounds)).put("geometryVerified", geometry)
            .put("hudVerified", hud).put("renditionVerified", rendition).put("canvasVerified", canvas)
            .put("route", campaign.optJSONObject("resumeScope")?.optString("videoProtection") ?: JSONObject.NULL)
            .put("screenResult", if (casesComplete) "SCREEN_COMPLETE" else "PARTIAL")
            .put("physicalAcceptance", "UNVERIFIED")
    }

    fun summary(campaign: JSONObject): String {
        val report = campaign.optJSONObject("qualification") ?: return "No finalized A3.1 checkpoint report"
        val items = report.getJSONArray("checkpoints")
        return buildString {
            append(report.getString("screenResult").replace('_', ' '))
            append(" · ").append(report.getJSONArray("missingPairs").length()).append(" pairs pending")
            for (index in 0 until items.length()) {
                val row = items.getJSONObject(index)
                append("\n").append(row.getString("id")).append(" · ").append(row.getString("name"))
                append(" · ").append(row.getString("status").replace('_', ' '))
                append("\n").append(row.getString("pending"))
            }
        }
    }
}
