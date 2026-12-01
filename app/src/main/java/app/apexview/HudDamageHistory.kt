package app.apexview

import kotlin.math.*

/** Lightweight immutable bounds; never retains bitmap/texture leases. */
internal data class HudDamageRect(val left:Int,val top:Int,val right:Int,val bottom:Int) {
    val area:Long get()=(right-left).toLong()*(bottom-top)
    fun union(other:HudDamageRect):HudDamageRect = when {
        area==0L -> other
        other.area==0L -> this
        else -> HudDamageRect(min(left,other.left),min(top,other.top),
            max(right,other.right),max(bottom,other.bottom))
    }
    fun egl(height:Int)=intArrayOf(left,height-bottom,right-left,bottom-top)
}
internal data class HudDamageSprite(val assetId:Long,val x:Float,val y:Float,val width:Float,
    val height:Float,val rotation:Float) {
    fun bounds(w:Int,h:Int):HudDamageRect? {
        val angle=Math.toRadians(rotation.toDouble())
        val ux=width*cos(angle); val uy=width*sin(angle)
        val vx=-height*sin(angle); val vy=height*cos(angle)
        val l=(floor(minOf(x.toDouble(),x+ux,x+vx,x+ux+vx))-1).coerceIn(0.0,w.toDouble()).toInt()
        val t=(floor(minOf(y.toDouble(),y+uy,y+vy,y+uy+vy))-1).coerceIn(0.0,h.toDouble()).toInt()
        val r=(ceil(maxOf(x.toDouble(),x+ux,x+vx,x+ux+vx))+1).coerceIn(0.0,w.toDouble()).toInt()
        val b=(ceil(maxOf(y.toDouble(),y+uy,y+vy,y+uy+vy))+1).coerceIn(0.0,h.toDouble()).toInt()
        return if(l<r && t<b) HudDamageRect(l,t,r,b) else null
    }
}
/** At most one lightweight frame snapshot and four committed delta rectangles.
 * Do not advance history until EGL swap succeeds. Unknown age is a full redraw. */
internal class HudDamageHistory {
    internal data class Plan(val logical:HudDamageRect,val repaint:HudDamageRect,
        val sprites:List<HudDamageSprite>,val width:Int,val height:Int)
    private var previous:List<HudDamageSprite>?=null
    private var width=0; private var height=0
    private val history=ArrayDeque<HudDamageRect>(4)
    fun plan(next:List<HudDamageSprite>,w:Int,h:Int,age:Int):Plan {
        require(w>0 && h>0 && next.size<=1024)
        val full=HudDamageRect(0,0,w,h)
        val old=previous
        var delta:HudDamageRect?=null
        if(old==null || width!=w || height!=h || old.size!=next.size) delta=full
        else for(i in next.indices) if(old[i]!=next[i]) {
            for(bounds in listOfNotNull(old[i].bounds(w,h),next[i].bounds(w,h)))
                delta=delta?.union(bounds)?:bounds
        }
        // A stationary frame (or a change entirely outside the viewport)
        // adds no logical damage. Do not poison future buffer-age unions
        // with a fictitious full-screen delta.
        val logical=delta?:HudDamageRect(0,0,0,0)
        var repaint=logical
        if(width!=w || height!=h || age !in 1..(history.size+1)) repaint=full
        else for(i in 0 until age-1) repaint=repaint.union(history[i])
        // EGL partial-update rectangles must be nonempty. When no repaint
        // is required, use the ordinary full draw/swap but retain zero
        // logical damage for subsequent aged buffers.
        if(repaint.area==0L || repaint.area*10>=full.area*7) repaint=full
        return Plan(logical,repaint,next.toList(),w,h)
    }
    fun committed(plan:Plan) {
        if(width!=plan.width || height!=plan.height) history.clear()
        width=plan.width; height=plan.height; previous=plan.sprites
        history.addFirst(plan.logical)
        while(history.size>4) history.removeLast()
    }
    fun reset() { previous=null; history.clear(); width=0; height=0 }
}
