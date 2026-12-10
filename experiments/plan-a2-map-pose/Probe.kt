package app.grandvisor

// Minimal host-only stand-ins for platform logging and the production
// OverlayMotionCar interface. Actual adapter, damping and JNI are compiled
// directly from their production source, not reimplemented here.
internal enum class LapState { UNKNOWN }
internal interface OverlayMotionCar { val number:String; val x:Float; val y:Float; val state:LapState }
internal data class ProbeCar(override val number:String,override val x:Float,override val y:Float):OverlayMotionCar {
    override val state=LapState.UNKNOWN
}
internal object PlanIHudTrace {
    fun enabled()=false
    @Suppress("UNUSED_PARAMETER") fun quality(name:String,value:Double,bad:Boolean=false) {}
}
fun main(){
    val projection=floatArrayOf(0f,1f,2f,10f,20f,-5f,30f)
    val roster=(1..32).map{it.toString()}
    val aliasOwner=app.grandvisor.tiled.NativeHotPath.createRetainedMapPose(projection)
    check(aliasOwner>0L)
    val shared=java.nio.ByteBuffer.allocateDirect(32*12).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    val overlappingOutput=shared.duplicate().apply { position(0); limit(32*8) }.slice()
    check(!app.grandvisor.tiled.NativeHotPath.retainedMapPoseFrame(aliasOwner,100,1,1.5f,1,shared,overlappingOutput))
    check(app.grandvisor.tiled.NativeHotPath.destroyRetainedMapPose(aliasOwner))
    val candidate=NativeMapPoseCandidate(projection,roster)
    var reference=MapDotMotion()
    val rng=java.util.Random(172)
    var commands=0L
    var maxError=0f
    var time=100L
    var epoch=1L
    repeat(1200){frame->
        if(frame%93==0){epoch++;time=100}
        else time+=when(frame%7){0->0;1->16;2->17;3->351;else->8}
        if(frame==600){candidate.qualityTraceControl();reference=MapDotMotion()}
        val cars=roster.shuffled(kotlin.random.Random(frame)).take(frame%33).map { id ->
            ProbeCar(id,rng.nextFloat()*500f-200f,rng.nextFloat()*400f-100f)
        }
        val lag=if(frame%11==0)0f else 1.5f
        reference.beginFrame(time,epoch)
        var count=0
        check(candidate.draw(cars,time,epoch,lag){car,x,y->
            val expected=reference.sample(car.number,10f+(-car.y+5f)*2f,20f+(30f-car.x)*2f,lag)
            val error=maxOf(kotlin.math.abs(expected.x-x),kotlin.math.abs(expected.y-y))
            check(error<=0.001f){"frame=$frame driver=${car.number} error=$error"}
            check(car===cars[count++]);commands++;maxError=maxOf(maxError,error)
        }){"valid frame rejected $frame"}
        check(count==cars.size)
    }
    val a=ProbeCar("1",1f,2f)
    check(!candidate.draw(listOf(a,a),time+16,epoch,1.5f){_,_,_->error("duplicate produced a command")})
    check(!candidate.draw(listOf(a),time+32,epoch,1.5f){_,_,_->error("failed owner reentered")})
    val invalid=NativeMapPoseCandidate(floatArrayOf(Float.NaN,1f,2f,10f,20f,-5f,30f),roster)
    check(!invalid.draw(listOf(a),time,epoch,1.5f){_,_,_->error("invalid projection drew")})
    println("A2_MAP_POSE_HOST_JNI_PASS frames=1200 commands=$commands maxErrorPx=$maxError duplicate=REJECTED invalid=REJECTED scope=ACTUAL_COMMANDS_NOT_ANDROID_DISPLAY")
    candidate.close()
    invalid.close()
}
