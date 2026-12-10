package app.grandvisor

/** A validated source playlist/init is independent of the number of other
 * selected cameras, but not of the effective requested rendition or position. */
internal object PickerWarmSelectionPolicy {
    fun sameSourceWindow(sourceStillSelected:Boolean,sameContent:Boolean,sameTrial:Boolean,
                         originalHeight:Int,currentHeight:Int,originalPositionMs:Long,currentPositionMs:Long):Boolean =
        sourceStillSelected&&sameContent&&sameTrial&&originalHeight>0&&originalHeight==currentHeight&&
            originalPositionMs>=0&&currentPositionMs>=0&&
            kotlin.math.abs(currentPositionMs-originalPositionMs)<=2_500L
}
