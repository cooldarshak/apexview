package app.grandvisor

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import app.grandvisor.tiled.CmafHttpReader
import app.grandvisor.tiled.FiniteArchiveMetadataReuse
import org.json.JSONArray
import org.json.JSONObject

/** The short campaign visits all checkpoints. The checks below describe what this run can prove. */
internal object PlanA31Qualification {
    /** Runs through the Media3 data source and parser and the production cache.
     * This response has its own scope and can never qualify a provider window. */
    fun metadataFixture(context: Context): JSONObject {
        val responseBody = ("#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\n" +
            "segment.m4s\n#EXT-X-ENDLIST\n").toByteArray()
        val uri = Uri.parse("https://a31-fixture.invalid/playlist.m3u8")
        val factory = DataSource.Factory {
            object : DataSource by ByteArrayDataSource(responseBody) {
                override fun getResponseHeaders() = mapOf("Cache-Control" to listOf("private, max-age=30"))
            }
        }
        val cache = FiniteArchiveMetadataReuse(
            indexMode = { FiniteArchiveMetadataReuse.IndexMode.CANDIDATE }, nativeContext = context)
        val scope = cache.scope("a31-fixture", "fixture-account", "fixture-entitlement")
        val network = Any()
        val key = FiniteArchiveMetadataReuse.PlaylistKey(uri.toString(), null)
        val result = JSONObject().put("scope", "CONTROLLED_CACHEABLE_RESPONSE")
        try {
            val response = CmafHttpReader(factory).read(uri, 4096, cacheMetadata = true)
            try {
                val parser = HlsPlaylistParser()
                val playlist = parser.parse(uri, response.bytes.inputStream())
                val stored = scope.rememberPlaylistUntil(key, playlist, response.metadataExpiresAtMs,
                    false, response.bytes, network)
                val hit = scope.playlistHit(key, networkScope = network, requireNetworkScope = true)
                val raw = hit?.raw
                val consumed = try {
                    raw != null && raw.contentEquals(responseBody) &&
                        (parser.parse(uri, raw.inputStream()) as? HlsMediaPlaylist)?.segments?.size == 1
                } finally {
                    raw?.fill(0)
                }
                val counters = cache.lookupTotals()
                val native = counters.getValue("NATIVE_METADATA_PAYLOAD_STORED") == 1L &&
                    counters.getValue("NATIVE_METADATA_PAYLOAD_READ") == 1L &&
                    counters.getValue("NATIVE_METADATA_PAYLOAD_FALLBACK") == 0L &&
                    counters.getValue("INDEX_CANDIDATE_HIT") == 1L &&
                    counters.getValue("INDEX_CANDIDATE_FALLBACK") == 0L
                result.put("status", if (stored && consumed && native) "NATIVE_STORE_AND_READ_VERIFIED" else "UNVERIFIED")
                    .put("freshnessMs", response.metadataTtlMs).put("stored", stored)
                    .put("parsedFromCache", consumed).put("counters", JSONObject(counters))
            } finally {
                response.bytes.fill(0)
                response.closeCharge()
            }
        } finally {
            cache.clear()
        }
        return result.put("retiredPayloadBytes", cache.payloadOwnership().getValue("logicalBytes"))
    }

    fun evaluate(campaign: JSONObject, pairs: List<PlanA2AutomaticSchedule.Pairing>): JSONObject {
        val mode = PlanA22CampaignMode.QUALIFICATION
        val identified = campaign.opt("artifactIdentityVerified") == true &&
            campaign.opt("networkRouteStable") == true
        val focused = campaign.optBoolean("focusedFollowUp")
        val requiredPairs = pairs.filter { !focused || it.factor == PlanA2AutomaticSchedule.Factor.A3_METADATA_PAYLOAD }
            .map { it.id }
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
        val scheduledCasesComplete = covered && missingPairs.isEmpty() && rendition
        val casesComplete = !focused && scheduledCasesComplete && geometry && hud
        val metadata = campaign.optJSONObject("metadataFixture")
        val cacheFixtureVerified = identified && metadata?.optString("scope") == "CONTROLLED_CACHEABLE_RESPONSE" &&
            metadata.optString("status") == "NATIVE_STORE_AND_READ_VERIFIED" &&
            metadata.opt("parsedFromCache") == true && metadata.optLong("retiredPayloadBytes",-1L) == 0L
        val controlEvidence = campaign.optJSONObject("sessionControlEvidence")
            ?.takeIf { it.optString("scope") == "CONTROL_CALLBACKS_ONLY" }
        val ordinaryControls = controlEvidence?.optJSONObject("routes")?.optJSONObject("ORDINARY")
        val ordinaryControlsObserved = identified && (ordinaryControls?.optLong("nativeCompleted") ?: 0L) > 0 &&
            ordinaryControls?.optLong("failed",-1L) == 0L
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
        row(7, "Rust session ownership", ordinaryControlsObserved,
            "Ordinary Rust control consumed by a completed Android callback",
            "Selection and seek effects per generation, physical playback and retirement")
        row(8, "Media recovery", cacheFixtureVerified, "Controlled Media3 playlist consumed from the Rust cache and retired",
            "Eligible provider cache consumption and programme refill after controlled origin faults")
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
            .put("focusedFollowUp", focused)
            .put("sessionControlEvidence",controlEvidence ?: JSONObject.NULL)
            .put("focusedBaseline", campaign.optJSONObject("focusedBaseline") ?: JSONObject.NULL)
            .put("screenResult", when {
                casesComplete -> "SCREEN_COMPLETE"
                focused && scheduledCasesComplete -> "FOCUSED_CASES_COMPLETE"
                else -> "PARTIAL"
            })
            .put("physicalAcceptance", "UNVERIFIED")
    }

    fun summary(campaign: JSONObject): String {
        val report = campaign.optJSONObject("qualification") ?: return "No finalized A3.1 checkpoint report"
        val items = report.getJSONArray("checkpoints")
        return buildString {
            append(report.getString("screenResult").replace('_', ' '))
            append(" · ").append(report.getJSONArray("missingPairs").length()).append(" pairs pending")
            if (report.optBoolean("focusedFollowUp")) {
                append(" · ").append(report.getJSONArray("missingContinuityRounds").length()).append(" continuity rounds pending")
                val baseline = report.optJSONObject("focusedBaseline")
                val priorPairs = baseline?.optJSONArray("pairIds")?.length() ?: 0
                if (priorPairs > 0) {
                    append("\n").append(priorPairs).append(" separately recorded pairs on source ")
                    append(baseline?.optString("sourceSha")?.take(8))
                }
            }
            for (index in 0 until items.length()) {
                val row = items.getJSONObject(index)
                append("\n").append(row.getString("id")).append(" · ").append(row.getString("name"))
                append(" · ").append(row.getString("status").replace('_', ' '))
                append("\n").append(row.getString("pending"))
            }
        }
    }
}
