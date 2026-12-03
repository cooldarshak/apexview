package app.apexview
import kotlin.math.floor
import kotlin.math.ceil

/** Bounded crop of existing HUD panels, not a full-screen extra video surface. */
internal data class PlanJRect(val x:Float,val y:Float,val w:Float,val h:Float) {
    val valid get()=listOf(x,y,w,h).all{it.isFinite()}&&w>0f&&h>0f
    fun intersects(other:PlanJRect)=x<other.x+other.w&&x+w>other.x&&y<other.y+other.h&&y+h>other.y
}
internal data class PlanJCombinedGeometry(val x:Int,val y:Int,val width:Int,val height:Int)
internal fun planJCombinedGeometry(panels:List<PlanJRect>,obstacles:List<PlanJRect>,
    width:Float,height:Float,maxPixels:Long):PlanJCombinedGeometry? {
    if(panels.size !in 1..2 || !width.isFinite()||!height.isFinite()||width<=0f||height<=0f||
        panels.any{!it.valid||it.x<0||it.y<0||it.x+it.w>width||it.y+it.h>height}||
        obstacles.any{!it.valid})return null
    if(panels.size==2&&panels[0].intersects(panels[1]))return null
    val x=floor(panels.minOf{it.x}).toInt();val y=floor(panels.minOf{it.y}).toInt()
    val w=ceil(panels.maxOf{it.x+it.w}).toInt()-x;val h=ceil(panels.maxOf{it.y+it.h}).toInt()-y
    if(w<=0||h<=0||w.toLong()*h>maxPixels)return null
    val crop=PlanJRect(x.toFloat(),y.toFloat(),w.toFloat(),h.toFloat())
    return PlanJCombinedGeometry(x,y,w,h).takeUnless{obstacles.any{it.intersects(crop)}}
}
