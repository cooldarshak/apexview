package app.grandvisor.scene

import org.junit.Assert.*
import org.junit.Test

class SelectionSwapEvidenceTest {
    private val scene = VideoScene(1f,1f,8,4,2,
        listOf(VideoWindow(7,0,0f,0f,1f,1f,0f),VideoWindow(8,1,0f,0f,1f,1f,1f)),atlasGeneration=3)

    @Test fun staleRepeatedAndForeignFramesCannotProveVideo() {
        val probe = SelectionSwapEvidence(1000)
        val ids = setOf(7,8)
        fun submit(epoch:Long, time:Long, pts:Long) {
            probe.observe(scene,epoch,time+100, SceneCodecTimestampCorrelation.FrameIdentity(1,time,pts,time-10))
        }
        submit(4,950,0)
        submit(4,2000,20)
        submit(4,3000,20)
        assertFalse(probe.advanced(ids))
        submit(4,4000,40)
        assertTrue(probe.advanced(ids))
        assertFalse(probe.advanced(ids + 9))
        val row = probe.report(ids,setOf(7)).getJSONArray("windows").getJSONObject(1)
        assertFalse(row.getBoolean("retained"))
        assertEquals(1L,row.getLong("firstSwapUs"))
        assertEquals(3L,row.getLong("secondSwapUs"))
        submit(5,5000,60)
        assertFalse(probe.advanced(ids))
    }
}
