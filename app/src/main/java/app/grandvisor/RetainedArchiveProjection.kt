package app.grandvisor

/** A layout-only clear replay removal keeps the installed Media3 source graph.
 * Bound unused source traffic and never use a larger atlas to skip a quality change. */
internal object RetainedArchiveProjection {
    data class Feed(val tileId: Int, val label: String, val requestedHeight: Int, val actualHeight: Int?)

    fun admitted(
        binding: InstalledClearTileBinding,
        atlasSourceCount: Int,
        retained: List<Feed>,
        installedAutoHeight: Int,
        requestedAutoHeight: Int,
        restoring: Boolean = false,
        allowSingle: Boolean = false,
        maximumHidden: Int = 2,
    ): Boolean {
        val minimumHidden = if (restoring) 0 else 1
        val minimumVisible = if (allowSingle) 1 else 2
        if (retained.size < minimumVisible || atlasSourceCount - retained.size !in minimumHidden..maximumHidden) return false
        if (retained.map { it.tileId }.distinct().size != retained.size ||
            retained.map { it.label }.distinct().size != retained.size) return false
        return retained.all { feed ->
            binding.source(feed.tileId, feed.label) != null &&
                if (feed.requestedHeight > 0) feed.actualHeight == feed.requestedHeight
                else installedAutoHeight == requestedAutoHeight && feed.actualHeight == requestedAutoHeight
        }
    }
}
