package app.grandvisor.scene

import org.json.JSONArray
import org.json.JSONObject

/** Scoped to one command on one codec correlation owner. Counts only actual
 * successful video submissions with advancing matched timestamps. Does not
 * infer pixel motion, scanout, or audibility from a moving programme clock. */
internal class SelectionSwapEvidence(private val startNs: Long) {
    private class Track(val source:Int, val first:Long, var last:Long, var pts:Long,
                        var second:Long=0, var maxGap:Long=0, var samples:Int=1)
    private val tracks = mutableMapOf<Int,Track>()
    private var epoch = -1L
    private var generation = -1L
    private var codecGeneration = -1L
    private var discontinuity = false
    private var uncorrelated = 0

    @Synchronized fun observe(scene:VideoScene, surface:Long, now:Long,
                              identity:SceneCodecTimestampCorrelation.FrameIdentity?) {
        if (now < startNs || scene.atlasGeneration <= 0) return
        if (identity == null || identity.latchNs < startNs || identity.latchNs > now ||
            identity.callbackNs > now || identity.ptsUs < 0) {
            uncorrelated++
            return
        }
        if (epoch != -1L && (epoch != surface || codecGeneration != identity.generation ||
                generation != scene.atlasGeneration)) {
            discontinuity = true
            return
        }
        epoch = surface
        generation = scene.atlasGeneration
        codecGeneration = identity.generation
        for (window in scene.windows) {
            if (window.width <= 0 || window.height <= 0 || window.source !in 0 until scene.sources) continue
            val track = tracks[window.id]
            if (track == null || track.source != window.source) {
                if (tracks.size < 32 || track != null)
                    tracks[window.id] = Track(window.source,now,now,identity.ptsUs)
            } else if (now > track.last && identity.ptsUs > track.pts) {
                if (track.second == 0L) track.second = now
                track.maxGap = maxOf(track.maxGap,now-track.last)
                track.last = now
                track.pts = identity.ptsUs
                track.samples++
            }
        }
    }

    @Synchronized fun advanced(ids:Set<Int>) = !discontinuity && ids.isNotEmpty() &&
        ids.all { (tracks[it]?.samples ?: 0) >= 2 }

    @Synchronized fun report(ids:Set<Int>, retained:Set<Int>):JSONObject {
        val rows = JSONArray()
        for (id in ids) {
            val track = tracks[id]
            val row = JSONObject().put("tile",id).put("retained", id in retained)
                .put("submittedFrames",track?.samples ?: 0)
            if (track != null) {
                row.put("source",track.source).put("firstSwapUs",(track.first-startNs)/1000)
                if (track.second > 0) row.put("secondSwapUs",(track.second-startNs)/1000)
                    .put("maxAdvancingGapUs",track.maxGap/1000)
            }
            rows.put(row)
        }
        return JSONObject().put("scope","MATCHED_ATLAS_PTS_AT_EGL_SWAP_ONLY")
            .put("surfaceEpoch",epoch).put("atlasGeneration",generation)
            .put("codecGeneration",codecGeneration).put("windows",rows)
            .put("unmatchedSwaps",uncorrelated).put("result",when {
                discontinuity -> "OWNER_OR_SURFACE_CHANGED"
                advanced(ids) -> "ADVANCING_SUBMISSIONS"
                else -> "UNVERIFIED"
            })
    }
}
