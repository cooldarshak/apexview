package app.apexview

import androidx.media3.common.C
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.net.UnknownHostException
import java.net.ConnectException
import java.net.SocketTimeoutException

/** Only transient network errors. Leave DRM, parser, authorization, HTTP
 * fallback and all local source semantics with the existing Media3 policies. */
internal object NetworkRetryBudget {
    fun delayFor(error: Throwable, count: Int): Long? {
        val transient = generateSequence(error) { it.cause }.take(16).any {
            it is UnknownHostException || it is ConnectException || it is SocketTimeoutException
        }
        if (!transient) return null
        if (count >= 9) return C.TIME_UNSET
        return (1_000L shl (count - 1).coerceIn(0, 4)).coerceAtMost(16_000L)
    }
}

internal class BoundedMediaNetworkRetryPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        NetworkRetryBudget.delayFor(info.exception, info.errorCount) ?: super.getRetryDelayMsFor(info)
}
