package app.grandvisor.tiled

import org.junit.Assert.*
import org.junit.Test

/** Exact packed-history ownership and boundary tests, not a CPU benchmark. */
class NativePlanVTimingAndroidTest {
    @Test fun floorWindowRetainsDuplicateAndMaxTimestampBoundaries() {
        val base=1_800_000_000_000L
        val raw=longArrayOf(base,base+1,base+1,base+4)
        val compact=checkNotNull(NativeHotPath.compactTimesBlock(raw,raw.size))
        val times=arrayOf(null,longArrayOf(base-10,Long.MAX_VALUE))
        val counts=intArrayOf(raw.size,2)
        val handles=longArrayOf(compact.handle(),0)
        val indices=intArrayOf(-1,-1)
        val validity=LongArray(3)
        fun check(now:Long, expect:IntArray, lower:Long, upper:Long, unbounded:Long) {
            assertTrue(NativeHotPath.floorIndicesWithCompactWindow(times,counts,handles,now,indices,validity))
            assertArrayEquals(expect,indices)
            assertArrayEquals(longArrayOf(lower,upper,unbounded),validity)
        }
        check(base-20,intArrayOf(-1,-1),Long.MIN_VALUE,base-10,0)
        check(base+1,intArrayOf(2,0),base+1,base+4,0)
        check(base+5,intArrayOf(3,0),base+4,Long.MAX_VALUE,0)
        check(Long.MAX_VALUE,intArrayOf(3,1),Long.MAX_VALUE,Long.MAX_VALUE,1)
        check(base,intArrayOf(0,0),base,base+1,0)
        java.lang.ref.Reference.reachabilityFence(compact)
    }

    @Test fun scopedPositionBindingMatchesMixedPathAcrossGapsAndSeeks() {
        val count=128
        val times=LongArray(count){ i->i*100L+if(i>=64)8000L else 0L }
        val xs=FloatArray(count){it*2f}
        val ys=FloatArray(count){-it*3f}
        val t=checkNotNull(NativeHotPath.compactTimes(times,count))
        val p=checkNotNull(NativeHotPath.compactCoordinates(xs,ys,count))
        val timeHandles=longArrayOf(t.handle())
        val pointHandles=longArrayOf(p.handle())
        val counts=intArrayOf(count)
        val sampler=checkNotNull(NativeHotPath.bindPositionSampler(timeHandles,pointHandles,counts,arrayOf(t,p)))
        val referenceState=longArrayOf(-1,Long.MIN_VALUE,0)
        val boundState=referenceState.copyOf()
        val reference=FloatArray(2); val actual=FloatArray(2)
        val referenceActive=IntArray(1);val actualActive=IntArray(1)
        try {
            for(now in listOf(-100L,0L,17L,40L,120L,6320L,6400L,14400L,times.last(),times.last()+1,400L,401L)){
                assertTrue(NativeHotPath.samplePositionsPacked(arrayOfNulls<LongArray>(1),arrayOfNulls<FloatArray>(1),arrayOfNulls<FloatArray>(1),
                    counts,timeHandles,pointHandles,now,referenceState,reference,referenceActive))
                assertTrue(sampler.sample(now,boundState,actual,actualActive))
                assertArrayEquals(referenceState,boundState)
                assertArrayEquals(referenceActive,actualActive)
                assertArrayEquals(reference,actual,0f)
            }
        } finally { sampler.close() }
        assertFalse(sampler.sample(0,boundState,actual,actualActive))
        sampler.close()
    }
}
