package app.apexview

/** Main-looper watchdog for a valid direct target with playable video.
 * First-frame and sustained post-start output stalls share one retry per
 * surface generation. Counters describe codec output, never physical scanout.
 * Nonblocking BufferQueue refusals are deliberately NOT a recovery trigger. */
internal class DirectSurfaceRecovery {
    enum class Action { NONE, REBIND, FAILED }
    private var since = -1L
    private var attempted = false
    private var acknowledged = false
    private var terminal = false
    private var previousRendered = -1
    private var previousPosition = -1L
    private var previousSample = -1L
    private var stalledSince = -1L
    private var stalledPosition = -1L
    var stage = "AWAITING_FIRST_FRAME"
        private set
    fun newTarget() {
        since = -1L; attempted = false; acknowledged = false; terminal = false
        resetProgress(); stage = "AWAITING_FIRST_FRAME"
    }
    fun resetProgress() {
        previousRendered = -1; previousPosition = -1L; previousSample = -1L
        stalledSince = -1L; stalledPosition = -1L
    }
    fun acknowledge() {
        acknowledged = true; since = -1L; terminal = false; resetProgress()
        stage = "FIRST_FRAME_ACKNOWLEDGED"
    }
    private fun recover(nowMs:Long):Action {
        resetProgress()
        if (attempted) {
            if (terminal) return Action.NONE
            terminal = true
            return Action.FAILED
        }
        attempted = true
        acknowledged = false
        since = nowMs
        return Action.REBIND
    }
    fun observe(nowMs: Long, eligible: Boolean): Action {
        if (acknowledged || terminal || !eligible) { since = -1L; return Action.NONE }
        if (since < 0L || nowMs < since) { since = nowMs; return Action.NONE }
        if (nowMs - since < 8_000L) return Action.NONE
        stage = "FIRST_FRAME_STALLED"
        return recover(nowMs)
    }
    /** Require continuous ready/playing/buffered samples, advancing media
     * clock and zero output counter progression for eight seconds. */
    fun observeProgress(nowMs:Long, eligible:Boolean, rendered:Int, positionMs:Long):Action {
        if (!acknowledged || terminal || !eligible || rendered<0 || positionMs<0L) {
            resetProgress()
            if(acknowledged&&!terminal)stage=if(!eligible)"NOT_ELIGIBLE" else "COUNTERS_UNAVAILABLE"
            return Action.NONE
        }
        val oldRendered=previousRendered
        val oldPosition=previousPosition
        val oldSample=previousSample
        // Events can call refresh multiple times within a single clock tick.
        if(oldSample>=0L && nowMs>=oldSample && nowMs-oldSample<500L) return Action.NONE
        previousRendered=rendered; previousPosition=positionMs; previousSample=nowMs
        if (oldSample<0L || nowMs<oldSample || nowMs-oldSample>3_000L ||
            rendered<oldRendered || positionMs<oldPosition) {
            stalledSince=-1L; stalledPosition=-1L; stage="BASELINE"; return Action.NONE
        }
        if (rendered>oldRendered) {
            stalledSince=-1L; stalledPosition=-1L; stage="CODEC_OUTPUT_PROGRESSING"; return Action.NONE
        }
        if (positionMs==oldPosition) {
            stalledSince=-1L; stalledPosition=-1L; stage="CLOCK_NOT_ADVANCING"; return Action.NONE
        }
        if (stalledSince<0L) { stalledSince=oldSample; stalledPosition=oldPosition }
        stage="CODEC_OUTPUT_GAP"
        if (nowMs-stalledSince<8_000L || positionMs-stalledPosition<4_000L) return Action.NONE
        stage="SUSTAINED_CODEC_OUTPUT_STALL"
        return recover(nowMs)
    }
}

/** A SurfaceHolder may reuse the same Surface across generations. Destroying
 * the producer invalidates acknowledgement even before Surface.isValid flips. */
internal class DirectSurfaceEpoch {
    private var startedAtMs: Long? = null
    val available: Boolean get() = startedAtMs != null
    /** attach() may observe a valid holder before its initial created callback.
     * A duplicate callback is not a new producer and must not erase its acknowledgement. */
    fun created(nowMs: Long): Boolean {
        if (available) return false
        startedAtMs = nowMs
        return true
    }
    fun destroyed() { startedAtMs = null }
    fun rebind(nowMs: Long) { if (available) startedAtMs = nowMs }
    fun accepts(sameSurface: Boolean, renderTimeMs: Long): Boolean =
        sameSurface && startedAtMs?.let { renderTimeMs >= it } == true
}
