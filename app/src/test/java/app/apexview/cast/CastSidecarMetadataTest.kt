package app.apexview.cast

import org.junit.Assert.*
import org.junit.Test

class CastSidecarMetadataTest {
    @Test fun indexedSegmentPreservesNearestAndFirstTie() {
        val values=listOf(0L,100L,100L,200L,500L)
        for (target in -100L..700L) {
            val expected=values.indices.minByOrNull { kotlin.math.abs(values[it]-target) }
            assertEquals(expected,nearestCastSegment(values.size,target){values[it]})
        }
        assertNull(nearestCastSegment(0,0L){error("No segment")})
    }
}
