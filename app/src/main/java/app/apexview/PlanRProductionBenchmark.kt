package app.apexview

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.view.View
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Real local replay, using the same app, offers, DRM, sources and decoder.
 * One factor at a time. No external URLs, synthetic video, or second player. */
internal object PlanRProductionBenchmark {
    private const val WINDOW_MS=60_000L
    var profile by mutableStateOf(PlanRProductionProfile.STANDARD)
        private set
    var request by mutableStateOf(0L)
        private set
    var running by mutableStateOf(false)
        private set
    var status by mutableStateOf("Idle")
        private set
    private var stopRequested=false
    private var observeOnly=false
    private var observeWithTrace=false

    fun selectManual(app:AppState,value:PlanRProductionProfile){
        if(running||PlanJAutoBenchmark.running||!app.settings.diagnosticLogging)return
        if(DiagnosticLogs.planJWindowBusy||ShizukuDiagnostics.operationActive){
            status="Finish the existing diagnostic capture first";return
        }
        PlanRProduction.current?.let{android.util.Log.i("PitwallPlanR","PLAN_R_MANUAL_END ${it.snapshot()}")}
        profile=value
        if(value==PlanRProductionProfile.STANDARD){
            PlanRProduction.reset()
            PlanRMediaTransport.retireHttp3()
            PlanRMediaTransport.retireNative()
        }else{
            PlanRProduction.select(value)
            if(value!=PlanRProductionProfile.HTTP3)PlanRMediaTransport.retireHttp3()
            if(value.rustProtocol==0)PlanRMediaTransport.retireNative()
        }
        status="Selected: ${value.title}. Applies to new eligible media work; restart replay for a matched startup."
    }
    suspend fun prepareManualHttp3(context:Context){
        val selected=profile
        if(running)return
        if(selected.rustProtocol>0){
            val ready=withContext(Dispatchers.IO){PlanRMediaTransport.prepareNative(selected)}
            if(!running&&profile==selected)status=if(ready)"Native Rust transport ready; actual protocol is recorded" else "Native Rust provider unavailable; fallback is not evidence"
            return
        }
        if(selected!=PlanRProductionProfile.HTTP3)return
        val ready=withContext(Dispatchers.IO){PlanRMediaTransport.prepareHttp3(context)}
        if(!running&&profile==selected)
            status=if(ready)"HTTP/3 candidate ready; actual negotiated protocol is recorded" else
                "HTTP/3 provider unavailable; standard transport fallback is not HTTP/3 evidence"
    }
    fun disable(){
        if(running)stopRequested=true
        PlanRProduction.reset();profile=PlanRProductionProfile.STANDARD
        PlanRMediaTransport.retireHttp3()
        PlanRMediaTransport.retireNative()
    }
    fun stop(){if(running){stopRequested=true;status="Stopping after current safe playback action"}}
    fun start(app:AppState){
        if(running)return
        val reason=when{
            !app.settings.diagnosticLogging||!DiagnosticLogs.recording->"Enable diagnostic logging first"
            PlanJAutoBenchmark.running||DiagnosticLogs.planJWindowBusy||ShizukuDiagnostics.operationActive->"Finish existing benchmark or trace first"
            app.tiles.isEmpty()||!app.playing->"Start the replay and select feeds first"
            app.isLive||app.tiles.any{it.feed.player.isCurrentMediaItemLive}->"Automatic matched startup requires a recorded replay"
            app.tiles.map{it.contentId}.distinct().size!=1->"Choose feeds from the same replay"
            app.durationMs<120_000L->"Choose a replay at least two minutes long"
            app.decoderMode.name!="SINGLE"||app.playbackSpeed!=1f||!app.settings.nativeRustStitching->"Select one decoder, Rust and 1x"
            app.castingActive||app.inPip||app.externalDisplayActive->"Use local full-screen phone or TV playback"
            app.planRPreparationActive->"Finish the current playback preparation first"
            else->null
        }
        if(reason!=null){status=reason;return}
        disable();stopRequested=false;running=true
        observeOnly=false;observeWithTrace=false
        status="Preparing matched production replay"
        request++;app.layoutSheetOpen=false;app.chromeVisible=false
    }

    /** Live/Cast observation is explicitly not a matched repeated replay trial.
     * It changes no playback state and accepts real user actions during capture. */
    fun startObservation(app:AppState,systemTrace:Boolean=false){
        if(running)return
        val reason=when{
            !app.settings.diagnosticLogging||!DiagnosticLogs.recording->"Enable diagnostic logging first"
            app.tiles.isEmpty()->"Start actual playback first"
            PlanJAutoBenchmark.running||DiagnosticLogs.planJWindowBusy||ShizukuDiagnostics.operationActive->"Finish the existing diagnostic recording first"
            systemTrace&&!ShizukuDiagnostics.ready->"Enable Shizuku diagnostics first"
            else->null
        }
        if(reason!=null){status=reason;return}
        stopRequested=false;observeOnly=true;observeWithTrace=systemTrace;running=true
        status="Observing real playback and transitions"
        request++;app.layoutSheetOpen=false;app.chromeVisible=false
    }

    private class Stopped(message:String):Exception(message)
    private class StageTimeout(message:String):Exception(message)
    private data class DeviceSample(val elapsed:Long,val cpu:Long,val pss:Long,val energyNwh:Long,
                                    val currentUa:Int,val voltageMv:Int,val temperatureTenths:Int,val thermal:Int,
                                    val evidence:JSONObject){
        fun json()=JSONObject().put("elapsedMs",elapsed).put("processCpuMs",cpu).put("pssKiB",pss)
            .put("energyNwh",energyNwh.takeUnless{it==Long.MIN_VALUE}?:JSONObject.NULL)
            .put("currentUa",currentUa.takeUnless{it==Int.MIN_VALUE}?:JSONObject.NULL)
            .put("voltageMv",voltageMv.takeIf{it>0}?:JSONObject.NULL)
            .put("batteryTemperatureTenthsC",temperatureTenths.takeUnless{it==Int.MIN_VALUE}?:JSONObject.NULL)
            .put("thermalStatus",thermal)
            .put("signedBatteryPowerMw",if(currentUa!=Int.MIN_VALUE&&voltageMv>0)
                currentUa.toDouble()*voltageMv/1_000_000.0 else JSONObject.NULL)
            .put("deviceEvidence",evidence)
    }
    private suspend fun sample(context:Context,fullOwnership:Boolean=false):DeviceSample=withContext(Dispatchers.IO){
        val battery=context.getSystemService(BatteryManager::class.java)
        val sticky=runCatching{context.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))}.getOrNull()
        val memory=runCatching{Debug.MemoryInfo().also{Debug.getMemoryInfo(it)}}.getOrNull()
        val runtime=Runtime.getRuntime()
        val net=runCatching{
            val cm=context.getSystemService(android.net.ConnectivityManager::class.java)
            cm?.getNetworkCapabilities(cm.activeNetwork)
        }.getOrNull()
        val transports=JSONArray()
        if(net!=null)for((type,name) in listOf(
            android.net.NetworkCapabilities.TRANSPORT_WIFI to "WIFI",
            android.net.NetworkCapabilities.TRANSPORT_CELLULAR to "CELLULAR",
            android.net.NetworkCapabilities.TRANSPORT_ETHERNET to "ETHERNET",
            android.net.NetworkCapabilities.TRANSPORT_VPN to "VPN")){
            if(net.hasTransport(type))transports.put(name)
        }
        val evidence=JSONObject()
            .put("javaUsedBytes",runtime.totalMemory()-runtime.freeMemory())
            .put("javaCommittedBytes",runtime.totalMemory())
            .put("nativeHeapBytes",runCatching{Debug.getNativeHeapAllocatedSize()}.getOrNull()?:JSONObject.NULL)
            .put("graphicsPssKiB",memory?.getMemoryStat("summary.graphics")?.toLongOrNull()?:JSONObject.NULL)
            .put("javaHeapPssKiB",memory?.getMemoryStat("summary.java-heap")?.toLongOrNull()?:JSONObject.NULL)
            .put("nativeHeapPssKiB",memory?.getMemoryStat("summary.native-heap")?.toLongOrNull()?:JSONObject.NULL)
            .put("networkTransports",if(net==null)JSONObject.NULL else transports)
            .put("networkValidated",net?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)?:JSONObject.NULL)
            .put("batteryPlugged",sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1)?:-1)
            .put("batteryStatus",sticky?.getIntExtra(BatteryManager.EXTRA_STATUS,-1)?:-1)
            .put("brightnessSetting",runCatching{android.provider.Settings.System.getInt(
                context.contentResolver,android.provider.Settings.System.SCREEN_BRIGHTNESS,-1)}.getOrDefault(-1))
            .put("brightnessMode",runCatching{android.provider.Settings.System.getInt(
                context.contentResolver,android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,-1)}.getOrDefault(-1))
            .put("displayRefreshHz",runCatching{context.getSystemService(android.hardware.display.DisplayManager::class.java)
                ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.refreshRate?.takeIf{it.isFinite()&&it>0f}}.getOrNull()?:JSONObject.NULL)
            .put("gpuExecution","NOT_MEASURED")
            .put("batteryScope","DEVICE_COUNTER_NOT_APP_ATTRIBUTION")
        if(fullOwnership){
            // Endpoint inventory, not a high-frequency fd scan. PSS and
            // backing capacities overlap and must never be summed.
            evidence.put("ownership",runCatching{ProcessMemoryDiagnostic.sample(context)}.getOrNull()?:JSONObject.NULL)
        }
        DeviceSample(SystemClock.elapsedRealtime(),Process.getElapsedCpuTime(),
            memory?.totalPss?.toLong()?:-1L,
            runCatching{battery?.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)?:Long.MIN_VALUE}.getOrDefault(Long.MIN_VALUE),
            runCatching{battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)?:Int.MIN_VALUE}.getOrDefault(Int.MIN_VALUE),
            sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1)?:-1,
            sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Int.MIN_VALUE)?:Int.MIN_VALUE,
            runCatching{context.getSystemService(PowerManager::class.java)?.currentThermalStatus?:-1}.getOrDefault(-1),evidence)
    }
    private fun signature(app:AppState)=listOf(
        app.tiles.joinToString("|"){"${it.id}:${it.contentId}:${it.feed.sourceStream.profileLabel}:${app.settings.videoQualityForFeed(it.feed.sourceStream.profileLabel)}:${it.audible}"},
        app.settings.planJSelection.canonicalized().id,app.layoutMode,app.towerOpen,app.mapMode,app.settings.softwareDrm,
        app.settings.nativeRustStitching,app.settings.subtitles,app.settings.captionLanguage,app.settings.commentary,
        app.settings.platform,app.isTv).joinToString(";")

    suspend fun execute(app:AppState,view:View){
        if(!running)return
        if(observeOnly){executeObservation(app,view);return}
        val context=view.context.applicationContext
        val identity=signature(app)
        val original=app.castFramePositionMs
        val anchor=minOf(3_600_000L,(app.durationMs-90_000L).coerceAtLeast(0L))
        val initialFeeds=app.tiles.size
        val runId=SystemClock.elapsedRealtime()
        val rows=JSONArray()
        var finish="COMPLETE"
        var pausedByRunner=false
        var completedNormally=false
        val modes=if(initialFeeds==1)PlanRProductionProfile.entries.filter{it==PlanRProductionProfile.STANDARD||it.transportTrial}
            else PlanRProductionProfile.entries
        val attempted=mutableSetOf<String>()
        val report=JSONObject().put("schema",1).put("run",runId).put("sourceSha",BuildConfig.SOURCE_SHA)
            .put("device",Build.FINGERPRINT).put("tv",app.isTv).put("feeds",initialFeeds)
            .put("anchorMs",anchor).put("windowMs",WINDOW_MS).put("workload",identity)
            .put("physicalPresentation","NOT_MEASURED_BY_CODEC_CALLBACK")
            .put("startupPercentileQualified",false).put("stages",rows)
        fun guard(allowPaused:Boolean=false){
            if(stopRequested||!app.settings.diagnosticLogging||!DiagnosticLogs.recording||!view.isShown||
                app.inPip||app.castingActive||app.externalDisplayActive||app.isLive||app.playbackSpeed!=1f||
                app.decoderMode.name!="SINGLE"||signature(app)!=identity||(!allowPaused&&!app.playing))
                throw Stopped("Playback, workload or diagnostics changed")
        }
        suspend fun awaitReady(limit:Long,description:String,predicate:()->Boolean){
            val end=SystemClock.elapsedRealtime()+limit
            while(true){
                guard()
                if(predicate())return
                if(SystemClock.elapsedRealtime()>=end)throw StageTimeout(description)
                app.chromeVisible=false
                delay(40)
            }
        }
        fun publish(row:JSONObject){
            rows.put(row)
            attempted.add(row.optString("profile"))
            DiagnosticLogs.append(context,"PLAN_R_PROD_STAGE run=$runId $row")
        }
        fun counters(owner:FeedPlayer):Pair<Int,Int>{
            val c=owner.player.videoDecoderCounters
            return (c?.renderedOutputBufferCount?:-1) to (c?.droppedBufferCount?:-1)
        }
        fun counterDelta(start:Int,end:Int):Int =
            if(start>=0&&end>=start)end-start else -1
        fun routeIdentity(owner:FeedPlayer):String? {
            val format=owner.player.videoFormat?:return null
            if(format.width<=0||format.height<=0||format.sampleMimeType==null)return null
            val route=if(owner.archiveSceneSession!=null)"CLEAR_FINITE" else if(initialFeeds==1)"DIRECT" else "ROLLING"
            val actual=app.tiles.map{tile->
                val label=tile.feed.sourceStream.profileLabel
                val size=app.actualSourceRendition(label)?:return null
                if(size.first<=0||size.second<=0)return null
                "$label:${size.first}x${size.second}"
            }
            return "$route|${format.sampleMimeType}|${format.width}x${format.height}|${format.frameRate}|${actual.joinToString(",")}"
        }
        var baselineRoute:String?=null
        var baselineQualified=false
        try{
            PlanRMediaTransport.configure(context)
            DiagnosticLogs.append(context,"PLAN_R_PROD_BEGIN run=$runId source=${BuildConfig.SOURCE_SHA} feeds=$initialFeeds anchorMs=$anchor")
            for((index,mode) in modes.withIndex()){
                guard()
                status="${index+1}/${modes.size}: ${mode.title}"
                if(initialFeeds>1&&mode!=PlanRProductionProfile.STANDARD&&!mode.transportTrial&&
                    mode!=PlanRProductionProfile.NO_EARLY_INSPECTION&&
                    app.benchmarkPlaybackOwner?.archiveSceneSession==null){
                    publish(JSONObject().put("profile",mode.name).put("result","INAPPLICABLE")
                        .put("reason","Requires the verified finite clear archive compositor"))
                    continue
                }
                val trial=PlanRProduction.select(mode);profile=mode
                if(mode!=PlanRProductionProfile.HTTP3)PlanRMediaTransport.retireHttp3()
                if(mode.rustProtocol==0)PlanRMediaTransport.retireNative()
                if(mode.rustProtocol>0){
                    val providerStart=SystemClock.elapsedRealtime()
                    val ready=withContext(Dispatchers.IO){PlanRMediaTransport.prepareNative(mode)}
                    guard()
                    if(!ready){
                        publish(trial.snapshot().put("result","UNAVAILABLE").put("reason","Native Rust transport unavailable")
                            .put("providerSetupMs",SystemClock.elapsedRealtime()-providerStart))
                        continue
                    }
                }
                if(mode==PlanRProductionProfile.HTTP3){
                    val providerStart=SystemClock.elapsedRealtime()
                    val ready=withContext(Dispatchers.IO){PlanRMediaTransport.prepareHttp3(context)}
                    guard()
                    if(!ready){
                        publish(trial.snapshot().put("result","UNAVAILABLE").put("reason","No Cronet QUIC provider")
                            .put("providerSetupMs",SystemClock.elapsedRealtime()-providerStart))
                        continue
                    }
                }
                val beforeOwner=checkNotNull(app.benchmarkPlaybackOwner)
                val previousFrame=beforeOwner.planRFirstFrameSerial
                val previousHost=app.planRHostGeneration
                val started=SystemClock.elapsedRealtime()
                var row=JSONObject().put("profile",mode.name).put("result","INCOMPLETE")
                var overlayWindow:PlanROverlayEvidence.Window?=null
                try{
                    check(app.restartPlanRPlayback(anchor)){"Playback restart not admitted"}
                    app.chromeVisible=false
                    awaitReady(60_000L,"Real playback restart did not produce a new frame"){
                        val owner=app.benchmarkPlaybackOwner
                        owner!=null&&!app.planRPreparationActive&&owner.hasRenderedFirstFrame&&owner.player.isPlaying&&
                            owner.planRFirstFrameAtMs>=started&&app.observedActiveVideoDecoders==1&&
                            app.castFramePositionMs in (anchor-1000L)..(anchor+60_000L)&&
                            if(initialFeeds==1)owner===beforeOwner&&owner.planRFirstFrameSerial>previousFrame
                            else app.planRHostGeneration>previousHost&&owner.planRFirstFrameAtMs>=app.planRHostInstalledAtMs
                    }
                    val owner=checkNotNull(app.benchmarkPlaybackOwner)
                    val startupMs=(owner.planRFirstFrameAtMs-started).coerceAtLeast(0L)
                    val startupNetwork = trial.snapshot()
                    val format=owner.player.videoFormat
                    val route=if(owner.archiveSceneSession!=null)"CLEAR_FINITE" else if(initialFeeds==1)"DIRECT" else "ROLLING"
                    val routeAtStart=routeIdentity(owner)
                    if(mode==PlanRProductionProfile.STANDARD){
                        baselineRoute=routeAtStart
                        baselineQualified=false
                    }
                    val first=sample(context,true)
                    guard()
                    if(app.benchmarkPlaybackOwner!==owner||app.planRPreparationActive)
                        throw Stopped("Playback owner changed while collecting baseline")
                    overlayWindow=PlanROverlayEvidence.begin()
                    val startCounters=counters(owner)
                    val startPosition=app.castFramePositionMs
                    val dispatch=app.benchmarkSeekDispatch
                    val samples=JSONArray().put(first.json())
                    var bufferingMs=0L
                    var bufferEpisodes=0
                    var previousBuffering=owner.buffering
                    if(previousBuffering)bufferEpisodes++
                    var last=SystemClock.elapsedRealtime()
                    var stableRoute=true
                    var nextSample=last+5_000L
                    val steadyStarted=last
                    val end=steadyStarted+WINDOW_MS
                    while(SystemClock.elapsedRealtime()<end){
                        guard()
                        if(app.benchmarkPlaybackOwner!==owner||app.benchmarkSeekDispatch!=dispatch||app.planRPreparationActive)
                            throw Stopped("Playback owner or seek changed during measurement")
                        val now=SystemClock.elapsedRealtime()
                        if(routeIdentity(owner)!=routeAtStart)stableRoute=false
                        val buffering=owner.buffering
                        if(previousBuffering)bufferingMs+=now-last
                        if(buffering&&!previousBuffering)bufferEpisodes++
                        previousBuffering=buffering;last=now
                        if(now>=nextSample){samples.put(sample(context).json());nextSample=now+5_000L}
                        app.chromeVisible=false
                        delay(200)
                    }
                    // Seal actual playback counters at the same boundary as
                    // overlay work, before a potentially slow endpoint fd scan.
                    val steadyEnded=SystemClock.elapsedRealtime()
                    guard()
                    if(app.benchmarkPlaybackOwner!==owner||app.benchmarkSeekDispatch!=dispatch||app.planRPreparationActive)
                        throw Stopped("Playback changed at measurement boundary")
                    val overlays=PlanROverlayEvidence.end(checkNotNull(overlayWindow))
                    overlayWindow=null
                    if(previousBuffering)bufferingMs+=(steadyEnded-last).coerceAtLeast(0L)
                    if(routeIdentity(owner)!=routeAtStart)stableRoute=false
                    val finalCounters=counters(owner)
                    val finalPosition=app.castFramePositionMs
                    val steady=trial.snapshot()
                    val lastSample=sample(context,true);samples.put(lastSample.json())
                    guard()
                    if(app.benchmarkPlaybackOwner!==owner||app.benchmarkSeekDispatch!=dispatch||app.planRPreparationActive)
                        throw Stopped("Playback changed during endpoint inventory")
                    // A separate same-replay seek and buffered pause/resume
                    // are reported as readiness, not physical screen scanout.
                    val seekStart=SystemClock.elapsedRealtime()
                    val seekDispatch=app.benchmarkSeekDispatch
                    val seekTarget=(anchor+15_000L).coerceAtMost(app.durationMs-1_000L)
                    app.seekTo(seekTarget);app.chromeVisible=false
                    awaitReady(45_000L,"Replay seek did not become ready"){
                        val active=app.benchmarkPlaybackOwner
                        app.benchmarkSeekDispatch>seekDispatch&&!app.benchmarkSeekPending&&!app.planRPreparationActive&&
                            active?.player?.isPlaying==true&&app.castFramePositionMs in (seekTarget-1_000L)..(seekTarget+10_000L)
                    }
                    val seekReady=SystemClock.elapsedRealtime()-seekStart
                    app.togglePlay();pausedByRunner=true
                    delay(300);guard(allowPaused=true)
                    val resumeStart=SystemClock.elapsedRealtime()
                    app.togglePlay();pausedByRunner=false
                    awaitReady(15_000L,"Buffered resume did not become ready"){
                        app.benchmarkPlaybackOwner?.player?.isPlaying==true
                    }
                    val resumeReady=SystemClock.elapsedRealtime()-resumeStart
                    // Trial snapshots are cumulative, not disjoint windows.
                    // Record the boundary so startup and steady completions
                    // cannot be mistakenly pooled as independent evidence.
                    val steadyDelta = JSONObject()
                    for (key in listOf("opened", "closed", "complete", "partial", "failed", "bytes",
                        "protocolMatchedRequests", "protocolMatchedBytes", "protocolFallbackOrUnknown",
                        "nativeExactProofs", "progressiveExactProofs", "networkProgressiveProofs",
                        "networkEarlyPictures", "networkOverlapMs", "nativeFallbacks", "rangeAssemblies",
                        "rangeDeclined", "fetchGroups", "sourceCacheHits", "rollingGroups", "rollingEarlyInspectedFeeds")) {
                        steadyDelta.put(key, steady.optLong(key) - startupNetwork.optLong(key))
                    }
                    steadyDelta.put("inFlightAtStart", startupNetwork.optLong("inFlight"))
                        .put("inFlightAtEnd", steady.optLong("inFlight"))
                    row=trial.snapshot().put("startupNetwork",startupNetwork)
                        .put("steadyNetwork",steady).put("steadyNetworkIsCumulative",true)
                        .put("startupToSteadyCompletionDelta",steadyDelta)
                        .put("startupCodecFrameMs",startupMs)
                        .put("seekReadyMs",seekReady).put("resumeReadyMs",resumeReady).put("route",route)
                        .put("width",format?.width?:-1).put("height",format?.height?:-1)
                        .put("frameRate",format?.frameRate?:-1f)
                        .put("renderedBuffers",counterDelta(startCounters.first,finalCounters.first))
                        .put("droppedBuffers",counterDelta(startCounters.second,finalCounters.second))
                        .put("matchedRoute",baselineRoute!=null&&baselineRoute==routeAtStart&&stableRoute)
                        .put("routeIdentity",routeAtStart?:JSONObject.NULL).put("routeStable",stableRoute)
                        .put("overlayWork",overlays)
                        .put("steadyObservationMs",(steadyEnded-steadyStarted).coerceAtLeast(0L))
                        .put("deviceSampleIntervalMs",(lastSample.elapsed-first.elapsed).coerceAtLeast(0L))
                        .put("advancedMs",finalPosition-startPosition).put("bufferEpisodes",bufferEpisodes)
                        .put("bufferingMs",bufferingMs).put("systemSamples",samples)
                        .put("cpuMs",lastSample.cpu-first.cpu)
                        .put("energyMwh",if(first.energyNwh!=Long.MIN_VALUE&&lastSample.energyNwh!=Long.MIN_VALUE)
                            (first.energyNwh-lastSample.energyNwh)/1_000_000.0 else JSONObject.NULL)
                        .put("physicalPresentation","NOT_MEASURED")
                    val playbackStatus=PlanRBenchmarkQualification.playbackStatus(
                        steadyEnded-steadyStarted,finalPosition-startPosition,
                        counterDelta(startCounters.first,finalCounters.first))
                    row.put("playbackWindowStatus",playbackStatus?:"OBSERVED_ADVANCING")
                    val result=if(!row.optBoolean("matchedRoute"))"INCONCLUSIVE_ROUTE"
                        else if(playbackStatus!=null)playbackStatus
                        else if(mode!=PlanRProductionProfile.STANDARD&&!baselineQualified)"INCONCLUSIVE_BASELINE"
                        else when(mode){
                        PlanRProductionProfile.HTTP1,PlanRProductionProfile.HTTP2,PlanRProductionProfile.HTTP3,
                        PlanRProductionProfile.RUST_HTTP1,PlanRProductionProfile.RUST_HTTP2,PlanRProductionProfile.RUST_HTTP3->
                            if(steadyDelta.optLong("protocolMatchedRequests")>0&&row.optLong("protocolFallbackOrUnknown")==0L&&row.optLong("failed")==0L)
                                "MEASURED" else if(startupNetwork.optLong("protocolMatchedRequests")>0&&
                                    startupNetwork.optLong("protocolFallbackOrUnknown")==0L&&startupNetwork.optLong("failed")==0L)
                                    "MEASURED_STARTUP_ONLY" else "INCONCLUSIVE_PROTOCOL"
                        PlanRProductionProfile.FULL_RUST_PROOF->
                            if(steadyDelta.optLong("nativeExactProofs")>0&&row.optLong("nativeFallbacks")==0L)
                                "MEASURED" else if(startupNetwork.optLong("nativeExactProofs")>0&&row.optLong("nativeFallbacks")==0L)
                                    "MEASURED_STARTUP_ONLY" else "INCONCLUSIVE_NATIVE"
                        PlanRProductionProfile.PROGRESSIVE_NATIVE->when{
                            row.optLong("nativeFallbacks")>0L->"INCONCLUSIVE_NATIVE_FALLBACK"
                            steadyDelta.optLong("networkProgressiveProofs")>0L->"MEASURED_NETWORK_PREFIX"
                            startupNetwork.optLong("networkProgressiveProofs")>0L->"MEASURED_NETWORK_PREFIX_STARTUP_ONLY"
                            steadyDelta.optLong("progressiveExactProofs")>0L->"MEASURED_COMPLETE_INPUT_ONLY"
                            startupNetwork.optLong("progressiveExactProofs")>0L->"MEASURED_COMPLETE_INPUT_STARTUP_ONLY"
                            else->"INCONCLUSIVE_NATIVE"
                        }
                        PlanRProductionProfile.RANGE_2,PlanRProductionProfile.RANGE_4->
                            if(steadyDelta.optLong("rangeAssemblies")>0)"MEASURED_WITH_REPORTED_DECLINES"
                            else if(startupNetwork.optLong("rangeAssemblies")>0)"MEASURED_STARTUP_ONLY"
                            else "INCONCLUSIVE_RANGE"
                        PlanRProductionProfile.STANDARD->PlanRBenchmarkQualification.evidenceStatus(
                            steadyDelta.optLong("bytes"),startupNetwork.optLong("bytes"),"INCONCLUSIVE_CACHE")
                        PlanRProductionProfile.NO_EARLY_INSPECTION->PlanRBenchmarkQualification.evidenceStatus(
                            steadyDelta.optLong("fetchGroups")+steadyDelta.optLong("rollingGroups"),
                            startupNetwork.optLong("fetchGroups")+startupNetwork.optLong("rollingGroups"),"INCONCLUSIVE_CACHE")
                        else->PlanRBenchmarkQualification.evidenceStatus(
                            steadyDelta.optLong("fetchGroups"),startupNetwork.optLong("fetchGroups"),"INCONCLUSIVE_CACHE")
                    }
                    if(mode==PlanRProductionProfile.STANDARD)
                        baselineQualified=result=="MEASURED"
                    publish(row.put("result",result))
                }catch(error:Exception){
                    val incompleteOverlays=overlayWindow?.let{PlanROverlayEvidence.end(it)}
                    overlayWindow=null
                    publish(trial.snapshot().put("result","INCOMPLETE")
                        .put("partialOverlayWork",incompleteOverlays?:JSONObject.NULL)
                        .put("reason",if(error is Stopped||error is StageTimeout)error.message.orEmpty() else error.javaClass.simpleName))
                    if(error is CancellationException||error is Stopped)throw error
                    // A failed protocol/route is a result, not a reason to
                    // discard all later profiles. Restore normal playback,
                    // without continuing if the user changed the workload.
                    guard(allowPaused=pausedByRunner)
                    PlanRProduction.reset();profile=PlanRProductionProfile.STANDARD
                    PlanRMediaTransport.retireHttp3();PlanRMediaTransport.retireNative()
                    if(pausedByRunner&&!app.playing){app.togglePlay();pausedByRunner=false}
                    awaitReady(60_000L,"Previous stage did not retire safely"){!app.planRPreparationActive}
                    check(app.restartPlanRPlayback(anchor)){"Standard recovery restart not admitted"}
                    awaitReady(60_000L,"Standard playback recovery failed"){
                        val owner=app.benchmarkPlaybackOwner
                        owner!=null&&!app.planRPreparationActive&&owner.hasRenderedFirstFrame&&owner.player.isPlaying&&
                            app.observedActiveVideoDecoders==1&&app.castFramePositionMs in (anchor-1000L)..(anchor+60_000L)
                    }
                }finally{
                    overlayWindow?.let{PlanROverlayEvidence.end(it)}
                }
            }
            completedNormally=true
        }catch(cancelled:CancellationException){finish="CANCELLED";throw cancelled}
        catch(error:Exception){finish="PARTIAL: "+(if(error is Stopped)error.message else error.javaClass.simpleName).orEmpty()}
        finally{
            PlanRProduction.reset();profile=PlanRProductionProfile.STANDARD;PlanRMediaTransport.retireHttp3();PlanRMediaTransport.retireNative()
            if(pausedByRunner&&signature(app)==identity&&!app.playing)runCatching{app.togglePlay()}
            if(completedNormally&&signature(app)==identity&&!stopRequested)runCatching{app.seekTo(original)}
            running=false;stopRequested=false
            modes.filter{it.name !in attempted}.forEach{mode->
                rows.put(JSONObject().put("profile",mode.name).put("result","NOT_RUN").put("reason",finish))
            }
            report.put("result",finish).put("requestedProfiles",modes.size).put("reportedProfiles",rows.length())
            status=finish
            DiagnosticLogs.append(context,"PLAN_R_PROD_END run=$runId result=$finish stages=${rows.length()}")
            withContext(NonCancellable+Dispatchers.IO){
                val saved=runCatching{save(context,runId,report)}.isSuccess
                android.util.Log.i("PitwallPlanR","PLAN_R_PROD_REPORT run=$runId saved=$saved")
                runCatching{DiagnosticLogs.flushBenchmark(context)}
            }
        }
    }
    private suspend fun executeObservation(app:AppState,view:View){
        val context=view.context.applicationContext
        val runId=SystemClock.elapsedRealtime()
        val chosen=profile
        val trial=PlanRProduction.select(chosen)
        val frames=JSONArray();val device=JSONArray()
        val report=JSONObject().put("schema",2).put("kind","REAL_ROUTE_OBSERVATION")
            .put("run",runId).put("sourceSha",BuildConfig.SOURCE_SHA).put("device",Build.FINGERPRINT)
            .put("tv",app.isTv).put("profile",chosen.name).put("matchedReplay",false)
            .put("physicalPresentation","UNQUALIFIED_FRAME_TIMELINE_CORRELATION_REQUIRED")
            .put("startupPercentileQualified",false).put("samples",frames).put("systemSamples",device)
        var result="COMPLETE";var traceStarted=false
        var overlayWindow:PlanROverlayEvidence.Window?=null
        try{
            val ready=withContext(Dispatchers.IO){when{
                chosen.rustProtocol>0->PlanRMediaTransport.prepareNative(chosen)
                chosen==PlanRProductionProfile.HTTP3->PlanRMediaTransport.prepareHttp3(context)
                else->true
            }}
            report.put("providerReady",ready)
            if(stopRequested||!app.settings.diagnosticLogging)throw Stopped("Diagnostics changed")
            if(observeWithTrace)traceStarted=ShizukuDiagnostics.startTrace(context,ShizukuDiagnostics.TraceMode.SYSTEM)
            report.put("systemTraceRequested",observeWithTrace).put("systemTraceStarted",traceStarted)
            val begin=SystemClock.elapsedRealtime();val beginNs=System.nanoTime()
            DiagnosticLogs.append(context,"PLAN_R_OBSERVE_BEGIN run=$runId elapsedMs=$begin monoNs=$beginNs profile=${chosen.name} traceStarted=$traceStarted")
            overlayWindow=PlanROverlayEvidence.begin()
            val end=begin+WINDOW_MS;var nextSystem=begin
            while(SystemClock.elapsedRealtime()<end){
                if(stopRequested||!view.isShown||!app.settings.diagnosticLogging||!DiagnosticLogs.recording||profile!=chosen)
                    throw Stopped("Observation ended by user or lifecycle")
                val now=SystemClock.elapsedRealtime()
                frames.put(app.planRObservationFields().put("elapsedMs",now).put("monoNs",System.nanoTime()).put("workload",signature(app)))
                if(now>=nextSystem){device.put(sample(context).json());nextSystem=now+5_000L}
                status="Observing actual playback: ${(now-begin)/1000}/60 seconds"
                delay(250L)
            }
        }catch(error:CancellationException){result="CANCELLED";throw error}
        catch(error:Exception){result=if(error is Stopped)"PARTIAL" else "FAILED_"+error.javaClass.simpleName}
        finally{
            overlayWindow?.let{report.put("overlayWork",PlanROverlayEvidence.end(it))}
            if(traceStarted&&result!="COMPLETE"&&ShizukuDiagnostics.traceActive)ShizukuDiagnostics.cancelTrace()
            val finalNow=SystemClock.elapsedRealtime()
            report.put("result",result).put("endElapsedMs",finalNow).put("network",trial.snapshot())
                .put("traceState",if(traceStarted)"SEPARATE_SHIZUKU_EXPORT" else "NOT_STARTED")
            if(PlanRProduction.current===trial){
                if(chosen==PlanRProductionProfile.STANDARD)PlanRProduction.reset()
                else PlanRProduction.select(chosen)
            }
            DiagnosticLogs.append(context,"PLAN_R_OBSERVE_END run=$runId elapsedMs=$finalNow result=$result samples=${frames.length()}")
            running=false;stopRequested=false;observeOnly=false;observeWithTrace=false
            status="Observation $result"
            withContext(NonCancellable+Dispatchers.IO){
                val saved=runCatching{save(context,runId,report)}.isSuccess
                android.util.Log.i("PitwallPlanR","PLAN_R_OBSERVE_REPORT run=$runId saved=$saved")
                runCatching{DiagnosticLogs.flushBenchmark(context)}
            }
        }
    }
    private fun save(context:Context,run:Long,report:JSONObject){
        val resolver=context.contentResolver
        val uri=checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.MediaColumns.DISPLAY_NAME,"pitwall-plan-r-$run.json")
            put(MediaStore.MediaColumns.MIME_TYPE,"application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/Pitwall/Benchmark/PlanR/")
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }))
        try{
            checkNotNull(resolver.openOutputStream(uri,"w")).use{it.write(report.toString(2).toByteArray(Charsets.UTF_8))}
            resolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)
        }catch(error:Exception){resolver.delete(uri,null,null);throw error}
    }
}
