package app.apexview

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Published community model: driver-keyed Timestamp/count, no opposing driver.
 * Count semantics are not documented. Never construct a pass from this alone. */
internal object OvertakeProvider {
    private fun entries(v: Any?): Sequence<Pair<String,Any?>> = when(v){
        is JSONObject -> v.keys().asSequence().map{it to v.opt(it)}
        is JSONArray -> (0 until v.length()).asSequence().map{it.toString() to v.opt(it)}
        else -> emptySequence()
    }
    fun read(json:JSONObject):List<OvertakeHint>{
        val out=ArrayList<OvertakeHint>()
        for((driver,rows) in entries(json.opt("Overtakes"))){
            if((driver.toIntOrNull() ?: 0) !in 1..999)continue
            for((_,raw) in entries(rows)){
                val row=raw as? JSONObject ?: continue
                val stamp=row.optString("Timestamp")
                val utc=runCatching{Instant.parse(if(stamp.endsWith("Z")||stamp.contains('+'))stamp else stamp+"Z").toEpochMilli()}.getOrNull()?:continue
                val count=row.optString("count",row.optString("Count")).toIntOrNull()?:continue
                if(count<0)continue
                out+=OvertakeHint(driver,utc,count)
                if(out.size>=2048)return out
            }
        }
        return out
    }
    fun normalized(json:JSONObject):JSONObject?{
        val rows=read(json)
        if(rows.isEmpty())return null
        val drivers=JSONObject()
        rows.groupBy{it.driver}.forEach{(id,hints)->
            drivers.put(id,JSONArray().apply{hints.forEach{hint->
                put(JSONObject().put("Timestamp",Instant.ofEpochMilli(hint.utc).toString()).put("count",hint.count))
            }})
        }
        return JSONObject().put("Overtakes",drivers)
    }
    fun archivePath(index:JSONObject):String?=index.optJSONObject("Feeds")
        ?.optJSONObject("OvertakeSeries")?.optString("StreamPath")
        ?.takeIf{it=="OvertakeSeries.jsonStream"}
    fun archive(text:String):List<OvertakeHint>{
        val log=OvertakeHintLog()
        text.lineSequence().forEach{line->
            val start=streamPrefixLength(line)
            if(start<line.length)runCatching{JSONObject(line.substring(start))}.getOrNull()?.let(log::add)
        }
        return log.snapshot()
    }
}
internal class OvertakeHintLog{
    private val hints=LinkedHashSet<OvertakeHint>()
    private var cached:List<OvertakeHint>?=null
    fun clear(){hints.clear();cached=null}
    fun add(json:JSONObject){
        OvertakeProvider.read(json).forEach{
            if(hints.add(it)){cached=null;if(hints.size>2048)hints.remove(hints.first())}
        }
    }
    fun snapshot():List<OvertakeHint> = cached ?: hints.sortedBy{it.utc}.also{cached=it}
}
