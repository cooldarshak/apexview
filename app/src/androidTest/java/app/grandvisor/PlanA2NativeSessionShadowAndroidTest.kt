package app.grandvisor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The actual JNI ABI, not a Kotlin simulation. No real playback effects. */
@RunWith(AndroidJUnit4::class)
class PlanA2NativeSessionShadowAndroidTest {
    @Test fun schedulerShadowRetiresExactGroupAcrossSeekGeneration() {
        val v=NativeSessionShadow.VERSION
        assertEquals(0L,NativeSessionShadow.nativeSchedulerOpen(v+1,1))
        val owner=NativeSessionShadow.nativeSchedulerOpen(v,1)
        assertTrue(owner>0)
        fun admit(epoch:Long,number:Int,optional:Boolean)=NativeSessionShadow.nativeSchedulerAdmit(v,owner,epoch,number,optional,1,100,8)
        fun event(op:Int,ticket:Long,arg:Long)=NativeSessionShadow.nativeSchedulerEvent(v,owner,op,ticket,arg)
        try {
            val warm=admit(1,1,true);assertTrue(warm>0);assertEquals(1,event(1,warm,2))
            val mandatory=admit(1,2,false);assertTrue(mandatory>0);assertEquals(1,event(1,mandatory,3))
            val queued=admit(1,3,false);assertTrue(queued>0)
            val seek=admit(2,2,false);assertTrue(seek>0)
            assertEquals(1,event(2,queued,0))
            assertEquals(1,event(2,warm,1));assertEquals(1,event(1,seek,4))
            assertEquals(1,event(2,mandatory,1));assertEquals(1,event(2,seek,1))
        }finally{assertEquals(1,event(3,0,0))}
        assertEquals(0,event(1,1,5))
    }
    @Test fun nativeControlPreEffectsMatchKotlinAndRejectUnknownWire() {
        val version=NativeSessionShadow.VERSION
        fun check(op:Int,a:Int,b:Int,flags:Int,d:PlaybackControlEffectPolicy.Decision){
            assertEquals(d.ordinal+1,NativeSessionShadow.nativeControlDecision(version,op,a,b,flags))
        }
        for(a in 0..3)for(b in 0..3)for(failed in listOf(false,true))
            check(1,a,b,if(failed)1 else 0,PlaybackControlEffectPolicy.quality(a,b,failed))
        for(flags in 0..3)check(2,0,0,flags,PlaybackControlEffectPolicy.audio(flags and 1!=0,flags and 2!=0))
        for(flags in 0..7)check(5,0,0,flags,PlaybackControlEffectPolicy.castPrepare(flags and 1!=0,flags and 2!=0,flags and 4!=0))
        for(a in listOf(1f,1.5f))for(b in listOf(1f,1.5f,0f,Float.NaN))
            for(flags in 0..3)check(3,a.toRawBits(),b.toRawBits(),flags,
                PlaybackControlEffectPolicy.speed(a,b,flags and 1!=0,flags and 2!=0))
        for(flags in 0..15)check(4,0,0,flags,PlaybackControlEffectPolicy.decoder(
            flags and 1!=0,flags and 2!=0,flags and 4!=0,flags and 8!=0))
        assertEquals(0,NativeSessionShadow.nativeControlDecision(version+1,1,0,0,0))
        assertEquals(0,NativeSessionShadow.nativeControlDecision(version,4,0,0,16))
    }

    @Test fun batchedNativeMapPoseMatchesActualKotlinDrawOwner() {
        val native=NativeMapPoseCandidate(floatArrayOf(0f,1f,2f,10f,20f,-5f,30f),listOf("1","2"))
        val reference=MapDotMotion()
        val a=OverlayDrawCar("1");val b=OverlayDrawCar("2")
        fun frame(at:Long,epoch:Long,vararg cars:OverlayDrawCar){
            reference.beginFrame(at,epoch)
            var count=0
            assertTrue(native.draw(cars.toList(),at,epoch,1.5f){car,x,y->
                val expected=reference.sample(car.number,10f+(-car.y+5f)*2f,20f+(30f-car.x)*2f,1.5f)
                assertEquals(expected.x,x,0.0001f)
                assertEquals(expected.y,y,0.0001f)
                assertEquals(cars[count].number,car.number)
                count++
            })
            assertEquals(cars.size,count)
        }
        a.x=10f;a.y=4f;b.x=11f;b.y=5f
        frame(100,1,a,b)
        a.x=20f;b.y=7f
        frame(116,1,b,a)
        frame(116,1,a,b)
        a.x=21f
        frame(116,1,a)
        frame(132,1)
        frame(148,1,a,b)
        a.x=25f
        frame(100,2,a,b)
        frame(451,2,a,b)
        assertFalse(native.draw(listOf(a,a),460,2,1.5f){_,_,_->fail("Rejected duplicate drew a command")})
    }

    @Test fun shadowChannelChecksVersionAndOwnerGeneration() {
        val version=NativeSessionShadow.VERSION
        assertEquals(0L,NativeSessionShadow.nativeOpen(version+1))
        val owner=NativeSessionShadow.nativeOpen(version)
        assertTrue(owner>0L)
        val out=LongArray(NativeSessionShadow.SNAPSHOT_WORDS)
        try {
            fun command(op:Int,arg:Long,request:Long,expected:LongArray) {
                assertEquals(1,NativeSessionShadow.nativeCommand(version,owner,op,arg,request,out))
                assertArrayEquals(expected,out)
            }
            command(1,100,501,longArrayOf(1,1,100,1,501))
            command(1,100,502,longArrayOf(1,2,100,2,502))
            command(2,1,0,longArrayOf(5,2,100,2,502))
            command(2,2,0,longArrayOf(2,2,100,0,0))
            assertEquals(0,NativeSessionShadow.nativeCommand(version,owner,4,200,0,LongArray(4)))
            command(4,200,0,longArrayOf(4,2,200,0,0))
            val seek=ControlSeekBatch()
            val seekOut=LongArray(3)
            var compared=0
            seek.setObserver{op,arg,returned,pending,effect->
                assertEquals(1,NativeSessionShadow.nativeSeekCommand(version,owner,op,arg,seekOut))
                assertArrayEquals(longArrayOf(effect.toLong(),returned,pending),seekOut)
                compared++
            }
            assertTrue(seek.offer(-50))
            assertFalse(seek.offer(3_000))
            assertEquals(3_000L,seek.take())
            seek.offer(10_000)
            seek.clear()
            assertNull(seek.take())
            assertEquals(6,compared)
            assertEquals(0,NativeSessionShadow.nativeSeekCommand(version,owner,1,123,LongArray(2)))

        } finally {
            assertEquals(1,NativeSessionShadow.nativeClose(version,owner))
        }
        assertEquals(0,NativeSessionShadow.nativeCommand(version,owner,4,100,0,out))
        assertEquals(0,NativeSessionShadow.nativeClose(version,owner))
        assertEquals(1,NativeSessionShadow.nativeRetireAfterDrain(version,owner))
        assertEquals(0,NativeSessionShadow.nativeRetireAfterDrain(version,Long.MAX_VALUE))
    }
}
