package app.apexview

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel

internal class LiveRecordingAdmissionException : IOException("Live recording command queue full or retired; reconnect required")

/** A single consumer executes commands in FIFO order, including registration
 * barriers. Item and serialized-character budgets include the running command.
 * No lock is held while executing commands or completing their callbacks. */
internal class OrderedLiveRecordingInbox(
    private val maxItems: Int = 128,
    private val maxChars: Long = 8L * 1024 * 1024,
    private val nowNs:()->Long=System::nanoTime,
) {
    init { require(maxItems > 0 && maxChars > 0L) }
    private data class Command(val weight: Long,val enqueuedNs:Long,val action: () -> Unit, val discard: () -> Unit)
    private val commands = Channel<Command>(maxItems)
    private var items = 0
    private var chars = 0L
    private var closed = false
    private var peakItems=0
    private var peakChars=0L
    private var admitted=0L
    private var rejected=0L
    private var maxQueueNs=0L
    private var maxServiceNs=0L
    private var completed=0L

    fun offer(weight: Long, action: () -> Unit): Boolean = admit(weight, {}, action)

    @Synchronized private fun admit(weight: Long, discard: () -> Unit, action: () -> Unit): Boolean {
        require(weight >= 0L)
        if (closed || items >= maxItems || weight > maxChars - chars) {rejected++;return false}
        // Charge before publishing: a resumed consumer can run immediately.
        items++;chars+=weight
        val next=Command(weight,nowNs(),action,discard)
        peakItems=maxOf(peakItems,items);peakChars=maxOf(peakChars,chars)
        if (!commands.trySend(next).isSuccess) {items--;chars-=weight;rejected++;return false}
        admitted++
        return true
    }

    suspend fun <T> call(weight: Long, action: () -> T): T {
        val result = CompletableDeferred<T>()
        if (!admit(weight, { result.completeExceptionally(LiveRecordingAdmissionException()) }) {
            if (result.isActive) {
                try { result.complete(action()) }
                catch (failure: Exception) { result.completeExceptionally(failure) }
            }
        }) throw LiveRecordingAdmissionException()
        try { return result.await() }
        finally { result.cancel() }
    }

    @Synchronized private fun consumed(command: Command,started:Long?=null) {
        check(items>0&&chars>=command.weight)
        items--;chars-=command.weight
        if(started!=null){
            maxQueueNs=maxOf(maxQueueNs,(started-command.enqueuedNs).coerceAtLeast(0L))
            maxServiceNs=maxOf(maxServiceNs,(nowNs()-started).coerceAtLeast(0L));completed++
        }
    }

    suspend fun consume() {
        try {
            for (command in commands) {
                val started=nowNs()
                try { command.action() }
                finally { consumed(command,started) }
            }
        } finally {
            finish()
            while (true) {
                val pending = commands.tryReceive().getOrNull() ?: break
                try { pending.discard() }
                finally { consumed(pending) }
            }
        }
    }

    @Synchronized fun fields()=" recordingItems=$items recordingChars=$chars recordingPeakItems=$peakItems recordingPeakChars=$peakChars recordingAdmitted=$admitted recordingRejected=$rejected recordingCompleted=$completed recordingMaxQueueNs=$maxQueueNs recordingMaxServiceNs=$maxServiceNs"

    // Graceful retirement rejects new admission but drains accepted commands.
    fun finish() {
        synchronized(this){closed=true}
        // Wake suspended receivers outside the admission monitor.
        commands.close()
    }
}
