package app.apexview

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.apexview.scene.SceneGraphicsOwners
import app.apexview.scene.SurfaceDecoderSceneInstrumentationTest
import app.apexview.tiled.ArchiveStartupPlaybackAndroidTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Nonshipping 30-minute cross-route owner soak. Run real existing production
 * fixtures in one instrumentation process without a process restart between
 * transitions. The protected device and F1 entitlement path remain separate
 * physical acceptance. This is clear synthetic media, not a device benchmark. */
@RunWith(AndroidJUnit4::class)
class R4RouteOwnershipSoakAndroidTest {
    @Test fun repeatedRendererSeekArchiveAndCastOwnershipRetirementForThirtyMinutes(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val ledger=SceneGraphicsOwners.process
        val initialIds=ledger.snapshot().keys
        val initialFailures=ledger.retirementFailureCount()
        val initialAllocatorOwners=Media3MemoryOwners.snapshot().first
        val begin=SystemClock.elapsedRealtime()
        val duration=30*60*1000L
        var cycles=0
        var peakPss=0
        fun sample(stage:String){
            val fields=ProcessMemoryDiagnostic.sample(context)
            val pss=Regex("pssKiB=([0-9]+)").find(fields)?.groupValues?.get(1)?.toInt() ?: error("Missing PSS")
            peakPss=maxOf(peakPss,pss)
            Log.i("PitwallR4Soak","cycle=$cycles stage=$stage elapsedMs=${SystemClock.elapsedRealtime()-begin} peakPssKiB=$peakPss $fields")
        }
        fun settle(){
            val deadline=SystemClock.elapsedRealtime()+15_000L
            while(SystemClock.elapsedRealtime()<deadline && (ledger.snapshot().keys.any{it !in initialIds} ||
                Media3MemoryOwners.snapshot().first>initialAllocatorOwners)) Thread.sleep(50)
            assertTrue("Retired EGL owners retained",ledger.snapshot().keys.all{it in initialIds})
            assertEquals("Unverified graphics retirement",initialFailures,ledger.retirementFailureCount())
            assertTrue("Retired allocator owner retained",Media3MemoryOwners.snapshot().first<=initialAllocatorOwners)
        }
        sample("baseline")
        do {
            HudPanelParityAndroidTest().actualTowerScrollMapTapHoldDpadAndPanelRecreation()
            settle();sample("layout-panel-retired")
            SurfaceDecoderSceneInstrumentationTest().oneDecoderSurfaceLayerMaintainsCameraIdentityAcrossLayoutReconfiguration()
            settle();sample("video-surface-retired")
            ArchiveStartupPlaybackAndroidTest().visibleFallbackHandoffAndCancellationRestoreRealMedia3Decoder()
            settle();sample("archive-decoder-retired")
            ArchiveStartupPlaybackAndroidTest().appScreenOffAndStopRetireArchiveNativeAndBakedOwnersEvenOnProducerFailure()
            settle();sample("cast-route-retired")
            cycles++
        } while(SystemClock.elapsedRealtime()-begin<duration)
        assertTrue("Need repeated full lifecycle cycles",cycles>=2)
        settle();sample("settled")
        Log.i("PitwallR4Soak","R4_ROUTE_SOAK_COMPLETE cycles=$cycles elapsedMs=${SystemClock.elapsedRealtime()-begin} peakPssKiB=$peakPss")
    }
}
