package app.grandvisor

import java.io.InterruptedIOException
import java.net.ConnectException
import java.util.concurrent.atomic.AtomicLong

/** Admission rejection happened before the upstream DataSource was invoked.
 * Preserve the old ConnectException retry contract, but never count these
 * as socket/DNS failures or evidence of a request on the wire. */
internal enum class OriginAdmissionReason { INVENTORY_FULL, SPECULATIVE_RECOVERY, SPECULATIVE_CAPACITY, WAITERS_FULL, DEADLINE }
internal class OriginAdmissionException(val reason:OriginAdmissionReason,message:String,
                                       internal val originKey:String?=null):ConnectException(message)
internal class OriginAdmissionCancelledException:InterruptedIOException("Media origin admission cancelled")
internal class OriginSpeculativeOverloadException:InterruptedIOException("Speculative media deferred by CDN overload")
internal enum class OriginRecoveryPriority { PROGRAMME, PREPARATION }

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
    private data class Waiter(val id:Long,val deadlineMs:Long,val priority:OriginRecoveryPriority)
    private class Outage(var lastFailure: Long, var nextProbe: Long) {
        var probe: Long? = null
        val waiters = mutableListOf<Waiter>()
    }
    private val origins = linkedMapOf<String, Outage>()
    private val overloadUntil = linkedMapOf<String,Long>()
    private val ids = AtomicLong()
    private val ownership = PlanA31OwnerTrace.Owner()
    private var generation = 0L
    private var lastObservation = Long.MIN_VALUE
    private var networkHandle: Long? = null
    private var overflowUntil = Long.MIN_VALUE
    private var revision = 0L
    private var nativeRecoveryUnavailable = false

    /** All state transitions and waits share the same monitor. A revision
     * closes the check→wait race without holding it across user callbacks. */
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private fun signal() {
        revision++
        (this as java.lang.Object).notifyAll()
    }
    private data class Admission(val permit:Permit?,val revision:Long,val nextWakeMs:Long)

    /** Android default-network callback provides an event even when every
     * media loader is waiting and no request can observe the new epoch. */
    @Synchronized fun networkChanged(observation:Observation) { observe(observation) }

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
            signal()
        }
    }

    private fun prune(now: Long) {
        overloadUntil.entries.removeAll { it.value <= now }
        origins.entries.removeAll { (_, state) ->
            state.probe == null && state.waiters.isEmpty() && now - state.lastFailure >= expiryMs
        }
    }

    @Synchronized private fun attempt(origin: String, id: Long, deadlineMs:Long, observation: Observation,
                                      speculative: Boolean, nativeAdmission:Boolean,
                                      priority: OriginRecoveryPriority): Permit? {
        observe(observation)
        val now = clockMs()
        prune(now)
        if (speculative && (overloadUntil[origin] ?: Long.MIN_VALUE) > now)
            throw OriginSpeculativeOverloadException()
        val state = origins[origin]
        if (state == null) {
            if (now < overflowUntil) throw OriginAdmissionException(OriginAdmissionReason.INVENTORY_FULL,"Media origin recovery inventory is full",origin)
            return Permit(origin, generation, id, false)
        }
        // Optional prefetch must not consume the only foreground recovery probe.
        if (speculative) throw OriginAdmissionException(OriginAdmissionReason.SPECULATIVE_RECOVERY,"Speculative media request deferred during origin recovery",origin)
        if (nativeAdmission && maxWaiters<=16 && !nativeRecoveryUnavailable) {
            // Only while recovering. Healthy GETs have no JNI or snapshot.
            // This is the same locked waiter list used by the wake-up logic.
            val pending=LongArray(state.waiters.size*3)
            state.waiters.forEachIndexed { i,w ->
                pending[i*3]=w.id
                pending[i*3+1]=w.deadlineMs
                pending[i*3+2]=w.priority.ordinal.toLong()
            }
            val start=PlanA2ActivationEvidence.boundaryStart()
            val decision=try {
                NativeSessionShadow.nativeRankedRecoveryAdmission(NativeSessionShadow.VERSION,
                    id,deadlineMs,now,state.nextProbe,state.probe!=null,maxWaiters,priority.ordinal,pending)
            } catch (_:LinkageError) { nativeRecoveryUnavailable = true; 0 } catch (_:Exception) { 0 }
            val valid=when(decision) {
                1 -> state.waiters.size==maxWaiters ||
                    priority==OriginRecoveryPriority.PREPARATION && state.waiters.size==maxWaiters-1
                2 -> state.waiters.isNotEmpty()
                3 -> state.probe==null && now>=state.nextProbe
                in 4..4+state.waiters.size -> state.waiters.size<maxWaiters
                else -> false
            }
            PlanA2ActivationEvidence.boundaryFinish(PlanA2ActivationEvidence.BoundaryOp.ORIGIN_RECOVERY_JNI,
                start,valid,45L+pending.size*8L,4L)
            ownership.decision("origin.admit",generation,id,true,valid,valid,!valid,priority.name,
                if (valid) "NONE" else "NATIVE_REFUSED")
            if (valid) when(decision) {
                1 -> throw OriginAdmissionException(OriginAdmissionReason.WAITERS_FULL,"Media origin recovery waiters full",origin)
                2 -> return null
                3 -> {
                    if (state.waiters.firstOrNull()?.id==id) state.waiters.removeAt(0)
                    state.probe=id
                    return Permit(origin,generation,id,true)
                }
                else -> {
                    val position=decision-4
                    state.waiters.add(position,Waiter(id,deadlineMs,priority))
                    if (position==0 && state.waiters.size>1) signal()
                    return null
                }
            }
            // Rejected or unavailable before mutation. Fall through once.
        } else ownership.decision("origin.admit",generation,id,false,false,false,true,priority.name,
            if (nativeRecoveryUnavailable) "NATIVE_UNAVAILABLE" else "PLATFORM_ROUTE")
        PlanA2ActivationEvidence.record(PlanA2ActivationEvidence.Metric.ORIGIN_RECOVERY_REFERENCE_DECISION)
        if (state.waiters.none{it.id==id}) {
            if (state.waiters.size >= maxWaiters) throw OriginAdmissionException(OriginAdmissionReason.WAITERS_FULL,"Media origin recovery waiters full",origin)
            val oldHead=state.waiters.firstOrNull()?.id
            val next=Waiter(id,deadlineMs,priority)
            val index=state.waiters.indexOfFirst{
                it.priority > priority || it.priority == priority &&
                    (it.deadlineMs > deadlineMs || it.deadlineMs == deadlineMs && it.id > id)
            }
            val grantsNow = (index == 0 || state.waiters.isEmpty()) &&
                state.probe == null && now >= state.nextProbe
            if (priority == OriginRecoveryPriority.PREPARATION && state.waiters.size == maxWaiters-1 && !grantsNow)
                throw OriginAdmissionException(OriginAdmissionReason.WAITERS_FULL,
                    "Media origin recovery reserved for programme refill",origin)
            state.waiters.add(if(index<0)state.waiters.size else index,next)
            if(oldHead!=null && state.waiters.first().id!=oldHead)signal()
        }
        if (state.probe != null || now < state.nextProbe || state.waiters.firstOrNull()?.id != id) return null
        state.waiters.removeAt(0)
        state.probe = id
        return Permit(origin, generation, id, true)
    }

    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    fun acquire(origin: String, observation: () -> Observation, speculative: Boolean = false,
                nativeAdmission:Boolean=false,priority:OriginRecoveryPriority=OriginRecoveryPriority.PROGRAMME,
                cancelled:(()->Boolean)?=null): Permit {
        val id = ids.incrementAndGet()
        val started = clockMs()
        val deadline=if(started>Long.MAX_VALUE-waitMs)Long.MAX_VALUE else started+waitMs
        fun isCancelled()=cancelled?.invoke()==true||Thread.currentThread().isInterrupted
        try {
            while (true) {
                if (isCancelled()) throw OriginAdmissionCancelledException()
                // Network reads and cancellation callbacks must never run
                // while the recovery monitor is held.
                val observed=observation()
                val admission=synchronized(this){
                    // Network observation can consume the entire budget on the first attempt.
                    if(clockMs()-started>=waitMs)
                        throw OriginAdmissionException(OriginAdmissionReason.DEADLINE,"Media origin recovery admission timed out",origin)
                    val permit=attempt(origin,id,deadline,observed,speculative,nativeAdmission,priority)
                    val state=origins[origin]
                    val wake=if(state!=null&&state.probe==null&&state.waiters.firstOrNull()?.id==id)
                        state.nextProbe else Long.MAX_VALUE
                    Admission(permit,revision,wake)
                }
                admission.permit?.let { permit ->
                    // Until this return, no DataSource can release the elected probe.
                    // Never call an external observation again while unwinding a failure.
                    try {
                        if(isCancelled()) throw OriginAdmissionCancelledException()
                        if (permit.probe && DiagnosticLogs.recording) android.util.Log.i("PitwallPlayback",
                            "ORIGIN_RECOVERY_PROBE admissionWaitMs=${(clockMs() - started).coerceAtLeast(0L)}")
                        return permit
                    } catch (failure: Throwable) {
                        if (permit.probe) complete(permit,Outcome.CANCELLED,observed)
                        throw failure
                    }
                }
                val now=clockMs()
                val remaining=waitMs-(now-started)
                if(remaining<=0)throw OriginAdmissionException(OriginAdmissionReason.DEADLINE,"Media origin recovery admission timed out",origin)
                val untilCooldown=if(admission.nextWakeMs==Long.MAX_VALUE)remaining
                    else (admission.nextWakeMs-now).coerceAtLeast(1L)
                // Interrupted waits wake immediately. An optional external
                // cancellation predicate has no event channel, so only those
                // callers retain the bounded cancellation check interval.
                val sleepMs=minOf(remaining,untilCooldown,if(cancelled!=null)25L else remaining)
                try {
                    synchronized(this){
                        if(revision==admission.revision)(this as java.lang.Object).wait(sleepMs.coerceAtLeast(1L))
                    }
                }catch(interrupted:InterruptedException){
                    Thread.currentThread().interrupt()
                    throw OriginAdmissionCancelledException().apply{initCause(interrupted)}
                }
            }
        }finally{
            synchronized(this){
                if(origins[origin]?.waiters?.removeAll{it.id==id}==true)signal()
            }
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
        signal()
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
            signal()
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
        signal()
    }

    @Synchronized internal fun waitingCount(origin: String): Int = origins[origin]?.waiters?.size ?: 0
}
