package app.grandvisor

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.Call

/**
 * Own only OkHttp calls made by one blocking picker read. Thread interruption
 * alone cannot wake an OkHttp response body blocked waiting for socket data.
 * The reader still owns DataSource.close(), byte disposal and permit retirement.
 */
internal object PickerReadCancellation {
    private class Owner {
        private val calls = mutableListOf<Call>()
        @Volatile var cancelled = false
            private set

        fun attach(call: Call) {
            synchronized(this) {
                if (!cancelled) {
                    calls.add(call)
                    return
                }
            }
            // Cancellation won the race with Call.Factory.newCall.
            call.cancel()
        }

        fun retire() {
            val active = synchronized(this) {
                cancelled = true
                calls.toList().also { calls.clear() }
            }
            // Never invoke client callbacks while holding the owner's lock.
            for (call in active) call.cancel()
        }

        @Synchronized fun finished() = calls.clear()
    }

    private val current = ThreadLocal<Owner>()

    fun attach(call: Call): Call {
        if (MediaRequestRole.current() == PlanVRequestRole.SPECULATIVE) current.get()?.attach(call)
        return call
    }

    fun cancelled() = current.get()?.cancelled == true

    suspend fun <T> read(block: () -> T): T = coroutineScope {
        val owner = Owner()
        val retirement = launch(Dispatchers.IO, start=CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { owner.retire() }
        }
        try {
            runInterruptible {
                val previous = current.get()
                current.set(owner)
                try { block() } finally {
                    owner.finished()
                    if (previous == null) current.remove() else current.set(previous)
                }
            }
        } finally {
            retirement.cancel()
        }
    }
}
