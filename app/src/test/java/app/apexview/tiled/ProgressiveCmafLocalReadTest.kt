package app.apexview.tiled

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.io.IOException

class ProgressiveCmafLocalReadTest {
    private fun view(parent:ByteArray):ProgressiveCmafView{
        val desc=ByteBuffer.allocate(16+116+116).putInt(116).putInt(116).putInt(132).putInt(3)
            .put(ByteArray(116){1}).put(ByteArray(116){2}).array()
        return ProgressiveCmafView(parent.size,desc,{dst,off,start,n->parent.copyInto(dst,off,start,start+n)},{})
    }
    @Test fun earlyReadThenTailDoesNotRepeatFirstSample(){
        val parent=ByteArray(138){it.toByte()}
        val complete=view(parent)
        val first=ByteArray(119){1}.apply{parent.copyInto(this,116,132,135)}
        val read=ProgressiveCmafLocalRead(1,1,0,-1,{true},{fail("Unexpected poison")})
        assertTrue(read.offer(first))
        assertEquals(-1L,read.openLength())
        val actual=ByteArray(238)
        assertEquals(119,read.read(actual,0,actual.size))
        read.finish(complete)
        assertEquals(119,read.read(actual,119,119))
        assertEquals(-1,read.read(actual,0,1))
        assertArrayEquals(parent.copyOfRange(132,135),actual.copyOfRange(116,119))
        assertArrayEquals(parent.copyOfRange(135,138),actual.copyOfRange(235,238))
        read.close()
    }
    @Test fun retryRangeUsesSameByteRepresentation(){
        val parent=ByteArray(138){it.toByte()}
        val read=ProgressiveCmafLocalRead(1,1,119,-1,{true},{fail("Unexpected poison")})
        assertFalse(read.offer(ByteArray(119)))
        read.finish(view(parent))
        assertEquals(119L,read.openLength())
        val result=ByteArray(119)
        assertEquals(119,read.read(result,0,119))
        assertEquals(2,result[0].toInt())
        assertArrayEquals(parent.copyOfRange(135,138),result.copyOfRange(116,119))
        read.close()
    }
    @Test fun disagreementFailsClosedAndPoisonsGeneration(){
        var poisoned=false
        val read=ProgressiveCmafLocalRead(1,1,0,-1,{true},{poisoned=true})
        assertTrue(read.offer(ByteArray(119){9}))
        read.finish(view(ByteArray(138)))
        try{read.openLength();fail("Mismatch accepted")}catch(expected:IOException){}
        assertTrue(poisoned)
        read.close()
    }
    @Test fun cancellationReleasesViewExactlyOnce(){
        var releases=0
        val parent=ByteArray(138)
        val desc=ByteBuffer.allocate(248).putInt(116).putInt(116).putInt(132).putInt(3)
            .put(ByteArray(116){1}).put(ByteArray(116){2}).array()
        val view=ProgressiveCmafView(parent.size,desc,{dst,off,start,n->parent.copyInto(dst,off,start,start+n)},{releases++})
        val read=ProgressiveCmafLocalRead(1,1,0,-1,{true},{fail("Unexpected poison")})
        read.finish(view)
        read.close();read.close();view.close()
        assertEquals(1,releases)
    }
    @Test fun cancelledConsumedPrefixRequiresFreshGeneration(){
        var poisoned=false
        val read=ProgressiveCmafLocalRead(1,1,0,-1,{true},{poisoned=true})
        assertTrue(read.offer(ByteArray(119){1}))
        assertEquals(5,read.read(ByteArray(5),0,5))
        read.close()
        assertTrue(poisoned)
    }
    @Test fun cancellationRejectsPublication(){
        var current=true
        val read=ProgressiveCmafLocalRead(1,1,0,-1,{current},{fail("Unexpected poison")})
        current=false
        assertFalse(read.offer(ByteArray(119)))
        try{read.openLength();fail("Stale generation accepted")}catch(expected:IOException){}
        read.close()
    }
}
