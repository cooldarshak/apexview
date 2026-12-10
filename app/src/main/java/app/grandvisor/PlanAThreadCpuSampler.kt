package app.grandvisor

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Optional endpoint sampler. Call on an IO worker only; schedstat CPU and
 * run-queue time are independent of wall, GPU, codec and SurfaceFlinger time. */
internal object PlanAThreadCpuSampler {
    private const val LIMIT=64
    internal data class ThreadSample(val tid:Int,val startTicks:Long,val cpuNs:Long,val queuedNs:Long)
    internal data class Snapshot(val threads:Map<Int,ThreadSample>,val observed:Int,val unavailable:Int,val omitted:Int)
    internal fun startTicks(stat:String):Long? {
        val close=stat.lastIndexOf(')')
        if(close<0 || close+1>=stat.length)return null
        return stat.substring(close+1).trim().split(Regex("\\s+"))
            .getOrNull(19)?.toLongOrNull()?.takeIf{it>=0}
    }
    fun sample(root:File=File("/proc/self/task")):Snapshot {
        val all=root.listFiles()?.mapNotNull { it.name.toIntOrNull()?.let { tid->tid to it } }
            ?.sortedBy { it.first } ?: return Snapshot(emptyMap(),0,1,0)
        val values=linkedMapOf<Int,ThreadSample>()
        var unavailable=0
        for((tid,dir) in all.take(LIMIT)) {
            val value=runCatching {
                val start=startTicks(File(dir,"stat").readText()) ?: return@runCatching null
                val stats=MainThreadSchedule.parse(File(dir,"schedstat").readText()) ?: return@runCatching null
                if(startTicks(File(dir,"stat").readText())!=start) return@runCatching null
                ThreadSample(tid,start,stats.cpuNs,stats.queuedNs)
            }.getOrNull()
            if(value==null)unavailable++ else values[tid]=value
        }
        return Snapshot(values,all.size,unavailable,(all.size-LIMIT).coerceAtLeast(0))
    }
    fun compare(before:Snapshot,after:Snapshot,foreground:String):JSONObject {
        val rows=JSONArray();var churn=0
        for((tid,a) in after.threads) {
            val b=before.threads[tid]
            if(b==null || b.startTicks!=a.startTicks || a.cpuNs<b.cpuNs || a.queuedNs<b.queuedNs) {churn++;continue}
            rows.put(JSONObject().put("tid",tid).put("cpuNs",a.cpuNs-b.cpuNs).put("runQueueNs",a.queuedNs-b.queuedNs))
        }
        churn+=before.threads.keys.count{it !in after.threads}
        return JSONObject().put("scope","MATCHED_THREAD_SCHEDSTAT_ENDPOINTS_NOT_WALL_OR_GPU")
            .put("status",if(foreground=="NO_FOREGROUND_TRANSITION_OBSERVED" && rows.length()>0 && before.observed>0 && after.observed>0 && before.unavailable==0 && after.unavailable==0 && before.omitted==0 && after.omitted==0 && churn==0) "COMPLETE_ENDPOINTS" else "PARTIAL_OR_UNKNOWN")
            .put("foreground",foreground).put("threads",rows).put("threadChurnOrReset",churn)
            .put("beforeObservedThreads",before.observed).put("afterObservedThreads",after.observed)
            .put("beforeUnavailable",before.unavailable).put("afterUnavailable",after.unavailable)
            .put("beforeOmitted",before.omitted).put("afterOmitted",after.omitted)
            .put("surfaceFlinger","UNKNOWN").put("gpu","UNKNOWN")
    }
}
