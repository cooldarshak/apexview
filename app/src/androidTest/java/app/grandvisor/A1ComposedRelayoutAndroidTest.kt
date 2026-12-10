package app.grandvisor

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.grandvisor.scene.SingleDecoderSceneTestActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Full-fixture gate: production AppState batch removal and ordinary direct
 * handoff from a moving, distinct five-source clear atlas. Local HLS fixtures
 * have the same exact programme-date-time origin; no network or DRM shortcut.
 * Run on both phone and TV full-fixture harnesses (not the small APK smoke).
 */
@RunWith(AndroidJUnit4::class)
class A1ComposedRelayoutAndroidTest {
    @Test fun fiveToOneKeepsMapAndTowerAndRestoresCorrectDirectPicture() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val target = inst.targetContext
        val prefsName = "a1_composed_relayout"
        target.deleteSharedPreferences(prefsName)
        val fixture = RustFeedBenchmarkFixture.open(inst,5,25,"sd576",directFixture=true)
        val activity = inst.startActivitySync(Intent(target,SingleDecoderSceneTestActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SingleDecoderSceneTestActivity
        val context = object:ContextWrapper(activity) {
            override fun getSharedPreferences(name:String,mode:Int) =
                super.getSharedPreferences(if(name=="f1mv")prefsName else name,mode)
        }
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val output = ViewerOutput()
        val width = 800f
        val height = 600f
        var app:AppState? = null
        lateinit var survivor:Tile
        var oldWidth = 0f
        lateinit var compose:ComposeView
        var incumbent:FeedPlayer? = null
        try {
            inst.runOnMainSync {
                val state=AppState(context,scope,"PitwallOfflineProof","0"){}
                app=state
                state.settings.updateDecoderMode(DecoderMode.SINGLE)
                state.settings.updateDiagnosticLogging(false)
                state.settings.updateSubtitles(false)
                state.showHelp();state.closeHelp()
                incumbent=state.installOfflinePlanJArchiveProof(fixture.archive,
                    offlineHudTiming(sessionName="Race"),width,height,
                    directFixtureSources=fixture.directFixtureSources())
                // The generic offline HUD fixture starts in CUSTOM with snap off.
                // A free/unsaved layout can already give camera 0 the full width
                // with the four onboards below it. Reproduce the real reported
                // reserved timing-column layout through ordinary viewer controls.
                state.chooseLayout(LayoutMode.FEATURED)
                state.setOfflinePlanJArchiveScope(true,true)
                state.chooseSnap(true)
                state.layoutIfRequested(width,height)
                survivor=state.tiles.first()
                survivor.audible=true // the fixture has no audio stream
                oldWidth=survivor.w
                compose=ComposeView(activity).apply {
                    setContent { AppTheme { Box(Modifier.fillMaxSize()) {
                        PlaybackVideoCanvas(state,width,height,viewerOutput=output)
                        ViewerLayers(state,width,height,Modifier,0f,0f,0f,0f,0,0,emptyList(),
                            false,false,null,false,viewerOutput=output)
                    } } }
                }
                activity.root.addView(compose,FrameLayout.LayoutParams(width.toInt(),height.toInt()))
            }
            val state=checkNotNull(app)
            fun await(label:String, condition:()->Boolean) {
                val until=SystemClock.elapsedRealtime()+45_000L
                do {
                    var ready=false
                    inst.runOnMainSync {
                        state.layoutIfRequested(width,height)
                        assertTrue("No parallel decoder during $label",state.observedActiveVideoDecoders<=1)
                        ready=condition()
                    }
                    if(ready)return
                    SystemClock.sleep(50)
                } while(SystemClock.elapsedRealtime()<until)
                fail("Timed out: $label")
            }
            await("moving installed five-source atlas") {
                val owner=checkNotNull(incumbent)
                owner.hasRenderedFirstFrame && owner.player.isPlaying &&
                    owner.player.currentPosition>250 && state.observedActiveVideoDecoders==1
            }
            var expectedWidth=0f
            var expectedLeft=0f
            var expectedTop=0f
            var towerLeft=0f
            inst.runOnMainSync {
                assertEquals(5,state.tiles.size)
                assertTrue(state.towerOpen && state.mapMode == MapMode.TRACK)
                assertTrue("Timing column must reserve real video space",state.towerColumnActive)
                towerLeft=state.towerSpot.x
                assertTrue("Tower must occupy a separate right column",towerLeft>0f && towerLeft<width)
                expectedWidth=minOf(towerLeft,height*16f/9f)
                expectedLeft=(towerLeft-expectedWidth)/2f
                expectedTop=(height-expectedWidth*9f/16f)/2f
                oldWidth=survivor.w
                assertTrue("Five-feed precondition: onboards must reserve space beside broadcast (old=$oldWidth target=$expectedWidth)",
                    oldWidth < expectedWidth-1f)
                state.applyPickedFeedBatch(survivor.contentId,state.tiles.filter { it!==survivor },
                    emptyList(),false)
            }
            await("ordinary composed-to-direct handoff") {
                state.tiles.singleOrNull()===survivor && !survivor.feed.isArchiveVodPlayback &&
                    survivor.feed.hasRenderedFirstFrame && survivor.feed.player.isPlaying &&
                    state.observedActiveVideoDecoders==1
            }
            inst.runOnMainSync {
                assertTrue(state.towerOpen)
                assertEquals(MapMode.TRACK,state.mapMode)
                assertTrue(survivor.hasLayoutSlot)
                assertTrue("Main video must expand without a tower toggle (old=$oldWidth actual=${survivor.w} target=$expectedWidth)",
                    survivor.w>oldWidth)
                assertEquals("Tower reservation must remain fixed",towerLeft,state.towerSpot.x,1f)
                assertEquals("Broadcast must fill the reserved video region",expectedWidth,survivor.w,1f)
                assertEquals(expectedLeft,survivor.x,1f)
                assertEquals(expectedTop,survivor.y,1f)
                assertEquals(survivor.w*9f/16f,survivor.h,.1f)
                assertEquals("camera-0",survivor.feed.sourceStream.profileLabel)
                assertNotSame(incumbent,survivor.feed)
            }
            // The generated HEVC fixture has a white camera marker at (32,32)
            // in camera 0's 1024x576 source. Check visible marker and motion,
            // not just player READY or advancing media position.
            fun sample():Pair<List<Int>,Boolean>? {
                val origin=IntArray(2)
                val bounds=FloatArray(4)
                inst.runOnMainSync {
                    compose.getLocationOnScreen(origin)
                    bounds[0]=origin[0]+survivor.x;bounds[1]=origin[1]+survivor.y
                    bounds[2]=survivor.w;bounds[3]=survivor.h
                }
                val bitmap:Bitmap=inst.uiAutomation.takeScreenshot()?:return null
                return try {
                    fun point(fx:Float,fy:Float)=bitmap.getPixel(
                        (bounds[0]+bounds[2]*fx).toInt().coerceIn(0,bitmap.width-1),
                        (bounds[1]+bounds[3]*fy).toInt().coerceIn(0,bitmap.height-1))
                    val marker=point(32f/1024f,32f/576f)
                    val white=Color.red(marker)>205&&Color.green(marker)>205&&Color.blue(marker)>205
                    val colors=(2..7).flatMap{row->(1..10).map{col->point(col/11f,row/9f)}}
                    colors to white
                } finally { bitmap.recycle() }
            }
            var first:List<Int>?=null
            var moving=false
            val until=SystemClock.elapsedRealtime()+20_000L
            while(SystemClock.elapsedRealtime()<until&&!moving) {
                val result=sample()
                if(result!=null&&result.second) {
                    val prior=first
                    if(prior==null)first=result.first
                    else moving=prior.zip(result.first).map{(a,b)->
                        (kotlin.math.abs(Color.red(a)-Color.red(b))+
                            kotlin.math.abs(Color.green(a)-Color.green(b))+
                            kotlin.math.abs(Color.blue(a)-Color.blue(b)))/3.0
                    }.average()>4.0
                }
                if(!moving)SystemClock.sleep(150)
            }
            assertTrue("Expected marked moving direct picture, not decoder callback alone",moving)
        } finally {
            inst.runOnMainSync {
                activity.root.removeAllViews()
                app?.releaseOfflinePlanJArchiveProof()
                scope.cancel()
                activity.finish()
            }
            check(activity.awaitDestroyed())
            fixture.close()
            target.deleteSharedPreferences(prefsName)
        }
    }
}
