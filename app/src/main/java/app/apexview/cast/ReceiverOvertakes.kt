package app.apexview.cast

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import app.apexview.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect

/** The receiver evaluates media-position eligibility using its own player.
 * Repeated network frames cannot restart a visible cell. */
@Composable
internal fun ReceiverOvertakes(state:CastTimingReceiver,position:()->Long,ready:()->Boolean,modifier:Modifier){
    if(!LocalView.current.isHardwareAccelerated)return
    val currentPosition by rememberUpdatedState(position)
    val currentReady by rememberUpdatedState(ready)
    BoxWithConstraints(modifier,contentAlignment=Alignment.TopCenter){
        val payload=state.frame?.overtakes
        val capacity=(maxWidth.value/(145f*(payload?.size?:100)/100f).coerceAtLeast(110f)).toInt().coerceIn(1,3)
        var visible by remember(state,capacity){mutableStateOf(emptyList<OvertakeQueue.Visible>())}
        LaunchedEffect(state,capacity){
            val queue=OvertakeQueue(capacity)
            val seen=LinkedHashSet<OvertakeEvent>()
            var epoch:Long?=null
            var primed=false
            var lastTone:Long?=null
            var last=emptyList<OvertakeQueue.Visible>()
            var tone:ToneGenerator?=null
            try{
                snapshotFlow{state.frame to currentReady()}.collect{(frame,readyNow)->
                    val data=frame?.overtakes
                    if(frame==null||data==null||!readyNow||epoch!=state.clockEpoch){
                        queue.reset();visible=emptyList();last=emptyList();primed=false
                        if(epoch!=state.clockEpoch){seen.clear();epoch=state.clockEpoch}
                        if(frame==null||data==null||!readyNow)return@collect
                    }
                    val now=currentPosition();val elapsed=SystemClock.elapsedRealtime()
                    if(!primed){
                        data.events.filter{it.utc<=now}.forEach{seen.add(it)};primed=true
                    }
                    val fresh=data.events.filter{now-it.utc in 0..2000L&&seen.add(it)}
                    while(seen.size>128)seen.remove(seen.first())
                    queue.offer(fresh)
                    val next=queue.advance(now,elapsed)
                    if(next!=last){
                        val play=data.sound&&next.any{v->last.none{it.id==v.id}}
                        last=next;visible=next
                        if(play&&(lastTone?.let{elapsed-it>=250}!=false))runCatching{
                            lastTone=elapsed
                            val generator=tone?:ToneGenerator(AudioManager.STREAM_MUSIC,20).also{tone=it}
                            generator.startTone(ToneGenerator.TONE_PROP_BEEP,70)
                        }
                    }
                }
            }finally{tone?.release();visible=emptyList()}
        }
        visible.forEach{item->key(item.id){
            LaunchedEffect(item.id,item.since){
                delay((1000L-(SystemClock.elapsedRealtime()-item.since)).coerceAtLeast(0))
                visible=visible.filterNot{it.id==item.id}
            }
        }}
        if(payload!=null&&visible.isNotEmpty()&&currentReady()){
            OvertakeStrip(visible,state.geometry?.timing?.drivers.orEmpty(),
                OvertakeOptions(size=payload.size,opacity=payload.opacity,sound=payload.sound),false)
        }
    }
}
