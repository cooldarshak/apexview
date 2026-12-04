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
        var previousMapSelection=true
        try{
            inst.runOnMainSync{
                val a=AppState(activity,scope,"PitwallOfflineProof","0"){}
                state=a
                previousLogging=a.settings.diagnosticLogging
                if(previousLogging)a.settings.updateDiagnosticLogging(false)
                previousMapSelection=a.settings.mapDriverSelection
                // Production driver hit targets must remain on while the
                // selected map host or raw marker route is exercised.
                a.settings.updateMapDriverSelection(true)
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
            fun await(label:String,predicate:(String)->Boolean):String{
                val until=SystemClock.elapsedRealtime()+20_000L
                var status=""
                while(SystemClock.elapsedRealtime()<until){
                    inst.runOnMainSync{status=a.settings.planJRuntimeStatus}
                    if(predicate(status))return status
                    SystemClock.sleep(50)
                }
                throw AssertionError("$label: $status")
            }
            await("retained Compose actual draw"){it.startsWith("ACTIVATED") || it.contains("RETAINED_COMPOSE_SOFTWARE_CANVAS")}
            val registry=PlanJProfileRegistry
            val selections=(registry.mobile+registry.tv)
                .filter{it.kind==PlanJProfileRegistry.Kind.FIXED}.distinctBy{it.canonical}
                .map{PlanJSelection(it.id)}+
                registry.representativeCustom.map{(_,vector)->PlanJSelection("J-MOB-07",vector)}
            val fixture=offlineHudTiming()
            val stableFallbacks=listOf("GL_FLAG_NOT_OBSERVED","RAW_GL_FLAGS_NOT_OBSERVED","COMBINED_RAW_FLAGS_NOT_OBSERVED",
                "RETAINED_COMPOSE_SOFTWARE_CANVAS","NATIVE_RENDER_NODE_UNAVAILABLE","MAP_HOST_REQUIRES_ATOMIC_SURFACE_PACKAGE",
                "LEGACY_SURFACE_REQUIRES_OPAQUE_DOCKED_TOWER","MAP_HOST_INTERACTION_OR_UI",
                "COMBINED_HWUI_LAYOUT_NOT_ADMITTED","COMBINED_RAW_LAYOUT_NOT_ADMITTED","RAW_PANEL_NOT_ADMITTED",
                "CAPTION_Z_ORDER_UNVERIFIED","RAW_TOWER_GROUP_ALPHA_UNVERIFIED","FULL_RAW_MAP_BUDGET","MAP_HOST_GEOMETRY","INVALID_GEOMETRY",
                "FULL_RAW_SURFACE_NOT_ADMITTED","MAP_HOST_TOWER_OVERLAP","MAP_OVERLAP")
            for((index,selection) in selections.withIndex()){
                for((map,tower) in listOf(false to false,true to false,false to true,true to true)){
                    val scopeName=when{map&&tower->"map+tower";map->"map";tower->"tower";else->"OFF"}
                    inst.runOnMainSync{
                        // Reuse the same actual viewer and timing owner. Only
                        // the saved profile and HUD scope change.
                        a.installOfflineHudProof(fixture,8_000L,640f,400f,opacity=1f,towerAlpha=1f,
                            withTower=tower,mode=if(map)MapMode.TRACK else MapMode.OFF)
                        assertTrue("Invalid approved candidate "+selection.id,a.settings.applyPlanJSelection(selection))
                    }
                    val status=await("profile ${selection.id} vector $index scope $scopeName"){
                        val current=PlanJRuntimeSnapshot.line
                        val matches=current.contains("requested=${selection.canonicalized().id} ")&&
                            current.contains(" scope=$scopeName ")&&
                            current.contains("requestedVector=${selection.vector} ")
                        val effective=if(scopeName=="OFF")it.startsWith("NO_ACTIVE_HUD") else
                            it.startsWith("ACTIVATED") ||
                                (it.startsWith("FALLBACK_OR_INCONCLUSIVE") && stableFallbacks.any{reason->it.contains(reason)} &&
                                    !it.contains("VIEWER_TRANSITION")&&!it.contains("SURFACE_RETIRED"))
                        matches&&effective
                    }
                    android.util.Log.i("PitwallPlanJ","PLAN_J_VIEWER_SCOPE index=$index profile=${selection.id} scope=$scopeName "+
                        "outcome=${if(status.startsWith("ACTIVATED")||status.startsWith("NO_ACTIVE_HUD"))"ACTIVE_OR_OFF" else "CAPABILITY_FALLBACK"} qualification=CLEAR_TIMING_NO_VIDEO")
                    if(scopeName=="OFF"){
                        val deadline=SystemClock.elapsedRealtime()+3000L
                        while((HudWorkerAdmission.count()!=0||HudRawSurfaceAdmission.count()!=0)&&SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(25L)
                        assertEquals("OFF retains HUD worker",0,HudWorkerAdmission.count())
                        assertEquals("OFF retains hosted surface",0,HudRawSurfaceAdmission.count())
                    }
                }
            }
            inst.runOnMainSync{assertFalse(a.settings.diagnosticLogging)}
            inst.runOnMainSync{assertTrue(a.settings.applyPlanJSelection(PlanJSelection("J-MOB-02")))}
            await("before reopen"){it.startsWith("ACTIVATED") || it.contains("RETAINED_COMPOSE_SOFTWARE_CANVAS")}
            var previousEpoch=0L;var previousSelection=PlanJSelection();var previousGeneration=""
            inst.runOnMainSync{
                previousEpoch=a.settings.planJRequestEpoch;previousSelection=a.settings.planJSelection
                previousGeneration=PlanJRuntimeSnapshot.line.substringAfter("generation=").substringBefore(" ")
                a.settings.reopenPlanJHud()
                // A callback from the superseded attempt may not qualify the new mount.
                a.settings.recordPlanJRuntime(previousSelection,previousEpoch,"STALE_TEST_CALLBACK",true)
                assertNotEquals("STALE_TEST_CALLBACK",a.settings.planJRuntimeStatus)
            }
            await("new HUD generation after reopen"){
                PlanJRuntimeSnapshot.line.substringAfter("generation=").substringBefore(" ")!=previousGeneration &&
                    (it.startsWith("ACTIVATED") || it.contains("RETAINED_COMPOSE_SOFTWARE_CANVAS"))
            }
            var lastWorking=PlanJSelection()
            inst.runOnMainSync{lastWorking=a.settings.planJLastWorking;assertTrue(a.settings.applyPlanJSelection(PlanJSelection()))}
            await("legacy restored"){it.startsWith("ORIGINAL")}
            inst.runOnMainSync{
                assertFalse(a.settings.diagnosticLogging)
                assertEquals(lastWorking,a.settings.planJLastWorking)
                assertEquals(0,HudWorkerAdmission.count())
                assertEquals(0,HudRawSurfaceAdmission.count())
            }
        }finally{
            inst.runOnMainSync{
                view?.let{activity.root.removeView(it);it.disposeComposition()}
                state?.settings?.updateMapDriverSelection(previousMapSelection)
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
