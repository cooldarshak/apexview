package app.apexview

import org.junit.Assert.*
import org.junit.Test

class F1StyleLayoutTest {
    @Test fun presetGeometryUsesOnlyRequestedFeedsAndVisiblePanels() {
        for (mode in LayoutMode.entries.filter { it.isF1Style })
            for ((w, h) in listOf(1920f to 1080f, 2316f to 1080f, 1080f to 2400f, 1280f to 720f))
                for (n in 1..8) for (tower in listOf(false, true)) for (map in listOf(false, true)) {
                    val plan = Layouts.withF1Panels(mode, n, w, h, tower, map, w * 0.25f, 100f)
                    assertEquals(n, plan.slots.size)
                    if (!tower) assertEquals(0f, plan.tower.w, 0f)
                    if (!map) assertEquals(0f, plan.map.w, 0f)
                    if (!tower) assertEquals(w * h, plan.feeds.w * plan.feeds.h, 1f)
                    assertTrue(plan.slots.all { s -> s.w > 0f && s.x >= -0.1f && s.y >= -0.1f &&
                        s.x + s.w <= plan.feeds.w + 0.1f && s.y + s.h <= plan.feeds.h + 0.1f })
                    plan.slots.forEachIndexed { i, s ->
                        assertFalse(plan.tower.overlaps(s))
                        if (map && mode.usesMapSlot) assertFalse(plan.map.overlaps(s))
                        assertTrue(plan.slots.drop(i+1).none { Area(s.x,s.y,s.w,s.h).overlaps(it) })
                    }
                }
    }
    @Test fun disablingEitherTvPanelReclaimsItsSpace() {
        for ((w,h) in listOf(1080f to 2400f, 1920f to 1080f)) {
            val both = Layouts.withCombinedOverlays(LayoutMode.TV, 4, w,h,OverlayLayoutMode.DOCKED)
            val none = Layouts.withCombinedOverlays(LayoutMode.TV, 4, w,h,OverlayLayoutMode.DOCKED,
                towerVisible=false, mapVisible=false)
            assertEquals(w*h,none.feeds.w*none.feeds.h,1f)
            val onlyMap = Layouts.withCombinedOverlays(LayoutMode.TV, 4, w,h,OverlayLayoutMode.DOCKED,
                towerVisible=false)
            val onlyTower = Layouts.withCombinedOverlays(LayoutMode.TV, 4, w,h,OverlayLayoutMode.DOCKED,
                mapVisible=false)
            assertTrue(onlyMap.feeds.w*onlyMap.feeds.h >= both.feeds.w*both.feeds.h)
            assertTrue(onlyTower.feeds.w*onlyTower.feeds.h >= both.feeds.w*both.feeds.h)
            assertEquals(0f,onlyMap.tower.w,0f)
            assertEquals(0f,onlyTower.map.w,0f)
        }
    }
    @Test fun radioDockReservesOnlyOneResponsiveBand() {
        for ((w,h) in listOf(1080f to 2400f, 1920f to 1080f)) {
            val (content,radio) = Layouts.radioDock(w,h,0.25f)
            assertFalse(content.overlaps(radio))
            assertEquals(w*h,content.w*content.h+radio.w*radio.h,1f)
            assertTrue(if(w>h) radio.x==content.w else radio.y==content.h)
        }
    }
}
