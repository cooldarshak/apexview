package app.apexview

import android.content.Context
import android.net.ConnectivityManager
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** Only media GET/HEAD requests use this gate; license/authentication calls
 * continue using their original independent HttpDataSource. */
@androidx.annotation.OptIn(UnstableApi::class)
internal object MediaOriginRecovery {
    private val gate = OriginRecoveryGate()
    private val sequence = AtomicLong()
    @Volatile private var connectivity: ConnectivityManager? = null
    fun configure(context: Context?) {
        PlanRMediaTransport.configure(context)
        if (context != null && connectivity == null)
            connectivity = runCatching { context.applicationContext.getSystemService(ConnectivityManager::class.java) }.getOrNull()
    }
    private fun observe(): OriginRecoveryGate.Observation {
        val number = sequence.incrementAndGet()
        val handle = runCatching { connectivity?.let { it.activeNetwork?.networkHandle ?: 0L } }.getOrNull()
        return OriginRecoveryGate.Observation(number, handle)
    }
    internal class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = create(false)
        fun create(speculative: Boolean): DataSource =
            OriginRecoveryDataSource(upstream.createDataSource(), gate, ::observe, speculative)
    }
}

/** Admit on the actual request path, not on a retry timer. Hold a probe until
 * a body byte proves progress, or until the request closes or fails.
 * Delegate transfer listeners, URIs, headers, byte ranges and all DRM bytes
 * unchanged; no new network request, body buffer or decoder is introduced. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class OriginRecoveryDataSource(
    private val upstream: DataSource,
    private val gate: OriginRecoveryGate,
    private val observation: () -> OriginRecoveryGate.Observation,
    private val speculative: Boolean = false,
) : DataSource by upstream, PlanRHttpStatus {
    override fun planRResponseCode():Int=(upstream as? PlanRHttpStatus)?.planRResponseCode()
        ?: (upstream as? HttpDataSource)?.responseCode ?: -1
    private var permit: OriginRecoveryGate.Permit? = null
    private var reachable = false
    private var terminal:OriginRecoveryGate.Outcome?=null
    private var upstreamClosed=true
    private var probeStartedMs = 0L

    private fun origin(spec: DataSpec): String? {
        if (spec.httpMethod != DataSpec.HTTP_METHOD_GET && spec.httpMethod != DataSpec.HTTP_METHOD_HEAD) return null
        val uri = spec.uri
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        val port = if (uri.port != -1) uri.port else if (scheme == "https") 443 else 80
        return "$scheme://$host:$port"
    }

    private fun finish(outcome: OriginRecoveryGate.Outcome) {
        val owned = permit ?: return
        permit = null
        gate.complete(owned, outcome, observation())
    }

    private fun failed(error: Exception) {
        val causes = generateSequence(error as Throwable) { it.cause }.take(16).toList()
        val overload=causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull { it.responseCode == 429 || it.responseCode == 503 }
        val owned=permit
        if(overload!=null&&owned!=null){
            val raw=overload.headerFields.entries.firstOrNull { it.key.equals("Retry-After",ignoreCase=true) }
                ?.value?.firstOrNull()
            val delay=raw?.trim()?.toLongOrNull()?.coerceIn(0L,300L)?.times(1000L)
                ?: raw?.let { runCatching {
                    java.time.ZonedDateTime.parse(it,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant().toEpochMilli()-System.currentTimeMillis()
                }.getOrNull() } ?: 1000L
            gate.overloaded(owned,delay,observation())
        }
        val outcome = when {
            NetworkRetryBudget.isTransient(error) -> OriginRecoveryGate.Outcome.TRANSIENT_FAILURE
            // An explicit HTTP response proves reachability but retains its
            // original error and existing Media3 auth/fallback semantics.
            causes.any { it is HttpDataSource.InvalidResponseCodeException } -> OriginRecoveryGate.Outcome.REACHABLE
            else -> OriginRecoveryGate.Outcome.CANCELLED
        }
        terminal=outcome
        // A failed read does not prove that its socket has retired. Close
        // before releasing the elected recovery permit. Caller close is idempotent.
        try { close() } catch(closeError:Exception){if(closeError!==error)error.addSuppressed(closeError)}
    }

    override fun open(dataSpec: DataSpec): Long {
        check(permit == null && upstreamClosed) { "Media origin request not closed" }
        reachable = false;terminal=null;upstreamClosed=true
        origin(dataSpec)?.let { permit = gate.acquire(it, observation, speculative) }
        if (permit?.probe == true) probeStartedMs = android.os.SystemClock.elapsedRealtime()
        try {
            upstreamClosed=false
            val length = upstream.open(dataSpec)
            if (length == 0L) reachable = true
            return length
        } catch (error: Exception) {
            failed(error)
            throw error
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        try {
            val count = upstream.read(buffer, offset, length)
            if (count > 0 || count == C.RESULT_END_OF_INPUT) reachable = true
            if (count > 0 && permit?.probe == true) permit = permit?.let { owned ->
                val next = gate.progressed(owned, observation())
                if (owned.probe && !next.probe && DiagnosticLogs.recording)
                    android.util.Log.i("PitwallPlayback", "ORIGIN_RECOVERY_PROGRESS bodyWaitMs=${(android.os.SystemClock.elapsedRealtime() - probeStartedMs).coerceAtLeast(0L)}")
                next
            }
            return count
        } catch (error: Exception) {
            failed(error)
            throw error
        }
    }

    override fun close() {
        if(upstreamClosed){finish(terminal?:OriginRecoveryGate.Outcome.CANCELLED);return}
        // A failed close leaves socket ownership unverified. Retain the permit
        // until a subsequent successful close or a real network generation
        // change; never let another elected probe overlap this one.
        upstream.close()
        upstreamClosed=true
        finish(terminal?:if (reachable) OriginRecoveryGate.Outcome.REACHABLE else OriginRecoveryGate.Outcome.CANCELLED)
    }
}
