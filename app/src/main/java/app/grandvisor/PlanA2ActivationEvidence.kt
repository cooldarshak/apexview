package app.grandvisor

import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReference

/** Bounded observer for actual experimental effects, enabled only during an
 * automatic A2 arm. Process-scoped counts are not attribution to a particular
 * decoder/lease, scanout or proof of numerical parity across the entire run.
 * The independent owner/epoch transcripts remain the qualification evidence. */
internal object PlanA2ActivationEvidence {
    enum class Event {
        SELECTION_SHADOW_MATCH, SELECTION_CANDIDATE_MATCH, SEEK_SHADOW_MATCH, SEEK_CANDIDATE_MATCH,
        CONTROL_SHADOW_MATCH, CONTROL_CANDIDATE_MATCH, SELECTION_FALLBACK,
        ARCHIVE_GROUP_MATCH, ARCHIVE_METADATA_MATCH, ARCHIVE_MODEL_FALLBACK,
        INDEX_CANDIDATE_HIT, INDEX_CANDIDATE_MISS, INDEX_CANDIDATE_FALLBACK,
        LANE_APPLIED, LANE_FALLBACK, TOWER_ORDER_APPLIED, TOWER_ORDER_FALLBACK,
        DESCRIPTOR_ELIGIBLE, DESCRIPTOR_NOT_ELIGIBLE,
        DESCRIPTOR_CREATED, MAP_NATIVE_DRAW, MAP_FALLBACK,
        MAP_FUSED_DRAW, MAP_LEGACY_PACKET_DRAW, METADATA_NATIVE_PAYLOAD_READ, METADATA_PAYLOAD_FALLBACK, HUD_RETAINED_POSE_APPLIED, HUD_RETAINED_POSE_REJECTED, METADATA_NATIVE_MUTATION_APPLIED
    }
    /** Actual candidate boundary work; process-scoped, not proof that all
     * other JNI callers have been instrumented. Bytes are payload bytes and
     * do not claim total heap, GPU or platform copy sizes. */
    enum class Metric {
        HUD_PRESENCE_JNI_CALLS, HUD_PRESENCE_INPUT_BYTES, HUD_PRESENCE_OUTPUT_BYTES,
        HUD_UPLOAD_JNI_CALLS, HUD_UPLOAD_PIXEL_COPY_BYTES,
        HUD_DRAW_JNI_CALLS, HUD_PLACEMENT_PACKET_BYTES, HUD_KOTLIN_PLACEMENT_RECORDS, TOWER_ROW_INTERVAL_REUSE
    }
    /** Bounded diagnostic-only boundary clocks; payload bytes are declared
     * lengths, not allocator or total copy counts. JNI wall time includes
     * native lock waits, not separately attributed contention. */
    enum class BoundaryOp { MAP_FUSED_JNI, MAP_LEGACY_JNI, CIRCUIT_OUTLINE_JNI, TOWER_ORDER_JNI,
        SEEK_JNI, CONTROL_JNI, SELECTION_JNI, LANE_JNI, INDEX_JNI, METADATA_DIRECT_READ, METADATA_DIRECT_WRITE, HUD_GL_POSE_JNI, HUD_GL_FULL_JNI, HUD_GL_PRESENCE_JNI, HUD_GL_UPLOAD_JNI, TIMING_BOUND_FLOOR_JNI, ARCHIVE_DEMAND_JNI, CAST_PREDICTION_JNI, INDEX_MUTATION_JNI }
    internal data class BoundaryRow(val threadId:Long,val op:BoundaryOp,val calls:Long,val accepted:Long,
        val inputBytes:Long,val outputBytes:Long,val wallNs:Long)
    private const val BOUNDARY_WORDS=5
    class Session internal constructor(internal val startMonoNs:Long) {
        internal val counts=AtomicLongArray(Event.entries.size)
        internal val metrics=AtomicLongArray(Metric.entries.size)
        private val boundaryThreads=java.util.concurrent.ConcurrentHashMap<Long,AtomicLongArray>()
        internal val droppedBoundaryCalls=java.util.concurrent.atomic.AtomicLong()
        private fun thread(id:Long):AtomicLongArray? = boundaryThreads[id] ?: synchronized(boundaryThreads){
            boundaryThreads[id]?:if(boundaryThreads.size>=32)null else
                AtomicLongArray(BoundaryOp.entries.size*BOUNDARY_WORDS).also{boundaryThreads[id]=it}
        }
        internal fun boundary(op:BoundaryOp,accepted:Boolean,input:Long,output:Long,elapsed:Long){
            val counter=thread(Thread.currentThread().id)?:run{droppedBoundaryCalls.incrementAndGet();return}
            val base=op.ordinal*BOUNDARY_WORDS
            counter.incrementAndGet(base)
            if(accepted)counter.incrementAndGet(base+1)
            counter.addAndGet(base+2,input)
            if(accepted)counter.addAndGet(base+3,output)
            counter.addAndGet(base+4,elapsed)
        }
        internal fun boundaryRows():List<BoundaryRow> = boundaryThreads.entries.sortedBy{it.key}.flatMap{(thread,values)->
            BoundaryOp.entries.mapNotNull{op->
                val base=op.ordinal*BOUNDARY_WORDS
                val calls=values.get(base)
                if(calls==0L)null else BoundaryRow(thread,op,calls,values.get(base+1),
                    values.get(base+2),values.get(base+3),values.get(base+4))
            }
        }
    }
    private val active=AtomicReference<Session?>()
    fun begin():Session=Session(System.nanoTime()).also { check(active.compareAndSet(null,it)) }
    fun mark(event:Event) { active.get()?.counts?.incrementAndGet(event.ordinal) }
    /** Only nonnegative bounded increments are accepted; inactive = no work. */
    fun record(metric:Metric,amount:Long=1L) {
        if(amount<0L)return
        active.get()?.metrics?.addAndGet(metric.ordinal,amount)
    }
    fun boundaryStart():Long=if(active.get()==null)0L else System.nanoTime()
    fun boundaryFinish(op:BoundaryOp,startNs:Long,accepted:Boolean,inputBytes:Long,outputBytes:Long){
        if(startNs==0L||inputBytes<0||outputBytes<0)return
        val session=active.get()?:return
        if(startNs<session.startMonoNs)return
        val elapsed=System.nanoTime()-startNs
        if(elapsed>=0)session.boundary(op,accepted,inputBytes,outputBytes,elapsed)
    }
    class Window internal constructor(internal val session:Session,internal val startMonoNs:Long,
        internal val before:LongArray)
    data class WindowResult(val startMonoNs:Long,val endMonoNs:Long,val counts:LongArray)
    fun beginWindow():Window?{
        val session=active.get()?:return null
        val start=System.nanoTime()
        return Window(session,start,LongArray(Event.entries.size){session.counts.get(it)})
    }
    fun finishWindow(window:Window):WindowResult?{
        if(active.get()!==window.session)return null
        val counts=LongArray(Event.entries.size){window.session.counts.get(it)-window.before[it]}
        val end=System.nanoTime()
        return WindowResult(window.startMonoNs,end,counts).takeIf{counts.all{it>=0}}
    }
    fun end(session:Session) { active.compareAndSet(session,null) }
}
