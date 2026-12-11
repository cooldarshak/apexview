package app.grandvisor.tiled

import app.grandvisor.DiagnosticLogs
import app.grandvisor.NativeSessionShadow

/** One bounded independently modeled LRU/expiry membership index. Never
 * retains a media body, raw authorization or any source ID outside Kotlin. */
internal class MetadataIndexShadow(private val backend:Backend=JniBackend):AutoCloseable {
    companion object { @Volatile var candidateEnabled=false }
    internal interface Backend {
        fun open():Long
        fun command(handle:Long,op:Int,kind:Int,key:Long,scope:Long,at:Long,weight:Long,flags:Int,ids:LongArray):Int
        fun close(handle:Long):Boolean
    }
    private object JniBackend:Backend {
        override fun open()=NativeSessionShadow.nativeMetadataIndexOpen(NativeSessionShadow.VERSION)
        override fun command(handle:Long,op:Int,kind:Int,key:Long,scope:Long,at:Long,weight:Long,flags:Int,ids:LongArray):Int{
            val start=app.grandvisor.PlanA2ActivationEvidence.boundaryStart()
            val result=NativeSessionShadow.nativeMetadataIndexCommand(NativeSessionShadow.VERSION,handle,op,kind,key,scope,at,weight,flags,ids)
            app.grandvisor.PlanA2ActivationEvidence.boundaryFinish(app.grandvisor.PlanA2ActivationEvidence.BoundaryOp.INDEX_JNI,
                start,result in 1..3,56L+ids.size*8L,4L)
            return result
        }
        override fun close(handle:Long)=NativeSessionShadow.nativeMetadataIndexClose(NativeSessionShadow.VERSION,handle)==1
    }
    private val trace=ArchiveModelTrace("INDEX")
    private val keys=HashMap<Any,Long>()
    private val scopes=HashMap<Any,Long>()
    private var serial=0L
    private var handle=try{backend.open()}
        catch(_:Exception){0L}catch(_:LinkageError){0L}
    private var events=0
    private fun note(verdict:String,op:Int) {
        if(DiagnosticLogs.recording)android.util.Log.i("PitwallPlanA2",
            "A2_METADATA_INDEX op=$op events=$events verdict=$verdict scope=VALIDATED_TTL_LRU_ONLY")
    }
    init{trace.record("OPEN","",handle>0);if(handle<=0)note("UNAVAILABLE",0)}
    fun put(kind:Int,key:Any,scope:Any?,expires:Long,weight:Int,warm:Boolean,playlists:Set<*>,inits:Set<*>) {
        if(handle<=0)return
        val id=keys.getOrPut(key){++serial}
        command(1,kind,id,scopeId(scope),expires,weight.toLong(),if(warm)1 else 0,1,playlists,inits)
    }
    /** The native membership index owns candidate hit/miss decisions. Kotlin
     * still owns payload bytes and verifies network/auth scope before use.
     * Null means the index is unavailable or unqualified; use the Kotlin map. */
    fun lookup(kind:Int,key:Any,scope:Any?,required:Boolean,speculative:Boolean,hit:Boolean,
               playlists:Set<*>,inits:Set<*>,candidate:Boolean=false,prunedAt:Long=0):Boolean? {
        if(handle<=0)return null
        val result=command(if(candidate)6 else 2,kind,keys[key]?:0L,scopeId(scope),
            if(candidate)prunedAt else 0,0,(if(required)1 else 0) or (if(speculative)2 else 0),
            if(candidate)null else if(hit)2 else 3,playlists,inits)
        return if(candidate&&result!=null)result==2 else null
    }
    fun prune(now:Long,playlists:Set<*>,inits:Set<*>)=command(3,0,0,0,now,0,0,1,playlists,inits)
    fun discardWarm(playlists:Set<*>,inits:Set<*>)=command(4,0,0,0,0,0,0,1,playlists,inits)
    private fun scopeId(scope:Any?):Long {
        if(scope==null)return 0L
        if(scopes.size>=64&&!scopes.containsKey(scope)){trace.invalidate();note("UNQUALIFIED_SCOPE_CAP",0);close();return 0L}
        return scopes.getOrPut(scope){++serial}
    }
    private fun command(op:Int,kind:Int,key:Long,scope:Long,at:Long,weight:Long,flags:Int,expected:Int?,playlists:Set<*>,inits:Set<*>):Int? {
        if(handle<=0)return null
        if(++events>4096){trace.invalidate();note("UNQUALIFIED_EVENT_CAP",op);close();return null}
        // Candidate lookups run inside the cache monitor. Every insert,
        // expiry and discard has already committed an exact reconciliation;
        // no membership copy is necessary for a read-only lookup.
        val actual=if(op==6)null else (playlists+inits).filterNotNull().toSet()
        val ids=actual?.map{keys[it]?:0L}?.toLongArray() ?: LongArray(0)
        val result=try{backend.command(handle,op,kind,key,scope,at,weight,flags,ids)}
            catch(_:Exception){0}catch(_:LinkageError){0}
        val qualified=if(expected==null)result==2||result==3 else result==expected
        trace.record("INDEX","op=$op kind=$kind key=$key scope=$scope at=$at weight=$weight flags=$flags expected=${expected?:"NATIVE"} actual=$result keys=${ids.joinToString(",").ifEmpty{"-"}}",qualified)
        if(!qualified){note("UNQUALIFIED",op);close();return null}
        if(actual!=null)keys.keys.retainAll(actual)
        note("MATCH",op)
        return result
    }
    override fun close(){
        if(handle<=0)return
        val old=handle;handle=0
        val done=try{backend.close(old)}
            catch(_:Exception){false}catch(_:LinkageError){false}
        trace.record("CLOSE","",done)
        keys.clear();scopes.clear();note(if(done)"RETIRED_MODEL_ONLY" else "UNCONFIRMED",0)
    }
}
