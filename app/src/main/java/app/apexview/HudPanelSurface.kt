package app.apexview

import android.content.Context
import android.graphics.PixelFormat
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Complete panel candidate using public API30 SurfacePackage embedding.
 * It preserves the existing Compose painter and semantic tree rather than
 * flattening them into an opaque bitmap. This is NOT raw GLES or HWC proof.
 * Only use in the clear, non-overlapping proof layout. The producer's
 * lifetime belongs to ViewHost/HWUI; no holder surface accessed on a worker. */
internal class HudPanelSurfaceView(context:Context,
    private val parentComposition:CompositionContext,
    private val content:@Composable ()->Unit,
    private val failed:()->Unit):SurfaceView(context),SurfaceHolder.Callback {
    private var host:SurfaceControlViewHost?=null
    private var embedded:ComposeView?=null
    private var admitted=false
    private var epoch=0L
    private var quarantined=false
    private var w=0;private var h=0
    var draws=0L
        private set
    val active:Boolean get()=!quarantined && host!=null && draws>0
    val area:Long get()=w.toLong()*h
    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        holder.addCallback(this)
    }
    override fun surfaceCreated(holder:SurfaceHolder)=Unit
    override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int) {
        if(!isAttachedToWindow || width<=0 || height<=0)return
        // Full panel may not allocate an atlas-sized padded target. Bound
        // area to 1080p, and count actual dimensions in evidence.
        if(width.toLong()*height>1920L*1080L || quarantined) { failCurrent();return }
        if(host!=null && w==width && h==height)return
        try {
            val current=host
            if(current!=null)current.relayout(width,height)
            else {
                if(!HudRawSurfaceAdmission.acquire()){failCurrent();return}
                admitted=true
                val generation=++epoch
                val lifecycle=checkNotNull(findViewTreeLifecycleOwner())
                val saved=checkNotNull(findViewTreeSavedStateRegistryOwner())
                val actual=SurfaceControlViewHost(context,checkNotNull(display),checkNotNull(hostToken))
                host=actual
                val view=ComposeView(context).apply {
                    setViewTreeLifecycleOwner(lifecycle)
                    setViewTreeSavedStateRegistryOwner(saved)
                    setParentCompositionContext(parentComposition)
                    setContent(content)
                    viewTreeObserver.addOnDrawListener { if(epoch==generation&&host===actual)draws++ }
                }
                embedded=view
                draws=0
                val params=WindowManager.LayoutParams(width,height,
                    WindowManager.LayoutParams.TYPE_APPLICATION,0,PixelFormat.TRANSLUCENT)
                actual.setView(view,params)
                val pkg=checkNotNull(actual.surfacePackage)
                try{setChildSurfacePackage(pkg)}catch(error:RuntimeException){pkg.release();throw error}
                // A host that never produces a draw must fall back, including
                // failed initial layout or a stalled windowless renderer.
                postDelayed({
                    if(epoch==generation&&host===actual&&draws==0L){retire();failCurrent()}
                },10_000L)
            }
            w=width;h=height
        } catch(error:RuntimeException) {
            android.util.Log.w("PitwallOverlayPerf","HUD_PANEL_SURFACE_FALLBACK",error)
            retire();failCurrent()
        }
    }
    override fun surfaceDestroyed(holder:SurfaceHolder)=retire()
    override fun onDetachedFromWindow() {retire();super.onDetachedFromWindow()}
    private fun failCurrent(){
        val generation=epoch
        post{if(generation==epoch&&isAttachedToWindow)failed()}
    }
    private fun retire() {
        ++epoch
        if(quarantined)return
        val old=host
        val view=embedded
        var safe=true
        try{view?.disposeComposition()}catch(error:RuntimeException){
            safe=false;android.util.Log.w("PitwallOverlayPerf","HUD_HWUI_COMPOSITION_RETIRE_FAILED",error)
        }
        try{old?.release()}catch(error:RuntimeException){
            safe=false;android.util.Log.w("PitwallOverlayPerf","HUD_HWUI_HOST_RETIRE_FAILED",error)
        }
        w=0;h=0;draws=0
        if(safe){
            host=null;embedded=null
            if(admitted){admitted=false;HudRawSurfaceAdmission.release()}
        }else{
            quarantined=true
            if(admitted)HudRawSurfaceAdmission.quarantine(this)
            app.apexview.scene.SceneGraphicsOwners.process.retirementFailure()
        }
    }
}

@Composable
internal fun HudPanelSurface(modifier:Modifier=Modifier,enabled:Boolean,
    content:@Composable ()->Unit) {
    var fallback by remember {mutableStateOf(false)}
    if(!enabled || fallback) {
        androidx.compose.foundation.layout.Box(modifier) {content()}
    } else {
        val parent=rememberCompositionContext()
        val latest=rememberUpdatedState(content)
        AndroidView(factory={HudPanelSurfaceView(it,parent,{latest.value()}) {fallback=true}},
            modifier=modifier)
    }
}
