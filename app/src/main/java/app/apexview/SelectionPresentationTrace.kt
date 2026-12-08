package app.apexview

import app.apexview.scene.InstalledAtlasDescriptor
import app.apexview.scene.SceneCodecTimestampCorrelation
import app.apexview.scene.VideoScene
import org.json.JSONObject

/** One diagnostic interaction. EGL timestamps are observations of the clear local window.
 * A gap in observations may also include missing driver timestamps. */
internal class SelectionPresentationTrace(
    val id: Long,
    val contentId: Long,
    val startNs: Long,
    private val requested: Set<String>,
    outgoing: SceneCodecTimestampCorrelation.Presented?,
) {
    private var lastNs = outgoing?.presentNs?.takeIf { it in 1..startNs }
    private val hasTapEdge = lastNs != null
    private var longestGapNs: Long? = null
    private var clippedGapNs: Long? = null
    private var candidateGapNs: Long? = null
    private var checkedAtlas: InstalledAtlasDescriptor? = null
    private var candidateAtlas: InstalledAtlasDescriptor? = null
    private var candidateEpoch = -1L
    private var candidatePtsUs = -1L
    private var candidateNs = -1L
    private var firstMovingNs: Long? = null
    private var lastOutgoingNs = lastNs
    private var viewCallbackNs: Long? = null
    private var observed = 0L
    private var expectedWindows: Map<Int, String>? = null
    @Volatile var needsWindowIdentities = true
        private set

    @Synchronized fun bindWindowIdentities(windows: Map<Int, String>) {
        if (windows.size == requested.size && windows.values.toSet() == requested && needsWindowIdentities) {
            expectedWindows = windows
            needsWindowIdentities = false
            checkedScene = null
        }
    }

    private var checkedScene: VideoScene? = null
    private var requestedVisible = false

    @Synchronized fun uiFrame(nowNs: Long) { viewCallbackNs = nowNs }

    @Synchronized fun presented(
        atlas: InstalledAtlasDescriptor?, scene: VideoScene?,
        identity: SceneCodecTimestampCorrelation.FrameIdentity, nowNs: Long,
    ) {
        if (nowNs < startNs || nowNs <= (lastNs ?: 0L) || atlas == null || scene == null ||
            atlas.codecFormatId == null || atlas.codecFormatId != identity.formatId ||
            atlas.generation != scene.atlasGeneration) return
        val previous = lastNs
        if (previous != null) {
            longestGapNs = maxOf(longestGapNs ?: 0L, nowNs - previous)
            if (firstMovingNs == null)
                clippedGapNs = maxOf(clippedGapNs ?: 0L, nowNs - maxOf(previous, startNs))
        }
        lastNs = nowNs
        observed++
        // Qualify the sources actually included in this swap. A replacement may
        // reuse a tile ID while its previous atlas is still moving.
        val expected = expectedWindows
        if (checkedAtlas !== atlas) {
            checkedAtlas = atlas
            checkedScene = null
        }
        if (checkedScene !== scene) {
            // Removing cameras can immediately enlarge the surviving windows while the old
            // atlas still carries now-hidden sources. Only pixels in this swap count.
            requestedVisible = scene.windows.size == requested.size &&
                expected != null && scene.windows.all { window ->
                    expected[window.id]?.let { it == atlas.sourceLabels.getOrNull(window.source) } == true
                } && scene.windows.map { it.id }.toSet().size == requested.size
            checkedScene = scene
        }
        if (!requestedVisible) {
            candidateAtlas = null
            if (firstMovingNs == null) lastOutgoingNs = nowNs
            return
        }
        if (candidateAtlas !== atlas || candidateEpoch != identity.generation || identity.ptsUs < candidatePtsUs) {
            candidateAtlas = atlas
            candidateEpoch = identity.generation
            candidateNs = nowNs
            candidateGapNs = clippedGapNs
        } else if (identity.ptsUs > candidatePtsUs && firstMovingNs == null) {
            firstMovingNs = candidateNs
            clippedGapNs = candidateGapNs
        }
        candidatePtsUs = identity.ptsUs
    }

    @Synchronized fun observedMovement() = firstMovingNs != null

    @Synchronized fun report(outcome: String): JSONObject {
        fun fromTap(ns: Long?): Any = ns?.let { (it - startNs) / 1_000_000.0 } ?: JSONObject.NULL
        return JSONObject().put("id", id).put("contentId", contentId).put("tapMonotonicNs", startNs)
            .put("requestedSources", org.json.JSONArray(requested.toList())).put("outcome", outcome)
            .put("nextUiFrameCallbackMs", fromTap(viewCallbackNs))
            .put("lastOutgoingEglRelativeToTapMs", fromTap(lastOutgoingNs))
            .put("firstMovingRequestedAtlasEglMs", fromTap(firstMovingNs))
            .put("longestObservedEglGapMs", longestGapNs?.let { it / 1_000_000.0 } ?: JSONObject.NULL)
            .put("longestObservedEglGapWithinInteractionMs", clippedGapNs?.let { it / 1_000_000.0 } ?: JSONObject.NULL)
            .put("hasTapEglEdge", hasTapEdge)
            .put("hasMovingRequestedEglEdge", firstMovingNs != null)
            .put("qualifiedEglFrames", observed)
            .put("scope", "CLEAR_LOCAL_EGL_TIMESTAMPS_CAMERAS_BY_ATLAS_METADATA")
    }
}
