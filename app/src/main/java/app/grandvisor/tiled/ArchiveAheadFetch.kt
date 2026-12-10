package app.grandvisor.tiled

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One optional ahead-fetch, independent of the initial composition. The
 * producer owns bytes until successful publication; the exact target/epoch
 * consumer takes sole ownership. Cancellation never wipes a working producer. */
internal class ArchiveAheadFetch<T:AutoCloseable>{
    private class Work<T>(val number:Int,val epoch:Long,val lane:ThreadPoolExecutor){
        val ready=CompletableFuture<Unit>()
        var value:T?=null
        lateinit var task:FutureTask<Unit>
    }
    private var active:Work<T>?=null
    private enum class Outcome { STARTED, BUSY, REJECTED, PRODUCED, NO_VALUE, FAILED, RETIRED, DISCARDED_PRODUCED, TRANSFERRED, NO_EXACT_TARGET }
    private val outcomes = java.util.concurrent.atomic.AtomicLongArray(Outcome.entries.size)
    private fun count(outcome: Outcome) { outcomes.incrementAndGet(outcome.ordinal) }
    fun lookupTotals(): Map<String, Long> =
        Outcome.entries.associate { it.name to outcomes.get(it.ordinal) }
    @Synchronized fun hasWork():Boolean=active!=null
    @Synchronized fun start(number:Int,epoch:Long,lane:ThreadPoolExecutor,produce:()->T?):Boolean{
        if(active!=null){count(Outcome.BUSY);return false}
        val work=Work<T>(number,epoch,lane)
        work.task=FutureTask<Unit>({
            var owned:T?=null
            try{
                owned=produce()
                count(if (owned == null) Outcome.NO_VALUE else Outcome.PRODUCED)
                synchronized(this){
                    if(active===work&&!Thread.currentThread().isInterrupted){
                        work.value=owned;owned=null
                        work.ready.complete(Unit)
                    }else work.ready.completeExceptionally(ArchiveWarmupCancelledException())
                }
            }catch(error:Throwable){
                count(Outcome.FAILED)
                synchronized(this){work.ready.completeExceptionally(error)}
                if(error is InterruptedException)Thread.currentThread().interrupt()
                if(error is Error)throw error
            }finally{
                owned?.let { count(Outcome.DISCARDED_PRODUCED); it.close() }
            }
        },Unit)
        active=work
        try{lane.execute(work.task)}
        catch(rejected:RejectedExecutionException){active=null;count(Outcome.REJECTED);work.ready.completeExceptionally(rejected);return false}
        count(Outcome.STARTED)
        return true
    }
    private fun retire(work:Work<T>){
        val owned=synchronized(this){
            if(active!==work)return
            active=null
            count(Outcome.RETIRED)
            val value=work.value
            work.value=null
            work.ready.completeExceptionally(ArchiveWarmupCancelledException())
            value
        }
        work.task.cancel(true);work.lane.purge()
        if (owned != null) { count(Outcome.DISCARDED_PRODUCED); owned.close() }
    }
    fun cancelUnless(number:Int,epoch:Long){
        val old=synchronized(this){active?.takeUnless{it.number==number&&it.epoch==epoch}}
        old?.let(::retire)
    }
    fun cancel(){synchronized(this){active}?.let(::retire)}
    fun take(number:Int,epoch:Long,remainingNs:Long):T?{
        val work=synchronized(this){active?.takeIf{it.number==number&&it.epoch==epoch}}
            ?:run { count(Outcome.NO_EXACT_TARGET); return null }
        try{
            if(remainingNs<=0)throw TimeoutException("Ahead-fetch deadline expired")
            work.ready.get(remainingNs,TimeUnit.NANOSECONDS)
        }catch(error:ExecutionException){retire(work);return null}
        catch(error:InterruptedException){retire(work);Thread.currentThread().interrupt();throw error}
        catch(error:TimeoutException){retire(work);throw error}
        return synchronized(this){
            if(active!==work)null else{
                active=null
                work.value.also { value ->
                    work.value = null
                    if (value != null) count(Outcome.TRANSFERRED)
                }
            }
        }
    }
}
