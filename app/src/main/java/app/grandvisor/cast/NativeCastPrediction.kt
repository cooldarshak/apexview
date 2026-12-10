package app.grandvisor.cast

import app.grandvisor.NativePositionBatch
import app.grandvisor.SessionTiming

/** Separate sender prediction clock per step: no seek thrashing in the
 * current-picture cursor. Only measured endpoints cross the wire. */
internal class NativeCastPrediction(private val timing: SessionTiming) : AutoCloseable {
    private val slots = timing.tracks.keys.withIndex().associate { it.value to it.index }
    private val batches = arrayOfNulls<NativePositionBatch>(6)
    override fun close() { batches.forEach { it?.close() };batches.fill(null) }
    fun sample(now: Long, steps: Int): NativeCastPrediction? {
        require(steps in 1..batches.size)
        for (i in 0 until steps) {
            val batch=batches[i]?:NativePositionBatch(timing).also{batches[i]=it}
            if (!batch.sample(now + (i + 1) * CastTimingProtocol.POSITION_STEP_MS,
                    includeMetadata = false)) return null
        }
        return this
    }
    fun x(number: String, step: Int, fallback: Float): Float {
        val slot = slots[number] ?: return fallback
        val batch = batches.getOrNull(step - 1) ?: return fallback
        return if (batch.active[slot] == 0) fallback else batch.xy[slot * 2]
    }
    fun y(number: String, step: Int, fallback: Float): Float {
        val slot = slots[number] ?: return fallback
        val batch = batches.getOrNull(step - 1) ?: return fallback
        return if (batch.active[slot] == 0) fallback else batch.xy[slot * 2 + 1]
    }
}
