package app.grandvisor

import app.grandvisor.tiled.NativeHotPath
import java.nio.ByteBuffer

/** Shared immutable Rust-prepared geometry for simultaneous map, edge-map
 * and Cast consumers of the exact same TrackGeometry. Weak keys AND weak
 * packet references prevent this registry retaining retired timing sessions
 * or an unused direct allocation after the last projection is released. */
internal object NativeCircuitPackets {
    private val packets = java.util.WeakHashMap<TrackGeometry, java.lang.ref.WeakReference<ByteBuffer>>()

    @Synchronized
    fun acquire(geometry: TrackGeometry): ByteBuffer? {
        packets[geometry]?.get()?.let { return it }
        if (geometry.outline.size % 2 != 0 || geometry.outline.size / 2 > 16_384 ||
            !NativeHotPath.available()) return null
        return try {
            val storage = ByteBuffer.allocateDirect(8 + 8 * geometry.outline.size)
            if (!NativeHotPath.prepareGeometry(geometry.outline, storage)) null
            else storage.asReadOnlyBuffer().also {
                packets[geometry] = java.lang.ref.WeakReference(it)
            }
        } catch (_: OutOfMemoryError) { null }
    }
}

/** Each projection owns only its mutable scratch, not a second circuit packet.
 * The read-only direct packet is strongly held for every synchronous JNI call.
 */
internal class NativeCircuitProjection(geometry: TrackGeometry) {
    private val packet: ByteBuffer? = NativeCircuitPackets.acquire(geometry)
    private val outlineCount = geometry.outline.size
    private val xy = FloatArray(128)
    val fractions = FloatArray(64)
    val order = IntArray(64)
    private val point = FloatArray(4)
    private var failed = packet == null
    private var reported: Boolean? = null

    private fun result(success: Boolean): Boolean {
        if (!success) failed = true
        if (reported != success) {
            reported = success
            android.util.Log.i("PitwallNativeHotPath", "MAP_GEOMETRY_ENGINE requested=RUST actual=" +
                if (success) "RUST reason=GEOMETRY_PROJECTED" else "JVM reason=NATIVE_GEOMETRY_UNAVAILABLE")
        }
        return success
    }
    /** Structural-revision output, consumed once to construct the retained platform path. */
    fun projectOutline(projection: FloatArray): FloatArray? {
        if (failed) return null
        val out = FloatArray(outlineCount)
        val callStart=PlanA2ActivationEvidence.boundaryStart()
        val accepted=NativeHotPath.projectCircuitOutline(requireNotNull(packet),projection,out)
        PlanA2ActivationEvidence.boundaryFinish(PlanA2ActivationEvidence.BoundaryOp.CIRCUIT_OUTLINE_JNI,
            callStart,accepted,projection.size*4L,out.size*4L)
        if(!result(accepted))return null
        android.util.Log.i("GrandVisorA3HUD", "MAP_CIRCUIT owner=RUST vertices=${out.size/2} kotlin_vertex_projection=0 scope=STRUCTURAL_REVISION")
        return out
    }
    fun project(cars: List<OverlayMotionCar>): Boolean {
        if (failed || cars.size > 64) return result(false)
        for (i in cars.indices) {
            xy[2*i] = cars[i].x
            xy[2*i+1] = cars[i].y
        }
        return result(NativeHotPath.projectGeometry(requireNotNull(packet), xy, cars.size, fractions, order))
    }
    fun progress(x: Float, y: Float): Float? {
        if (failed) { result(false); return null }
        xy[0] = x; xy[1] = y
        return if (result(NativeHotPath.projectGeometry(requireNotNull(packet), xy, 1, fractions, order)))
            fractions[0] else null
    }
    /** Scratch valid only until the next call, consumed synchronously by draw. */
    fun pointAt(fraction: Float): FloatArray? {
        if (failed) { result(false); return null }
        return if (result(NativeHotPath.pointAt(requireNotNull(packet), fraction, point))) point else null
    }
}
