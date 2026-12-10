package app.grandvisor

import app.grandvisor.tiled.NativeHotPath
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Experimental draw-owned state. No JNI address or native handle survives a
 * call, and no command or buffer is shared with a later render submission. */
internal class NativeMapPoseCandidate(projection:FloatArray, roster:Collection<String>) {
    private val slots=roster.distinct().sorted().mapIndexed{index,number->number to index}.toMap()
    private val packet=ByteBuffer.allocateDirect(PACKET_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    private var failed=false
    private var reported=false
    private var qualityControl=false
    init {
        packet.putInt(0,1)
        if(projection.size==7)projection.forEachIndexed{i,value->packet.putFloat(4+i*4,value)}
        packet.putLong(32,-1L)
        if(slots.size>MAX_DRIVERS||projection.size!=7)unavailable("INITIAL_GEOMETRY_OR_ROSTER")
    }

    /** Native commands remain private until the synchronous draw adapter
     * consumes them in the original driver order. A rejected frame draws
     * nothing here; the original Kotlin implementation owns the fallback. */
    @Synchronized fun draw(cars:List<OverlayMotionCar>,time:Long,epoch:Long,lag:Float,
                           present:(OverlayMotionCar,Float,Float)->Unit):Boolean {
        if(failed)return false
        qualityControl=false
        if(cars.size>MAX_DRIVERS)return unavailable("CAPACITY")
        for(i in cars.indices){
            val car=cars[i]
            val slot=slots[car.number]?:return unavailable("ROSTER")
            val at=INPUT_AT+i*12
            packet.putInt(at,slot)
            packet.putFloat(at+4,car.x);packet.putFloat(at+8,car.y)
        }
        if(!NativeHotPath.mapPoseFrame(packet,time,epoch,lag,cars.size))return unavailable("NATIVE_REJECTED")
        if(!reported){
            reported=true
            android.util.Log.i("PitwallPlanA2","MAP_POSE requested=RUST actual=RUST proof=COMMANDS_ONLY")
        }
        for(i in cars.indices){
            val at=OUTPUT_AT+i*8
            present(cars[i],packet.getFloat(at),packet.getFloat(at+4))
        }
        if(cars.isNotEmpty())PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.MAP_NATIVE_DRAW)
        return true
    }

    @Synchronized fun qualityTraceControl() {
        if(failed||qualityControl)return
        qualityControl=true;reported=false
        PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.MAP_FALLBACK)
        packet.putLong(32,-1L);packet.putLong(40,0L);packet.putLong(48,0L)
        repeat(MAX_DRIVERS){packet.putInt(56+it*40,0)}
        android.util.Log.i("PitwallPlanA2","MAP_POSE requested=RUST actual=KOTLIN reason=DETAILED_QUALITY")
    }

    private fun unavailable(reason:String):Boolean {
        failed=true
        PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.MAP_FALLBACK)
        android.util.Log.i("PitwallPlanA2","MAP_POSE requested=RUST actual=KOTLIN reason=$reason")
        return false
    }
    companion object {
        const val PACKET_BYTES=1976
        const val INPUT_AT=1336
        const val OUTPUT_AT=1720
        const val MAX_DRIVERS=32
    }
}
