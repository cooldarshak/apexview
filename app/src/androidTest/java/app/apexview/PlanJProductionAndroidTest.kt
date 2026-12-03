package app.apexview

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.apexview.scene.SingleDecoderSceneTestActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlanJProductionAndroidTest {
    @Test fun persistedProfilesRoundTripAndRejectUnsupportedCombinations(){
        for(entry in PlanJProfileRegistry.mobile+PlanJProfileRegistry.tv){
            val selection=PlanJSelection(entry.id)
            assertEquals(selection.canonicalized(),PlanJSelectionCodec.decode(PlanJSelectionCodec.encode(selection)))
        }
        val custom=PlanJSelection("J-MOB-07",PlanJProfileRegistry.Vector(
            map=PlanJProfileRegistry.MapBackend.GLES,atlas=true,instancing=true,coordinated=true))
        assertEquals(custom,PlanJSelectionCodec.decode(PlanJSelectionCodec.encode(custom)))
        val invalid=custom.copy(custom=custom.custom.copy(atlas=false))
        assertTrue(invalid.errors().isNotEmpty())
        assertEquals(PlanJSelection(),PlanJSelectionCodec.decode(PlanJSelectionCodec.encode(invalid)))
        assertEquals(PlanJSelection(),PlanJSelectionCodec.decode("invalid"))
    }

    // Clear timing fixture only. Mount the actual normal viewer, rather than a
    // separate experimental renderer. This is not video/physical performance evidence.
    @Test fun normalViewerSwitchesAndRestoresWithoutDiagnostics(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val activity=inst.startActivitySync(Intent(inst.targetContext,SingleDecoderSceneTestActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SingleDecoderSceneTestActivity
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val prefs=activity.getSharedPreferences("f1mv",Context.MODE_PRIVATE)
        val keys=listOf("planJSelectionV1","planJLastWorkingV1","planJCustomV1")
        val saved=keys.associateWith{prefs.getString(it,null)}
        var state:AppState?=null
        var view:ComposeView?=null
        var previousLogging=false
        try{
            inst.runOnMainSync{
                val a=AppState(activity,scope,"PitwallOfflineProof","0"){}
                state=a
                previousLogging=a.settings.diagnosticLogging
                if(previousLogging)a.settings.updateDiagnosticLogging(false)
                assertTrue(a.settings.applyPlanJSelection(PlanJSelection("J-MOB-02")))
                a.installOfflineHudProof(offlineHudTiming(),8_000L,640f,400f,withTower=false)
                val v=ComposeView(activity).apply{setContent{AppTheme{
                    Box(Modifier.fillMaxSize()){
                        ViewerLayers(a,640f,400f,Modifier,0f,0f,0f,0f,0,0,emptyList(),false,false,null,false)
                    }
                }}}
                view=v
                activity.root.addView(v,FrameLayout.LayoutParams(640,400))
            }
            val a=checkNotNull(state)
            if(a.isTv){
                // TV activation intentionally remains outside the mobile implementation.
                inst.runOnMainSync{assertTrue(a.settings.applyPlanJSelection(PlanJSelection()))}
                return
            }
            fun await(label:String,predicate:(String)->Boolean){
                val until=SystemClock.elapsedRealtime()+20_000L
                var status=""
                while(SystemClock.elapsedRealtime()<until){
                    inst.runOnMainSync{status=a.settings.planJRuntimeStatus}
                    if(predicate(status))return
                    SystemClock.sleep(50)
                }
                fail("$label: $status")
            }
            await("retained Compose actual draw"){it.startsWith("ACTIVATED") || it.contains("RETAINED_COMPOSE_SOFTWARE_CANVAS")}
            inst.runOnMainSync{
                assertFalse(a.settings.diagnosticLogging)
                assertTrue(a.settings.applyPlanJSelection(PlanJSelection("J-MOB-06")))
            }
            await("GLES atlas actual activation or reported fallback"){
                it.startsWith("ACTIVATED")||it.contains("UNAVAILABLE")||it.contains("FALLBACK")||it.contains("ROLLBACK")
            }
            inst.runOnMainSync{assertTrue(a.settings.applyPlanJSelection(PlanJSelection()))}
            await("legacy restored"){it.startsWith("ORIGINAL")}
            inst.runOnMainSync{
                assertFalse(a.settings.diagnosticLogging)
                assertEquals(0,HudWorkerAdmission.count())
                assertEquals(0,HudRawSurfaceAdmission.count())
            }
        }finally{
            inst.runOnMainSync{
                view?.let{activity.root.removeView(it);it.disposeComposition()}
                if(previousLogging)state?.settings?.updateDiagnosticLogging(true)
                state?.close()
                scope.cancel()
                val editor=prefs.edit()
                for((k,v) in saved)if(v==null)editor.remove(k)else editor.putString(k,v)
                editor.commit()
                activity.finish()
            }
        }
    }
}
