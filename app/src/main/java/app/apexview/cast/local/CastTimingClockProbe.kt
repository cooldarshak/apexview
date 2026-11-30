package app.apexview.cast.local

import org.json.JSONObject
import kotlin.math.abs

/**
 * Phone-owned, bounded request/reply timing sample. Both elapsed timestamps are
 * on the phone; the TV reports its player position, never a cross-device clock.
 * Existing PLAYBACK_UPDATE remains the playback control authority.
 * Old peers ignore the optional message and fall back to the existing clock.
 */
internal class CastTimingClockProbe(private val nowMs: () -> Long) {
    private data class Request(val load: String, val epoch: Long, val sequence: Long, val sent: Long)
    private data class Sample(val load: String, val epoch: Long, val position: Long,
        val received: Long, val rtt: Long, val running: Boolean, val speed: Float)
    private var pending: Request? = null
    private var sample: Sample? = null
    private var lastSent = Long.MIN_VALUE
    private var sequence = 0L
    private var lastLoad = ""
    private var lastEpoch = -1L

    /** Retire both the current sample and any in-flight reply after a
     * local seek/pause/speed command or a receiver state transition. */
    fun invalidate() {
        pending = null
        sample = null
        lastSent = Long.MIN_VALUE
    }

    fun request(load: String, epoch: Long): JSONObject? {
        if (load.isEmpty() || epoch < 0L) return null
        val now = nowMs()
        if (load != lastLoad || epoch != lastEpoch) {
            invalidate()
            lastLoad = load; lastEpoch = epoch
        }
        val old = pending
        if (old != null && now - old.sent in 0L..1_000L) return null
        if (lastSent != Long.MIN_VALUE && now - lastSent in 0L until 500L) return null
        val request = Request(load, epoch, ++sequence, now)
        pending = request
        lastSent = now
        return JSONObject().put("kind", "clockProbe").put("playbackId", load)
            .put("clockEpoch", epoch).put("probeSequence", request.sequence)
    }

    fun accept(body: JSONObject, load: String, epoch: Long): Boolean {
        val request = pending ?: return false
        if (request.load != load || request.epoch != epoch ||
            body.optString("kind") != "clockReply" || body.optString("playbackId") != load ||
            body.optLong("clockEpoch", -1L) != epoch ||
            body.optLong("probeSequence", -1L) != request.sequence) return false
        pending = null
        val now = nowMs()
        val rtt = now - request.sent
        val position = body.optLong("positionMs", -1L)
        val speed = body.optDouble("speed", Double.NaN).toFloat()
        if (rtt !in 0L..500L || position !in 0L..604_800_000L ||
            !speed.isFinite() || speed !in .25f..4f || body.opt("running") !is Boolean) return false
        sample = Sample(load, epoch, position, now, rtt, body.optBoolean("running"), speed)
        return true
    }

    fun position(load: String, epoch: Long, running: Boolean, speed: Float, duration: Long): Long? {
        val value = sample ?: return null
        val age = nowMs() - value.received
        if (value.load != load || value.epoch != epoch || value.running != running ||
            abs(value.speed - speed) > .001f) {
            sample = null
            return null
        }
        if (age !in 0L..1_000L) { sample = null; return null }
        // Half-RTT estimates transport age; it is bounded and may be asymmetric.
        // This predicts only media clock, never driver coordinates.
        val projected = value.position + if (running) ((age + value.rtt / 2L) * value.speed).toLong() else 0L
        // Some live receiver clocks use an absolute stream position while
        // the reported duration describes a rolling window. Never clamp a
        // valid authoritative sample back into an unrelated duration.
        return projected.coerceIn(0L, duration.takeIf { it >= value.position && it > 0L } ?: Long.MAX_VALUE)
    }

    companion object {
        fun reply(body: JSONObject, load: String, epoch: Long, position: Long,
            running: Boolean, speed: Float): JSONObject? {
            val seq = body.optLong("probeSequence", -1L)
            if (load.isEmpty() || body.optString("kind") != "clockProbe" ||
                body.optString("playbackId") != load || body.optLong("clockEpoch", -1L) != epoch ||
                seq <= 0L || position !in 0L..604_800_000L || !speed.isFinite() || speed !in .25f..4f) return null
            return JSONObject().put("kind", "clockReply").put("playbackId", load)
                .put("clockEpoch", epoch).put("probeSequence", seq).put("positionMs", position)
                .put("running", running).put("speed", speed.toDouble())
        }
    }
}
