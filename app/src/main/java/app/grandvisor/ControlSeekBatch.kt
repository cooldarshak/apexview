package app.grandvisor

/** A delayed control belongs to these exact installed owners, not merely to
 * a tile ID or equal descriptor. Null is an identity too. */
internal class ControlSeekOwner(
    private val leader: Any?, private val feed: Any?, private val sceneHost: Any?,
    private val atlas: Any?, private val nativeCast: Any?, private val preparingCast: Any?,
    private val bakedCast: Any?,
) {
    fun matches(other: ControlSeekOwner): Boolean =
        leader === other.leader && feed === other.feed && sceneHost === other.sceneHost &&
            atlas === other.atlas && nativeCast === other.nativeCast &&
            preparingCast === other.preparingCast && bakedCast === other.bakedCast
}

/** Main-owner fixed-window coalescing. No preview decoder or approximate final seek. */
internal class ControlSeekBatch {
    companion object { const val WINDOW_MS = 80L }
    var targetMs: Long? = null
        private set
    /** True only for the first request; later requests replace it without extending the timer. */
    fun offer(target: Long): Boolean {
        val start = targetMs == null
        targetMs = target.coerceAtLeast(0L)
        return start
    }
    fun take(): Long? = targetMs.also { targetMs = null }
    fun clear() { targetMs = null }
}
