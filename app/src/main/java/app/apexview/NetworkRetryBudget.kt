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

@androidx.annotation.OptIn(UnstableApi::class)
internal class BoundedMediaNetworkRetryPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        NetworkRetryBudget.staggeredDelayFor(info.exception, info.errorCount, info.loadEventInfo.loadTaskId)
            ?: super.getRetryDelayMsFor(info)
}
