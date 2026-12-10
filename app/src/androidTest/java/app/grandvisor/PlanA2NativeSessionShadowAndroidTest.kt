package app.grandvisor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The actual JNI ABI, not a Kotlin simulation. No real playback effects. */
@RunWith(AndroidJUnit4::class)
class PlanA2NativeSessionShadowAndroidTest {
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
        } finally {
            assertEquals(1,NativeSessionShadow.nativeClose(version,owner))
        }
        assertEquals(0,NativeSessionShadow.nativeCommand(version,owner,4,100,0,out))
        assertEquals(0,NativeSessionShadow.nativeClose(version,owner))
    }
}
