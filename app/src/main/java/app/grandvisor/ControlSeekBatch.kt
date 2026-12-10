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

/** Fixed native seek command result. Negative one denotes no target. */
internal data class NativeSeekResult(val effect:Int,val returned:Long,val pending:Long)

/** Main-owner fixed-window coalescing. No preview decoder or approximate final seek. */
internal class ControlSeekBatch {
    companion object { const val WINDOW_MS = 80L }
    var targetMs: Long? = null
        private set
    private var observer:((Int,Long,Long,Long,Int)->Unit)?=null
    private var candidate:((Int,Long,NativeSeekResult)->NativeSeekResult?)?=null
    fun setObserver(value:((Int,Long,Long,Long,Int)->Unit)?) {
        check(value==null||targetMs==null)
        candidate=null
        observer=value
    }
    fun setCandidate(value:((Int,Long,NativeSeekResult)->NativeSeekResult?)?) {
        check(value==null||targetMs==null)
        observer=null
        candidate=value
    }
    private fun apply(op:Int,arg:Long,expected:NativeSeekResult):NativeSeekResult {
        // JNI must run before any Kotlin state changes. Require equality of the entire
        // decision, including the pending/returned targets, before using native values.
        val active=candidate
        val result=if(active==null)expected else {
            val native=try { active(op,arg,expected) }
                catch(_:Exception){null}catch(_:LinkageError){null}
            if(native==expected && candidate===active)native else {
                // Never consult a diverged reducer again. Kotlin fallback is applied once.
                if(candidate===active)candidate=null
                expected
            }
        }
        targetMs=result.pending.takeUnless{it==-1L}
        observer?.let{runCatching{it(op,arg,result.returned,result.pending,result.effect)}}
        return result
    }
    /** True only for the first request; later requests replace it without extending the timer. */
    fun offer(target: Long): Boolean = apply(1,target,
        NativeSeekResult(if(targetMs==null)1 else 2,-1L,target.coerceAtLeast(0L))).effect==1
    fun take(): Long? = apply(2,0L,NativeSeekResult(3,targetMs?:-1L,-1L)).returned.takeUnless{it==-1L}
    fun clear() { apply(3,0L,NativeSeekResult(4,-1L,-1L)) }
}
