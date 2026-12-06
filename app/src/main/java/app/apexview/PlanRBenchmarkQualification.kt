package app.apexview

/** A measured failure must remain visible. Never qualify a frozen playback
 * window or use a failed/incomplete baseline as a matched comparison. */
internal object PlanRBenchmarkQualification {
    fun playbackStatus(durationMs:Long,advancedMs:Long,rendered:Int):String? = when {
        durationMs<59_000L -> "INCOMPLETE_WINDOW"
        rendered<0 -> "INCONCLUSIVE_DECODER_COUNTER"
        rendered==0||advancedMs<=0L -> "STALL_OBSERVED"
        else -> null
    }
    fun evidenceStatus(steady:Long,startup:Long,absent:String):String = when {
        steady>0L -> "MEASURED"
        startup>0L -> "MEASURED_STARTUP_ONLY"
        else -> absent
    }
}
