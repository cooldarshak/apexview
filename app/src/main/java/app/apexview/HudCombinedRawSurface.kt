package app.apexview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlin.math.cos
import kotlin.math.sin

/** Main-thread owner of exactly two bounded panel sources. The registered
 * renderer receives one immutable frame, with both panel clocks captured
 * once. No new video producer, no drawing into the video decoder surface. */
internal class HudCombinedRawCoordinator {
    private class Entry(val token:Any,var source:OverlaySpriteSource,
        var position:Offset?=null,var width:Int=0,var height:Int=0,var time:Long=0L)
    private val entries=LinkedHashMap<String,Entry>(2)
    private var origin:Offset?=null
    private var revision=0L
    private val roles=listOf("track-full-raw","tower-full-raw")
    fun origin(c:LayoutCoordinates) {
        val p=c.positionInRoot()
        if(origin!=p){origin=p;revision++}
    }
    fun update(role:String,token:Any,source:OverlaySpriteSource) {
        check(role in roles)
        val previous=entries[role]
        if(previous==null||previous.token!==token){
            entries[role]=Entry(token,source);revision++
        }else if(previous.source!==source){previous.source=source;revision++}
    }
    fun position(role:String,token:Any,c:LayoutCoordinates) {
        val entry=entries[role]?.takeIf{it.token===token}?:return
        val p=c.positionInRoot()
        if(entry.position!=p || entry.width!=c.size.width || entry.height!=c.size.height){
            entry.position=p;entry.width=c.size.width;entry.height=c.size.height;revision++
        }
    }
    fun remove(role:String,token:Any){
        if(entries[role]?.token===token){entries.remove(role);revision++}
    }
    val source=OverlaySpriteSource({
        for(entry in entries.values){
            val next=entry.source.clock()
            if(next!=entry.time){entry.time=next;revision++}
        }
        revision
    }){_,width,height ->
        val o=origin
        val panels=roles.mapNotNull{entries[it]}
        val out=ArrayList<OverlaySpritePlacement>()
        if(o!=null && panels.size==2 && panels.all{it.position!=null&&it.width>0&&it.height>0}){
            val rectangles=panels.map{
                val p=checkNotNull(it.position)-o
                OverlaySpriteClip(p.x,p.y,p.x+it.width,p.y+it.height)
            }
            val a=rectangles[0];val b=rectangles[1]
            check(a.right<=b.left||b.right<=a.left||a.bottom<=b.top||b.bottom<=a.top){"overlapping raw HUD panels"}
            for((index,entry) in panels.withIndex()){
                val rect=rectangles[index]
                check(rect.left>=0&&rect.top>=0&&rect.right<=width&&rect.bottom<=height)
                val frame=entry.source.build(entry.time,entry.width,entry.height)
                check(frame.width==entry.width&&frame.height==entry.height)
                if(frame.sprites.isEmpty()){out.clear();break}
                for(sprite in frame.sprites){
                    val moved=sprite.copy(x=sprite.x+rect.left,y=sprite.y+rect.top)
                    if(sprite.rotationDegrees!=0f){
                        // Rotated map callouts must already fit their panel. No
                        // approximate clipping or bleed into an adjacent panel.
                        val rad=Math.toRadians(sprite.rotationDegrees.toDouble())
                        val ux=sprite.asset.width*sprite.scaleX*cos(rad).toFloat()
                        val uy=sprite.asset.width*sprite.scaleX*sin(rad).toFloat()
                        val vx=-sprite.asset.height*sprite.scaleY*sin(rad).toFloat()
                        val vy=sprite.asset.height*sprite.scaleY*cos(rad).toFloat()
                        val xs=floatArrayOf(moved.x,moved.x+ux,moved.x+vx,moved.x+ux+vx)
                        val ys=floatArrayOf(moved.y,moved.y+uy,moved.y+vy,moved.y+uy+vy)
                        check(xs.min()>=rect.left&&xs.max()<=rect.right&&ys.min()>=rect.top&&ys.max()<=rect.bottom)
                        out+=moved
                    }else{
                        val old=sprite.clip
                        val l=maxOf(rect.left,old?.let{it.left+rect.left}?:rect.left)
                        val t=maxOf(rect.top,old?.let{it.top+rect.top}?:rect.top)
                        val r=minOf(rect.right,old?.let{it.right+rect.left}?:rect.right)
                        val btm=minOf(rect.bottom,old?.let{it.bottom+rect.top}?:rect.bottom)
                        if(r>l&&btm>t)out+=moved.copy(clip=OverlaySpriteClip(l,t,r,btm))
                    }
                }
            }
        }
        OverlaySpriteFrame(width,height,out)
    }
}
internal val LocalHudCombinedRaw=compositionLocalOf<HudCombinedRawCoordinator?>{null}

@Composable
internal fun HudCombinedRawMember(coordinator:HudCombinedRawCoordinator,role:String,
    modifier:Modifier,source:OverlaySpriteSource){
    val token=remember(coordinator,role){Any()}
    SideEffect{coordinator.update(role,token,source)}
    DisposableEffect(coordinator,role,token){onDispose{coordinator.remove(role,token)}}
    Box(modifier.onGloballyPositioned{
        coordinator.update(role,token,source)
        coordinator.position(role,token,it)
    })
}

@Composable
internal fun HudCombinedRawSurface(modifier:Modifier=Modifier,content:@Composable ()->Unit){
    var fallback by remember{mutableStateOf(false)}
    val coordinator=remember{HudCombinedRawCoordinator()}
    Box(modifier.onGloballyPositioned{coordinator.origin(it)}){
        CompositionLocalProvider(LocalHudCombinedRaw provides if(fallback)null else coordinator){content()}
        if(!fallback)OverlayMarkerHost(OverlayRendererMode.GLES,Modifier.fillMaxSize(),coordinator.source,
            role="combined-full-raw",rawRequired=true){fallback=true}
    }
}
