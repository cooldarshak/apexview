package app.grandvisor.tiled

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Completion order for latency, source order for composition. The exact
 * cancellable task is enqueued, so canceled queued work can be purged. */
internal class ArchiveFetchBatch<T:Any>(private val lane:ThreadPoolExecutor, private val count:Int){
    init { require(count>0) }
    private val finished=ArrayBlockingQueue<FutureTask<Pair<Int,T>>>(count)
    private val tasks=ArrayList<FutureTask<Pair<Int,T>>>(count)
    private val submitted=BooleanArray(count)
    fun submit(index:Int, load:()->T){
        require(index in 0 until count && !submitted[index])
        submitted[index]=true
        val task=object:FutureTask<Pair<Int,T>>(Callable{index to load()}){
            override fun done(){ check(finished.offer(this)) }
        }
        tasks.add(task)
        lane.execute(task)
    }
    fun awaitAll(remainingNs:()->Long):List<T>{
        check(tasks.size==count)
        val results=HashMap<Int,T>(count)
        repeat(count){
            val remaining=remainingNs()
            if(remaining<=0L)throw TimeoutException("Archive group deadline expired")
            val task=finished.poll(remaining,TimeUnit.NANOSECONDS)
                ?:throw TimeoutException("Archive parallel feed capture exceeded its shared deadline")
            val (index,value)=task.get()
            check(results.put(index,value)==null)
        }
        return List(count){results.getValue(it)}
    }
    fun cancel(){
        tasks.forEach{it.cancel(true)}
        lane.purge()
    }
}
