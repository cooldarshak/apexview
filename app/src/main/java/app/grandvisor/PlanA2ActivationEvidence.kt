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
        DESCRIPTOR_CREATED, MAP_NATIVE_DRAW, MAP_FALLBACK
    }
    /** Actual candidate boundary work; process-scoped, not proof that all
     * other JNI callers have been instrumented. Bytes are payload bytes and
     * do not claim total heap, GPU or platform copy sizes. */
    enum class Metric {
        HUD_PRESENCE_JNI_CALLS, HUD_PRESENCE_INPUT_BYTES, HUD_PRESENCE_OUTPUT_BYTES,
        HUD_UPLOAD_JNI_CALLS, HUD_UPLOAD_PIXEL_COPY_BYTES,
        HUD_DRAW_JNI_CALLS, HUD_PLACEMENT_PACKET_BYTES, HUD_KOTLIN_PLACEMENT_RECORDS
    }
    class Session internal constructor(internal val startMonoNs:Long) {
        internal val counts=AtomicLongArray(Event.entries.size)
        internal val metrics=AtomicLongArray(Metric.entries.size)
    }
    private val active=AtomicReference<Session?>()
    fun begin():Session=Session(System.nanoTime()).also { check(active.compareAndSet(null,it)) }
    fun mark(event:Event) { active.get()?.counts?.incrementAndGet(event.ordinal) }
    /** Only nonnegative bounded increments are accepted; inactive = no work. */
    fun record(metric:Metric,amount:Long=1L) {
        if(amount<0L)return
        active.get()?.metrics?.addAndGet(metric.ordinal,amount)
    }
    fun end(session:Session) { active.compareAndSet(session,null) }
}
