package app.grandvisor

import java.util.concurrent.atomic.AtomicLong

/** Correlate decisions with consumption at the caller, not an unrelated JNI count. */
internal object PlanA31OwnerTrace {
    private val owners = AtomicLong()
    class Owner {
        private val identity by lazy { owners.incrementAndGet() }
        private val sequence = AtomicLong()
        private var lastRenderReceiptNs: Long? = null

        /** Sample the correlated event while retaining the existing per-frame counters. */
        fun render(operation: String, generation: Long, frame: Long) {
            if (!DiagnosticLogs.recording) return
            val now = System.nanoTime()
            if (lastRenderReceiptNs?.let { now-it < 1_000_000_000L } == true) return
            lastRenderReceiptNs = now
            decision(operation,generation,frame,true,true,true,false,"SCREEN_RENDER_SAMPLE")
        }

        fun decision(operation:String,generation:Long,ticket:Long,invoked:Boolean,accepted:Boolean,
                     consumed:Boolean,reference:Boolean,route:String,reason:String = "NONE") {
            if (!DiagnosticLogs.recording) return
            android.util.Log.i("PitwallA31Owner","A31_OWNER session=${PlanA22Launch.processSession} operation=$operation owner=$identity " +
                "generation=$generation ticket=$ticket sequence=${sequence.incrementAndGet()} " +
                "invoked=$invoked accepted=$accepted consumed=$consumed reference=$reference route=$route reason=$reason")
        }
    }
}
