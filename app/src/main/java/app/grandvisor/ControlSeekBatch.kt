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
    private var observer:((Int,Long,Long,Long,Int)->Unit)?=null
    fun setObserver(value:((Int,Long,Long,Long,Int)->Unit)?) {
        check(value==null||targetMs==null)
        observer=value
    }
    private fun observe(op:Int,arg:Long,returned:Long?,effect:Int) {
        observer?.let{runCatching{it(op,arg,returned?:-1L,targetMs?:-1L,effect)}}
    }
    /** True only for the first request; later requests replace it without extending the timer. */
    fun offer(target: Long): Boolean {
        val start = targetMs == null
        targetMs = target.coerceAtLeast(0L)
        observe(1,target,null,if(start)1 else 2)
        return start
    }
    fun take(): Long? = targetMs.also { targetMs = null;observe(2,0L,it,3) }
    fun clear() { targetMs = null;observe(3,0L,null,4) }
}
