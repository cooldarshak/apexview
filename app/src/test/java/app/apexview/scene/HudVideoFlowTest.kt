package app.apexview.scene
import org.junit.Assert.*
import org.junit.Test
class HudVideoFlowTest {
    @Test fun actualOutcomesAndGapsAreNotScanout(){
        val f=HudVideoFlow(1L,60f)
        f.observe(HudVideoOutcome.FRESH,10L,60f)
        f.observe(HudVideoOutcome.INTENTIONAL_DEFER,20L,60f)
        f.observe(HudVideoOutcome.REPEAT_LAYOUT,30L,60f)
        f.observe(HudVideoOutcome.REPEAT_PENDING,40L,60f)
        f.observe(HudVideoOutcome.DRAW_UNAVAILABLE,50L,60f)
        f.observe(HudVideoOutcome.NO_IMAGE_SWAP,60L,60f)
        f.observe(HudVideoOutcome.FRESH,150_000_010L,120f)
        val s=f.finish(170_000_010L)
        assertEquals(2L,s.fresh);assertEquals(1L,s.deferred)
        assertEquals(1L,s.layoutRepeat);assertEquals(1L,s.pendingRepeat)
        assertEquals(1L,s.unavailable);assertEquals(1L,s.noImage)
        assertEquals(1L,s.longGaps);assertEquals(150_000_000L,s.maxGapNs)
        assertEquals(20_000_000L,s.tailWithoutFreshNs)
        assertEquals(60f,s.refreshMin,0f);assertEquals(120f,s.refreshMax,0f)
    }
    @Test fun unsupportedRefreshNeverBecomesMeasured(){
        val f=HudVideoFlow(1L,-1f)
        f.observe(HudVideoOutcome.FRESH,2L,60f)
        assertEquals(-1f,f.finish(3L).refreshMax,0f)
    }
}
