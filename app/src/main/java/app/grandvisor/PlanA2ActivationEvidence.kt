package app.grandvisor

import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject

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
        LANE_APPLIED, LANE_FALLBACK, DESCRIPTOR_CREATED, MAP_NATIVE_DRAW, MAP_FALLBACK
    }
    class Session internal constructor(internal val startMonoNs:Long) {
        internal val counts=AtomicLongArray(Event.entries.size)
    }
    private val active=AtomicReference<Session?>()
    fun begin():Session=Session(System.nanoTime()).also { check(active.compareAndSet(null,it)) }
    fun mark(event:Event) { active.get()?.counts?.incrementAndGet(event.ordinal) }
    fun snapshot(session:Session):JSONObject=JSONObject()
        .put("scope","PROCESS_EVENTS_NOT_OWNER_OR_SCANOUT_PROOF")
        .put("startMonoNs",session.startMonoNs).put("sampleMonoNs",System.nanoTime())
        .put("counts",JSONObject().also { json -> Event.entries.forEach { json.put(it.name,session.counts.get(it.ordinal)) } })
    fun end(session:Session) { active.compareAndSet(session,null) }
}
