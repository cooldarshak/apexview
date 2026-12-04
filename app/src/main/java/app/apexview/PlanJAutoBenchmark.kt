package app.apexview

import android.content.Context
import android.content.ContentValues
import android.provider.MediaStore
import android.os.BatteryManager
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray

/** Foreground-only, explicit opt-in. Reuses production playback and diagnostic
 * entry points, never a synthetic renderer or an arbitrary shell command. */
internal object PlanJAutoBenchmark {
    var request by mutableStateOf(0L)
        private set
    var running by mutableStateOf(false)
        private set
    var status by mutableStateOf("Idle")
        private set
    private var stopRequested=false
    private const val MIN_FREE=2L*1024*1024*1024
    private const val STAGE_FREE=256L*1024*1024
    private class Stop(message:String):Exception(message)
    private class StageFailure(message:String):Exception(message)
    fun start(app:AppState,context:Context){
        if(running)return
        val reason=when{
            app.isTv||app.isLive||app.tiles.any{it.feed.player.isCurrentMediaItemLive}->"Use a recorded race replay, not live playback"
            app.tiles.isEmpty()||!app.playing->"Start the selected feeds first"
            app.tiles.map{it.contentId}.distinct().size!=1->"Select feeds from one replay"
            app.durationMs<PlanJAutoSchedule.minimumReplayMs->"Replay must extend beyond 1:06:30"
            app.decoderMode.name!="SINGLE"||!app.settings.nativeRustStitching||app.playbackSpeed!=1f->"Select single decoder, Rust, and 1x playback"
            !app.towerOpen||app.mapMode!=MapMode.TRACK||app.timing==null->"Enable the track map and timing tower first"
            app.castingActive||app.inPip||app.externalDisplayActive->"Use local full-screen playback"
            !DiagnosticLogs.recording->"Enable diagnostic logging first"
            DiagnosticLogs.planJWindowBusy||ShizukuDiagnostics.operationActive->"Finish the existing recording first"
            runCatching{StatFs(context.filesDir.absolutePath).availableBytes<MIN_FREE}.getOrDefault(true)->"Free at least 2 GiB of storage"
            else->null
        }
        if(reason!=null){status=reason;Toast.makeText(context,reason,Toast.LENGTH_LONG).show();return}
        stopRequested=false;running=true;status="Preparing automated benchmark"
        request++
        app.layoutSheetOpen=false;app.chromeVisible=false
        if(!ShizukuDiagnostics.ready)ShizukuDiagnostics.enable(context)
    }
    fun stop(){if(running){stopRequested=true;status="Stopping; current diagnostic will finish or be cancelled"}}
    private fun signature(app:AppState):String=buildString{
        append(app.layoutMode);append('|');append(app.mapMode);append('|');append(app.towerOpen)
        append('|');append(app.mapOpacity);append('|');append(app.towerOpacity);append('|');append(app.radioOpen)
        val m=app.activeMapPanel;val t=app.towerSpot
        append("|map=${m.x},${m.y},${m.w},${m.h}|tower=${t.x},${t.y},${t.w},${t.h}")
        for(tile in app.tiles){
            append("|${tile.contentId}:${tile.channel.channelId}:${app.settings.videoQualityForFeed(tile.feed.sourceStream.profileLabel)}:${tile.x},${tile.y},${tile.w},${tile.h}")
        }
    }
    suspend fun execute(app:AppState,view:View){
        if(!running)return
        val context=view.context.applicationContext
        val original=app.settings.planJSelection
        val runId="${android.os.Process.myPid()}-${SystemClock.elapsedRealtime()}"
        val power=context.getSystemService(PowerManager::class.java)
        val battery=context.getSystemService(BatteryManager::class.java)
        var attempted=0;var saved=0;var failures=0
        var finish="COMPLETED"
        var currentProfile="none";var currentStep="none"
        var expectedSignature=""
        var currentCapture:String?=null
        var nextHealthCheck=0L
        val results=JSONArray()
        fun event(kind:String,vararg fields:Pair<String,Any?>){
            val o=JSONObject().put("kind",kind).put("runId",runId).put("uptimeMs",SystemClock.elapsedRealtime())
                .put("profile",currentProfile).put("step",currentStep).put("sourceSha",BuildConfig.SOURCE_SHA)
            fields.forEach{(k,v)->o.put(k,v?:JSONObject.NULL)}
            if(kind in setOf("BEGIN","STEP_END","PROFILE_SKIPPED","END"))results.put(JSONObject(o.toString()))
            DiagnosticLogs.append(context,"PLAN_J_AUTO_$kind $o")
        }
        fun guard(checkLayout:Boolean=true){
            if(stopRequested)throw Stop("User stopped")
            if(!view.isAttachedToWindow||view.windowVisibility!=View.VISIBLE||app.inPip||app.castingActive||app.externalDisplayActive)throw Stop("Viewer left foreground")
            if(!DiagnosticLogs.recording)throw Stop("Diagnostic logging stopped")
            if(app.isLive||app.tiles.isEmpty()||!app.playing||app.playbackSpeed!=1f||app.decoderMode.name!="SINGLE"||!app.settings.nativeRustStitching)throw Stop("Playback workload changed")
            if(checkLayout&&signature(app)!=expectedSignature)throw Stop("Feeds, quality or layout changed")
            if(currentProfile!="none"&&app.settings.planJSelection.canonicalized().id!=currentProfile)throw Stop("Renderer changed manually")
            val now=SystemClock.elapsedRealtime()
            if(now>=nextHealthCheck){
                nextHealthCheck=now+5000L
                val level=battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                if(level!=null&&level in 0..15)throw Stop("Battery at or below 15%")
                if((power?.currentThermalStatus?:0)>=PowerManager.THERMAL_STATUS_CRITICAL)throw Stop("Device thermal status critical")
            }
        }
        suspend fun await(limitMs:Long,description:String,checkLayout:Boolean=true,predicate:()->Boolean){
            val until=SystemClock.elapsedRealtime()+limitMs
            while(true){
                guard(checkLayout)
                if(predicate())return
                if(SystemClock.elapsedRealtime()>=until)throw StageFailure(description)
                delay(250)
            }
        }
        fun active():Boolean{
            val line=PlanJRuntimeSnapshot.line
            return line.contains(" requested=$currentProfile ")&&
                (line.contains(" status=ACTIVATED ")||line.contains(" status=ORIGINAL "))&&
                line.contains(" scope=map+tower ")&&app.observedActiveVideoDecoders==1&&app.playing&&
                app.tiles.any{it.feed.activeVideoDecoderCount==1&&it.feed.player.isPlaying}
        }
        fun frames(owner:FeedPlayer)=owner.player.videoDecoderCounters?.renderedOutputBufferCount?:0
        suspend fun committedSeek(target:Long){
            val before=app.benchmarkSeekDispatch
            event("SEEK_REQUEST","targetMs" to target,"fromMs" to app.castFramePositionMs,"dispatchBefore" to before)
            app.seekTo(target)
            await(45_000L,"Committed replay seek or renderer activation timed out"){
                app.chromeVisible=false
                PlanJAutoSchedule.seekCommitted(before,app.benchmarkSeekDispatch,app.benchmarkSeekPending,app.castFramePositionMs,target,active())
            }
            event("SEEK_COMMITTED","targetMs" to target,"positionMs" to app.castFramePositionMs,"dispatch" to app.benchmarkSeekDispatch)
        }
        suspend fun settle(target:Long){
            committedSeek(target)
            val owner=checkNotNull(app.benchmarkPlaybackOwner)
            val initial=app.castFramePositionMs
            val initialFrames=frames(owner)
            val dispatch=app.benchmarkSeekDispatch
            await(20_000L,"Post-seek playback did not advance"){
                active()&&!app.benchmarkSeekPending&&app.benchmarkSeekDispatch==dispatch&&
                    app.benchmarkPlaybackOwner===owner&&PlanJAutoSchedule.progressed(initial,app.castFramePositionMs,initialFrames,frames(owner))
            }
            // Exclude decoder seek/renderer switch warmup from steady windows.
            val until=SystemClock.elapsedRealtime()+10_000L
            await(25_000L,"Renderer did not settle"){active()&&!app.benchmarkSeekPending&&app.benchmarkSeekDispatch==dispatch&&app.benchmarkPlaybackOwner===owner&&SystemClock.elapsedRealtime()>=until}
            event("READY","positionMs" to app.castFramePositionMs,"renderedFrames" to frames(owner),"dispatch" to dispatch)
        }
        suspend fun capture(step:PlanJAutoSchedule.Step):Pair<Boolean,String>{
            val mode=when(step){
                PlanJAutoSchedule.Step.NATIVE->ShizukuDiagnostics.TraceMode.NATIVE
                PlanJAutoSchedule.Step.JAVA->ShizukuDiagnostics.TraceMode.JAVA
                PlanJAutoSchedule.Step.SYSTEM->ShizukuDiagnostics.TraceMode.SYSTEM
                else->null
            }
            if(mode!=null){
                if(!ShizukuDiagnostics.ready)return false to "Shizuku unavailable; trace not attempted"
                if(!ShizukuDiagnostics.startTrace(context,mode))return false to ShizukuDiagnostics.status
                await((step.seconds+65)*1000L,"Trace completion timed out"){ShizukuDiagnostics.lastTraceOutcome?.mode==mode&&!ShizukuDiagnostics.operationActive}
                val result=checkNotNull(ShizukuDiagnostics.lastTraceOutcome)
                return result.saved to result.detail
            }
            val seek=step==PlanJAutoSchedule.Step.SEEK
            val accepted=if(seek)DiagnosticLogs.requestPlanJLifecycleWindow(app.settings.planJSelection) else DiagnosticLogs.requestPlanJWindow(step.seconds)
            if(!accepted)return false to "Capture request rejected"
            await(150_000L,"Capture did not start"){DiagnosticLogs.activePlanJWindowId!=null||DiagnosticLogs.planJWindowOutcome!=null}
            currentCapture=DiagnosticLogs.activePlanJWindowId
            event("CAPTURE", "captureId" to currentCapture)
            if(seek&&currentCapture!=null){
                // Exercise an actual production seek only after the lifecycle
                // window starts. This is not a cold process startup measurement.
                val target=PlanJAutoSchedule.ANCHOR_MS+60_000L
                event("SEEK","targetMs" to target,"fromMs" to app.castFramePositionMs)
                committedSeek(target)
                event("SEEK_RECOVERED","positionMs" to app.castFramePositionMs)
            }
            var interrupted=false
            await((step.seconds+120)*1000L,"Capture completion timed out"){
                if(seek&&!app.layoutSheetOpen)app.chromeVisible=false
                if(app.layoutSheetOpen||(!seek&&app.chromeVisible))interrupted=true
                DiagnosticLogs.planJWindowOutcome!=null&&!DiagnosticLogs.planJWindowBusy
            }
            val result=checkNotNull(DiagnosticLogs.planJWindowOutcome)
            return (result.saved&&!interrupted) to (result.detail+if(interrupted)" · controls opened during capture; unqualified" else "")
        }
        try{
            // Permission dialog is allowed before any timed window.
            val deadline=SystemClock.elapsedRealtime()+60_000L
            while(!ShizukuDiagnostics.ready&&SystemClock.elapsedRealtime()<deadline&&!stopRequested)delay(500)
            expectedSignature=signature(app)
            guard()
            event("BEGIN","anchorMs" to PlanJAutoSchedule.ANCHOR_MS,"profiles" to PlanJAutoSchedule.profiles.joinToString(","){it.id},
                "layout" to expectedSignature,"shizukuReady" to ShizukuDiagnostics.ready,
                "batteryPercent" to battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
            val profiles=PlanJAutoSchedule.profiles
            for((index,profile) in profiles.withIndex()){
                guard()
                currentProfile=profile.id;currentStep="activation"
                status="${index+1}/${profiles.size} · ${profile.label}: activating"
                check(app.settings.applyPlanJSelection(PlanJSelection(profile.id)))
                event("PROFILE_BEGIN","name" to profile.label)
                try{settle(PlanJAutoSchedule.ANCHOR_MS)}catch(e:StageFailure){
                    event("PROFILE_SKIPPED","reason" to e.message,"actual" to PlanJRuntimeSnapshot.line)
                    failures+=PlanJAutoSchedule.steps.size;continue
                }
                for((stepIndex,step) in PlanJAutoSchedule.steps.withIndex()){
                    guard()
                    currentStep=step.name;currentCapture=null;attempted++
                    status="${index+1}/${profiles.size} · ${profile.label} · ${stepIndex+1}/${PlanJAutoSchedule.steps.size}: ${step.label}"
                    event("STEP_BEGIN","durationSeconds" to step.seconds)
                    var result:Pair<Boolean,String>
                    try{
                        if(StatFs(context.filesDir.absolutePath).availableBytes<STAGE_FREE)throw Stop("Storage running low")
                        // Activation already settled the first stage.
                        if(stepIndex!=0)settle(PlanJAutoSchedule.ANCHOR_MS)
                        if(step==PlanJAutoSchedule.Step.ENDURANCE){
                            // Prior profiling is deliberately separated by an
                            // additional quiet, trace-free minute.
                            val until=SystemClock.elapsedRealtime()+60_000L
                            await(75_000L,"Endurance warmup interrupted"){active()&&SystemClock.elapsedRealtime()>=until}
                            settle(PlanJAutoSchedule.ANCHOR_MS)
                        }
                        result=capture(step)
                        if(!active()&&step!=PlanJAutoSchedule.Step.SEEK)result=false to "Renderer/playback no longer active; "+result.second
                    }catch(e:StageFailure){
                        result=false to (e.message?:"Stage failed")
                        if(DiagnosticLogs.planJWindowBusy)DiagnosticLogs.requestPlanJWindow(0)
                        // Never overlap a timed capture with a still-running trace.
                        await(120_000L,"Previous diagnostics did not retire"){!ShizukuDiagnostics.operationActive&&!DiagnosticLogs.planJWindowBusy}
                    }
                    if(result.first)saved++ else failures++
                    event("STEP_END","durationSeconds" to step.seconds,"saved" to result.first,"detail" to result.second,"captureId" to currentCapture,"positionMs" to app.castFramePositionMs,
                        "thermal" to power?.currentThermalStatus,"batteryPercent" to battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
                        "qualification" to if(result.first)"SAVED_NOT_RANKED" else "FAILED_NOT_RANKED")
                    withContext(Dispatchers.IO){check(DiagnosticLogs.flushBenchmark(context)){"Benchmark log flush failed"}}
                }
                event("PROFILE_END")
            }
        }catch(e:Stop){finish="STOPPED: "+e.message}
        catch(e:CancellationException){finish="INTERRUPTED: viewer closed";throw e}
        catch(e:Exception){finish="FAILED: "+DiagnosticRedaction.redact(e.message.orEmpty()).take(250)}
        finally{
            if(DiagnosticLogs.planJWindowBusy)DiagnosticLogs.requestPlanJWindow(0)
            // A trace already issued to Shizuku is bounded and may finish
            // after a stop; it must not be treated as a qualified step.
            event("END","status" to finish,"attempted" to attempted,"saved" to saved,"failedOrSkipped" to failures)
            app.settings.applyPlanJSelection(original)
            val summary=JSONObject().put("schema",1).put("runId",runId).put("status",finish)
                .put("sourceSha",BuildConfig.SOURCE_SHA).put("expectedSteps",PlanJAutoSchedule.profiles.size*PlanJAutoSchedule.steps.size)
                .put("attempted",attempted).put("saved",saved).put("failedOrSkipped",failures).put("records",results)
            withContext(kotlinx.coroutines.NonCancellable){
                val exports=withContext(Dispatchers.IO){
                    val flushed=DiagnosticLogs.flushBenchmark(context)
                    val exported=runCatching{saveSummary(context,runId,summary)}.getOrNull()
                    flushed to exported
                }
                status="$finish · $saved saved, $failures failed/skipped"
                status+=if(exports.first&&exports.second!=null)" · summary saved in Download/Pitwall" else " · final export incomplete"
                running=false
                Toast.makeText(context,status,Toast.LENGTH_LONG).show()
            }
        }
    }
    private fun saveSummary(context:Context,id:String,summary:JSONObject):String{
        val name="pitwall-auto-$id.json"
        val resolver=context.contentResolver
        val uri=checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.MediaColumns.DISPLAY_NAME,name)
            put(MediaStore.MediaColumns.MIME_TYPE,"application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/Pitwall/")
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }))
        try{
            checkNotNull(resolver.openOutputStream(uri,"w")).use{it.write(summary.toString(2).toByteArray(Charsets.UTF_8))}
            check(resolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)>0)
            return name
        }catch(e:Exception){resolver.delete(uri,null,null);throw e}
    }
}
