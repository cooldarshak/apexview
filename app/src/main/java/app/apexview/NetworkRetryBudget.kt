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
    fun delayFor(error: Throwable, count: Int): Long? {
        val chain = generateSequence(error) { it.cause }.take(16).toList()
        // Never turn an explicit HTTP response, malformed content, missing local
        // resource or interrupted operation into a transport retry just because
        // an incidental inner exception is a timeout.
        if (chain.any { it is HttpDataSource.InvalidResponseCodeException ||
                it is ParserException || it is FileNotFoundException ||
                it is InterruptedException || (it is InterruptedIOException && it !is SocketTimeoutException) })
            return null
        val transient = chain.any {
            it is UnknownHostException || it is ConnectException || it is SocketTimeoutException
        }
        if (!transient) return null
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
 * are retained. Reservations expire naturally, even when a task is cancelled.
 * This is admission/dephasing, not a guarantee about OS dispatch or initial
 * requests. Actual network generation and one-probe recovery remain separate.
 */
internal class SharedOriginRetrySlots(
    private val nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val spacingMs: Long = 250L,
    private val horizonMs: Long = 30_000L,
    private val maxOrigins: Int = 32,
) {
    private val next = linkedMapOf<String, Long>()
    private var networkHandle: Long? = null
    @Synchronized fun reserve(origin: String, baseDelay: Long, observedNetwork: Long? = null): Long? {
        if (observedNetwork != null && observedNetwork != networkHandle) {
            // A changed default network must not inherit the old outage's delay.
            next.clear()
            networkHandle = observedNetwork
        }
        require(baseDelay >= 0L)
        val now = nowMs()
        next.entries.removeAll { it.value <= now }
        if (origin !in next && next.size >= maxOrigins) return null
        val due = maxOf(now + baseDelay, next[origin] ?: now)
        if (due - now > horizonMs) return null
        next[origin] = due + spacingMs
        return due - now
    }
    companion object { val process = SharedOriginRetrySlots() }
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
        return SharedOriginRetrySlots.process.reserve("$scheme://${host.lowercase(java.util.Locale.ROOT)}:$port", delay, networkHandle())
            ?: C.TIME_UNSET
    }
}
