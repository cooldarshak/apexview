package app.apexview
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay

/** Session-scoped shared authoritative playhead. Metadata derives from the
 * same sample, never a second player read. Tower worker owns historical queries. */
internal class HudMediaClock(val motion:State<Long>,val metadata:State<Long>)
internal val LocalHudMediaClock=compositionLocalOf<HudMediaClock?>{null}

@Composable
internal fun rememberHudMediaClock(app:AppState):HudMediaClock? {
    if(!OverlayAtlasExperiment.coordinated)return null
    val timing=app.timing?:return null
    val owner=timingOverlayKey(app.timingOverlayOwner,timing,timing.radioBase,timing.live,timing.startUtcMs)
    val motion=rememberOverlayDrawClock(owner,{app.mapTimeMs()?:0L},"shared-hud-media-clock")
    val metadata=remember(owner){mutableLongStateOf(motion.value)}
    LaunchedEffect(owner,motion) {
        while(true) {
            metadata.longValue=motion.value
            delay(MAP_RENDER_INTERVAL_MS)
        }
    }
    return remember(owner,motion,metadata){HudMediaClock(motion,metadata)}
}
