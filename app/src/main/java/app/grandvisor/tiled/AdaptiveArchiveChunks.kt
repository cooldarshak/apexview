package app.grandvisor.tiled

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.dash.BaseUrlExclusionList
import androidx.media3.exoplayer.dash.DashChunkSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.dash.PlayerEmsgHandler
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.source.chunk.Chunk
import androidx.media3.exoplayer.source.chunk.ChunkHolder
import androidx.media3.exoplayer.source.chunk.MediaChunk
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.FixedTrackSelection
import androidx.media3.exoplayer.upstream.CmcdConfiguration
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoaderErrorThrower

/**
 * The DASH period, ChunkSampleStream and audio children live for the entire
 * replay. Each layout owns its own MPD and extractor, so Media3 emits the new
 * Format and codec initialization before delivering the first new picture.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class AdaptiveArchiveChunks(private val graph: HevcArchiveVodSession) : DashChunkSource.Factory {
    override fun createDashChunkSource(
        errors: LoaderErrorThrower, manifest: DashManifest, exclusions: BaseUrlExclusionList,
        period: Int, sets: IntArray, selection: ExoTrackSelection, type: Int, offset: Long,
        events: Boolean, captions: List<Format>, emsg: PlayerEmsgHandler.PlayerTrackEmsgHandler?,
        listener: TransferListener?, player: PlayerId, cmcd: CmcdConfiguration?,
    ): DashChunkSource {
        check(type == C.TRACK_TYPE_VIDEO && !manifest.dynamic && sets.size == 1 && selection.length() == 1)
        fun chunks(session: HevcArchiveVodSession): DashChunkSource {
            val mpd = if (session === graph) manifest else checkNotNull(session.preparedStaticManifest())
            val representation = mpd.getPeriod(period).adaptationSets[sets.single()].representations.single()
            val track = FixedTrackSelection(TrackGroup(representation.format), 0)
            return DefaultDashChunkSource.Factory(session.videoChunkDataSource(graph)).createDashChunkSource(
                errors, mpd, exclusions, period, sets, track, type, offset, events, captions, emsg, listener, player, cmcd)
        }
        val initial = graph.localVideoSplice.active() ?: graph
        return object : DashChunkSource {
            private var current = chunks(initial)

            override fun updateManifest(newManifest: DashManifest, newPeriodIndex: Int) {
                check(!newManifest.dynamic && newPeriodIndex == period)
            }

            override fun updateTrackSelection(trackSelection: ExoTrackSelection) {
                check(trackSelection.length() == 1)
            }

            override fun getAdjustedSeekPositionUs(positionUs: Long, seekParameters: SeekParameters) =
                current.getAdjustedSeekPositionUs(positionUs, seekParameters)

            override fun shouldCancelLoad(playbackPositionUs: Long, loadingChunk: Chunk,
                queue: List<MediaChunk>): Boolean {
                // ChunkSampleStream checks that no renderer has read the loading
                // chunk before asking us. Stop only the exact obsolete tail.
                // The preceding chunk stays queued, so getNextChunk can claim
                // the prepared IDR without waiting for an unused download.
                val boundary = graph.localVideoSplice.discardFrom()
                if (boundary != null && loadingChunk is MediaChunk &&
                    queue.size >= 2 && queue.last() === loadingChunk &&
                    loadingChunk.chunkIndex >= boundary.toLong() &&
                    queue[queue.lastIndex-1].nextChunkIndex == loadingChunk.chunkIndex &&
                    loadingChunk.startTimeUs > playbackPositionUs && !loadingChunk.isLoadCompleted) {
                    if (loadingChunk.chunkIndex == boundary.toLong()) return true
                    // The target may already be queued while a later group is
                    // loading. Yield only if the full obsolete tail is present,
                    // still ahead of playback and preceded by retained media.
                    val first = getPreferredQueueSize(playbackPositionUs, queue)
                    if (first in 1 until queue.lastIndex &&
                        (first..queue.lastIndex).all { queue[it-1].nextChunkIndex == queue[it].chunkIndex } &&
                        graph.localVideoSplice.yieldLaterLoad(boundary)) return true
                }
                return current.shouldCancelLoad(playbackPositionUs, loadingChunk, queue)
            }

            override fun getPreferredQueueSize(positionUs: Long, queue: List<MediaChunk>): Int {
                val number = graph.localVideoSplice.discardFrom() ?: return queue.size
                val first = queue.indexOfFirst { it.chunkIndex == number.toLong() }
                // A renderer can read ahead. ChunkSampleStream checks its actual
                // read index again before discarding anything.
                return if (first > 0 && queue[first].startTimeUs > positionUs) first else queue.size
            }

            override fun getNextChunk(info: LoadingInfo, loadUs: Long, queue: List<MediaChunk>, out: ChunkHolder) {
                if (!graph.localVideoSplice.allowsLoad()) {
                    out.clear()
                    return
                }
                val index = queue.lastOrNull()?.nextChunkIndex ?: graph.segmentAt(loadUs).toLong()
                if (index in 0L until graph.segmentCount.toLong()) {
                    val candidate = graph.localVideoSplice.claimBoundary(index.toInt())
                    if (candidate != null) {
                        val replacement = chunks(candidate)
                        current.release()
                        current = replacement
                    }
                }
                current.getNextChunk(info, loadUs, queue, out)
                if (!graph.localVideoSplice.allowsLoad()) out.clear()
            }

            override fun onChunkLoadCompleted(chunk: Chunk) = current.onChunkLoadCompleted(chunk)

            override fun maybeThrowError() {
                if (!graph.localVideoSplice.allowsLoad()) throw java.io.IOException("Archive video graph retired")
                current.maybeThrowError()
            }
            override fun onChunkLoadError(chunk: Chunk, cancelable: Boolean,
                error: LoadErrorHandlingPolicy.LoadErrorInfo, policy: LoadErrorHandlingPolicy) =
                current.onChunkLoadError(chunk, cancelable, error, policy)

            override fun release() = current.release()
        }
    }
}
