package app.grandvisor

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Wait for actual Media3 timeline events, not synchronous player creation or
 * codec/UI readiness. Registration and cleanup are exact to these candidates. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object PreparedTimelineAwaiter {
    suspend fun await(candidates:List<Player>,timeoutMs:Long,owns:()->Boolean,stage:String):Boolean {
        if(!owns())throw CancellationException("$stage superseded")
        val window=Timeline.Window()
        var revision by mutableIntStateOf(0)
        val listener=object:Player.Listener {
            override fun onEvents(player:Player,events:Player.Events) {
                if(events.contains(Player.EVENT_TIMELINE_CHANGED)||events.contains(Player.EVENT_PLAYER_ERROR)||
                    events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION))revision++
            }
        }
        val registered=ArrayList<Player>(candidates.size)
        try {
            candidates.forEach { candidate ->
                registered.add(candidate)
                candidate.addListener(listener)
            }
            val ready=withTimeoutOrNull(timeoutMs) {
                snapshotFlow {
                    @Suppress("UNUSED_VARIABLE") val observed=revision
                    if(!owns())throw CancellationException("$stage superseded")
                    candidates.forEach{it.playerError?.let{error->throw IOException("$stage could not be prepared",error)}}
                    candidates.all { player ->
                        val timeline=player.currentTimeline
                        val index=player.currentMediaItemIndex
                        index in 0 until timeline.windowCount&&!timeline.getWindow(index,window).isPlaceholder
                    }
                }.first{it}
            }==true
            if(!owns())throw CancellationException("$stage superseded")
            return ready
        }finally{
            // Do not strand later listener removals if an earlier platform
            // player was independently released during cancellation.
            registered.forEach { runCatching { it.removeListener(listener) } }
        }
    }
}
