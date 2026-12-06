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
    /** Inputs must be from the sealed startup/steady windows, never from
     * the later seek or resume. Startup-only evidence does not qualify a
     * steady window with protocol fallback or failed requests. */
    fun protocolStatus(steadyMatches:Long,startupMatches:Long,
                       throughSteadyFallbacks:Long,throughSteadyFailures:Long,
                       startupFallbacks:Long,startupFailures:Long):String = when {
        steadyMatches>0L&&throughSteadyFallbacks==0L&&throughSteadyFailures==0L -> "MEASURED"
        startupMatches>0L&&startupFallbacks==0L&&startupFailures==0L -> "MEASURED_STARTUP_ONLY"
        else -> "INCONCLUSIVE_PROTOCOL"
    }
    fun nativeStatus(steadyProofs:Long,startupProofs:Long,throughSteadyFallbacks:Long):String = when {
        throughSteadyFallbacks!=0L -> "INCONCLUSIVE_NATIVE"
        steadyProofs>0L -> "MEASURED"
        startupProofs>0L -> "MEASURED_STARTUP_ONLY"
        else -> "INCONCLUSIVE_NATIVE"
    }

    /** Keep cold differential proof distinct from certified direct native
     * publications. Only the two captured window boundaries qualify a
     * trial; later seek/resume cannot supply missing progressive evidence. */
    fun progressiveStatus(steady:(String)->Long,startup:(String)->Long,
                          nativeFallbacks:Long):String {
        if(nativeFallbacks>0L)return "INCONCLUSIVE_NATIVE_FALLBACK"
        val evidence=listOf(
            "networkProgressiveProofs" to "MEASURED_NETWORK_PREFIX",
            "protectedProgressivePictures" to "MEASURED_PROTECTED_NATIVE_PICTURES",
            "protectedProgressiveFragments" to "MEASURED_PROTECTED_NATIVE_PREFIX",
            "protectedColdProgressivePictures" to "MEASURED_PROTECTED_COLD_DIFFERENTIAL_PICTURES",
            "protectedColdProgressiveFragments" to "MEASURED_PROTECTED_COLD_DIFFERENTIAL_PREFIX",
            "progressiveExactProofs" to "MEASURED_COMPLETE_INPUT_ONLY"
        )
        for((key,label) in evidence)if(steady(key)>0L)return label
        for((key,label) in evidence)if(startup(key)>0L)
            return if(key=="progressiveExactProofs")"MEASURED_COMPLETE_INPUT_STARTUP_ONLY"
                else label+"_STARTUP_ONLY"
        return "INCONCLUSIVE_NATIVE"
    }
    fun evidenceStatus(steady:Long,startup:Long,absent:String):String = when {
        steady>0L -> "MEASURED"
        startup>0L -> "MEASURED_STARTUP_ONLY"
        else -> absent
    }
}
