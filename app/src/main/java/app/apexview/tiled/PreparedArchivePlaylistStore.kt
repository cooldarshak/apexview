package app.apexview.tiled

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/** Session-private, bounded preflight HLS bytes. Admission requires an exact
 * already authorized URI, explicit freshness, and a parsed finite playlist
 * or master. No video, key or license response enters this store. */
internal class PreparedArchivePlaylistStore(
    private val nowMs: () -> Long = SystemClock::elapsedRealtime
) : AutoCloseable {
    private data class Entry(val bytes: ByteArray, val expires: Long)
    private val entries = LinkedHashMap<Uri, Entry>(16, 0.75f, true)
    private var used = 0
    private var closed = false

    @Synchronized fun remember(uri: Uri, bytes: ByteArray, ttlMs: Long) {
        if (closed || uri.scheme != "https" || ttlMs <= 0 || bytes.size !in 1..MAX_ENTRY) return
        prune()
        entries.remove(uri)?.let { used -= it.bytes.size; it.bytes.fill(0) }
        while (entries.size >= 16 || used + bytes.size > MAX_TOTAL) {
            val first = entries.entries.firstOrNull() ?: return
            used -= first.value.bytes.size
            first.value.bytes.fill(0)
            entries.remove(first.key)
        }
        entries[uri] = Entry(bytes.copyOf(), nowMs() + ttlMs.coerceAtMost(FiniteArchiveMetadataReuse.MAX_TTL))
        used += bytes.size
    }
    private fun prune() {
        val iterator = entries.entries.iterator()
        val now = nowMs()
        while (iterator.hasNext()) {
            val e = iterator.next()
            if (now >= e.value.expires) {
                used -= e.value.bytes.size
                e.value.bytes.fill(0)
                iterator.remove()
            }
        }
    }
    @Synchronized internal fun read(spec: DataSpec): ByteArray? {
        if (closed || !app.apexview.PlanRProduction.reuse || spec.httpMethod != DataSpec.HTTP_METHOD_GET ||
            spec.httpBody != null || spec.position != 0L || spec.length != C.LENGTH_UNSET.toLong() ||
            spec.httpRequestHeaders.isNotEmpty()) return null
        prune()
        return entries[spec.uri]?.bytes?.copyOf()
    }
    fun factory(network: DataSource.Factory): DataSource.Factory = DataSource.Factory {
        object : DataSource {
            private val listeners = mutableListOf<TransferListener>()
            private var owner: DataSource? = null
            private var cached: ByteArray? = null
            override fun addTransferListener(listener: TransferListener) {
                if (listener !in listeners) { listeners += listener; owner?.addTransferListener(listener) }
            }
            override fun open(dataSpec: DataSpec): Long {
                check(owner == null)
                val bytes = this@PreparedArchivePlaylistStore.read(dataSpec)
                cached = bytes
                val source = if (bytes == null) network.createDataSource() else ByteArrayDataSource(bytes)
                owner = source
                listeners.forEach(source::addTransferListener)
                try {
                    val size = source.open(dataSpec)
                    if (bytes != null) android.util.Log.i("PitwallPlanS", "S26_PREPARED_PROGRAMME_PLAYLIST_HIT bytes=$size network=false")
                    return size
                } catch (failure: Throwable) {
                    try { close() } catch (cleanup: Throwable) { if (cleanup !== failure) failure.addSuppressed(cleanup) }
                    throw failure
                }
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                checkNotNull(owner).read(buffer, offset, length)
            override fun getUri(): Uri? = owner?.uri
            override fun getResponseHeaders(): Map<String, List<String>> = owner?.responseHeaders.orEmpty()
            override fun close() {
                val source = owner
                owner = null
                try { source?.close() } finally { cached?.fill(0); cached = null }
            }
        }
    }
    @Synchronized override fun close() {
        closed = true
        entries.values.forEach { it.bytes.fill(0) }
        entries.clear()
        used = 0
    }
    companion object {
        private const val MAX_ENTRY = 512 * 1024
        private const val MAX_TOTAL = 2 * 1024 * 1024
    }
}
