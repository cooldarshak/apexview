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
) {
    init { require(maxItems > 0 && maxChars > 0L) }
    private data class Command(val weight: Long, val action: () -> Unit, val discard: () -> Unit)
    private val commands = Channel<Command>(maxItems)
    private var items = 0
    private var chars = 0L
    private var closed = false
    private var peakItems=0
    private var peakChars=0L
    private var admitted=0L
    private var rejected=0L

    fun offer(weight: Long, action: () -> Unit): Boolean = admit(weight, {}, action)

    @Synchronized private fun admit(weight: Long, discard: () -> Unit, action: () -> Unit): Boolean {
        require(weight >= 0L)
        if (closed || items >= maxItems || weight > maxChars - chars) {rejected++;return false}
        if (!commands.trySend(Command(weight, action, discard)).isSuccess) {rejected++;return false}
        items++
        chars += weight
        admitted++;peakItems=maxOf(peakItems,items);peakChars=maxOf(peakChars,chars)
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

    @Synchronized private fun consumed(command: Command) {
        items--
        chars -= command.weight
    }

    suspend fun consume() {
        try {
            for (command in commands) {
                try { command.action() }
                finally { consumed(command) }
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

    @Synchronized fun fields()=" recordingItems=$items recordingChars=$chars recordingPeakItems=$peakItems recordingPeakChars=$peakChars recordingAdmitted=$admitted recordingRejected=$rejected"

    // Graceful retirement rejects new admission but drains accepted commands.
    @Synchronized fun finish() {
        closed = true
        commands.close()
    }
}
