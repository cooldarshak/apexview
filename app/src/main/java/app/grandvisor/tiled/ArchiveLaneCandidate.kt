package app.grandvisor.tiled

import app.grandvisor.DiagnosticLogs
import app.grandvisor.PlanA2ActivationEvidence
import app.grandvisor.NativeSessionShadow

/** Native FIFO state only, scoped to an actual ArchiveWorkAdmission lane.
 * The existing lock/condition and exact callable continue to own resources,
 * deadlines and cancellation. A mismatched model is retired, then Kotlin
 * applies the original decision once. No provider/network operations here. */
internal class ArchiveLaneCandidate(
    maxWaiters:Int,
    private val isEnabled:()->Boolean = { enabled && DiagnosticLogs.recording },
    private val open:(Int)->Long = { NativeSessionShadow.nativeLaneOpen(NativeSessionShadow.VERSION,it) },
    private val event:(Long,Int,Long)->Int = { h,o,t -> NativeSessionShadow.nativeLaneEvent(NativeSessionShadow.VERSION,h,o,t) },
    private val release:(Long)->Int = { NativeSessionShadow.nativeLaneRetire(NativeSessionShadow.VERSION,it) },
    private val report:(String)->Unit = { if(DiagnosticLogs.recording)android.util.Log.i("PitwallPlanA2",it) },
) {
    companion object {
        @Volatile var enabled=false
        const val ENTER=1; const val POLL=2; const val CLAIM=3
        const val CANCEL=4; const val RELEASE=5; const val CLOSE=6
        const val ACTIVE=1; const val QUEUED=2; const val FULL=3
        const val CLOSED=4; const val READY=5; const val WAIT=6; const val OK=7
        private val ids=java.util.concurrent.atomic.AtomicLong()
    }
    private val trace=ids.incrementAndGet()
    private val requested=isEnabled()
    private var handle=if(requested) attempt(0L){open(maxWaiters)}else 0L
    private var serial=0L
    private var events=0
    init{if(requested&&handle<=0)PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.LANE_FALLBACK);safeReport("A2_NATIVE_ARCHIVE_LANE trace=$trace op=OPEN cap=$maxWaiters verdict=${if(handle>0)"ACTIVE" else "UNAVAILABLE"}")}
    fun ticket():Long = if(handle>0)++serial else 0L
    fun decide(op:Int,ticket:Long,expected:Int):Int {
        if(handle<=0)return expected
        if(!isEnabled()||events>=4096){
            retire()
            return expected
        }
        val actual=attempt(0){event(handle,op,ticket)}
        val matched=actual==expected
        safeReport("A2_NATIVE_ARCHIVE_LANE trace=$trace seq=${++events} op=$op ticket=$ticket expected=$expected actual=$actual verdict=${if(matched)"APPLIED" else "FALLBACK"}")
        PlanA2ActivationEvidence.mark(if(matched)PlanA2ActivationEvidence.Event.LANE_APPLIED else PlanA2ActivationEvidence.Event.LANE_FALLBACK)
        if(!matched){retire();return expected}
        return actual
    }
    fun retire() {
        val old=handle
        handle=0
        if(old<=0)return
        val retired=attempt(0){release(old)}==1
        safeReport("A2_NATIVE_ARCHIVE_LANE trace=$trace events=$events close=${if(retired)"CONFIRMED" else "UNCONFIRMED"} scope=SCALAR_MODEL_ONLY")
    }
    private fun safeReport(text:String){runCatching{report(text)}}
    private fun <T> attempt(fallback:T,work:()->T):T =
        try{work()}catch(_:Exception){fallback}catch(_:LinkageError){fallback}
}
