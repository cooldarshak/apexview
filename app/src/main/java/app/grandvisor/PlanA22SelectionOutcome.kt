package app.grandvisor

/** Expected diagnostic failure is a value, not an exception crossing coroutine
 * cleanup. A stale prior error is not evidence of failure of the new action. */
internal enum class PlanA22SelectionOutcome {
    WAITING, READY, TERMINAL_COMPOSITION_FAILURE, SELECTION_TIMEOUT;

    companion object {
        fun observe(ready:Boolean,newFailure:Boolean,settled:Boolean,timedOut:Boolean):PlanA22SelectionOutcome =
            when {
                ready -> READY
                newFailure && settled -> TERMINAL_COMPOSITION_FAILURE
                timedOut -> SELECTION_TIMEOUT
                else -> WAITING
            }
    }
}
