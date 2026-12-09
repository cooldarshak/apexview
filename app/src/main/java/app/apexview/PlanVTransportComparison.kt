package app.apexview

import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.View
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class PlanVTransportConfig(
    val reference: PlanVTransportArm = PlanVTransportArm.OKHTTP_H2,
    val candidate: PlanVTransportArm? = null,
    val pipeline: PlanRProductionProfile = PlanRProductionProfile.STANDARD,
    val bothPipelines: Boolean = false,
    val quick: Boolean = false
) {
    val arms = if (candidate == null) PlanVTransportArm.entries.toList() else listOf(reference,candidate).distinct()
    val blocks = if(quick) 1 else if (candidate == null) arms.size else 10
    val steadyMs = if(quick) 20_000L else 60_000L
    val startupMs = if(quick) 35_000L else 60_000L
    val motionMs = if(quick) 3_000L else 5_000L
    val recoveryWaitMs = if(quick) 10_000L else 15_000L
    val chunkMs = if(quick) 28L*60_000L else 20L*60_000L
    val pipelines = if (bothPipelines) listOf(PlanRProductionProfile.STANDARD,PlanRProductionProfile.PROGRESSIVE_NATIVE) else listOf(pipeline)
    val totalAttempts = blocks * arms.size * pipelines.size
    data class Cell(val block:Int,val pipeline:PlanRProductionProfile,val arm:PlanVTransportArm)
    /** Alternate pipeline order each block while preserving the balanced arm order
     * independently within each pipeline. A single cursor resumes the exact cell. */
    fun cell(seed:Long,index:Int):Cell {
        require(index in 0 until totalAttempts)
        if(quick){
            val armIndex=index/pipelines.size
            val order=if(armIndex%2==0) pipelines else pipelines.asReversed()
            return Cell(0,order[index%pipelines.size],PlanVTransportSchedule.block(seed,arms,0)[armIndex])
        }
        val block=index/(arms.size*pipelines.size)
        val within=index%(arms.size*pipelines.size)
        val order=if(block%2==0) pipelines else pipelines.asReversed()
        return Cell(block,order[within/arms.size],PlanVTransportSchedule.block(seed,arms,block)[within%arms.size])
    }
    init {
        require(pipeline == PlanRProductionProfile.STANDARD || pipeline == PlanRProductionProfile.PROGRESSIVE_NATIVE)
        require(candidate != reference)
        require(!bothPipelines || candidate == null)
        require(!quick || bothPipelines)
    }
}

/** A finite session's validated duration is authoritative; transient UI duration
 * can be zero during Media3 timeline replacement. Never silently seek to a different anchor. */
internal object PlanVTransportAnchor {
    fun exact(targetMs:Long,sessionDurationUs:Long):Long? =
        targetMs.takeIf { it>=0L && sessionDurationUs>0L && it<sessionDurationUs/1000L }
}

internal object PlanVTransportComparison {
    private const val BUDGET = 512L * 1024L * 1024L
    private const val METERED_BUDGET = 96L * 1024L * 1024L
    private class Stop(val reason: String): Exception(reason)
    private class Failure(val reason: String): Exception(reason)
    private fun time() = SystemClock.elapsedRealtime()

    private fun configuration(app: AppState): String = listOf(
        app.tiles.map { listOf(it.contentId,it.channel.channelId,it.feed.sourceStream.profileLabel,
            it.feed.sourceStream.requestedPlatform,it.audible,app.settings.videoQualityForFeed(it.feed.sourceStream.profileLabel)) },
        app.layoutMode,app.mapMode,app.towerOpen,app.settings.subtitles,app.settings.captionLanguage,
        app.settings.commentary,app.mutedAll,app.settings.platform,app.settings.softwareDrm,app.settings.nativeRustStitching,
        app.settings.clearSceneSurfaceExperiment,app.settings.independentTextureLatch,
        app.settings.overlayRendererMode,app.settings.overlayPerformanceHints,app.settings.clearSceneOwnerReuseExperiment,
        app.settings.thermalPlaybackAdaptation,app.settings.planJSelection.canonicalized().id,app.playbackSpeed
    ).joinToString("|")
    private fun route(app: AppState): String? {
        val owner = app.benchmarkPlaybackOwner ?: return null
        val format = owner.player.videoFormat ?: return null
        if (app.tiles.size != 1 && owner.archiveSceneSession == null || format.width <= 0 || format.height <= 0) return null
        val feeds = app.tiles.map {
            val label = it.feed.sourceStream.profileLabel
            val size = app.actualSourceRendition(label) ?: return null
            if (size.first <= 0 || size.second <= 0) return null
            "$label=${size.first}x${size.second}"
        }
        return listOf(if(app.tiles.size==1)"DIRECT" else "CLEAR_FINITE", format.sampleMimeType, format.codecs,
            format.width,format.height,format.frameRate,format.bitrate,format.drmInitData!=null,owner.planSOutputPath(),feeds).joinToString("|")
    }

    suspend fun run(app: AppState, view: View, config: PlanVTransportConfig, stopped: ()->Boolean,
                    status:(String)->Unit, save:(Context,Long,JSONObject,String)->Unit) {
        val context=view.context.applicationContext
        val original=app.castFramePositionMs
        val inputs=configuration(app)
        val network=PlanSProgressiveNetwork.observe(context)
        val cm=context.getSystemService(android.net.ConnectivityManager::class.java)
        val power=context.getSystemService(PowerManager::class.java)
        val metered=cm?.isActiveNetworkMetered ?: true
        val byteLimit=if(config.quick)Long.MAX_VALUE else if(metered)METERED_BUDGET else BUDGET
        val bytes=AtomicLong()
        val singleFeed=app.tiles.size==1
        val started=time()
        val uid=Process.myUid()
        val uidBytesAtStart=android.net.TrafficStats.getUidRxBytes(uid)
        fun receivedBytes():Long {
            val current=android.net.TrafficStats.getUidRxBytes(uid)
            return if(uidBytesAtStart>=0 && current>=uidBytesAtStart)maxOf(bytes.get(),current-uidBytesAtStart) else bytes.get()
        }
        val thermalAtStart=power?.currentThermalStatus ?: -1
        val fingerprint=PlanVTransportSchedule.digest(listOf(BuildConfig.SOURCE_SHA,Build.FINGERPRINT,inputs,network.transport,
            cm?.activeNetwork?.networkHandle,thermalAtStart,if(config.bothPipelines)config.pipelines else config.pipeline,config.arms,config.blocks).joinToString("|").toByteArray())
        val prefs=context.getSharedPreferences("plan-v-media-transport",Context.MODE_PRIVATE)
        val savedKey="checkpoint-$fingerprint"
        val checkpoint=withContext(Dispatchers.IO){
            prefs.getString(savedKey,null)?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?.takeIf { it.optString("fingerprint")==fingerprint && !it.optBoolean("allAttempted") }
                ?: JSONObject().put("fingerprint",fingerprint).put("run",System.currentTimeMillis())
                    .put("seed",java.security.SecureRandom().nextLong()).put("salt",UUID.randomUUID().toString())
                    .put("anchor",minOf(3_600_000L,(app.durationMs-90_000L).coerceAtLeast(0L)))
                    .put("cursor",0).put("summaries",JSONArray())
        }
        val id=checkpoint.getLong("run")
        val seed=checkpoint.getLong("seed")
        val anchor=checkpoint.getLong("anchor")
        val summaries=checkpoint.getJSONArray("summaries")
        val total=config.totalAttempts
        var outcome="ALL_ATTEMPTS_RECORDED"
        var restored=false
        var ownsPlayback=false
        var lastSeekDispatch=app.benchmarkSeekDispatch
        var nextNetworkCheck=0L
        fun stillOwnsPlayback()=view.isShown && app.playing && !app.castingActive &&
            !app.inPip && !app.externalDisplayActive && !app.isLive && app.decoderMode.name=="SINGLE" &&
            app.benchmarkSeekDispatch==lastSeekDispatch
        fun guard() {
            if (stopped() || !app.settings.diagnosticLogging || !DiagnosticLogs.recording) throw Stop("STOPPED")
            if (!stillOwnsPlayback()) throw Stop("WORKLOAD_CHANGED")
            val now=time()
            if(now-started >= config.chunkMs) throw Stop(if(config.quick)"QUICK_TIME_LIMIT" else "CHUNK_BUDGET_REACHED")
            if(bytes.get()>=byteLimit) throw Stop("CHUNK_BUDGET_REACHED")
            if(now>=nextNetworkCheck){
                nextNetworkCheck=now+500
                if(receivedBytes()>=byteLimit)throw Stop("CHUNK_BUDGET_REACHED")
                if(configuration(app)!=inputs)throw Stop("WORKLOAD_CHANGED")
                if(!network.validated || PlanSProgressiveNetwork.observe(context)!=network)throw Stop("NETWORK_CHANGED")
                if((power?.currentThermalStatus ?: -1)!=thermalAtStart || thermalAtStart>=PowerManager.THERMAL_STATUS_SEVERE)
                    throw Stop("THERMAL_CHANGED_OR_SEVERE")
            }
        }
        var timeoutEvidence:JSONObject?=null
        suspend fun await(maximum:Long, stage:String, predicate:()->Boolean){
            val deadline=time()+maximum
            while(true){
                guard()
                if(predicate())return
                if(time()>=deadline){
                    timeoutEvidence=app.planRObservationFields(false).put("stage",stage).put("deadlineMs",maximum)
                    throw Failure(stage+"_TIMEOUT")
                }
                delay(40)
            }
        }
        suspend fun restart(target:Long): JSONObject {
            guard()
            val owner=app.benchmarkPlaybackOwner ?: throw Failure("NO_INITIAL_OWNER")
            val serial=owner.planRFirstFrameSerial
            val generation=app.planRHostGeneration
            val cacheBefore=app.planRObservationFields().optJSONObject("finiteReplayCacheLifetimeTotals")
            val dispatch=time()
            if(!app.restartPlanRPlayback(target,fixedTransportAnchor=true))throw Failure("RESTART_NOT_ADMITTED")
            ownsPlayback=true
            lastSeekDispatch=app.benchmarkSeekDispatch
            if(app.benchmarkSeekTargetMs!=target)throw Failure("ANCHOR_DISPATCH_MISMATCH")
            await(config.startupMs,"CANDIDATE_STARTUP"){
                val active=app.benchmarkPlaybackOwner
                val trial=PlanRProduction.current
                if (!app.planRPreparationActive && (trial?.terminalStartupFailure!=null || active?.player?.playerError!=null))
                    throw Failure("PLAYBACK_PREPARATION_FAILED")
                active!=null && app.planRScenarioPlaybackReady(app.tiles.size) && active.planRFirstFrameAtMs>=dispatch &&
                    PlanSTransitionEvidence.positionMatches(target,app.castFramePositionMs,time()-dispatch) &&
                    if(app.tiles.size==1)active===owner && active.planRFirstFrameSerial>serial
                    else app.planRHostGeneration>generation && active.planRFirstFrameAtMs>=app.planRHostInstalledAtMs
            }
            val active=checkNotNull(app.benchmarkPlaybackOwner)
            val codecMs=active.planRFirstFrameAtMs-dispatch
            val firstPosition=app.castFramePositionMs
            val rendered=active.player.videoDecoderCounters?.renderedOutputBufferCount
            await(config.motionMs,"ADVANCING_CODEC"){app.benchmarkPlaybackOwner===active && app.castFramePositionMs>firstPosition &&
                rendered!=null && (active.player.videoDecoderCounters?.renderedOutputBufferCount ?: -1)>rendered}
            val output=app.planRObservationFields()
            val cacheAfter=output.optJSONObject("finiteReplayCacheLifetimeTotals")
            val deltas=JSONObject()
            for(key in listOf("INIT_HIT","PLAYLIST_HIT","FRAGMENT_HIT","WARMED_INIT_USED","WARMED_PLAYLIST_USED")) {
                if(cacheBefore!=null && cacheAfter!=null) deltas.put(key,cacheAfter.optLong(key)-cacheBefore.optLong(key))
            }
            return JSONObject().put("cacheUseDelta",deltas).put("dispatchAtMs",dispatch).put("codecFirstFrameMs",codecMs)
                .put("advancingCodecObservedMs",time()-dispatch).put("geometry",app.planSVisualEvidence().verdict.name)
                .put("output",output).put("physicalCorrectMovingPictureMs",JSONObject.NULL)
        }

        suspend fun checkpointAttempt(index:Int, pipeline:PlanRProductionProfile, row:JSONObject, summary:JSONObject, advance:Boolean) {
            withContext(NonCancellable+Dispatchers.IO) {
                val record=JSONObject().put("schema",1).put("kind","MEDIA_TRANSPORT_ATTEMPT").put("run",id)
                    .put("seed",seed).put("sourceSha",BuildConfig.SOURCE_SHA).put("device",Build.FINGERPRINT)
                    .put("network",network.json()).put("pipeline",pipeline.name).put("anchorMs",anchor)
                    .put("inputsDigest",fingerprint).put("quickScreening",config.quick).put("steadyTargetMs",config.steadyMs).put("attempt",row)
                save(context,id,record,"-transport-${index+1}-${System.currentTimeMillis()}")
                if(advance){summaries.put(summary);checkpoint.put("cursor",index+1).put("allAttempted",index+1==total)}
                check(prefs.edit().putString(savedKey,checkpoint.toString()).commit())
            }
        }

        try {
            if(!network.validated || (app.tiles.size!=1 && app.benchmarkPlaybackOwner?.archiveSceneSession==null))
                throw Stop("UNSUPPORTED_ROUTE")
            // Every arm starts with the same ordinary incumbent at the same anchor. The
            // preceding arm's active source is retired before measuring the next cold pool.
            // The incumbent is already playing. Skip an unmeasured full
            // rebuild before the first candidate; require its actual readiness.
            await(config.startupMs,"INCUMBENT_READINESS"){app.planRScenarioPlaybackReady(app.tiles.size)}
            for(index in checkpoint.getInt("cursor") until total){
                guard()
                val (block,pipeline,arm)=config.cell(seed,index)
                status("Compare media transports · ${pipeline.title} · block ${block+1}/${config.blocks} · ${arm.name} · ${index+1}/$total")
                val attempt=PlanVTransportAttempt(block,arm,index,seed,checkpoint.getString("salt"),bytes)
                val trial=PlanRProduction.compare(pipeline,attempt)
                timeoutEvidence=null
                val row=JSONObject()
                val summary=JSONObject().put("block",block).put("arm",arm.name).put("pipeline",pipeline.name)
                var advance=true
                val bytesAtAdmission=receivedBytes()
                try {
                    PlanRMediaTransport.configure(context)
                    val setup=time()
                    val ready=withContext(Dispatchers.IO){
                        PlanRMediaTransport.beginComparison(trial)
                        when {
                            arm.profile.rustProtocol>0 -> {
                                attempt.providerVersion="reqwest 0.13.2"
                                PlanRMediaTransport.prepareNative(arm.profile)
                            }
                            arm.profile.cronet -> PlanRMediaTransport.prepareHttp3(context)
                            else -> {attempt.providerVersion=okhttp3.OkHttp.VERSION;true}
                        }
                    }
                    row.put("providerSetupMs",time()-setup)
                    if(!ready)throw Failure("PROVIDER_UNAVAILABLE")
                    attempt.phase=PlanVTransportAttempt.Phase.COLD_START
                    row.put("cold",restart(anchor))
                    if(configuration(app)!=inputs)throw Stop("WORKLOAD_CHANGED")
                    val coldRoute=route(app) ?: throw Failure("UNVERIFIED_SOURCE_ROUTE")
                    attempt.phase=PlanVTransportAttempt.Phase.WARM_START
                    row.put("warm",restart(anchor))
                    if(route(app)!=coldRoute)throw Failure("RENDITION_CHANGED")
                    attempt.phase=PlanVTransportAttempt.Phase.STEADY
                    val steady=steady(app,coldRoute,config.steadyMs,::guard)
                    row.put("steady",steady)
                    summary.put("route",coldRoute).put("result","OBSERVED")
                    attempt.phase=PlanVTransportAttempt.Phase.DRAIN
                    summary.put("coldMotionMs",row.getJSONObject("cold").getLong("advancingCodecObservedMs"))
                        .put("warmMotionMs",row.getJSONObject("warm").getLong("advancingCodecObservedMs"))
                        .put("steadyPssKiB",steady.getInt("pssEndKiB"))
                        .put("coldCodecMs",row.getJSONObject("cold").getLong("codecFirstFrameMs"))
                        .put("warmCodecMs",row.getJSONObject("warm").getLong("codecFirstFrameMs"))
                        .put("cpuMs",steady.getLong("cpuMs")).put("bufferingMs",steady.getLong("bufferingMs"))
                        .put("dropped",steady.getInt("dropped"))
                } catch(f: Failure){ summary.put("result",f.reason);row.put("timeoutEvidence",timeoutEvidence?:JSONObject.NULL) }
                catch(s:Stop){
                    advance = s.reason=="CHUNK_BUDGET_REACHED" && receivedBytes()-bytesAtAdmission>=byteLimit
                    summary.put("result",if(advance)"ONE_ATTEMPT_EXCEEDS_DATA_BUDGET" else s.reason)
                    throw s
                }
                catch(c:CancellationException){advance=false;summary.put("result","CANCELLED");throw c}
                catch(e:Exception){summary.put("result","FAILED_${e.javaClass.simpleName}")}
                finally {
                    attempt.phase=PlanVTransportAttempt.Phase.DRAIN
                    PlanRProduction.reset()
                    withContext(NonCancellable+Dispatchers.IO){
                        val end=time()+10_000
                        while(attempt.unfinished()>0 && time()<end)delay(25)
                        row.put("unfinishedAtSeal",attempt.unfinished())
                        row.put("transportCounters",trial.snapshot())
                        PlanRMediaTransport.retireComparison()
                        val evidence=attempt.snapshot()
                        val groups=evidence.getJSONArray("fetchGroups")
                        val poolSeeded=evidence.getJSONObject("phases").getJSONObject("COLD_START").getBoolean("qualified")
                        row.put("warmPoolSeededByQualifiedColdRequest",poolSeeded)
                        for ((phase,key) in listOf("COLD_START" to "cold","WARM_START" to "warm","STEADY" to "steady")) {
                            val matchingGroups=(0 until groups.length()).map { groups.getJSONObject(it) }
                                .filter { it.getBoolean("foreground") && it.getString("phase")==phase }
                                .map { listOf(it.getInt("segment"),it.getInt("workers"),it.getJSONArray("submissionOrder"),
                                    it.getInt("sourceHits")).joinToString(":") }.sorted()
                            val sample=evidence.getJSONObject("phases").getJSONObject(phase)
                            val cache=row.optJSONObject(key)?.optJSONObject("cacheUseDelta")
                            val cacheIdentity=if(cache==null)"" else listOf("INIT_HIT","PLAYLIST_HIT","FRAGMENT_HIT",
                                "WARMED_INIT_USED","WARMED_PLAYLIST_USED").joinToString(","){cache.optLong(it,-1).toString()}
                            summary.put("${key}Qualified",sample.getBoolean("qualified") && (key!="warm" || poolSeeded) && (singleFeed || matchingGroups.isNotEmpty()))
                                .put("${key}EntityProof",sample.getBoolean("strongEntityProof"))
                                .put("${key}Protocols",sample.getJSONArray("actualProtocols"))
                                .put("${key}Cohort",sample.get("resourceCohort")).put("${key}Groups",matchingGroups.joinToString("|")+"|"+cacheIdentity)
                        }
                        row.put("summary",summary).put("requestEvidence",evidence)
                    }
                    checkpointAttempt(index,pipeline,row,summary,advance)
                }
                if (attempt.unfinished()>0)throw Stop("PENDING_PREVIOUS_PROVIDER_READERS")
                if(index+1<total){
                    // A failed candidate cannot leave an errored/retiring source as the next arm's incumbent.
                    val deadline=time()+config.recoveryWaitMs
                    while(app.planRPreparationActive && time()<deadline){guard();delay(50)}
                    if(app.planRPreparationActive)throw Stop("RECOVERY_PENDING")
                    // A successful candidate is itself the incumbent for the
                    // next cold trial; the new trial creates a fresh provider
                    // and media session at the fixed anchor. Only restore a
                    // failed/non-ready owner before advancing.
                    if(!config.quick || !app.planRScenarioPlaybackReady(app.tiles.size)) restart(anchor)
                }
            }
        }catch(s:Stop){outcome=s.reason}
        catch(f:Failure){outcome=f.reason}
        catch(c:CancellationException){outcome="CANCELLED";throw c}
        finally{
            PlanRProduction.reset()
            var restorationFailure:String?=null
            var summarySaved=false
            withContext(NonCancellable){
                try {
                withContext(Dispatchers.IO){PlanRMediaTransport.retireComparison()}
                fun mayRestore() = ownsPlayback && stillOwnsPlayback() && configuration(app)==inputs &&
                    PlanSProgressiveNetwork.observe(context)==network
                val waitUntil=time()+15_000
                while(app.planRPreparationActive && time()<waitUntil && mayRestore())delay(100)
                val previousHost=app.planRHostGeneration
                val previousFrame=app.benchmarkPlaybackOwner?.planRFirstFrameSerial ?: -1
                val dispatched=time()
                if(mayRestore() && !app.planRPreparationActive && app.restartPlanRPlayback(original,fixedTransportAnchor=true)){
                    val deadline=dispatched+15_000
                    lastSeekDispatch=app.benchmarkSeekDispatch
                    while(stillOwnsPlayback() && configuration(app)==inputs && time()<deadline){
                        val active=app.benchmarkPlaybackOwner
                        val newOwner=if(singleFeed)(active?.planRFirstFrameSerial ?: -1)>previousFrame else app.planRHostGeneration>previousHost
                        if(newOwner && active!=null && active.planRFirstFrameAtMs>=dispatched &&
                            app.planRScenarioPlaybackReady(app.tiles.size) && app.planRSeekClockMatches(original)){
                            restored=true;break
                        }
                        delay(50)
                    }
                }
                }catch(error:Exception){
                    restorationFailure=if(error is Stop)error.reason else error.javaClass.simpleName
                    android.util.Log.w("PitwallPlanR","TRANSPORT_RESTORATION_FAILED reason=$restorationFailure")
                }
                try {
                withContext(Dispatchers.IO){
                    val report=JSONObject().put("schema",1).put("kind","MEDIA_TRANSPORT_CROSSOVER")
                        .put("run",id).put("sourceSha",BuildConfig.SOURCE_SHA).put("seed",seed).put("device",Build.FINGERPRINT)
                        .put("pipeline",if(config.bothPipelines)"BOTH" else config.pipeline.name)
                        .put("pipelines",JSONArray(config.pipelines.map{it.name})).put("network",network.json()).put("anchorMs",anchor)
                        .put("scheduled",total).put("completedAttempts",summaries.length()).put("summaries",summaries)
                        .put("paired",PlanVTransportComparisonResults.compare(summaries,config))
                        .put("chunkObservedReceiveBytes",receivedBytes()).put("uidReceiveCounterSupported",uidBytesAtStart>=0)
                        .put("chunkBytes",bytes.get()).put("chunkByteStopThreshold",if(config.quick)JSONObject.NULL else byteLimit).put("chunkMs",time()-started)
                        .put("quickScreening",config.quick).put("steadyTargetMs",config.steadyMs).put("timeLimitMs",config.chunkMs)
                        .put("repetitionScope",if(config.quick)"SINGLE_SCREENING_SAMPLE_PER_CELL_NOT_STATISTICAL_CONFIRMATION" else "REPEATED_BLOCKS")
                        .put("status",outcome).put("timeoutEvidence",timeoutEvidence?:JSONObject.NULL).put("originalPlaybackRestored",restored).put("restorationFailure",restorationFailure?:JSONObject.NULL)
                        .put("coldScope","NEW_APP_POOL_ONLY").put("physicalAcceptance","UNVERIFIED")
                    save(context,id,report,"-transport-summary-${System.currentTimeMillis()}")
                    summarySaved=true
                }
                }catch(error:Exception){
                    android.util.Log.w("PitwallPlanR","TRANSPORT_SUMMARY_EXPORT_FAILED type=${error.javaClass.simpleName}")
                }
            }
            status("Media transports · $outcome · ${summaries.length()}/$total attempts · ${if(restored)"replay restored" else "restoration unverified"}${if(summarySaved)"" else " · summary export failed"}")
        }
    }

    private suspend fun steady(app: AppState, expectedRoute:String, windowMs:Long, guard:()->Unit): JSONObject {
        val owner=app.benchmarkPlaybackOwner ?: throw Failure("NO_STEADY_OWNER")
        val before=app.planRObservationFields()
        val counters=owner.player.videoDecoderCounters
        val rendered=counters?.renderedOutputBufferCount ?: -1
        val dropped=counters?.droppedBufferCount ?: -1
        val pssBefore=withContext(Dispatchers.IO){Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss}
        guard()
        val heapBefore=Debug.getNativeHeapAllocatedSize()
        val cpu=Process.getElapsedCpuTime()
        val begin=time()
        var last=begin
        var buffering=owner.buffering
        var bufferingMs=0L
        var nextRouteCheck=begin
        while(time()-begin<windowMs){
            guard()
            val now=time()
            if(buffering)bufferingMs+=now-last
            if(app.planRPreparationActive || app.benchmarkPlaybackOwner!==owner || owner.player.playerError!=null)
                throw Failure("STEADY_OWNER_OR_PLAYBACK_ERROR")
            if(now>=nextRouteCheck){
                if(route(app)!=expectedRoute)throw Failure("STEADY_RENDITION_CHANGED")
                nextRouteCheck=now+500
            }
            buffering=owner.buffering;last=now
            delay(100)
        }
        val end=time()
        val cpuMs=Process.getElapsedCpuTime()-cpu
        if(buffering)bufferingMs+=end-last
        val after=app.planRObservationFields()
        val n=owner.player.videoDecoderCounters
        val buffers=if(rendered>=0 && n!=null)n.renderedOutputBufferCount-rendered else -1
        val status=PlanRBenchmarkQualification.playbackStatus(end-begin,after.optLong("positionMs")-before.optLong("positionMs"),buffers,windowMs-1_000L)
        if(status!=null)throw Failure(status)
        return JSONObject().put("durationMs",end-begin).put("cpuMs",cpuMs).put("bufferingMs",bufferingMs)
            .put("rendered",buffers).put("dropped",if(dropped>=0 && n!=null)n.droppedBufferCount-dropped else -1)
            .put("pssStartKiB",pssBefore).put("pssEndKiB",withContext(Dispatchers.IO){Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss})
            .put("nativeHeapStart",heapBefore).put("nativeHeapEnd",Debug.getNativeHeapAllocatedSize())
            .put("start",before).put("end",after).put("physicalLongestFreezeMs",JSONObject.NULL)
    }
}
