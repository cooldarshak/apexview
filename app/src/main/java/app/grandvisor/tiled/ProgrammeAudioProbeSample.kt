package app.grandvisor.tiled

import android.net.Uri
import androidx.media3.common.util.UriUtil
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import java.io.File

/** Copy a bounded excerpt of the currently authorized commentary for the isolated A/B. */
internal object ProgrammeAudioProbeSample {
    private const val MAX_BYTES = 2_000_000
    private const val MAX_DURATION_US = 10_000_000L

    fun copy(reader: CmafHttpReader, uri: Uri, startUs: Long, durationUs: Long,
             positionUs: Long, destination: File): Boolean {
        val response = reader.read(uri, MAX_BYTES)
        val playlist = try {
            HlsPlaylistParser().parse(response.uri, response.bytes.inputStream()) as? HlsMediaPlaylist
        } finally {
            response.bytes.fill(0)
        } ?: return false
        if (!playlist.hasEndTag || playlist.discontinuitySequence != 0 || !playlist.hasProgramDateTime ||
            !ArchiveAudioSelectionPlan.sameTimeline(playlist.startTimeUs,startUs,playlist.durationUs,durationUs) ||
            playlist.segments.isEmpty() || playlist.tags.any {
                it.startsWith("#EXT-X-KEY:") && it != "#EXT-X-KEY:METHOD=NONE"
            }) return false

        val index = playlist.segments.indexOfLast { it.relativeStartTimeUs <= positionUs }
        val first = playlist.segments.getOrNull(index) ?: return false
        if (positionUs - first.relativeStartTimeUs >= first.durationUs || first.durationUs !in 1..MAX_DURATION_US)
            return false
        val init = first.initializationSegment ?: return false
        if (!clear(init)) return false
        val segments = mutableListOf(first)
        val second = playlist.segments.getOrNull(index + 1)
        if (first.durationUs < 2_000_000L && second != null &&
            second.relativeStartTimeUs == first.relativeStartTimeUs + first.durationUs &&
            second.durationUs in 1..(MAX_DURATION_US - first.durationUs) &&
            second.initializationSegment === init) segments += second
        if (segments.any { !clear(it) || it.relativeDiscontinuitySequence != first.relativeDiscontinuitySequence })
            return false

        fun read(segment: HlsMediaPlaylist.Segment, limit: Int) = reader.read(
            UriUtil.resolveToUri(playlist.baseUri, segment.url), limit, segment.byteRangeOffset,
            segment.byteRangeLength, validateContainerFraming = true
        ).bytes

        val initialization = read(init, MAX_BYTES)
        var copied = false
        try {
            val report = CmafBoxInspector.inspect(initialization)
            val track = report.tracks.singleOrNull()
            val trackId = track?.trackId ?: return false
            if (report.errors.isNotEmpty() || track.handler != "soun" || track.sampleEntry != "mp4a" ||
                track.encrypted || track.sampleDescriptionCount != 1 || initialization.size >= MAX_BYTES) return false
            destination.outputStream().use { output ->
                output.write(initialization)
                var remaining = MAX_BYTES - initialization.size
                for (segment in segments) {
                    val fragment = read(segment, remaining)
                    try {
                        val inspected = CmafBoxInspector.inspect(fragment, report)
                        if (inspected.errors.isNotEmpty() || inspected.fragments.isEmpty() ||
                            inspected.fragments.any { it.trackId != trackId || it.sampleEncryptionBoxPresent ||
                                it.sampleGroupEncryptionPresent || it.sampleAuxiliarySizesPresent || it.sampleAuxiliaryOffsetsPresent })
                            return false
                        output.write(fragment)
                        remaining -= fragment.size
                    } finally {
                        fragment.fill(0)
                    }
                }
                copied = true
            }
        } finally {
            initialization.fill(0)
            if (!copied) destination.delete()
        }
        return copied
    }

    private fun clear(segment: HlsMediaPlaylist.Segment) = !segment.hasGapTag &&
        segment.drmInitData == null && segment.fullSegmentEncryptionKeyUri == null
}
