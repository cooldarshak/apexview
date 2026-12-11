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
    @Test fun nativeCandidateAppliesSelectionAndLatestSeekBeforeKotlinEffects() {
        val lines=java.util.Collections.synchronizedList(mutableListOf<String>())
        val coordinator=SelectionTransitionCoordinator<Any,Any>()
        val installed=Any()
        coordinator.publishInstalled(installed)
        assertTrue(coordinator.enableNativeCandidate{lines.add(it)})
        try {
            val first=coordinator.begin(installed,Any())
            val second=coordinator.begin(installed,Any())
            coordinator.cancel(first)
            assertFalse(coordinator.accept(first))
            assertTrue(coordinator.accept(second))
            assertSame(installed,coordinator.installed)
            assertNull(coordinator.pending)
            val replacement=Any()
            coordinator.publishInstalled(replacement)
            assertSame(replacement,coordinator.installed)
            val seek=ControlSeekBatch()
            seek.setAuthority(coordinator::reduceSeek,coordinator::disableNativeShadow)
            assertTrue(seek.offer(-25))
            assertFalse(seek.offer(8000))
            assertEquals(8000L,seek.take())
            assertTrue(seek.offer(100))
            seek.clear()
            assertNull(seek.take())
            assertTrue(lines.count{"A3_SESSION" in it&&"verdict=AUTHORITATIVE" in it}>=6)
            assertEquals(6,lines.count{"A3_SEEK" in it&&"authority=CANDIDATE" in it&&"verdict=RESULT" in it})
            assertEquals(0L,seek.referenceDecisions)
            assertFalse(lines.any{"UNQUALIFIED" in it||"UNAVAILABLE" in it})
        } finally { coordinator.disableNativeShadow() }
        val start=android.os.SystemClock.elapsedRealtime()
        fun retired()=synchronized(lines){lines.any{"close=CONFIRMED" in it}}
        while(!retired() && android.os.SystemClock.elapsedRealtime()-start<2000){android.os.SystemClock.sleep(10)}
        assertTrue(retired())
    }
}
