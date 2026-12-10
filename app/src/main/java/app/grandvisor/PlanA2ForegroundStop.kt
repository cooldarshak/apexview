package app.grandvisor

/** Background playback is intentionally paused by MainActivity. A diagnostic
 * must never resume it on its own or compare a hidden renderer window. */
internal object PlanA2ForegroundStop {
    fun reason(stopRequested:Boolean,shown:Boolean,windowVisible:Boolean,
               lifecycleStarted:Boolean?,playingMatches:Boolean):String? = when {
        stopRequested -> "Stopped by user"
        !shown || !windowVisible || lifecycleStarted==false ->
            "App left foreground; keep GrandVisor visible and restart the benchmark"
        !playingMatches -> "Playback paused or changed"
        else -> null
    }
}
