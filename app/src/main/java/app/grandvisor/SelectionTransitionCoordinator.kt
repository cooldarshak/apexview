package app.grandvisor

/** Main selection intent and installed presentation have separate lifetimes.
 * Completion of an offer is not proof that a replacement picture was installed. */
internal class SelectionTransitionCoordinator<Installed, Request> {
    data class Pending<Request>(val epoch: Long, val request: Request)
    private var epoch = 0L
    private var shadow:NativeSelectionShadowObserver?=null

    /** Opt-in only, attaching at a quiescent boundary. No effect is accepted
     * from Rust. Any mismatch disables the observation immediately. */
    @Synchronized fun enableNativeShadow(report:(String)->Unit):Boolean {
        if(shadow!=null)return true
        if(pending!=null)return false
        shadow=NativeSelectionShadowObserver.open(epoch,installed,report)
        return shadow!=null
    }

    @Synchronized fun disableNativeShadow() {
        val previous=shadow
        shadow=null
        previous?.close()
    }

    @Synchronized fun observeSeek(op:Int,arg:Long,returned:Long,pending:Long,effect:Int):Boolean {
        val owner=shadow?:return false
        val ok=owner.observeSeek(op,arg,returned,pending,effect)
        if(!ok)shadow=null
        return ok
    }

    private fun observe(op:Int,argument:Long,effect:Int) {
        val owner=shadow?:return
        if(!owner.observe(op,argument,installed,epoch,pending?.epoch,effect))shadow=null
    }
    @Volatile var installed: Installed? = null
        private set
    @Volatile var pending: Pending<Request>? = null
        private set

    @Synchronized fun begin(actual: Installed?, request: Request): Long {
        val next = Math.incrementExact(epoch)
        epoch = next
        installed = actual
        pending = Pending(next, request)
        observe(1,0L,1)
        return next
    }

    @Synchronized fun isPending(token: Long): Boolean = pending?.epoch == token

    /** A requested selection can be accepted while the old atlas remains visible. */
    @Synchronized fun accept(token: Long): Boolean {
        if (pending?.epoch != token) {
            observe(2,token,5)
            return false
        }
        pending = null
        observe(2,token,2)
        return true
    }

    @Synchronized fun cancel(token: Long) {
        if (pending?.epoch == token) {
            pending = null
            observe(3,token,3)
        }else observe(3,token,5)
    }

    @Synchronized fun cancelPending() {
        pending?.epoch?.let(::cancel)
    }

    @Synchronized fun publishInstalled(actual: Installed?) {
        installed = actual
        observe(4,0L,4)
    }
}
