package app.grandvisor

/** Main selection intent and installed presentation have separate lifetimes.
 * Completion of an offer is not proof that a replacement picture was installed. */
internal class SelectionTransitionCoordinator<Installed, Request> {
    data class Pending<Request>(val epoch: Long, val request: Request)
    private var epoch = 0L
    private var shadow:NativeSelectionShadowObserver?=null
    private var candidate=false

    /** Attach only at a quiescent boundary. The candidate is explicitly
     * selected, with exact Kotlin safety parity for each scalar command.
     * It never owns platform presentation, entitlement or decoder effects. */
    @Synchronized fun enableNativeShadow(report:(String)->Unit):Boolean =
        enableNative(false,report)
    @Synchronized fun enableNativeCandidate(report:(String)->Unit):Boolean =
        enableNative(true,report)

    private fun enableNative(useCandidate:Boolean,report:(String)->Unit):Boolean {
        if(shadow!=null)return candidate==useCandidate
        if(pending!=null)return false
        shadow=NativeSelectionShadowObserver.open(epoch,installed,report,useCandidate)
        candidate=shadow!=null&&useCandidate
        return shadow!=null
    }

    @Synchronized fun disableNativeShadow() {
        val previous=shadow
        shadow=null
        candidate=false
        previous?.close()
    }

    private fun retireFailed(owner:NativeSelectionShadowObserver) {
        if(shadow===owner){shadow=null;candidate=false}
    }

    @Synchronized fun observeSeek(op:Int,arg:Long,returned:Long,pending:Long,effect:Int):Boolean {
        val owner=shadow?:return false
        val ok=owner.observeSeek(op,arg,returned,pending,effect)
        if(!ok)retireFailed(owner)
        return ok
    }

    @Synchronized fun decideSeek(op:Int,arg:Long,expected:NativeSeekResult):NativeSeekResult? {
        if(!candidate)return null
        val owner=shadow?:return null
        val result=owner.decideSeek(op,arg,expected)
        if(result==null)retireFailed(owner)
        return result
    }

    private fun observe(op:Int,argument:Long,effect:Int) {
        val owner=shadow?:return
        if(!owner.observe(op,argument,installed,epoch,pending?.epoch,effect))retireFailed(owner)
    }

    private fun decide(op:Int,argument:Long,actual:Installed?,expectedEpoch:Long,expectedPending:Long?,effect:Int):NativeSelectionResult? {
        if(!candidate)return null
        val owner=shadow?:return null
        val result=owner.decide(op,argument,actual,expectedEpoch,expectedPending,effect)
        if(result==null)retireFailed(owner)
        return result
    }

    @Volatile var installed: Installed? = null
        private set
    @Volatile var pending: Pending<Request>? = null
        private set

    @Synchronized fun begin(actual: Installed?, request: Request): Long {
        val next = Math.incrementExact(epoch)
        val usedCandidate=candidate
        val native=decide(1,0L,actual,next,next,1)
        epoch = native?.epoch ?: next
        installed = actual
        pending = Pending(native?.pendingEpoch ?: next, request)
        if(!usedCandidate)observe(1,0L,1)
        return epoch
    }

    @Synchronized fun isPending(token: Long): Boolean = pending?.epoch == token

    /** A requested selection can be accepted while the old atlas remains visible. */
    @Synchronized fun accept(token: Long): Boolean {
        val expected=pending?.epoch == token
        val usedCandidate=candidate
        val native=decide(2,token,installed,epoch,if(expected)null else pending?.epoch,if(expected)2 else 5)
        val accepted=native?.let{it.effect==2}?:expected
        if(accepted)pending = null
        if(!usedCandidate)observe(2,token,if(accepted)2 else 5)
        return accepted
    }

    @Synchronized fun cancel(token: Long) {
        val expected=pending?.epoch == token
        val usedCandidate=candidate
        val native=decide(3,token,installed,epoch,if(expected)null else pending?.epoch,if(expected)3 else 5)
        val cancelled=native?.let{it.effect==3}?:expected
        if(cancelled)pending=null
        if(!usedCandidate)observe(3,token,if(cancelled)3 else 5)
    }

    @Synchronized fun cancelPending() {
        pending?.epoch?.let(::cancel)
    }

    @Synchronized fun publishInstalled(actual: Installed?) {
        installed = actual
        observe(4,0L,4)
    }
}
