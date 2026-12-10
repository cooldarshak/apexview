package app.grandvisor

import java.util.Random
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

internal data class PlanVOverlayConfig(val enduranceFeeds: Int? = null, val detailed: Boolean = false) {
    init { require(enduranceFeeds==null || enduranceFeeds in PlanRScenarioSchedule.counts) }
    val windowMs = if(enduranceFeeds==null)120_000L else 600_000L
    val warmupMs = 10_000L
    fun replayRequiredMs(speed:Float) = ((windowMs+warmupMs+10_000L)*speed).toLong()
}

internal object PlanVOverlayComparison {
    data class Entry(val block:Int,val cell:PlanRScenarioSchedule.Cell){
        val id get()="B${block+1}_${cell.id}"
    }
    fun schedule(config:PlanVOverlayConfig, current:PlanRScenarioSchedule.Overlay, seed:Long):List<Entry>{
        config.enduranceFeeds?.let{return listOf(Entry(0,PlanRScenarioSchedule.Cell(it,current)))}
        val rng=Random(seed)
        val counts=PlanRScenarioSchedule.counts.toMutableList().also { java.util.Collections.shuffle(it,rng) }
        val overlays=PlanRScenarioSchedule.overlays.toMutableList().also { java.util.Collections.shuffle(it,rng) }
        // All four positions and all twelve within-block directed overlay carryovers per feed count.
        return counts.flatMap { count ->
            val start=rng.nextInt(4)
            (0..3).flatMap { block -> listOf(0,1,3,2).map { offset ->
                Entry(block,PlanRScenarioSchedule.Cell(count,overlays[(start+block+offset)%4]))
            } }
        }
    }

    suspend fun run(app:AppState,config:PlanVOverlayConfig,entries:List<Entry>,channels:List<Channel>,
                    original:Triple<LayoutMode,MapMode,Boolean>,anchor:Long,rows:JSONArray,reported:MutableSet<String>,
                    guard:()->Unit,select:suspend(List<Channel>,String)->Unit,
                    visuals:suspend(Triple<LayoutMode,MapMode,Boolean>,String)->Unit,seek:suspend(Long,String)->Unit,
                    observe:suspend(PlanRScenarioSchedule.Cell,JSONObject)->String,
                    publish:suspend(Int,JSONObject)->Unit) {
        val speed=app.playbackSpeed
        val target=anchor+(speed*config.warmupMs).toLong()
        for ((index,entry) in entries.withIndex()) {
            val cell=entry.cell
            val row=JSONObject().put("cell",entry.id).put("feeds",cell.count).put("block",entry.block)
                .put("map",cell.overlay.map).put("tower",cell.overlay.tower).put("warmupReplayAnchorMs",anchor)
                .put("targetMeasurementStartMs",target).put("playbackSpeed",speed).put("detailedObserver",config.detailed)
            var result="INCOMPLETE"
            try {
                guard()
                if(channels.size<cell.count || app.feedSelectionLimit<cell.count){result="INAPPLICABLE_CHANNELS";continue}
                select(channels.take(cell.count),"SELECT_${entry.id}")
                val map=if(!cell.overlay.map)MapMode.OFF else if(config.enduranceFeeds==null)MapMode.TRACK else original.second
                visuals(Triple(original.first,map,cell.overlay.tower),"OVERLAYS_${entry.id}")
                seek(anchor,"SEEK_${entry.id}")
                result=observe(cell,row)
                if(config.enduranceFeeds==1) {
                    val tile=app.tiles.singleOrNull()
                    if(tile!=null) row.put("requestedQuality",app.settings.videoQualityForFeed(tile.feed.sourceStream.profileLabel).name)
                    row.put("mobileResilienceObservation",PlanVMobileObservation.fromWindow(row,tile?.contentId))
                }
            }finally{
                row.put("result",result)
                val summary=summary(row)
                rows.put(summary)
                reported.add(entry.id)
                publish(index,row)
            }
        }
        select(channels.take(1),"OVERLAY_RESTORE_ONE")
    }

    private fun summary(row:JSONObject):JSONObject {
        val out=JSONObject()
        for(key in listOf("cell","feeds","block","map","tower","result","playbackSpeed","detailedObserver",
            "durationMs","cpuMs","advancedMs","renderedBuffers","uniqueComposedFrameSubmissions","geometryVerdict",
            "energyMwh","energyStatus","targetMeasurementStartMs","requestedWindowMs","mobileResilienceObservation","threadCpuEvidence"))if(row.has(key))out.put(key,row.get(key))
        fun route(sample:JSONObject):String? {
            val sizes=sample.optJSONObject("sourceRenditions") ?: return null
            if(sizes.length()!=row.optInt("feeds") || sizes.keys().asSequence().any { sizes.isNull(it) })return null
            return listOf(sample.optString("route"),sample.optString("presentationPath"),sample.optInt("outputDisplayId",-1),
                sizes.keys().asSequence().sorted().joinToString(","){ "$it=${sizes.get(it)}" }).joinToString("|")
        }
        val start=row.optJSONObject("start")
        val end=row.optJSONObject("end")
        val frames=row.optJSONArray("samples")
        val routes=mutableSetOf<String?>()
        start?.let{routes+=route(it)}
        end?.let{routes+=route(it)}
        if(frames!=null)for(i in 0 until frames.length()){
            val frame=frames.getJSONObject(i)
            if(frame.has("sourceRenditions"))routes+=route(frame)
        }
        val system=row.optJSONArray("systemSamples")
        val thermal=mutableSetOf<Int>()
        val display=mutableSetOf<String?>()
        if(system!=null)for(i in 0 until system.length()){
            val sample=system.getJSONObject(i)
            thermal+=sample.optInt("thermalStatus",-1)
            val d=sample.optJSONObject("deviceEvidence")
            display+=d?.takeIf { it.optString("displayEvidenceScope")=="ATTACHED_VIDEO_OUTPUT" && it.optDouble("displayRefreshHz")>0 }
                ?.let { "${it.optInt("displayId")}|${it.optInt("displayModeId")}|${it.optDouble("displayRefreshHz")}" }
        }
        val owners=row.optJSONObject("overlayWork")?.optJSONArray("owners")
        val active=mutableSetOf<String>()
        if(owners!=null)for(i in 0 until owners.length()){
            val value=owners.getJSONObject(i)
            if(value.optLong("samples")>0)active+=value.optString("owner")
        }
        val mapEvidence=active.any{it.contains("track") || it.contains("map") || it.contains("edge")}
        val towerEvidence=active.any{it.contains("tower")}
        val wall=row.optLong("durationMs",0L)
        val cpu=row.optLong("cpuMs",-1L)
        val startOffset=row.optLong("windowStartMediaMs",-1).takeIf { it>=0 }?.minus(row.optLong("targetMeasurementStartMs"))
        val advanced=row.optLong("advancedMs",-1)
        val speed=row.optDouble("playbackSpeed",1.0)
        val reason=when {
            row.optString("result")!="OBSERVED" -> row.optString("result")
            wall<row.optLong("requestedWindowMs",Long.MAX_VALUE)-250 || cpu<0 -> "INVALID_WINDOW"
            abs(advanced-wall*speed)>maxOf(500.0,wall*speed*.02) -> "CLOCK_OR_BUFFERING_MISMATCH"
            startOffset==null || abs(startOffset)>500 -> "UNMATCHED_REPLAY_START"
            routes.size!=1 || null in routes || display.size!=1 || null in display -> "UNVERIFIED_OUTPUT_OR_RENDITION"
            thermal.size!=1 || thermal.single() !in 0..3 -> "UNMATCHED_THERMAL"
            row.optString("geometryVerdict")!="PASS" -> "UNVERIFIED_GEOMETRY"
            row.optBoolean("map") && !mapEvidence || row.optBoolean("tower") && !towerEvidence -> "UNVERIFIED_OVERLAY_WORK"
            else -> "QUALIFIED_INTERNAL"
        }
        return out.put("routeEvidence",routes.singleOrNull() ?: JSONObject.NULL)
            .put("displayEvidence",display.singleOrNull() ?: JSONObject.NULL).put("thermal",thermal.singleOrNull() ?: JSONObject.NULL)
            .put("mapWorkObserved",mapEvidence).put("towerWorkObserved",towerEvidence)
            .put("startOffsetMs",startOffset ?: JSONObject.NULL).put("qualification",reason)
            .put("cpuPercentOneCore",if(wall>0 && cpu>=0)cpu*100.0/wall else JSONObject.NULL)
            .put("coreSecondsPerMinute",if(wall>0 && cpu>=0)cpu*60.0/wall else JSONObject.NULL)
    }

    /** Retain all rows, including partial windows, and disclose how many contributed to comparisons. */
    fun windowCounts(rows:JSONArray):JSONObject {
        val all=(0 until rows.length()).map{rows.getJSONObject(it)}
        val observed=all.count{it.optString("result")=="OBSERVED"}
        val qualified=all.count{it.optString("qualification")=="QUALIFIED_INTERNAL"}
        return JSONObject().put("rows",all.size).put("observedWindows",observed)
            .put("qualifiedInternalWindows",qualified).put("unqualifiedOrNotRun",all.size-qualified)
            .put("physicalPresentation", "UNKNOWN")
    }

    fun effects(rows:JSONArray): JSONArray {
        val samples=(0 until rows.length()).map{rows.getJSONObject(it)}
        val effects=JSONArray()
        for(count in PlanRScenarioSchedule.counts) for(block in 0..3) {
            val candidates=samples.filter{it.optInt("feeds")==count && it.optInt("block",-1)==block &&
                it.optString("qualification")=="QUALIFIED_INTERNAL"}
            fun condition(map:Boolean,tower:Boolean)=candidates.singleOrNull{it.optBoolean("map")==map && it.optBoolean("tower")==tower}
            val off=condition(false,false)
            for((name,pair) in listOf("MAP" to (true to false),"TOWER" to (false to true),"BOTH" to (true to true))){
                val other=condition(pair.first,pair.second)
                val required=listOf("routeEvidence","displayEvidence","thermal","playbackSpeed",
                    "detailedObserver","targetMeasurementStartMs","cpuPercentOneCore")
                val matched=off!=null && other!=null && required.all{off.has(it) && !off.isNull(it) && other.has(it) && !other.isNull(it)} &&
                    required.dropLast(1).all{off!!.optString(it)==other!!.optString(it)} &&
                    off!!.optDouble("cpuPercentOneCore",Double.NaN).isFinite() && other!!.optDouble("cpuPercentOneCore",Double.NaN).isFinite()
                effects.put(JSONObject().put("feeds",count).put("block",block).put("overlay",name).put("matched",matched)
                    .put("cpuPercentagePointDelta",if(matched)other!!.getDouble("cpuPercentOneCore")-off!!.getDouble("cpuPercentOneCore") else JSONObject.NULL))
            }
        }
        return effects
    }
}
