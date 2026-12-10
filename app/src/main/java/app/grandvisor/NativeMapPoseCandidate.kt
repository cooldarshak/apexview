package app.grandvisor

import app.grandvisor.tiled.NativeHotPath
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A3 retained pose state candidate. Rust keeps the immutable projection and
 * temporal smoothing history in a generation-scoped owner. Kotlin supplies
 * the current roster's positions and draws returned commands in the existing
 * renderer; this is deliberately not reported as a Rust GLES renderer.
 */
internal class NativeMapPoseCandidate(projection: FloatArray, roster: Collection<String>) : AutoCloseable {
    private val slots = roster.distinct().sorted().mapIndexed { index, number -> number to index }.toMap()
    private val input = ByteBuffer.allocateDirect(INPUT_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    private val output = ByteBuffer.allocateDirect(OUTPUT_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    private val owner = if (projection.size == 7 && slots.size <= MAX_DRIVERS)
        NativeHotPath.createRetainedMapPose(projection.copyOf()) else 0L
    private var closed = false
    private var nativeFailed = false
    private var failureReported = false
    private var qualityControl = false
    private var successfulFrames = 0L
    private var submittedCommands = 0L

    init {
        if (owner == 0L) reportFallback(if (projection.size != 7 || slots.size > MAX_DRIVERS) "INITIAL_GEOMETRY_OR_ROSTER" else "NATIVE_OWNER_UNAVAILABLE")
        else android.util.Log.i(TAG, "MAP_POSE owner=RUST_RETAINED_STATE renderer=EXISTING_ANDROID proof=OWNER_CREATED")
    }

    /** Current coordinates cross JNI; persistent projection/history do not. */
    @Synchronized fun draw(cars: List<OverlayMotionCar>, time: Long, epoch: Long, lag: Float,
                           present: (OverlayMotionCar, Float, Float) -> Unit): Boolean {
        if (closed || owner == 0L || nativeFailed) return false
        // The diagnostic caller invokes qualityTraceControl() instead of
        // draw() for the sampled frame. Clear that one-frame marker here.
        qualityControl = false
        if (cars.size > MAX_DRIVERS) return unavailable("CAPACITY")
        input.clear()
        for (i in cars.indices) {
            val car = cars[i]
            val slot = slots[car.number] ?: return unavailable("ROSTER")
            val at = i * INPUT_STRIDE
            input.putInt(at, slot)
            input.putFloat(at + 4, car.x)
            input.putFloat(at + 8, car.y)
        }
        if (!NativeHotPath.retainedMapPoseFrame(owner, time, epoch, lag, cars.size, input, output))
            return unavailable("NATIVE_REJECTED")
        for (i in cars.indices) {
            val at = i * OUTPUT_STRIDE
            present(cars[i], output.getFloat(at), output.getFloat(at + 4))
        }
        successfulFrames++
        submittedCommands += cars.size
        if (cars.isNotEmpty()) PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.MAP_NATIVE_DRAW)
        if (successfulFrames == 1L || successfulFrames % 600L == 0L) {
            android.util.Log.i(TAG, "MAP_POSE owner=RUST_RETAINED_STATE active_frames=$successfulFrames commands=$submittedCommands renderer=EXISTING_ANDROID")
        }
        return true
    }

    @Synchronized fun qualityTraceControl() {
        if (closed || qualityControl) return
        qualityControl = true
        if (owner > 0L && !NativeHotPath.resetRetainedMapPose(owner)) {
            unavailable("TRACE_HANDOFF_RESET_FAILED")
            return
        }
        PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.MAP_FALLBACK)
        android.util.Log.i(TAG, "MAP_POSE owner=KOTLIN reason=DETAILED_QUALITY")
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        if (owner > 0L && !NativeHotPath.destroyRetainedMapPose(owner)) {
            android.util.Log.w(TAG, "MAP_POSE owner=RUST_RETAINED_STATE retirement=UNVERIFIED")
        } else if (owner > 0L) {
            android.util.Log.i(TAG, "MAP_POSE owner=RUST_RETAINED_STATE retirement=RELEASED active_frames=$successfulFrames")
        }
    }

    private fun unavailable(reason: String): Boolean {
        nativeFailed = true
        if (!failureReported) {
            failureReported = true
            PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.MAP_FALLBACK)
            android.util.Log.w(TAG, "MAP_POSE owner=KOTLIN fallback_reason=$reason rust_frames=$successfulFrames")
        }
        return false
    }

    private fun reportFallback(reason: String) {
        if (!failureReported) {
            failureReported = true
            PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.MAP_FALLBACK)
            android.util.Log.i(TAG, "MAP_POSE owner=KOTLIN fallback_reason=$reason")
        }
    }

    companion object {
        private const val TAG = "GrandVisorA3HUD"
        private const val MAX_DRIVERS = 32
        private const val INPUT_STRIDE = 12
        private const val OUTPUT_STRIDE = 8
        private const val INPUT_BYTES = MAX_DRIVERS * INPUT_STRIDE
        private const val OUTPUT_BYTES = MAX_DRIVERS * OUTPUT_STRIDE
    }
}
