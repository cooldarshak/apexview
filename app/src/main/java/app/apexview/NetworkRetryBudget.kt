package app.apexview

import androidx.media3.common.C
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.net.UnknownHostException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.io.FileNotFoundException
import java.io.InterruptedIOException
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource

/** Only transient network errors. Leave DRM, parser, authorization, HTTP
 * fallback and all local source semantics with the existing Media3 policies. */
@androidx.annotation.OptIn(UnstableApi::class)
internal object NetworkRetryBudget {
    fun isTransient(error: Throwable): Boolean {
        val chain = generateSequence(error) { it.cause }.take(16).toList()
        // Never turn an explicit HTTP response, malformed content, missing local
        // resource or interrupted operation into a transport retry just because
        // an incidental inner exception is a timeout.
        if (chain.any { it is HttpDataSource.InvalidResponseCodeException ||
                it is ParserException || it is FileNotFoundException ||
                it is InterruptedException || it is java.util.concurrent.CancellationException ||
                (it is InterruptedIOException && it !is SocketTimeoutException) })
            return false
        return chain.any {
            it is UnknownHostException || it is ConnectException || it is SocketTimeoutException
        }
    }

    fun delayFor(error: Throwable, count: Int): Long? {
        if (!isTransient(error)) return null
        if (count >= 9) return C.TIME_UNSET
        return (1_000L shl (count - 1).coerceIn(0, 4)).coerceAtMost(16_000L)
    }

    /** Media3 assigns each load a process-unique task ID. Dephase concurrent
     * feed retries without retaining tasks, scheduling jobs, or extending the
     * existing per-load time/count budget. Keep the earliest retry at 1s. */
    fun staggeredDelayFor(error: Throwable, count: Int, taskId: Long): Long? {
        val base = delayFor(error, count) ?: return null
        if (base == C.TIME_UNSET) return base
        val offset = Math.floorMod(taskId, 16L) * 50L
        return if (base >= 16_000L) base - offset else base + offset
    }
}

/**
 * Bound reserved retry deadlines across all Media3 policies and replacement task
 * IDs sharing an origin. No sockets, coroutine jobs, credentials or callbacks
 * are retained. Concluded tasks release future reservations; already-due slots
 * retain their short spacing guard. Expiry also bounds abandoned reservations.
 * This is deadline admission, not a guarantee about OS dispatch, initial
 * requests or one-probe recovery.
 */
internal class SharedOriginRetrySlots(
    private val nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val spacingMs: Long = 250L,
    private val horizonMs: Long = 30_000L,
    private val maxOrigins: Int = 32,
) {
    private data class Slot(val due: Long, val taskId: Long?)
    private val slots = linkedMapOf<String, MutableList<Slot>>()
    private var networkHandle: Long? = null
    private var latestNetworkObservation = Long.MIN_VALUE

    private fun prune(now: Long) {
        slots.values.forEach { list -> list.removeAll { it.due + spacingMs <= now } }
        slots.entries.removeAll { it.value.isEmpty() }
    }

    @Synchronized fun conclude(taskId: Long) {
        val now = nowMs()
        prune(now)
        // A retry whose deadline passed may already be on the wire. Preserve
        // the spacing guard for that slot, but release cancelled future slots.
        slots.values.forEach { list -> list.removeAll { it.taskId == taskId && it.due > now } }
        slots.entries.removeAll { it.value.isEmpty() }
    }

    @Synchronized fun reserve(origin: String, baseDelay: Long, observedNetwork: Long? = null,
                              taskId: Long? = null, observedSequence: Long? = null): Long? {
        // Network reads can finish out of order on different loader threads.
        // Unknown and stale samples must not retire the newer generation.
        val fresh = observedSequence == null || observedSequence > latestNetworkObservation
        if (fresh && observedSequence != null) latestNetworkObservation = observedSequence
        if (fresh && observedNetwork != null) {
            if (observedNetwork != networkHandle) {
                slots.clear()
                networkHandle = observedNetwork
            }
        }
        require(baseDelay >= 0L)
        require(spacingMs > 0L)
        val now = nowMs()
        prune(now)
        if (origin !in slots && slots.size >= maxOrigins) return null
        // Keep already scheduled slots fixed: only reclaim the tail, not holes
        // that would require changing another Media3 loader's posted deadline.
        val next = slots[origin]?.lastOrNull()?.let { it.due + spacingMs } ?: now
        val due = maxOf(now + baseDelay, next)
        if (due - now > horizonMs) return null
        slots.getOrPut(origin) { mutableListOf() }.add(Slot(due, taskId))
        return due - now
    }
    companion object {
        val process = SharedOriginRetrySlots()
        private val observationSequence = java.util.concurrent.atomic.AtomicLong()
        fun nextObservationSequence(): Long = observationSequence.incrementAndGet()
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal class BoundedMediaNetworkRetryPolicy(private val context: android.content.Context? = null) : DefaultLoadErrorHandlingPolicy() {
    private val connectivity = context?.applicationContext?.getSystemService(android.net.ConnectivityManager::class.java)
    private fun networkHandle(): Long? = runCatching { connectivity?.let { it.activeNetwork?.networkHandle ?: 0L } }.getOrNull()
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val delay = NetworkRetryBudget.staggeredDelayFor(info.exception, info.errorCount, info.loadEventInfo.loadTaskId)
            ?: return super.getRetryDelayMsFor(info)
        if (delay == C.TIME_UNSET) return delay
        val uri = info.loadEventInfo.uri
        val host = uri.host ?: return delay
        val scheme = uri.scheme ?: return delay
        if (scheme != "http" && scheme != "https") return delay
        val port = if (uri.port != -1) uri.port else if (scheme == "https") 443 else 80
        val observedSequence = SharedOriginRetrySlots.nextObservationSequence()
        val observedNetwork = networkHandle()
        return SharedOriginRetrySlots.process.reserve("$scheme://${host.lowercase(java.util.Locale.ROOT)}:$port", delay,
            observedNetwork, info.loadEventInfo.loadTaskId, observedSequence) ?: C.TIME_UNSET
    }

    override fun onLoadTaskConcluded(loadTaskId: Long) {
        SharedOriginRetrySlots.process.conclude(loadTaskId)
        super.onLoadTaskConcluded(loadTaskId)
    }
}
