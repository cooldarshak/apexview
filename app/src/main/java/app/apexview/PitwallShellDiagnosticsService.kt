package app.apexview

import android.content.Context
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import androidx.annotation.Keep
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Shizuku v13 UserService. No general shell or remote-control API. The only
 * callers are the installed Pitwall UID and Shizuku's shell destroy call. */
@Keep
class PitwallShellDiagnosticsService @Keep constructor(private val context:Context):Binder(){
    private val appUid=context.applicationInfo.uid
    private val pkg=BuildConfig.APPLICATION_ID
    init{check(context.packageName==pkg);check(android.os.Process.myUid()==2000);check(appUid!=2000&&appUid!=0)}
    @Synchronized override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean{
        if(code==IBinder.INTERFACE_TRANSACTION){reply?.writeString(DESCRIPTOR);return true}
        if(code==DESTROY){
            check(Binder.getCallingUid()==2000||Binder.getCallingUid()==appUid)
            android.os.Process.killProcess(android.os.Process.myPid());return true
        }
        if(code !in setOf(SNAPSHOT,TRACE,NATIVE_TRACE,JAVA_TRACE))return super.onTransact(code,data,reply,flags)
        check(Binder.getCallingUid()==appUid){"Unexpected diagnostics caller"}
        data.enforceInterface(DESCRIPTOR);check(data.dataAvail()==0)
        val out=checkNotNull(reply)
        val pid=Binder.getCallingPid();check(pid>0)
        val identity=runCommand(listOf("pidof",pkg),3)
        check(identity.exit==0&&identity.text.trim()==pid.toString()){"Pitwall process identity changed"}
        if(code==SNAPSHOT){
            val result=JSONArray()
            fun collect(name:String,cmd:List<String>,filter:((String)->String)?=null){
                val r=runCatching{runCommand(cmd,4,filter=filter)}.getOrElse{Result(-1,false,false,"UNAVAILABLE "+it.javaClass.simpleName+": "+it.message.orEmpty().take(500))}
                result.put(JSONObject().put("name",name).put("exit",r.exit).put("timeout",r.timeout)
                    .put("truncated",r.truncated).put("text",r.text))
            }
            collect("meminfo",listOf("dumpsys","meminfo",pkg))
            collect("gfxinfo",listOf("dumpsys","gfxinfo",pkg)){text->text.lineSequence().takeWhile{!it.contains("View hierarchy:")}.joinToString("\n")}
            collect("smaps_rollup",listOf("cat","/proc/$pid/smaps_rollup"))
            collect("system_memory",listOf("cat","/proc/meminfo"))
            collect("layers",listOf("dumpsys","SurfaceFlinger","--list")){it.lineSequence().filter{line->line.contains(pkg)}.joinToString("\n")}
            collect("thermal",listOf("dumpsys","thermalservice")){it.lineSequence().filter{line->line.contains("Temperature")||line.contains("Thermal Status",true)||line.contains("CoolingDevice")}.joinToString("\n")}
            collect("battery",listOf("dumpsys","battery"))
            collect("cpuinfo",listOf("dumpsys","cpuinfo")){it.lineSequence().filter{line->line.contains(pkg)||line.contains("TOTAL:")}.joinToString("\n")}
            for((name,prop) in listOf("model" to "ro.product.model","fingerprint" to "ro.build.fingerprint",
                "sdk" to "ro.build.version.sdk","abi" to "ro.product.cpu.abi","qemu" to "ro.kernel.qemu")){
                collect(name,listOf("getprop",prop))
            }
            val paths=runCommand(listOf("pm","path",pkg),3)
            val apk=paths.text.lineSequence().map{it.removePrefix("package:")}.singleOrNull{it.startsWith("/data/app/")&&it.endsWith("/base.apk")}
            if(apk!=null)collect("apk_sha256",listOf("sha256sum",apk))
            val payload=JSONObject().put("pid",pid).put("shellUid",android.os.Process.myUid())
                .put("elapsedMs",android.os.SystemClock.elapsedRealtime()).put("commands",result).toString()
            out.writeNoException();out.writeString(payload);return true
        }
        // Explicit, mutually exclusive profiling sessions; never dump raw
        // Java objects/field values or capture protected video/audio.
        val producer=when(code){NATIVE_TRACE->"android.heapprofd";JAVA_TRACE->"android.java_hprof";else->"linux.ftrace"}
        val query=runCommand(listOf("perfetto","--query"),8,filter={text->text.lineSequence().filter{it.contains(producer)}.joinToString("\n")})
        // Some producers start lazily. A query is diagnostic, not an admission gate.
        val queryEvidence="queryExit=${query.exit} producerListed=${query.text.contains(producer)}"
        val file=File("/data/misc/perfetto-traces","pitwall-diag-${java.util.UUID.randomUUID()}.pftrace")
        check(!file.exists()){"Trace output collision"}
        try{
            val config=when(code){
                NATIVE_TRACE->"""
                    buffers { size_kb: 32768 fill_policy: RING_BUFFER }
                    data_sources { config { name: "android.heapprofd" heapprofd_config {
                        process_cmdline: "$pkg" sampling_interval_bytes: 131072
                        shmem_size_bytes: 8388608 block_client: false
                        continuous_dump_config { dump_interval_ms: 10000 }
                    } } }
                    duration_ms: 90000 write_into_file: true file_write_period_ms: 5000
                    max_file_size_bytes: 67108864
                """.trimIndent()
                JAVA_TRACE->"""
                    buffers { size_kb: 32768 fill_policy: RING_BUFFER }
                    data_sources { config { name: "android.java_hprof" java_hprof_config {
                        process_cmdline: "$pkg" dump_smaps: true
                        continuous_dump_config { dump_phase_ms: 10000 dump_interval_ms: 10000 }
                    } } }
                    duration_ms: 25000 write_into_file: true file_write_period_ms: 5000
                    max_file_size_bytes: 67108864
                """.trimIndent()
                else->"""
                buffers { size_kb: 32768 fill_policy: RING_BUFFER }
                data_sources { config { name: "linux.ftrace" ftrace_config {
                    atrace_categories: "gfx" atrace_categories: "view" atrace_categories: "video"
                    atrace_categories: "dalvik" atrace_apps: "$pkg"
                    ftrace_events: "gpu_mem/gpu_mem_total" ftrace_events: "sched/sched_switch"
                    ftrace_events: "sched/sched_wakeup" ftrace_events: "kmem/rss_stat"
                } } }
                data_sources { config { name: "android.surfaceflinger.frametimeline" } }
                data_sources { config { name: "linux.process_stats" process_stats_config { proc_stats_poll_ms: 1000 } } }
                duration_ms: 60000
                write_into_file: true
                file_write_period_ms: 5000
                max_file_size_bytes: 67108864
            """.trimIndent()
            }
            val start=android.os.SystemClock.elapsedRealtime()
            val seconds=when(code){NATIVE_TRACE->105L;JAVA_TRACE->40L;else->75L}
            val result=runCommand(listOf("perfetto","--txt","-c","-","-o",file.absolutePath),seconds,config)
            val end=android.os.SystemClock.elapsedRealtime()
            check(result.exit==0&&!result.timeout&&file.length() in 1L..TRACE_MAX){"Perfetto $queryEvidence exit=${result.exit} timeout=${result.timeout} bytes=${file.length()} output=${result.text.take(1800)}"}
            val after=runCommand(listOf("pidof",pkg),3)
            check(after.exit==0&&after.text.trim()==pid.toString()){"Pitwall process changed during trace"}
            ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{fd->
                out.writeNoException();out.writeInt(pid);out.writeLong(start);out.writeLong(end);out.writeString(producer)
                out.writeTypedObject(fd,Parcelable.PARCELABLE_WRITE_RETURN_VALUE)
            }
            return true
        }finally{file.delete()}
    }
    private data class Result(val exit:Int,val timeout:Boolean,val truncated:Boolean,val text:String)
    private fun runCommand(args:List<String>,seconds:Long,input:String?=null,filter:((String)->String)?=null):Result{
        val process=ProcessBuilder(args).redirectErrorStream(true).start()
        val captured=AtomicReference<Pair<String,Boolean>?>(null)
        val reader=Thread({
            try{
                val bytes=ByteArrayOutputStream();val buffer=ByteArray(4096);var truncated=false
                process.inputStream.use{stream->while(true){
                    val n=stream.read(buffer);if(n<0)break
                    val count=minOf(n,((if(filter!=null)FILTER_INPUT_LIMIT else OUTPUT_LIMIT)-bytes.size()).coerceAtLeast(0))
                    if(count>0)bytes.write(buffer,0,count)
                    if(count<n)truncated=true
                }}
                val raw=bytes.toString("UTF-8")
                val selected=filter?.invoke(raw)?:raw
                captured.set(selected.take(OUTPUT_LIMIT) to (truncated||selected.length>OUTPUT_LIMIT))
            }catch(_:Exception){captured.set("OUTPUT_READ_FAILED" to true)}
        },"PitwallShellRead").apply{isDaemon=true;start()}
        try{
            process.outputStream.use{stream->if(input!=null)stream.write(input.toByteArray(Charsets.UTF_8))}
            val done=process.waitFor(seconds,TimeUnit.SECONDS)
            if(!done)process.destroyForcibly()
            reader.join(1000)
            val result=captured.get()?: ("OUTPUT_NOT_COMPLETE" to true)
            return Result(if(done)process.exitValue()else -1,!done,result.second,result.first)
        }finally{process.destroyForcibly();runCatching{process.inputStream.close()}}
    }
    companion object{
        internal const val DESCRIPTOR="app.apexview.PitwallShellDiagnostics.v1"
        internal const val SNAPSHOT=IBinder.FIRST_CALL_TRANSACTION
        internal const val TRACE=IBinder.FIRST_CALL_TRANSACTION+1
        internal const val NATIVE_TRACE=IBinder.FIRST_CALL_TRANSACTION+2
        internal const val JAVA_TRACE=IBinder.FIRST_CALL_TRANSACTION+3
        private const val DESTROY=16777115
        private const val OUTPUT_LIMIT=24*1024
        private const val FILTER_INPUT_LIMIT=512*1024
        internal const val TRACE_MAX=64L*1024*1024
    }
}
