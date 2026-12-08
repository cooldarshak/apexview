package app.apexview

import app.apexview.scene.InstalledAtlasDescriptor
import app.apexview.scene.SceneCodecTimestampCorrelation.FrameIdentity
import app.apexview.scene.VideoWindow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionPresentationTraceTest {
    @Test fun requiresTwoAdvancingFramesOfTheRequestedSourcesInTheSameCodecEpoch() {
        val atlas = InstalledAtlasDescriptor(Any(), listOf("main","onboard"), 128,64,128,64,
            2,64,64,64,64, emptyList(), 50.0, "new")
        val windows = (0..1).map { VideoWindow(it,it,it*64f,0f,64f,64f,0f) }
        val scene = atlas.scene(128f,64f,windows)
        val incomplete = scene.copy(windows = windows.map { it.copy(source = 0) })
        val trace = SelectionPresentationTrace(1,42,100,setOf("main","onboard"),null)
        fun frame(epoch: Long, pts: Long, clock: Long, complete: Boolean = true, format: String = "new") {
            trace.presented(atlas, if (complete) scene else incomplete, FrameIdentity(epoch,clock,pts,clock,format),clock)
        }
        trace.bindWindowIdentities(mapOf(0 to "main", 1 to "onboard"))
        val swapped = scene.copy(windows = windows.map { it.copy(source = 1 - it.source) })
        for (pts in 90L..91L)
            trace.presented(atlas, swapped, FrameIdentity(1,pts,pts,pts,"new"),pts+10)
        assertFalse(trace.observedMovement())
        frame(1,1,99)
        frame(1,2,100,format="retired")
        frame(1,3,101,complete=false)
        frame(1,4,102)
        frame(1,4,103)
        frame(2,5,104)
        assertFalse(trace.observedMovement())
        frame(2,6,105)
        assertTrue(trace.observedMovement())
    }
}
