package app.apexview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import android.os.SystemClock

internal data class PlanJMount(val selection:PlanJSelection,val transitional:Boolean=false)

/** Retire HUD owners without touching the playback owner, Media3 surfaces or
 * media position. The transitional inline painter owns no native HUD worker.
 * If an old EGL owner cannot retire, never allocate another candidate on top.
 */
@Composable
internal fun rememberPlanJMount(settings:Settings,eligible:Boolean):PlanJMount {
    val request=settings.planJSelection
    var mount by remember(settings){mutableStateOf(PlanJMount(request))}
    LaunchedEffect(settings,request,eligible){
        if(!eligible)return@LaunchedEffect
        if(mount.selection==request && !mount.transitional)return@LaunchedEffect
        mount=PlanJMount(PlanJSelection("J-MOB-07",PlanJProfileRegistry.Vector()),true)
        withFrameNanos{}
        withFrameNanos{}
        val until=SystemClock.elapsedRealtime()+3_000L
        while(HudWorkerAdmission.count()!=0 || HudRawSurfaceAdmission.count()!=0){
            if(SystemClock.elapsedRealtime()>=until){
                settings.recordPlanJSwitchFailure(request,"HUD_OWNER_RETIREMENT_TIMEOUT")
                return@LaunchedEffect
            }
            delay(25L)
        }
        mount=PlanJMount(request)
    }
    return mount
}
