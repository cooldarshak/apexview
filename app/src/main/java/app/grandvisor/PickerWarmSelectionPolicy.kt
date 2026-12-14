package app.grandvisor

/** A validated source playlist/init is independent of the number of other
 * selected cameras, but not of the effective requested rendition or position. */
internal object PickerWarmSelectionPolicy {
    fun sameSourceWindow(sourceStillSelected:Boolean,sameContent:Boolean,sameTrial:Boolean,
                         originalHeight:Int,currentHeight:Int,originalPositionMs:Long,currentPositionMs:Long):Boolean =
        sourceStillSelected&&sameContent&&sameTrial&&originalHeight>0&&originalHeight==currentHeight&&
            originalPositionMs>=0&&currentPositionMs>=0&&
            kotlin.math.abs(currentPositionMs-originalPositionMs)<=2_500L

    /** Never spend the queue lead waiting on speculative work. The picker
     * rounded the group start up to milliseconds. Reserve that rounding
     * and a foreground preparation interval before the queue deadline. */
    fun joinBudgetMs(groupStartMs: Long, positionMs: Long, speed: Float): Long {
        if (positionMs < 0L || groupStartMs <= positionMs || !speed.isFinite() || speed <= 0f) return 0L
        val wallMs = ((groupStartMs - positionMs - 1L) / speed.toDouble()).toLong()
        val queueMs = app.grandvisor.tiled.ArchiveCameraChange.QUEUE_LEAD_MS
        return (wallMs - queueMs - 200L).coerceIn(0L, 200L)
    }
}
