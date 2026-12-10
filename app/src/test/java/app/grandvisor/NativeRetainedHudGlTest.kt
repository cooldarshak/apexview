package app.grandvisor

import org.junit.Assert.assertEquals
import org.junit.Test

class NativeRetainedHudGlTest {
    @Test fun rgbaUploadsPreservePremultipliedBlendContract(){
        assertEquals(0x80402010.toInt(),NativeRetainedHudGl.premultiplyArgb(0x80804020.toInt()))
        assertEquals(0x00000000,NativeRetainedHudGl.premultiplyArgb(0x00ff8040))
        assertEquals(0xff12abef.toInt(),NativeRetainedHudGl.premultiplyArgb(0xff12abef.toInt()))
    }
}
