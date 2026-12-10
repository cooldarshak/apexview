package app.grandvisor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlanA2SelectionShadowObserverAndroidTest {
    @Test fun authoritativeCoordinatorObservesRealNativeEventsAndKeepsOldPresentation() {
        val lines=mutableListOf<String>()
        val coordinator=SelectionTransitionCoordinator<Any,Any>()
        val old=Any()
        val first=coordinator.begin(old,Any())
        assertFalse(coordinator.enableNativeShadow{lines.add(it)})
        assertTrue(coordinator.accept(first))
        assertTrue(coordinator.enableNativeShadow{lines.add(it)})
        try {
            val a=coordinator.begin(old,Any())
            val b=coordinator.begin(old,Any())
            coordinator.cancel(a)
            assertFalse(coordinator.accept(a))
            assertTrue(coordinator.accept(b))
            assertSame(old,coordinator.installed)
            coordinator.publishInstalled(Any())
            assertTrue(lines.count{"verdict=MATCH" in it}>=7)
            assertFalse(lines.any{"UNQUALIFIED" in it})
        }finally{coordinator.disableNativeShadow()}
        assertTrue(lines.any{"close=CONFIRMED" in it})
    }
}
