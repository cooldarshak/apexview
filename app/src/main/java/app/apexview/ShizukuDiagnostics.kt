package app.apexview

import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit local opt-in; permission is never requested by a background capture.
 * Shell snapshots run only outside timed measurement windows. */
internal object ShizukuDiagnostics{
    private val main=Handler(Looper.getMainLooper())
    private const val REQUEST=7131
    @Volatile private var remote:IBinder?=null
    @Volatile private var enabled=false
    private val busy=AtomicBoolean(false)
    val operationActive get()=busy.get()
    @Volatile var traceActive=false
        private set
    private var ctx:Context?=null
    private var connection:ServiceConnection?=null
    private var args:Shizuku.UserServiceArgs?=null
    var status by mutableStateOf("Off · optional Shizuku diagnostics")
        private set
    val ready get()=enabled&&remote?.isBinderAlive==true
    private val permissionListener=Shizuku.OnRequestPermissionResultListener{code,result->
        main.post{if(code==REQUEST&&enabled){if(result==PackageManager.PERMISSION_GRANTED)connect()else{enabled=false;status="Shizuku permission denied"}}}
    }
    private val deadListener=Shizuku.OnBinderDeadListener{main.post{remote=null;enabled=false;status="Shizuku stopped; app logs still available"}}
    init{Shizuku.addRequestPermissionResultListener(permissionListener);Shizuku.addBinderDeadListener(deadListener)}
    fun enable(context:Context){
        ctx=context.applicationContext
        if(ready)return
        if(connection!=null)disable()
        enabled=true
        try{
            if(!Shizuku.pingBinder()||Shizuku.isPreV11()||Shizuku.getVersion()<13){enabled=false;status="Start Shizuku v13+ and retry";return}
            if(Shizuku.getUid()!=2000){enabled=false;status="Use Shizuku wireless-debugging (shell) mode";return}
            if(Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED)connect()
            else if(Shizuku.shouldShowRequestPermissionRationale()){enabled=false;status="Allow Pitwall in Shizuku, then retry"}
            else {status="Waiting for Shizuku permission";Shizuku.requestPermission(REQUEST)}
        }catch(e:Exception){enabled=false;status="Shizuku unavailable: ${e.javaClass.simpleName}"}
    }
    private fun connect(){
        val c=ctx?:return
        if(!enabled||connection!=null)return
        try{
            val service=Shizuku.UserServiceArgs(ComponentName(c,PitwallShellDiagnosticsService::class.java))
                .daemon(false).processNameSuffix("pitwall_diag").tag("pitwall-readonly-diag-v1").version(BuildConfig.VERSION_CODE)
            val link=object:ServiceConnection{
                override fun onServiceConnected(name:ComponentName,binder:IBinder){main.post{
                    if(connection===this&&enabled){remote=binder;status="Ready · enhanced system snapshots"}
                }}
                override fun onServiceDisconnected(name:ComponentName){main.post{
                    if(connection===this){remote=null;status="Shizuku service disconnected; app logs still available"}
                }}
            }
            args=service;connection=link;status="Connecting to Shizuku"
            Shizuku.bindUserService(service,link)
        }catch(e:Exception){disable();val detail=DiagnosticRedaction.redact(e.javaClass.simpleName+": "+e.message.orEmpty()).take(1000);status="Shizuku connection failed: $detail";DiagnosticLogs.append(c,"PLAN_J_SHIZUKU_CONNECTION_FAILURE $detail")}
    }
    fun disable(){
        enabled=false;remote=null
        val a=args;val c=connection;args=null;connection=null
        if(a!=null&&c!=null)runCatching{Shizuku.unbindUserService(a,c,true)}
        status="Off · app logs remain available"
    }
    private fun <T> call(binder:IBinder,code:Int,read:(Parcel)->T):T{
        val data=Parcel.obtain();val reply=Parcel.obtain()
        try{
            data.writeInterfaceToken(PitwallShellDiagnosticsService.DESCRIPTOR)
            check(binder.transact(code,data,reply,0));reply.readException();return read(reply)
        }finally{reply.recycle();data.recycle()}
    }
    fun snapshot(done:(Result<JSONObject>)->Unit):Boolean{
        val binder=remote?.takeIf{ready}?:return false
        if(!busy.compareAndSet(false,true))return false
        Thread({
            val result=runCatching{call(binder,PitwallShellDiagnosticsService.SNAPSHOT){JSONObject(checkNotNull(it.readString()))}}
            busy.set(false);done(result)
        },"PitwallShellSnapshot").apply{isDaemon=true;start()}
        return true
    }
    enum class TraceMode(val code:Int,val label:String,val seconds:Int){
        SYSTEM(PitwallShellDiagnosticsService.TRACE,"system",60),
        NATIVE(PitwallShellDiagnosticsService.NATIVE_TRACE,"native-allocations",90),
        JAVA(PitwallShellDiagnosticsService.JAVA_TRACE,"java-object-graph",25)
    }
    data class TraceOutcome(val mode:TraceMode,val saved:Boolean,val detail:String)
    var lastTraceOutcome by mutableStateOf<TraceOutcome?>(null)
        private set
    private data class TraceResult(val fd:ParcelFileDescriptor,val pid:Int,val start:Long,val end:Long,val producer:String)
    fun startTrace(context:Context,mode:TraceMode=TraceMode.SYSTEM):Boolean{
        val c=context.applicationContext
        if(!DiagnosticLogs.recording){status="Enable diagnostic logging before tracing";return false}
        val binder=remote?.takeIf{ready}
        if(binder==null){status="Enable Shizuku diagnostics first";return false}
        if(DiagnosticLogs.planJWindowBusy||!busy.compareAndSet(false,true)){status="Finish the active recording before tracing";return false}
        lastTraceOutcome=null
        traceActive=true;status="Recording ${mode.seconds}-second ${mode.label} trace"
        Thread({
            val result=runCatching{
                val trace=call(binder,mode.code){
                    val pid=it.readInt();val start=it.readLong();val end=it.readLong();val producer=checkNotNull(it.readString())
                    TraceResult(checkNotNull(it.readTypedObject(ParcelFileDescriptor.CREATOR)),pid,start,end,producer)
                }
                val fd=trace.fd
                if(trace.pid!=android.os.Process.myPid()||trace.end<=trace.start){fd.close();error("Trace identity mismatch")}
                val name="pitwall-${mode.label}-${System.currentTimeMillis()}.pftrace"
                val resolver=c.contentResolver
                val uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply{
                    put(MediaStore.MediaColumns.DISPLAY_NAME,name);put(MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream")
                    put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/Pitwall/");put(MediaStore.MediaColumns.IS_PENDING,1)
                })?:run{fd.close();error("Could not create trace file")}
                try{
                    val digest=MessageDigest.getInstance("SHA-256");var bytes=0L
                    ParcelFileDescriptor.AutoCloseInputStream(fd).use{input->
                        checkNotNull(resolver.openOutputStream(uri,"w")).use{output->
                            val buffer=ByteArray(64*1024)
                            while(true){val n=input.read(buffer);if(n<0)break;bytes+=n;check(bytes<=PitwallShellDiagnosticsService.TRACE_MAX);output.write(buffer,0,n);digest.update(buffer,0,n)}
                        }
                    }
                    check(bytes>0);check(resolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)>0)
                    val hash=digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
                    DiagnosticLogs.append(c,"PLAN_J_SYSTEM_TRACE mode=${mode.name} file=$name bytes=$bytes sha256=$hash pid=${trace.pid} startUptimeMs=${trace.start} endUptimeMs=${trace.end} producer=${trace.producer} sourceSha=${BuildConfig.SOURCE_SHA} qualification=TRACE_CAPTURE_NOT_VALIDATED")
                    name
                }catch(e:Exception){runCatching{fd.close()};resolver.delete(uri,null,null);throw e}
            }
            val detail=result.exceptionOrNull()?.let{DiagnosticRedaction.redact(it.javaClass.simpleName+": "+it.message.orEmpty()).replace('\n',' ').take(2400)}?:result.getOrThrow()
            if(result.isFailure)DiagnosticLogs.append(c,"PLAN_J_TRACE_FAILURE mode=${mode.name} detail=$detail")
            main.post{
                traceActive=false;busy.set(false)
                lastTraceOutcome=TraceOutcome(mode,result.isSuccess,detail)
                status=if(result.isSuccess)"${mode.label} trace saved in Download/Pitwall" else "${mode.label} trace failed: ${detail.take(180)}"
                Toast.makeText(c,status,Toast.LENGTH_LONG).show()
            }
        },"PitwallShellTrace").apply{isDaemon=true;start()}
        return true
    }
}
