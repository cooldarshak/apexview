package app.apexview

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.util.concurrent.atomic.AtomicInteger

/** Includes retiring owners: a blocked EGL driver must not allow unbounded
 * replacement queues. Admission never waits on Main. */
internal object HudRawSurfaceAdmission {
    private val owners=AtomicInteger()
    fun acquire():Boolean {
        while(true) {
            val n=owners.get()
            if(n>=4) return false
            if(owners.compareAndSet(n,n+1)) return true
        }
    }
    fun release() { check(owners.decrementAndGet()>=0) }
    fun count()=owners.get()
}

/** Clear overlay-only child layer. The SurfaceView holder is only a parent,
 * never an EGL target. Detach the independently owned child immediately;
 * its Surface and control are released by its retiring worker, not Main.
 * Proof-only: on-top raw markers cannot safely cover arbitrary editor/CC UI. */
internal class OverlayRawMarkerView(context:Context,private val role:String,
    private val failed:()->Unit):SurfaceView(context),SurfaceHolder.Callback {
    private data class Owner(val child:SurfaceControl,val worker:OverlayGlWorker,val width:Int,val height:Int)
    private var owner:Owner?=null
    private var epoch=0L
    var presented=false
        private set
    private val assets=HashSet<OverlaySpriteAsset>(128)
    private val ticker=OverlayFrameTicker(this,{ frame ->
        val active=owner
        if(active!=null && frame.width==active.width && frame.height==active.height) {
            assets.clear()
            try {
                frame.sprites.forEach { if(assets.add(it.asset)) it.asset.bitmap() }
                active.worker.submit(frame)
            } finally { assets.clear() }
        }
    },"$role-raw-sample",failed)
    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable=false
        holder.addCallback(this)
    }
    fun update(source:OverlaySpriteSource)=ticker.update(source)
    override fun onAttachedToWindow() { super.onAttachedToWindow();ticker.attach() }
    override fun onDetachedFromWindow() { ticker.detach();retire();super.onDetachedFromWindow() }
    override fun surfaceCreated(holder:SurfaceHolder)=Unit
    override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int) {
        if(!isAttachedToWindow || width<=0 || height<=0) return
        if(owner?.let { it.width==width && it.height==height }==true) return
        retire()
        // Bound independent queue area. Larger/freeform panels retain original rendering.
        if(width.toLong()*height>1024L*1024L || !HudRawSurfaceAdmission.acquire()) { post { failed() };return }
        val generation=++epoch
        var child:SurfaceControl?=null
        var surface:Surface?=null
        try {
            val parent=checkNotNull(surfaceControl)
            check(parent.isValid)
            val control=SurfaceControl.Builder().setName("PitwallHUD-$role-$generation")
                .setParent(parent).setBufferSize(width,height).setFormat(PixelFormat.RGBA_8888)
                .setOpaque(false).build()
            child=control
            val target=Surface(control)
            surface=target
            check(target.isValid)
            val worker=OverlayGlWorker(context.applicationContext,target,role,
                OverlayAtlasExperiment.requested,OverlayAtlasExperiment.instancing,OverlayAtlasExperiment.damage,
                releaseTarget={ try { target.release() } finally { try { control.release() } finally { HudRawSurfaceAdmission.release() } } },
                firstPresented={
                    if(epoch==generation && owner?.child===control && control.isValid) {
                        try { SurfaceControl.Transaction().use { it.setLayer(control,1).show(control).apply() };presented=true }
                        catch(error:RuntimeException) { failed() }
                    }
                },failed={ if(epoch==generation) failed() })
            owner=Owner(control,worker,width,height)
            ticker.invalidateScene()
        } catch(error:Exception) {
            surface?.release(); child?.release();HudRawSurfaceAdmission.release()
            post { if(epoch==generation) failed() }
        }
    }
    override fun surfaceDestroyed(holder:SurfaceHolder) { retire() }
    private fun retire() {
        ++epoch;presented=false
        val old=owner.also { owner=null } ?: return
        // No worker ever accesses the parent/holder surface. It owns a separate
        // producer; a retiring swap cannot publish back onto the visible tree.
        try { SurfaceControl.Transaction().use { it.hide(old.child).reparent(old.child,null).apply() } }
        catch(error:RuntimeException) { android.util.Log.w("PitwallOverlayPerf","HUD_RAW_DETACH_FAILED",error) }
        finally { old.worker.close() }
    }
    fun atlasProof()=(owner?.worker?.atlasProof()?:OverlayAtlasProof()).copy(
        coordinatedTicks=ticker.coordinatedTicks,sharedTicks=ticker.sharedTicks)
}
