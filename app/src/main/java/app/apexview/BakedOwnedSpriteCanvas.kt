package app.apexview

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import app.apexview.scene.LocalBakedViewerRevisions

/** No extra bitmap, EGL target or nested retained node. The actual clear
 * presentation records exactly the ordered sprite commands into its canvas. */
private class OwnedSpriteRevision {
    var source:OverlaySpriteSource?=null
    var geometry:List<Float>?=null
    private var drawnSource:OverlaySpriteSource?=null
    private var drawnGeometry:List<Float>?=null
    private var clock=Long.MIN_VALUE
    private var content=Long.MIN_VALUE
    private var serial=0L
    private var valid=false
    fun invalidate(){valid=false}
    fun drawn(s:OverlaySpriteSource,t:Long,c:Long){
        drawnSource=s;drawnGeometry=geometry;clock=t;content=c;serial++;valid=true
    }
    fun revision():Long?{
        val s=source?:return null
        if(!valid||drawnSource!==s||geometry==null||drawnGeometry!=geometry)return null
        if(s.clock()!=clock||s.contentRevision()!=content)return null
        return serial
    }
}
@Composable
internal fun BakedOwnedSpriteCanvas(role:String,modifier:Modifier,source:OverlaySpriteSource,failed:()->Unit){
    val tree=checkNotNull(LocalBakedViewerRevisions.current)
    val owned=remember(tree,role){OwnedSpriteRevision()}
    val current=rememberUpdatedState(source)
    val failure=rememberUpdatedState(failed)
    val view=LocalView.current
    SideEffect{owned.source=source}
    DisposableEffect(tree,owned){
        val admitted=tree.add(owned,role,owned::revision)
        onDispose{owned.invalidate();tree.remove(owned,admitted)}
    }
    Canvas(modifier.onGloballyPositioned{coordinates->
        val w=coordinates.size.width.toFloat();val h=coordinates.size.height.toFloat()
        val a=coordinates.localToRoot(Offset.Zero)
        val b=coordinates.localToRoot(Offset(w,0f))
        val c=coordinates.localToRoot(Offset(0f,h))
        owned.geometry=listOf(a.x,a.y,b.x,b.y,c.x,c.y,w,h).takeIf{it.all(Float::isFinite)&&w>0f&&h>0f}
    }){
        owned.invalidate()
        try{
            val s=current.value
            val t=s.clock();val c=s.contentRevision()
            val frame=s.build(t,size.width.toInt(),size.height.toInt())
            require(frame.sprites.size<=1024)
            val assets=frame.sprites.map{it.asset}.distinct()
            require(assets.size<=128&&assets.sumOf{it.bytes}<=OVERLAY_SPRITE_BYTE_BUDGET)
            val canvas=drawContext.canvas.nativeCanvas
            frame.sprites.forEach{it.draw(canvas)}
            if(frame.sprites.isNotEmpty()&&s.clock()==t&&s.contentRevision()==c)owned.drawn(s,t,c)
        }catch(error:RuntimeException){
            android.util.Log.w("PitwallCast","BAKED_OWNED_SPRITE_FALLBACK",error)
            view.post{failure.value()}
        }
    }
}
