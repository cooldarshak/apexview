package app.apexview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay

/** One player sample per scheduled HUD tick. Epoch discontinuities publish
 * motion and metadata together even at an identical UTC; no second player
 * read or independently drifting metadata timer. */
internal class HudMediaClock(val motion:MutableLongState,val metadata:MutableLongState,val epoch:MutableLongState)
internal val LocalHudMediaClock=compositionLocalOf<HudMediaClock?>{null}

@Composable
internal fun rememberHudMediaClock(app:AppState, coordinated:Boolean=OverlayAtlasExperiment.coordinated):HudMediaClock? {
    if(!coordinated)return null
    val timing=app.timing?:return null
    val owner=timingOverlayKey(app.timingOverlayOwner,timing,timing.radioBase,timing.live,timing.startUtcMs)
    val clock=remember(owner){
        val now=app.mapTimeMs()?:0L
        HudMediaClock(mutableLongStateOf(now),mutableLongStateOf(now),mutableLongStateOf(app.hudClockEpoch))
    }
    val probe=remember(owner){OverlayPerformanceProbe("shared-hud-media-clock")}
    LaunchedEffect(owner,app.playbackSpeed,app.mapOffsetMs) {
        var previous=Long.MIN_VALUE
        var metaFrame=Long.MIN_VALUE
        var stationary=0
        while(true){
            val rearm=withFrameNanos{frame->
                val currentEpoch=app.hudClockEpoch
                val changedEpoch=currentEpoch!=clock.epoch.longValue
                if(changedEpoch||isOverlayDrawFrameDue(frame,previous)){
                    val started=System.nanoTime()
                    val now=app.mapTimeMs()?:0L
                    val old=clock.motion.longValue
                    val changed=now!=old||changedEpoch
                    val discontinuity=changedEpoch||now<old||kotlin.math.abs(now-old)>1_000L
                    val metadataDue = discontinuity || metaFrame == Long.MIN_VALUE ||
                        frame - metaFrame >= MAP_RENDER_INTERVAL_MS * 1_000_000L ||
                        (!changed && stationary == 0)
                    // A stationary clock still samples for seek/resume, but
                    // does not allocate a mutable Compose snapshot if all its
                    // published fields are already current.
                    if (changed || metadataDue && clock.metadata.longValue != now) {
                        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                            clock.motion.longValue = now
                            clock.epoch.longValue = currentEpoch
                            if (metadataDue) clock.metadata.longValue = now
                        }
                    }
                    if (metadataDue) metaFrame = frame
                    stationary=if(changed)0 else (stationary+1).coerceAtMost(4)
                    previous=frame
                    probe.record(System.nanoTime()-started,1,if(changed)1 else 0)
                    if(stationary>=4)48L else overlayDrawRearmDelayMs(frame,System.nanoTime())
                }else 0L
            }
            if(rearm>0L)delay(rearm)
        }
    }
    return clock
}
