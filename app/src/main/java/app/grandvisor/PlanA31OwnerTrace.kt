package app.grandvisor

import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Correlate decisions with consumption at the caller, not an unrelated JNI count. */
internal object PlanA31OwnerTrace {
    private val owners = AtomicLong()
    private val activeControls = AtomicReference<ControlCapture?>()
    val controlCapture get() = activeControls.get()

    enum class Effect { COMPLETED, FAILED, SKIPPED }

    fun beginControls(): ControlCapture? = ControlCapture().takeIf { activeControls.compareAndSet(null,it) }

    /** Count terminal control receipts by route. A returned platform callback
     * does not establish frame presentation, audio output or decoder startup. */
    class ControlCapture internal constructor() {
        private class Counts {
            var completed = 0L
            var nativeCompleted = 0L
            var failed = 0L
            var skipped = 0L
        }
        private val routes = mutableMapOf<String,Counts>()
        private var finished = false

        @Synchronized internal fun record(route: String, effect: Effect, consumed: Boolean) {
            if (finished) return
            val counts = routes.getOrPut(route) { Counts() }
            when (effect) {
                Effect.COMPLETED -> {
                    counts.completed++
                    if (consumed) counts.nativeCompleted++
                }
                Effect.FAILED -> counts.failed++
                Effect.SKIPPED -> counts.skipped++
            }
        }

        @Synchronized fun finish(): JSONObject {
            finished = true
            activeControls.compareAndSet(this,null)
            val byRoute = JSONObject()
            for ((route,counts) in routes) byRoute.put(route,JSONObject()
                .put("completed",counts.completed).put("nativeCompleted",counts.nativeCompleted)
                .put("failed",counts.failed).put("skipped",counts.skipped))
            return JSONObject().put("scope","CONTROL_CALLBACKS_ONLY").put("routes",byRoute)
        }
    }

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
                     consumed:Boolean,reference:Boolean,route:String,reason:String = "NONE", effect:Effect? = null) {
            if (!DiagnosticLogs.recording) return
            android.util.Log.i("PitwallA31Owner","A31_OWNER session=${PlanA22Launch.processSession} operation=$operation owner=$identity " +
                "generation=$generation ticket=$ticket sequence=${sequence.incrementAndGet()} " +
                "invoked=$invoked accepted=$accepted consumed=$consumed reference=$reference route=$route reason=$reason" +
                if (effect != null) " effect=$effect" else "")
        }
    }
}
