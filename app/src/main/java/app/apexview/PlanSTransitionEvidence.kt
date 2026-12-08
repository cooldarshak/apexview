package app.apexview

/** Codec and readiness evidence only; neither establishes physical presentation. */
internal object PlanSTransitionEvidence {
    fun codecLatency(intentMs: Long, observedMs: Long, callbackMs: Long, changedOwnerOrSerial: Boolean): Long? =
        if (changedOwnerOrSerial && intentMs >= 0 && callbackMs in intentMs..observedMs)
            callbackMs - intentMs else null

    /** Rendered-first-frame events for a retired period are not evidence for a newly installed session. */
    fun archiveFrameMatches(expectedFormatId: String, currentFormatId: String?, samePeriod: Boolean): Boolean =
        samePeriod && currentFormatId == expectedFormatId

    // A codec event position is Media3 timeline evidence, not decoded PTS or screen scanout.
    // Account for advancement at the benchmark's fixed 1x speed.
    fun seekPositionStatus(targetMs: Long, eventPositionMs: Long, callbackLatencyMs: Long?): String {
        if (callbackLatencyMs == null) return "NO_NEW_CODEC_CALLBACK"
        if (targetMs < 0 || eventPositionMs < 0 || callbackLatencyMs < 0) return "POSITION_UNAVAILABLE"
        val offset = eventPositionMs - targetMs
        return if (offset >= -250L && offset <= callbackLatencyMs.coerceAtMost(Long.MAX_VALUE - 250L) + 250L)
            "CODEC_EVENT_POSITION_CONSISTENT_NOT_PRESENTATION" else "CODEC_EVENT_POSITION_OUTSIDE_WINDOW"
    }
}
