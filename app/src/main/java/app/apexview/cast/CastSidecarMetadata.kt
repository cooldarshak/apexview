package app.apexview.cast

import android.net.Uri
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import app.apexview.ManifestProtocol
import app.apexview.tiled.CmafHttpReader

/** One authorized Cast session only. No URI, header, parsed metadata or media
 * escapes this owner. Fresh static clear DASH descriptions can be shared
 * between selected audio and captions; live and protected routes always read. */
internal class CastSidecarMetadata(
    private val reader: CmafHttpReader,
    private val canReuse: () -> Boolean = { false },
    private val nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) : AutoCloseable {
    sealed interface Parsed {
        data class Dash(val manifest: DashManifest) : Parsed
        data class Hls(val playlist: HlsPlaylist) : Parsed
    }
    private data class Entry(val parsed: Parsed.Dash, val expiry: Long)
    private val entries = LinkedHashMap<Uri, Entry>(6, .75f, true)
    private var closed = false
    fun load(uri: Uri, acceptHls: Boolean): Parsed? {
        val cache = canReuse()
        synchronized(this) {
            check(!closed)
            if (!cache) entries.clear()
            else {
                val now = nowMs()
                entries.entries.removeAll { it.value.expiry <= now }
                entries[uri]?.let { return it.parsed }
            }
        }
        val response = reader.read(uri, 2 * 1024 * 1024, cacheMetadata = cache)
        val receipt = nowMs()
        try {
            return when (ManifestProtocol.fromBody(response.bytes)) {
                ManifestProtocol.HLS -> if (acceptHls) Parsed.Hls(HlsPlaylistParser().parse(response.uri,response.bytes.inputStream())) else null
                ManifestProtocol.DASH -> {
                    val parsed = Parsed.Dash(DashManifestParser().parse(response.uri,response.bytes.inputStream()))
                    // Don't retain DRM declarations. Every source's selected
                    // init, timeline, sample format and protection checks
                    // still run in its own consumer after metadata lookup.
                    val manifest = parsed.manifest
                    val clear = (0 until manifest.periodCount).all { i ->
                        manifest.getPeriod(i).adaptationSets.all { set ->
                            set.representations.all { it.format.drmInitData == null }
                        }
                    }
                    if (cache && canReuse() && clear && !manifest.dynamic &&
                        response.uri == uri && response.metadataTtlMs > 0) synchronized(this) {
                        check(!closed)
                        val expiry = receipt + response.metadataTtlMs
                        if (expiry > nowMs()) {
                            entries[uri] = Entry(parsed,expiry)
                            while(entries.size > 6) entries.remove(entries.keys.first())
                        }
                    }
                    parsed
                }
                else -> if (acceptHls) Parsed.Dash(DashManifestParser().parse(response.uri,response.bytes.inputStream())) else null
            }
        } finally { response.bytes.fill(0) }
    }
    @Synchronized override fun close() { closed = true;entries.clear() }
}

/** Nearest ordered HLS start. Ties choose first original playlist entry,
 * including duplicate starts. */
internal fun nearestCastSegment(size: Int, targetUs: Long, at: (Int)->Long): Int? {
    if(size == 0)return null
    fun lowerBound(target:Long):Int {
        var low=0;var high=size
        while(low<high) {
            val mid=low+(high-low)/2
            if(at(mid)<target)low=mid+1 else high=mid
        }
        return low
    }
    val right=lowerBound(targetUs)
    if(right==0)return 0
    if(right==size)return lowerBound(at(size-1))
    val left=at(right-1)
    val selected=if((targetUs-left).toULong()<=(at(right)-targetUs).toULong())left else at(right)
    return lowerBound(selected)
}
