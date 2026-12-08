package app.apexview

import app.apexview.scene.VideoScene
import app.apexview.scene.VideoWindow
import org.junit.Assert.*
import org.junit.Test

class ViewerOutputTest {
    private fun scene(generation:Long,width:Float)=VideoScene(1920f,1080f,1920,1080,1,
        listOf(VideoWindow(7,0,0f,0f,width,width*9/16,0f)),atlasGeneration=generation)
    @Test fun onlyCurrentOwnerCanPublishOrInvalidatePresentedGeometry(){
        val output=ViewerOutput()
        val old=Any();val next=Any()
        output.claim(old)
        val first=scene(1,600f)
        output.publish(old,first)
        assertEquals(first,output.submitted)
        output.claim(next)
        assertNull(output.submitted)
        val second=scene(2,1700f)
        output.publish(next,second)
        output.publish(old,first)
        output.invalidate(old)
        output.clear(old)
        assertEquals(second,output.submitted)
        output.invalidate(next)
        assertNull(output.submitted)
    }
}
