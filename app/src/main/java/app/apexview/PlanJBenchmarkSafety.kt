package app.apexview

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.security.MessageDigest

internal object PlanJBenchmarkSafety {
    suspend fun run(body:suspend ()->Unit,onFailure:suspend (Exception)->Unit,onFinish:()->Unit){
        try{body()}
        catch(e:CancellationException){throw e}
        catch(e:Exception){withContext(NonCancellable){runCatching{onFailure(e)}}}
        finally{runCatching{onFinish()}}
    }

    fun prefixHash(input:InputStream,length:Long):String{
        require(length in 1L..(6L*1024*1024))
        val digest=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(64*1024)
        var remaining=length
        while(remaining>0){
            val count=input.read(buffer,0,minOf(buffer.size.toLong(),remaining).toInt())
            check(count>0){"Missing log prefix"}
            digest.update(buffer,0,count);remaining-=count
        }
        return digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
}
