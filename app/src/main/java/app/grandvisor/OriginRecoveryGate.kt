package app.grandvisor

import java.io.InterruptedIOException
import java.net.ConnectException
import java.util.concurrent.atomic.AtomicLong

/** Admission rejection happened before the upstream DataSource was invoked.
 * Preserve the old ConnectException retry contract, but never count these
 * as socket/DNS failures or evidence of a request on the wire. */
internal enum class OriginAdmissionReason { INVENTORY_FULL, SPECULATIVE_RECOVERY, WAITERS_FULL, DEADLINE }
internal class OriginAdmissionException(val reason:OriginAdmissionReason, message:String):ConnectException(message)
internal class OriginAdmissionCancelledException:InterruptedIOException("Media origin admission cancelled")
internal class OriginSpeculativeOverloadException:InterruptedIOException("Speculative media deferred by CDN overload")

/** Bounded process-wide outage admission, separate from Media3 retry delays.
 * Healthy origins are never serialized. A confirmed transport failure allows
 * one real recovery request at a time on that origin/network generation.
 * No URLs, response bodies, credentials, tasks or sockets are stored here. */
internal class OriginRecoveryGate(
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val waitMs: Long = 2_000L,
    private val cooldownMs: Long = 250L,
    private val expiryMs: Long = 30_000L,
    private val maxOrigins: Int = 32,
    private val maxWaiters: Int = 16,
) {
    init { require(waitMs > 0 && cooldownMs >= 0 && expiryMs > waitMs && maxOrigins > 0 && maxWaiters > 0) }
    data class Observation(val sequence: Long, val handle: Long?)
    enum class Outcome { REACHABLE, TRANSIENT_FAILURE, CANCELLED }
    data class Permit internal constructor(val origin: String, val generation: Long, val id: Long, val probe: Boolean)
    private class Outage(var lastFailure: Long, var nextProbe: Long) {
        var probe: Long? = null
        val waiters = ArrayDeque<Long>()
    }
    private val origins = linkedMapOf<String, Outage>()
    private val overloadUntil = linkedMapOf<String,Long>()
    private val ids = AtomicLong()
    private var generation = 0L
    private var lastObservation = Long.MIN_VALUE
    private var networkHandle: Long? = null
    private var overflowUntil = Long.MIN_VALUE

    // A delayed observation must not roll a newer network epoch backwards.
    private fun observe(observation: Observation) {
        if (observation.sequence <= lastObservation) return
        lastObservation = observation.sequence
        if (observation.handle == null) return
        if (networkHandle != observation.handle) {
            networkHandle = observation.handle
            generation++
            origins.clear()
            overloadUntil.clear()
            overflowUntil = Long.MIN_VALUE
        }
    }

    private fun prune(now: Long) {
        overloadUntil.entries.removeAll { it.value <= now }
        origins.entries.removeAll { (_, state) ->
            state.probe == null && state.waiters.isEmpty() && now - state.lastFailure >= expiryMs
        }
    }

    @Synchronized private fun attempt(origin: String, id: Long, observation: Observation,
                                      speculative: Boolean): Permit? {
        observe(observation)
        val now = clockMs()
        prune(now)
        if (speculative && (overloadUntil[origin] ?: Long.MIN_VALUE) > now)
            throw OriginSpeculativeOverloadException()
        val state = origins[origin]
        if (state == null) {
            if (now < overflowUntil) throw OriginAdmissionException(OriginAdmissionReason.INVENTORY_FULL,"Media origin recovery inventory is full")
            return Permit(origin, generation, id, false)
        }
        // Optional prefetch must not consume the only foreground recovery probe.
        if (speculative) throw OriginAdmissionException(OriginAdmissionReason.SPECULATIVE_RECOVERY,"Speculative media request deferred during origin recovery")
        if (id !in state.waiters) {
            if (state.waiters.size >= maxWaiters) throw OriginAdmissionException(OriginAdmissionReason.WAITERS_FULL,"Media origin recovery waiters full")
            state.waiters.add(id)
        }
        if (state.probe != null || now < state.nextProbe || state.waiters.firstOrNull() != id) return null
        state.waiters.removeAt(0)
        state.probe = id
        return Permit(origin, generation, id, true)
    }

    fun acquire(origin: String, observation: () -> Observation, speculative: Boolean = false,
                cancelled:()->Boolean={false}): Permit {
        val id = ids.incrementAndGet()
        val started = clockMs()
        try {
            while (true) {
                if (cancelled() || Thread.currentThread().isInterrupted) throw OriginAdmissionCancelledException()
                attempt(origin, id, observation(), speculative)?.let { permit ->
                    if(cancelled()||Thread.currentThread().isInterrupted){
                        complete(permit,Outcome.CANCELLED,observation())
                        throw OriginAdmissionCancelledException()
                    }
                    if (permit.probe && DiagnosticLogs.recording) android.util.Log.i("PitwallPlayback",
                        "ORIGIN_RECOVERY_PROBE admissionWaitMs=${(clockMs() - started).coerceAtLeast(0L)}")
                    return permit
                }
                val remaining = waitMs - (clockMs() - started)
                if (remaining <= 0) throw OriginAdmissionException(OriginAdmissionReason.DEADLINE,"Media origin recovery admission timed out")
                // No I/O, user callbacks or sleeps while holding the monitor.
                try { Thread.sleep(minOf(25L, remaining)) }
                catch (cancelled: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw OriginAdmissionCancelledException().apply { initCause(cancelled) }
                }
            }
        } finally {
            synchronized(this) { origins[origin]?.waiters?.remove(id) }
        }
    }

    /** A real body byte proves this elected request can make progress. Keep a
     * normal permit for reporting any later read failure on the same request. */
    @Synchronized fun progressed(permit: Permit, observation: Observation): Permit {
        observe(observation)
        if (!permit.probe || permit.generation != generation) return permit
        val state = origins[permit.origin]
        if (state?.probe != permit.id) return permit
        origins.remove(permit.origin)
        return permit.copy(probe = false)
    }

    /** HTTP response means reachable, but 429/503 is explicit backpressure.
     * Suppress speculative work only; mandatory Media3 error handling is unchanged. */
    @Synchronized fun overloaded(permit: Permit, retryAfterMs: Long, observation: Observation) {
        observe(observation)
        if(permit.generation!=generation)return
        val now=clockMs()
        prune(now)
        if(permit.origin !in overloadUntil && overloadUntil.size>=maxOrigins)return
        val until=now+retryAfterMs.coerceIn(1000L,300_000L)
        overloadUntil[permit.origin]=maxOf(overloadUntil[permit.origin]?:now,until)
    }

    @Synchronized fun complete(permit: Permit, outcome: Outcome, observation: Observation) {
        observe(observation)
        if (permit.generation != generation) return
        val now = clockMs()
        prune(now)
        val state = origins[permit.origin]
        if (permit.probe) {
            if (state?.probe != permit.id) return
            state.probe = null
            when (outcome) {
                Outcome.REACHABLE -> origins.remove(permit.origin)
                Outcome.TRANSIENT_FAILURE -> { state.lastFailure = now; state.nextProbe = now + cooldownMs }
                Outcome.CANCELLED -> { state.lastFailure = now; state.nextProbe = now }
            }
            return
        }
        // A request started before an outage is not its elected recovery
        // probe. Its success cannot admit a retry herd during that probe.
        if (outcome != Outcome.TRANSIENT_FAILURE) return
        if (state != null) {
            state.lastFailure = now
            if (state.probe == null) state.nextProbe = maxOf(state.nextProbe, now + cooldownMs)
        } else if (origins.size < maxOrigins) {
            origins[permit.origin] = Outage(now, now + cooldownMs)
        } else {
            // Never silently become unbounded when all tracked slots are live.
            overflowUntil = maxOf(overflowUntil, now + cooldownMs.coerceAtLeast(1L))
        }
    }

    @Synchronized internal fun waitingCount(origin: String): Int = origins[origin]?.waiters?.size ?: 0
}
