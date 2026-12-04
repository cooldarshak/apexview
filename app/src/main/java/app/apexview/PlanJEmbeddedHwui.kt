package app.apexview

import android.content.Context
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.viewinterop.AndroidView

/** A separate ComposeView/HWUI display-list root in the ordinary window.
 * Unlike a topmost SurfaceView it is clipped, stacked, transformed, blended
 * and hit-tested by the existing viewer. No extra video surface or readback.
 * This is an embedded host, NOT independent SurfaceControl composition. */
private class EmbeddedHwuiView(context:Context,private val proof:PlanJHostedDrawProof):FrameLayout(context){
    private var epoch=0L
    private var queued=false
    private var presented=false
    var onPresented:()->Unit={}
    var onInvalidated:()->Unit={}
    var onInteractionFinished:()->Unit={}
    private var child:ComposeView?=null
    fun mount(parent:CompositionContext,content:@Composable ()->Unit){
        check(child==null)
        child=ComposeView(context).apply{
            setParentCompositionContext(parent)
            setContent(content)
        }.also{addView(it,FrameLayout.LayoutParams(-1,-1))}
    }
    private val drawListener=android.view.ViewTreeObserver.OnDrawListener{
        // A retained AndroidView parent can skip re-recording while its child
        // display list updates. Observe the actual root frame, and qualify only
        // after this child's map/tower painter has drawn real content.
        val v=child
        if(!presented&&!queued&&isHardwareAccelerated&&isAttachedToWindow&&
            width>0&&height>0&&v!=null&&v.childCount>0&&v.width>0&&v.height>0){
            val observer=viewTreeObserver
            if(observer.isAlive){
                queued=true
                val current=epoch
                observer.registerFrameCommitCallback{
                    post{
                        if(current==epoch&&isAttachedToWindow&&child===v){
                            queued=false
                            if(proof.ready){presented=true;onPresented()}
                        }
                    }
                }
            }
        }
    }
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        viewTreeObserver.addOnDrawListener(drawListener)
    }
    override fun dispatchTouchEvent(event:android.view.MotionEvent):Boolean{
        val handled=super.dispatchTouchEvent(event)
        if(event.actionMasked==android.view.MotionEvent.ACTION_UP||event.actionMasked==android.view.MotionEvent.ACTION_CANCEL)onInteractionFinished()
        return handled
    }
    override fun onDetachedFromWindow(){
        if(viewTreeObserver.isAlive)viewTreeObserver.removeOnDrawListener(drawListener)
        epoch++;queued=false;presented=false;onInvalidated()
        super.onDetachedFromWindow()
    }
    fun release(){
        epoch++;queued=false;presented=false
        child?.disposeComposition();child=null;removeAllViews()
    }
}

@Composable
internal fun PlanJEmbeddedHwui(role:String,scene:PlanJScene,backend:String,detail:String,
    modifier:Modifier=Modifier.fillMaxSize(),onInteractionFinished:()->Unit={},content:@Composable ()->Unit){
    val parent=rememberCompositionContext()
    val latest=rememberUpdatedState(content)
    val density=rememberUpdatedState(LocalDensity.current)
    val direction=rememberUpdatedState(LocalLayoutDirection.current)
    val proof=rememberUpdatedState(detail)
    val drawProof=remember(scene,role){PlanJHostedDrawProof(setOf(role))}
    val lease=remember(scene,role){longArrayOf(0L)}
    DisposableEffect(scene,role){
        lease[0]=scene.attachPanel(role)
        onDispose{scene.retirePanel(role,lease[0]);lease[0]=0L}
    }
    AndroidView(factory={ctx->EmbeddedHwuiView(ctx,drawProof).apply{
        mount(parent){CompositionLocalProvider(LocalDensity provides density.value,LocalLayoutDirection provides direction.value,LocalPlanJHostedDrawProof provides drawProof){latest.value()}}
    }},modifier=modifier,onRelease={it.release()},update={view->
        view.onPresented={if(scene.ownsPanel(role,lease[0]))scene.activate(role,backend,"embedded_hwui_frame_commit "+proof.value)}
        view.onInvalidated={scene.invalidatePanel(role,lease[0])}
        view.onInteractionFinished=onInteractionFinished
    })
}
