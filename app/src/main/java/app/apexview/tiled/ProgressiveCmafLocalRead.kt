package app.apexview.tiled

import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Future

/** Local-only deterministic representation: first moof+sample, then the
 * remaining moof+samples. The completed parent remains immutable and
 * retains native payload ownership; only bounded headers are copied. */
internal class ProgressiveCmafView(
    private val parentSize:Int, descriptor:ByteArray,
    private val readParent:(ByteArray,Int,Int,Int)->Unit,
    private val releaseParent:()->Unit
):AutoCloseable{
    private val released=java.util.concurrent.atomic.AtomicBoolean(false)
    private val firstHeader:ByteArray
    private val tailHeader:ByteArray
    private val firstOffset:Int
    private val firstSize:Int
    val firstUnitSize:Int
    val size:Int
    init{
        require(descriptor.size>=16)
        val input=ByteBuffer.wrap(descriptor).order(ByteOrder.BIG_ENDIAN)
        val first=input.int;val tail=input.int
        firstOffset=input.int;firstSize=input.int
        require(first==116 && tail in 0..(100+16*4096) && input.remaining()==first+tail)
        require(firstOffset in 116..parentSize && firstSize>0 && firstSize<=parentSize-firstOffset)
        require((tail==0)==(firstSize==parentSize-firstOffset))
        firstHeader=ByteArray(first).also{input.get(it)}
        tailHeader=ByteArray(tail).also{input.get(it)}
        firstUnitSize=Math.addExact(first,firstSize)
        size=Math.addExact(Math.addExact(first,tail),parentSize-firstOffset)
    }
    fun readInto(target:ByteArray,offset:Int,start:Int,count:Int){
        require(start>=0 && count>=0 && start<=size-count && offset>=0 && offset<=target.size-count)
        var cursor=start;var dest=offset;var left=count
        while(left>0){
            val n=when{
                cursor<firstHeader.size->minOf(left,firstHeader.size-cursor).also{
                    firstHeader.copyInto(target,dest,cursor,cursor+it)
                }
                cursor<firstUnitSize->minOf(left,firstUnitSize-cursor).also{
                    readParent(target,dest,firstOffset+cursor-firstHeader.size,it)
                }
                cursor<firstUnitSize+tailHeader.size->minOf(left,firstUnitSize+tailHeader.size-cursor).also{
                    val at=cursor-firstUnitSize
                    tailHeader.copyInto(target,dest,at,at+it)
                }
                else->left.also{
                    readParent(target,dest,firstOffset+firstSize+cursor-firstUnitSize-tailHeader.size,it)
                }
            }
            cursor+=n;dest+=n;left-=n
        }
    }
    fun matchesFirst(unit:ByteArray):Boolean{
        if(unit.size!=firstUnitSize)return false
        val scratch=ByteArray(minOf(32768,unit.size))
        try{
            var at=0
            while(at<unit.size){
                val n=minOf(scratch.size,unit.size-at)
                readInto(scratch,0,at,n)
                for(i in 0 until n)if(scratch[i]!=unit[at+i])return false
                at+=n
            }
            return true
        }finally{scratch.fill(0)}
    }
    override fun close(){
        if(released.compareAndSet(false,true)){
            firstHeader.fill(0);tailHeader.fill(0);releaseParent()
        }
    }
}

/** One Media3 load, one producer, one generation. An early unit never
 * changes the byte representation chosen for a later range retry. A failed
 * full proof after early publication is terminal for this load generation. */
internal class ProgressiveCmafLocalRead(
    val number:Int,val epoch:Long,private val position:Long,private val length:Long,
    private val current:()->Boolean,private val poison:()->Unit,
    private val firstEarlyRead:()->Unit={}
):AutoCloseable{
    private val lock=java.lang.Object()
    private var early:ByteArray?=null
    private var complete:ProgressiveCmafView?=null
    private var failure:IOException?=null
    private var closed=false
    private var task:Future<*>?=null
    private var cursor=position
    private var remaining=length
    init{require(position>=0L && (length>=0L || length==-1L))}
    fun attach(future:Future<*>)=synchronized(lock){
        if(closed)future.cancel(true)else task=future
    }
    fun offer(unit:ByteArray):Boolean=synchronized(lock){
        if(closed || !current() || failure!=null || complete!=null || early!=null ||
            position!=0L || length!=-1L || unit.size !in 117..1024*1024)return@synchronized false
        early=unit;lock.notifyAll();true
    }
    fun finish(view:ProgressiveCmafView)=synchronized(lock){
        if(closed || !current() || failure!=null){view.close();return@synchronized}
        try{
            if(early?.let{!view.matchesFirst(it)}==true)
                throw IOException("Completed Rust parent disagrees with the independently delivered unit")
        }catch(error:Exception){
            try{view.close()}finally{failLocked(error)}
            return@synchronized
        }
        complete=view
        early?.fill(0);early=null
        lock.notifyAll()
    }
    private fun failLocked(error:Throwable){
        if(closed || failure!=null)return
        failure=if(early!=null){
            poison()
            ArchiveVodMediaException("Progressive parent failed after early publication",false,error)
        }else if(error is IOException)error else IOException("Progressive parent failed",error)
        early?.fill(0);early=null
        lock.notifyAll()
    }
    fun fail(error:Throwable)=synchronized(lock){failLocked(error)}
    private fun checkCurrent(){
        if(closed || !current() || Thread.currentThread().isInterrupted)
            throw InterruptedIOException("Progressive generation cancelled")
        failure?.let{throw it}
    }
    private fun await(){
        try{lock.wait(100L)}catch(e:InterruptedException){
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Progressive read interrupted").apply{initCause(e)}
        }
    }
    fun openLength():Long=synchronized(lock){
        while(true){
            checkCurrent()
            val view=complete
            if(view!=null){
                if(position>view.size)throw IOException("Progressive range outside resource")
                return@synchronized minOf(view.size.toLong()-position,if(length<0)Long.MAX_VALUE else length)
            }
            if(early!=null)return@synchronized -1L
            await()
        }
        @Suppress("UNREACHABLE_CODE") -1L
    }
    fun read(target:ByteArray,offset:Int,count:Int):Int=synchronized(lock){
        require(offset>=0 && count>=0 && offset<=target.size-count)
        if(count==0)return@synchronized 0
        while(true){
            checkCurrent()
            if(remaining==0L)return@synchronized -1
            val view=complete
            val prefix=early
            val end=view?.size?:prefix?.size?:0
            if(cursor<end){
                val n=minOf(count.toLong(),end-cursor,if(remaining<0)Long.MAX_VALUE else remaining).toInt()
                if(view!=null)view.readInto(target,offset,cursor.toInt(),n)
                else {
                    requireNotNull(prefix).copyInto(target,offset,cursor.toInt(),cursor.toInt()+n)
                    if(cursor==0L)firstEarlyRead()
                }
                cursor+=n
                if(remaining>=0)remaining-=n
                return@synchronized n
            }
            if(view!=null)return@synchronized -1
            await()
        }
        @Suppress("UNREACHABLE_CODE") -1
    }
    override fun close(){
        val future=synchronized(lock){
            if(closed)return
            // A cancelled partial read may be retried only through a fresh
            // generation. Never silently splice an unconfirmed prefix with
            // a different response during a byte-range retry.
            if(early!=null && cursor>position && current())poison()
            closed=true;early?.fill(0);early=null
            val view=complete;complete=null
            val running=task;task=null
            try{view?.close()}finally{lock.notifyAll();running?.cancel(true)}
            running
        }
        future?.cancel(true)
    }
}
