package app.apexview

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/** Main-owned exact layouts from the existing Text composables. No second
 * typography/layout implementation, GPU readback or full panel bitmap.
 * Text layout, semantics and focus remain in Compose, visual draw suppressed
 * only for the explicit clear raw panel candidate. */
internal class HudTowerTextCapture(private val density:Density,private val direction:LayoutDirection) {
    private data class Item(var layout:TextLayoutResult?=null,var position:Offset?=null,
        var asset:OverlaySpriteAsset?=null)
    private val items=LinkedHashMap<String,Item>()
    private data class Backdrop(val key:List<Any>,val asset:OverlaySpriteAsset)
    private val backgrounds=LinkedHashMap<String,Backdrop>(4)
    private var origin:Offset?=null
    private var viewport:OverlaySpriteClip?=null
    var revision=0L
        private set
    private fun item(key:String):Item {
        check(items.size<32 || key in items)
        return items.getOrPut(key){Item()}
    }
    fun layout(key:String,result:TextLayoutResult) {
        val i=item(key)
        if(i.layout!=result){i.layout=result;i.asset=null;revision++}
    }
    fun position(key:String,c:LayoutCoordinates) {
        val p=c.positionInRoot();val i=item(key)
        if(i.position!=p){i.position=p;revision++}
    }
    fun origin(c:LayoutCoordinates) {
        val p=c.positionInRoot()
        if(origin!=p){origin=p;revision++}
    }
    fun rows(c:LayoutCoordinates) {
        val p=c.positionInRoot()
        val rect=OverlaySpriteClip(p.x,p.y,p.x+c.size.width,p.y+c.size.height)
        if(viewport!=rect){viewport=rect;revision++}
    }
    fun rowsBounds():OverlaySpriteClip? {
        val o=origin?:return null
        val v=viewport?:return null
        return OverlaySpriteClip(v.left-o.x,v.top-o.y,v.right-o.x,v.bottom-o.y)
    }
    /** Solid rounded background of the actual captured text with symmetric padding. */
    fun appendBackdrop(key:String,color:Color,padX:Int,padY:Int,radius:Float,
        out:MutableList<OverlaySpritePlacement>):Boolean {
        val o=origin?:return false
        val i=items[key]?:return false
        val layout=i.layout?:return false
        val p=(i.position?:return false)-o
        val w=layout.size.width+2*padX
        val h=layout.size.height+2*padY
        if(w<=0||h<=0)return true
        val style=listOf(w,h,color,radius)
        val cached=backgrounds[key]
        val asset=if(cached?.key==style)cached.asset else {
            check(backgrounds.size<4||key in backgrounds)
            OverlaySpriteAsset(w,h,density,direction){drawRoundRect(color,cornerRadius=CornerRadius(radius))}
                .also{backgrounds[key]=Backdrop(style,it)}
        }
        out+=OverlaySpritePlacement(asset,p.x-padX,p.y-padY)
        return true
    }
    fun append(keys:List<String>,out:MutableList<OverlaySpritePlacement>):Boolean {
        val o=origin?:return false
        if(keys.any{items[it]?.layout==null||items[it]?.position==null})return false
        for(key in keys) {
            val i=checkNotNull(items[key]);val layout=checkNotNull(i.layout)
            val p=checkNotNull(i.position)-o
            if(layout.size.width==0||layout.size.height==0)continue
            val asset=i.asset?:OverlaySpriteAsset(layout.size.width,layout.size.height,density,direction){
                drawText(layout,topLeft=Offset.Zero)
            }.also{i.asset=it}
            out+=OverlaySpritePlacement(asset,p.x,p.y)
        }
        return true
    }
}

@Composable
internal fun TowerCapturedText(text:String,style:TextStyle,modifier:Modifier=Modifier,
    textAlign:TextAlign?=null,maxLines:Int=1,capture:HudTowerTextCapture?=null,captureKey:String="") {
    if(capture==null)Text(text=text,style=style,textAlign=textAlign,maxLines=maxLines,modifier=modifier)
    else Text(text=text,style=style,textAlign=textAlign,maxLines=maxLines,
        modifier=modifier.onGloballyPositioned{capture.position(captureKey,it)}.drawWithContent{},
        onTextLayout={capture.layout(captureKey,it)})
}
