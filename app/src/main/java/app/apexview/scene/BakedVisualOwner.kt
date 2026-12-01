package app.apexview.scene

import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.flow.Flow

/** Explicit owner of an audited visual leaf/group. This is not a generic
 * subtree fingerprint: callers enumerate the actual painter inputs and
 * text layouts. Unknown independently drawn content must register separately.
 * Geometry and publication are sealed only after the real draw succeeds. */
internal class BakedVisualOwner {
    private data class Picture(val input:List<Any?>,val geometry:List<Float>,
        val text:List<TextLayoutResult>,val external:List<Any?>)
    private var key:List<Any?>?=null
    private var expected:Map<String,String> = emptyMap()
    private val layouts=LinkedHashMap<String,TextLayoutResult>(8)
    var geometry:List<Float>?=null
    var extra:()->List<Any?>?={emptyList()}
    private var drawn:Picture?=null
    private var serial=0L
    fun configure(input:List<Any?>,texts:Map<String,String>,read:()->List<Any?>?){
        require(texts.size<=16)
        key=input.toList();expected=texts.toMap();layouts.keys.retainAll(expected.keys);extra=read
    }
    fun layout(id:String,value:TextLayoutResult){
        if(id in expected)layouts[id]=value
    }
    private fun current():Picture? {
        val k=key?:return null
        val g=geometry?:return null
        val text=ArrayList<TextLayoutResult>(expected.size)
        for((id,value) in expected){
            val layout=layouts[id]?:return null
            if(layout.layoutInput.text.text!=value)return null
            text.add(layout)
        }
        return Picture(k,g,text,extra()?.toList()?:return null)
    }
    fun revision():Long?=try{current()?.takeIf{it==drawn}?.let{serial}}catch(_:RuntimeException){null}
    fun draw(content:()->Unit){
        val before=current()
        val previous=drawn
        drawn=null
        content()
        if(before!=null&&before==current()){
            if(previous!=before)serial++
            drawn=before
        }
    }
    fun clear(){drawn=null;geometry=null;layouts.clear()}
}

@Composable
internal fun rememberBakedRole(prefix:String):String? {
    val tree=LocalBakedViewerRevisions.current?:return null
    return remember(tree,prefix){tree.allocateRole(prefix)}
}

@Composable
internal fun rememberBakedVisualOwner(role:String?,key:List<Any?>,texts:Map<String,String> = emptyMap(),
    read:()->List<Any?>?={emptyList()}):BakedVisualOwner? {
    val tree=LocalBakedViewerRevisions.current?:return null
    if(role==null)return null
    val density=LocalDensity.current
    val direction=LocalLayoutDirection.current
    val config=LocalConfiguration.current
    val owner=remember(tree,role){BakedVisualOwner()}
    SideEffect{owner.configure(key+listOf(density.density,density.fontScale,direction,
        config.uiMode,config.locales.toLanguageTags(),config.densityDpi),texts,read)}
    DisposableEffect(tree,role,owner){
        val admitted=tree.addSupplemental(owner,role,owner::revision)
        onDispose{owner.clear();tree.remove(owner,admitted)}
    }
    return owner
}
internal fun Modifier.bakedVisualOwner(owner:BakedVisualOwner?):Modifier {
    if(owner==null)return this
    return onGloballyPositioned{c->
        if(!c.isAttached){owner.geometry=null;return@onGloballyPositioned}
        val w=c.size.width.toFloat();val h=c.size.height.toFloat()
        val a=c.localToRoot(Offset.Zero);val b=c.localToRoot(Offset(w,0f));val d=c.localToRoot(Offset(0f,h))
        owner.geometry=listOf(a.x,a.y,b.x,b.y,d.x,d.y,w,h).takeIf{it.all(Float::isFinite)&&w>0f&&h>0f}
    }.drawWithContent{owner.draw{drawContent()}}
}
@Composable
internal fun Modifier.bakedVisual(role:String?,key:List<Any?>,read:()->List<Any?>?={emptyList()}):Modifier =
    bakedVisualOwner(rememberBakedVisualOwner(role,key,read=read))

@Composable
internal fun BakedTrackedText(owner:BakedVisualOwner?,id:String,text:String,style:TextStyle,
    modifier:Modifier=Modifier,maxLines:Int=Int.MAX_VALUE,overflow:TextOverflow=TextOverflow.Clip,textAlign:TextAlign?=null) {
    if(owner==null)Text(text=text,style=style,modifier=modifier,maxLines=maxLines,overflow=overflow,textAlign=textAlign)
    else Text(text=text,style=style,modifier=modifier,maxLines=maxLines,overflow=overflow,textAlign=textAlign,
        onTextLayout={owner.layout(id,it)})
}
@Composable
internal fun BakedVisualText(role:String?,text:String,style:TextStyle,modifier:Modifier=Modifier,
    maxLines:Int=Int.MAX_VALUE,overflow:TextOverflow=TextOverflow.Clip,textAlign:TextAlign?=null) {
    val owner=if(LocalBakedViewerRevisions.current!=null)rememberBakedVisualOwner(role,listOf(text,style,maxLines,overflow,textAlign),mapOf("text" to text))else null
    BakedTrackedText(owner,"text",text,style,modifier.bakedVisualOwner(owner),maxLines,overflow,textAlign)
}

/** The standard Material indication may draw independently of its Compose
 * parent. Before forwarding the first interaction invalidate the reuse
 * contract. Keep the exact existing ripple/focus behavior; do not guess an
 * animation's end. Re-entry through a newly mounted row restores eligibility. */
private class BakedInteractionSource(private val delegate:MutableInteractionSource):MutableInteractionSource {
    private var touched=false
    override val interactions:Flow<Interaction> get()=delegate.interactions
    override suspend fun emit(interaction:Interaction){touched=true;delegate.emit(interaction)}
    override fun tryEmit(interaction:Interaction):Boolean{touched=true;return delegate.tryEmit(interaction)}
    fun revision():Long?=if(touched)null else 0L
}
@Composable
internal fun rememberBakedInteractionSource(role:String?):MutableInteractionSource? {
    val tree=LocalBakedViewerRevisions.current?:return null
    if(role==null)return null
    val source=remember(tree,role){BakedInteractionSource(MutableInteractionSource())}
    DisposableEffect(tree,role,source){
        val admitted=tree.addSupplemental(source,role,source::revision)
        onDispose{tree.remove(source,admitted)}
    }
    return source
}
