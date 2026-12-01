package app.apexview

import android.view.Choreographer
import android.view.View
import java.util.WeakHashMap

/** Main-thread deadline owner, at most one pending request per panel. */
internal class HudDeadlineQueue<T:Any> {
    private val deadlines=LinkedHashMap<T,Long>(4)
    fun schedule(owner:T,at:Long) { deadlines[owner]=at }
    fun cancel(owner:T) { deadlines.remove(owner) }
    fun next():Long?=deadlines.values.minOrNull()
    fun due(now:Long):List<T> {
        val ready=ArrayList<T>(deadlines.size)
        val iter=deadlines.entries.iterator()
        while(iter.hasNext()) {
            val entry=iter.next()
            if(entry.value<=now) {ready+=entry.key;iter.remove()}
        }
        return ready
    }
}

/** Per-window, main-owned Choreographer arbiter. Does not acquire the decoder,
 * wait on a render worker, sample timing data or retain an Activity globally. */
internal class OverlayHudScheduler private constructor():Choreographer.FrameCallback {
    private val queue=HudDeadlineQueue<OverlayFrameTicker>()
    private var dispatching=false
    private var armed:Long?=null
    fun schedule(ticker:OverlayFrameTicker,delayMs:Long) {
        queue.schedule(ticker,System.nanoTime()+delayMs*1_000_000L)
        if(!dispatching) arm()
    }
    fun cancel(ticker:OverlayFrameTicker) {
        queue.cancel(ticker)
        if(!dispatching) arm()
    }
    private fun arm() {
        val next=queue.next()
        if(next==armed) return
        val choreographer=Choreographer.getInstance()
        choreographer.removeFrameCallback(this)
        armed=next
        if(next!=null) {
            val remaining=(next-System.nanoTime()).coerceAtLeast(0L)
            if(remaining==0L) choreographer.postFrameCallback(this)
            else choreographer.postFrameCallbackDelayed(this,(remaining+999_999L)/1_000_000L)
        }
    }
    override fun doFrame(frameTimeNanos:Long) {
        armed=null; dispatching=true
        try {
            val ready=queue.due(System.nanoTime())
            for(ticker in ready) ticker.onCoordinatedFrame(frameTimeNanos,ready.size>1)
        } finally {dispatching=false;arm()}
    }
    companion object {
        private val owners=WeakHashMap<View,OverlayHudScheduler>()
        fun forView(view:View)=owners.getOrPut(view.rootView) {OverlayHudScheduler()}
    }
}
