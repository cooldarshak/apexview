package app.apexview.scene

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember

/** Main-thread ownership, not a hash of the root RenderNode. Unknown content,
 * duplicate roles, incomplete layout and uncommitted descendant revisions all
 * prohibit reuse. Bound the registry even while old transitions are exiting. */
internal class BakedViewerRevisions {
    private data class Child(val role:String?,val read:()->Long?)
    private val children=LinkedHashMap<Any,Child>()
    private var overflow=0
    private var generation=0L
    private var rootKey:List<Any?>?=null
    private var expected:Set<String> = emptySet()
    private var recorded:List<Long>?=null
    fun configure(key:List<Any?>,roles:Set<String>){
        if(rootKey!=key || expected!=roles){
            rootKey=key.toList();expected=roles.toSet();generation++;recorded=null
        }
    }
    fun add(token:Any,role:String?,read:()->Long?):Boolean{
        check(token !in children)
        if(children.size>=64){overflow++;generation++;recorded=null;return false}
        children[token]=Child(role,read);generation++;recorded=null;return true
    }
    fun remove(token:Any,admitted:Boolean){
        if(admitted){check(children.remove(token)!=null)}else{check(overflow>0);overflow--}
        generation++;recorded=null
    }
    private fun current():List<Long>?{
        if(rootKey==null||overflow!=0||children.size!=expected.size)return null
        val result=ArrayList<Long>(1+expected.size)
        result+=generation
        val seen=HashSet<String>()
        for(child in children.values.sortedBy{it.role}){
            val role=child.role?:return null
            if(role !in expected||!seen.add(role))return null
            result+=child.read()?:return null
        }
        return result
    }
    fun invalidate(){recorded=null}
    fun recorded(){recorded=current()}
    fun revision():List<Long>?=current()?.takeIf{it==recorded}
}
internal val LocalBakedViewerRevisions=compositionLocalOf<BakedViewerRevisions?>{null}

/** Explicit negative ownership for an actual, independently drawn subtree.
 * Its lifetime includes outgoing animations; it does not alter the picture. */
@Composable
internal fun BakedUnknownLayer(){
    val tree=LocalBakedViewerRevisions.current?:return
    val token=remember(tree){Any()}
    DisposableEffect(tree,token){
        val admitted=tree.add(token,null){null}
        onDispose{tree.remove(token,admitted)}
    }
}
