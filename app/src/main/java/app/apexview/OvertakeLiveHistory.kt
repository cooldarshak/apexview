package app.apexview

import org.json.JSONObject

/** Small, independently timestamped timing fields. This is not a second feed,
 * a second full timing parser, or a new subscription. Mutated only by the
 * existing live feed lock; immutable bounded windows cross publication. */
internal data class OvertakeLiveRow(
    val utc:Long,val rank:Int?=null,val lap:Int?=null,val gap:Int?=null,
    val gapUtc:Long?=null,val inPit:Boolean?=null,val stopped:Boolean?=null,
    val retired:Boolean?=null,val pitChangedUtc:Long?=null,val primaryUtc:Long?=null,
    val gapKnown:Boolean=false,
)
internal class OvertakeLiveHistory {
    private val rows=HashMap<String,ArrayDeque<OvertakeLiveRow>>()
    private var latest=Long.MIN_VALUE
    private var cached:Map<String,List<OvertakeLiveRow>>?=null
    fun clear(){rows.clear();latest=Long.MIN_VALUE;cached=null}
    fun accept(data:JSONObject,utc:Long,opening:Boolean,primary:Boolean){
        if(utc<=0)return
        if(latest!=Long.MIN_VALUE&&utc<latest-WINDOW_MS)return
        latest=maxOf(latest,utc)
        val lines=data.optJSONObject("Lines")?:return
        val ids=lines.keys()
        while(ids.hasNext()){
            val id=ids.next();if(!id.matches(Regex("[0-9]{1,3}")))continue
            val d=lines.optJSONObject(id)?:continue
            val existing=rows[id]
            if(existing==null&&rows.size>=32)continue
            val old=existing?.lastOrNull()
            if(old!=null&&(utc<old.utc||utc==old.utc&&!primary&&old.primaryUtc==utc))continue
            val rank=d.optString("Position").toIntOrNull()?.takeIf{it in 1..32}
            val lap=d.optString("NumberOfLaps").toIntOrNull()?.takeIf{it in 0..200}?.plus(1)
            if(lap!=null&&old?.lap?.let{lap<it}==true)continue
            val interval=d.optJSONObject("IntervalToPositionAhead")
            val gapPresent=interval?.has("Value")==true||d.has("TimeDiffToPositionAhead")
            val rawGap=if(d.has("TimeDiffToPositionAhead"))d.optString("TimeDiffToPositionAhead")else interval?.optString("Value")
            val pitPresent=d.has("InPit")||d.optBoolean("PitOut")
            val stoppedPresent=d.has("Stopped")
            val retiredPresent=d.has("Retired")
            if(rank==null&&lap==null&&!gapPresent&&!pitPresent&&!stoppedPresent&&!retiredPresent)continue
            val pit=if(d.optBoolean("PitOut"))false else if(d.has("InPit"))d.optBoolean("InPit")else old?.inPit
            val row=OvertakeLiveRow(utc,rank?:old?.rank,lap?:old?.lap,
                if(gapPresent)OvertakeGap.feed(rawGap)else old?.gap,
                if(gapPresent&&!opening)utc else if(gapPresent)null else old?.gapUtc,
                pit,if(stoppedPresent)d.optBoolean("Stopped")else old?.stopped,
                if(retiredPresent)d.optBoolean("Retired")else old?.retired,
                if(pitPresent&&old?.inPit!=pit)utc else old?.pitChangedUtc,
                if(primary)utc else old?.primaryUtc,gapPresent||old?.gapKnown==true)
            val list=existing?:ArrayDeque<OvertakeLiveRow>().also{rows[id]=it}
            if(list.lastOrNull()?.utc==utc)list.removeLast()
            list.addLast(row)
            while(list.size>MAX_ROWS||list.size>1&&list.first().utc<latest-WINDOW_MS)list.removeFirst()
            cached=null
        }
    }
    fun snapshot():Map<String,List<OvertakeLiveRow>> = cached ?: rows.mapValues{it.value.toList()}.also{cached=it}
    companion object {
        const val WINDOW_MS=180_000L
        const val MAX_ROWS=768
        fun at(rows:List<OvertakeLiveRow>?,utc:Long):OvertakeLiveRow?{
            if(rows.isNullOrEmpty())return null
            var lo=0;var hi=rows.size
            while(lo<hi){val mid=(lo+hi) ushr 1;if(rows[mid].utc<=utc)lo=mid+1 else hi=mid}
            return rows.getOrNull(lo-1)?.takeIf{utc-it.utc in 0..5000}
        }
    }
}
