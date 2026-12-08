package app.apexview

import android.os.Handler
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicLong

/** Pure, single-outstanding heartbeat policy. One stack per long stall, not
 * one per poll. A delayed diagnostic worker must not manufacture a stall. */
internal class MainThreadStallPolicy(private val thresholdMs: Long = 1_000L) {
    enum class Event { POST, WAIT, STALL, RECOVERED }
    private var sentAt = -1L
    private var reported = false
    fun poll(now: Long, acknowledged: Boolean): Event {
        if (sentAt < 0L) {
            sentAt = now
            return Event.POST
        }
        if (acknowledged) {
            sentAt = -1L
            val wasStalled = reported
            reported = false
            return if (wasStalled) Event.RECOVERED else Event.WAIT
        }
        if (!reported && now - sentAt >= thresholdMs) {
            reported = true
            return Event.STALL
        }
        return Event.WAIT
    }
}

/** Opt-in diagnostics timer only: no main-thread stack collection, disk I/O,
 * or unbounded callback queues on the UI thread. Never terminates the app. */
internal class MainThreadStallMonitor(private val main: Handler) {
    private val acknowledged = AtomicLong(0)
    private val acknowledgedAt = AtomicLong(0)
    private var sequence = 0L
    private var completedSequence = 0L
    private val thresholdMs = 700L
    private var started = 0L
    private val policy = MainThreadStallPolicy(thresholdMs)
    fun poll() {
        val now = SystemClock.elapsedRealtime()
        when (policy.poll(now, acknowledged.get() == sequence)) {
            MainThreadStallPolicy.Event.POST -> {
                val token = ++sequence
                started = now
                main.post {
                    acknowledgedAt.set(SystemClock.elapsedRealtime())
                    acknowledged.set(token)
                }
            }
            MainThreadStallPolicy.Event.STALL -> {
                val stack = runCatching {
                    main.looper.thread.stackTrace.take(32).joinToString("\n") {
                        "  at ${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})"
                    }
                }.getOrDefault("stack unavailable")
                Log.w("PitwallAnr", "MAIN_STALL startedElapsedMs=$started observedElapsedMs=$now elapsedMs=${now - started}\n" + stack)
            }
            MainThreadStallPolicy.Event.RECOVERED -> {
                completedSequence=sequence
                Log.i("PitwallAnr", "MAIN_STALL_RECOVERED startedElapsedMs=$started mainAckElapsedMs=${acknowledgedAt.get()} " +
                    "mainAckDelayMs=${acknowledgedAt.get()-started} observedMs=${now-started}")
            }
            MainThreadStallPolicy.Event.WAIT -> {
                if(acknowledged.get()==sequence && sequence>completedSequence){
                    completedSequence=sequence
                    val ack=acknowledgedAt.get()
                    if(ack-started>=thresholdMs)Log.w("PitwallAnr","MAIN_STALL_COMPLETED_BETWEEN_POLLS " +
                        "startedElapsedMs=$started mainAckElapsedMs=$ack mainAckDelayMs=${ack-started} stack=UNAVAILABLE")
                }
            }
        }
    }
}
