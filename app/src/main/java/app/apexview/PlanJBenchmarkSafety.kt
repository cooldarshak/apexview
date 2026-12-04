package app.apexview

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.security.MessageDigest

internal object PlanJBenchmarkSafety {
    suspend fun run(body:suspend ()->Unit,onFailure:suspend (Exception)->Unit,onFinish:()->Unit){
        try{body()}
        catch(e:CancellationException){throw e}
        catch(e:Exception){withContext(NonCancellable){runCatching{onFailure(e)}}}
        finally{runCatching{onFinish()}}
    }

    fun prefixHash(input:InputStream,length:Long):String{
        require(length in 1L..(6L*1024*1024))
        val digest=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(64*1024)
        var remaining=length
        while(remaining>0){
            val count=input.read(buffer,0,minOf(buffer.size.toLong(),remaining).toInt())
            check(count>0){"Missing log prefix"}
            digest.update(buffer,0,count);remaining-=count
        }
        return digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
}

/** Compare visible workload, not transient absolute z counters. Preserve the
 * original strings for provenance, and only tolerate subpixel layout drift. */
internal object PlanJWorkloadMatch {
    private const val EPS=1.0
    private data class Rect(val x:Double,val y:Double,val w:Double,val h:Double){
        fun near(other:Rect)=listOf(x-other.x,y-other.y,w-other.w,h-other.h).all{kotlin.math.abs(it)<=EPS}
        fun overlaps(other:Rect)=minOf(x+w,other.x+other.w)-maxOf(x,other.x)>EPS&&
            minOf(y+h,other.y+other.h)-maxOf(y,other.y)>EPS
    }
    private data class Tile(val id:String,val quality:String,val rect:Rect,val z:Double,val audible:String)
    private data class Layout(val options:List<String>,val map:Rect,val tower:Rect,val tiles:List<Tile>)
    private fun rect(s:String):Rect{
        val a=s.split(',').map{it.toDouble()}
        require(a.size==4&&a.all{it.isFinite()}&&a[2]>=0&&a[3]>=0)
        return Rect(a[0],a[1],a[2],a[3])
    }
    private fun parse(s:String):Layout{
        val parts=s.split('|')
        require(parts.size>=13&&parts[10].startsWith("map=")&&parts[11].startsWith("tower="))
        val tiles=parts.drop(12).map{
            val a=it.split(':');require(a.size==6)
            val z=a[4].toDouble();require(z.isFinite()&&a[5] in setOf("true","false"))
            Tile(a[0]+":"+a[1],a[2],rect(a[3]),z,a[5])
        }
        require(tiles.map{it.id}.distinct().size==tiles.size)
        return Layout(parts.take(10),rect(parts[10].substringAfter('=')),rect(parts[11].substringAfter('=')),tiles)
    }
    fun layoutDifference(saved:String,current:String):String?{
        if(saved==current)return null
        return runCatching{
            val a=parse(saved);val b=parse(current)
            val names=listOf("layout mode","map mode","tower visibility","map opacity","tower opacity","radio visibility","commentary","captions","software DRM","requested quality")
            for(i in a.options.indices)if(a.options[i]!=b.options[i])return names[i]
            if(!a.map.near(b.map))return "map geometry"
            if(!a.tower.near(b.tower))return "tower geometry"
            if(a.tiles.map{it.id}!=b.tiles.map{it.id})return "feed identities/order"
            for(i in a.tiles.indices){
                val x=a.tiles[i];val y=b.tiles[i]
                if(x.quality!=y.quality)return "feed ${x.id} quality"
                if(x.audible!=y.audible)return "feed ${x.id} audio"
                if(!x.rect.near(y.rect))return "feed ${x.id} geometry"
                for(j in 0 until i){
                    val p=a.tiles[j];val q=b.tiles[j]
                    if((x.rect.overlaps(p.rect)||y.rect.overlaps(q.rect))&&
                        x.z.compareTo(p.z)!=y.z.compareTo(q.z))return "overlapping feed stacking order"
                }
            }
            null
        }.getOrElse{"unrecognized layout signature"}
    }
    fun routeMatches(saved:String,current:String):Boolean{
        if(saved==current)return true
        val pattern=Regex("(?:mapGeometry|towerGeometry)=[^ ]+")
        val a=pattern.findAll(saved).map{it.value}.toList()
        val b=pattern.findAll(current).map{it.value}.toList()
        return runCatching{
            a.size==2&&b.size==2&&pattern.replace(saved,"GEOMETRY")==pattern.replace(current,"GEOMETRY")&&
                a.zip(b).all{(x,y)->x.substringBefore('=')==y.substringBefore('=')&&rect(x.substringAfter('=')).near(rect(y.substringAfter('=')))}
        }.getOrDefault(false)
    }
    fun environmentDifference(saved:String,current:String):String?{
        if(saved==current)return null
        val a=saved.split(' ').associate{it.substringBefore('=') to it.substringAfter('=')}
        val b=current.split(' ').associate{it.substringBefore('=') to it.substringAfter('=')}
        return (a.keys+b.keys).firstOrNull{a[it]!=b[it]}?.let{"environment $it"}?:"environment"
    }
}
