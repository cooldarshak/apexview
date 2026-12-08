package app.apexview

/** A stamp describes the main-thread source sample of an actual HUD frame.
 * Some producers use a scene revision instead of media UTC as their clock. */
internal data class HudFrameStamp(val sequence:Long,val sceneClock:Long,val revision:Long,val mediaTimeMs:Long?,
    val codecIdentity:app.apexview.scene.SceneCodecTimestampCorrelation.FrameIdentity?=null,
    val selectionScene:app.apexview.scene.VideoScene?=null)

/** Bounded, nonwaiting query of compositor-reported presentation for one
 * independent clear window. Frame IDs are never reused across EGL owners.
 * Pending/invalid/expired/failed are distinct from completed. */
internal class HudPresentationProbe(private val owner:Long,
    private val nextId:()->Long,private val query:(Long)->Long,
    private val now:()->Long=System::nanoTime,
    private val trace:(String)->Unit={android.util.Log.i("PitwallHudPresent",it)},
    private val observed:((Long,Long)->Unit)?=null):AutoCloseable {
    private data class Pending(val id:Long,val submitted:Long,val stamp:HudFrameStamp?)
    private val pending=ArrayDeque<Pending>(8)
    var observedStamped:((HudFrameStamp,Long,Long)->Unit)?=null
    private var requested=0L
    private var completed=0L
    private var invalid=0L
    private var failed=0L
    private var expired=0L
    private var idFailed=0L
    private var consecutiveIdFailures=0
    private var consecutiveQueryFailures=0
    private var nextQueryAttemptNs=Long.MIN_VALUE
    private var nextIdAttemptNs=Long.MIN_VALUE
    private var maxDelay=0L
    private var allCompleted=0L
    private var closed=false
    private var start=0L
    fun beforeSwap():Long? {
        if(closed)return null
        poll()
        start=now()
        if(start<nextIdAttemptNs||start<nextQueryAttemptNs)return null
        val id=nextId()
        if(id<0){
            idFailed++
            // Unsupported drivers may reject every query. Back off only
            // diagnostics, never rendering, and retry periodically.
            consecutiveIdFailures=(consecutiveIdFailures+1).coerceAtMost(6)
            nextIdAttemptNs=start+(50_000_000L shl (consecutiveIdFailures-1))
            return null
        }
        consecutiveIdFailures=0;nextIdAttemptNs=Long.MIN_VALUE
        return id
    }
    fun afterSwap(id:Long?,stamp:HudFrameStamp?){
        if(closed||id==null)return
        requested++
        if(pending.size>=8){pending.removeFirst();expired++}
        pending.addLast(Pending(id,start,stamp))
        poll()
    }
    fun failedSwap(){ /* The frame ID was not committed. Never query it. */ }
    fun hasPending()=pending.isNotEmpty()
    fun poll(){
        if(closed)return
        val count=pending.size
        repeat(count){
            val frame=pending.removeFirst()
            val value=query(frame.id)
            when {
                value==-2L && now()-frame.submitted<500_000_000L -> pending.addLast(frame)
                value==-2L -> expired++
                value==-1L -> invalid++
                value<0L -> {
                    failed++
                    consecutiveQueryFailures=(consecutiveQueryFailures+1).coerceAtMost(8)
                    // EGL frame IDs can succeed while every timestamp query
                    // fails. Stop issuing new diagnostic IDs temporarily.
                    if(consecutiveQueryFailures>=3)nextQueryAttemptNs=now()+
                        (100_000_000L shl (consecutiveQueryFailures-3))
                }
                // These times share Android CLOCK_MONOTONIC. A timestamp
                // before the swap request is inconsistent with this frame.
                value<frame.submitted -> failed++
                else -> {
                    consecutiveQueryFailures=0;nextQueryAttemptNs=Long.MIN_VALUE
                    completed++;allCompleted++
                    observed?.invoke(frame.submitted,value)
                    frame.stamp?.let { observedStamped?.invoke(it,frame.submitted,value) }
                    maxDelay=maxOf(maxDelay,value-frame.submitted)
                    // Retain bounded sampled attribution plus full counters.
                    if(allCompleted==1L||allCompleted%32L==0L)
                        trace("owner=$owner frameId=${frame.id} sequence=${frame.stamp?.sequence?:-1} "+
                            "sceneClock=${frame.stamp?.sceneClock?:-1} revision=${frame.stamp?.revision?:-1} "+
                            "mediaTimeMs=${frame.stamp?.mediaTimeMs?:-1} submitNs=${frame.submitted} presentNs=$value")
                }
            }
        }
    }
    fun take():OverlayAtlasProof {
        val proof=OverlayAtlasProof(presentSupported=1,presentRequested=requested,presentCompleted=completed,
            presentInvalid=invalid,presentQueryFailed=failed,presentExpired=expired,presentIdFailed=idFailed,
            maxPresentDelayNs=maxDelay)
        requested=0;completed=0;invalid=0;failed=0;expired=0;idFailed=0;maxDelay=0
        return proof
    }
    override fun close(){
        if(closed)return
        poll()
        expired+=pending.size;pending.clear();closed=true
    }
}
