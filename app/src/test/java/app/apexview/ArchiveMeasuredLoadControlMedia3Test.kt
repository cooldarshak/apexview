package app.apexview

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleQueue
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.FixedTrackSelection
import androidx.media3.exoplayer.upstream.DefaultAllocator
import app.apexview.tiled.HevcArchiveVodSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * Real pinned Media3 classes, actual SampleQueue allocator ownership and the
 * production LoadControl wrapper. The caller drives the decision boundary
 * and synthetic timestamps; this is NOT a real ExoPlayer scheduler/network
 * trace, decoded playback, physical PSS test or candidate promotion.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ArchiveMeasuredLoadControlMedia3Test {
    private class Route(guard: Boolean, wrapped: Boolean = true) : AutoCloseable {
        val backing = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
        val ledger = Media3SourceAllocationLedger()
        val policy = ArchiveForwardBufferPolicy(guardInFlightService = guard)
        private val delegate = DefaultLoadControl.Builder().setAllocator(backing)
            .setBufferDurationsMs(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                DefaultLoadControl.DEFAULT_MAX_BUFFER_MS, 1000, 2000).build()
        val control: LoadControl = if (wrapped)
            ArchiveMeasuredLoadControl(delegate, policy) { backing.totalBytesAllocated.toLong() }
            else delegate
        private val id = PlayerId("m66-test")
        private val timeline = SinglePeriodTimeline(600_000_000L, true, false, false,
            null, MediaItem.Builder().setUri(HevcArchiveVodSession.MANIFEST_URI).build())
        private val period = MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0))
        private val videoFormat = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265)
            .setWidth(1920).setHeight(1080).build()
        private val audioFormat = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setSampleRate(48000).setChannelCount(2).build()
        private val videoGroup = TrackGroup("video", videoFormat)
        private val audioGroup = TrackGroup("audio", audioFormat)
        private val production = ArchiveForwardBufferPolicy.ProductionWindow()
        private val video: SampleQueue
        private val audio: SampleQueue
        private val block = ByteArray(C.DEFAULT_BUFFER_SEGMENT_SIZE)
        init {
            control.onPrepared(id)
            control.onTracksSelected(parameters(0), TrackGroupArray(videoGroup, audioGroup),
                arrayOf(FixedTrackSelection(videoGroup, 0), FixedTrackSelection(audioGroup, 0)))
            // Both real source queues borrow the same player allocator but
            // must retire their independent source-owned blocks.
            video = SampleQueue.createWithoutDrm(ledger.allocator(control.getAllocator(id),
                Media3SourceAllocationLedger.Kind.ARCHIVE_VIDEO))
            audio = SampleQueue.createWithoutDrm(ledger.allocator(control.getAllocator(id),
                Media3SourceAllocationLedger.Kind.PROGRAMME_AUDIO_SOURCE))
            video.format(videoFormat)
            audio.format(audioFormat)
            policy.bindProduction(production)
            policy.select(true, 1, -1)
        }
        private fun parameters(bufferedUs: Long, speed: Float = 1f,
            play: Boolean = true, rebuffer: Boolean = false,
            lastRebufferMs: Long = C.TIME_UNSET, liveOffset: Long = C.TIME_UNSET) =
            LoadControl.Parameters(id, timeline, period, 0L, bufferedUs, speed, play,
                rebuffer, liveOffset, lastRebufferMs)

        private fun append(queue: SampleQueue, atUs: Long) {
            queue.sampleData(ParsableByteArray(block), block.size)
            queue.sampleMetadata(atUs, C.BUFFER_FLAG_KEY_FRAME, block.size, 0, null)
        }
        fun queueFiveGroups() {
            repeat(5) { i ->
                val atUs = (i + 1L) * 6_000_000
                append(video, atUs)
                append(audio, atUs)
            }
        }
        fun bufferedUs(): Long = minOf(video.largestQueuedTimestampUs, audio.largestQueuedTimestampUs)
            .coerceAtLeast(0L)
        fun continueLoading(speed: Float = 1f, play: Boolean = true,
            rebuffer: Boolean = false, lastRebufferMs: Long = C.TIME_UNSET,
            liveOffset: Long = C.TIME_UNSET): Boolean = control.shouldContinueLoading(
            parameters(bufferedUs(), speed, play, rebuffer, lastRebufferMs, liveOffset))
        fun start(bufferedUs: Long, speed: Float, rebuffer: Boolean): Boolean =
            control.shouldStartPlayback(parameters(bufferedUs, speed, rebuffer = rebuffer))
        fun qualify() {
            val now = SystemClock.elapsedRealtime()
            repeat(6) { i ->
                production.record(500, 6000, now)
                val v = 10L + i
                val a = 20L + i
                policy.startChild(v, 0, startedMs = now)
                policy.startChild(a, 1, startedMs = now)
                policy.complete(v, 500, 6000, now)
                policy.complete(a, 500, 6000, now)
            }
        }
        fun resetForSeek() {
            policy.reset()
            video.reset()
            audio.reset()
        }
        override fun close() {
            try {
                video.release()
                audio.release()
                assertTrue(ledger.isEmpty())
                assertEquals(0, backing.totalBytesAllocated)
            } finally {
                control.onReleased(id)
                backing.trim()
            }
        }
    }

    @Test fun realDelegateAndSampleQueuesPreserveFallbackAndRetireAcrossSeek() {
        Route(guard = true).use { candidate ->
            Route(guard = false, wrapped = false).use { reference ->
                for (route in listOf(candidate, reference)) {
                    route.queueFiveGroups()
                    assertEquals(30_000_000L, route.bufferedUs())
                    assertEquals(10 * C.DEFAULT_BUFFER_SEGMENT_SIZE, route.backing.totalBytesAllocated)
                }
                // Unknown qualification returns the actual delegate decision.
                assertTrue(reference.continueLoading())
                assertEquals(reference.continueLoading(), candidate.continueLoading())
                candidate.qualify()
                // This is the existing qualified optional hold, not a new
                // cap: no allocation is evicted by this load decision.
                val bytes = candidate.backing.totalBytesAllocated
                assertFalse(candidate.continueLoading(play = false))
                assertEquals(bytes, candidate.backing.totalBytesAllocated)
                // In-flight overrun invalidates the isolated guard. Real
                // delegate must resume, at either supported playback speed.
                candidate.policy.startChild(99L, 0, startedMs = SystemClock.elapsedRealtime())
                ShadowSystemClock.advanceBy(Duration.ofMillis(501))
                assertTrue(candidate.continueLoading(speed = 1.5f))
                assertNull(candidate.policy.target(SystemClock.elapsedRealtime(), 1.5f))
                assertEquals(bytes, candidate.backing.totalBytesAllocated)
                candidate.resetForSeek()
                reference.resetForSeek()
                assertEquals(0, candidate.backing.totalBytesAllocated)
                assertTrue(candidate.ledger.isEmpty())
                assertEquals(reference.continueLoading(), candidate.continueLoading())
                for (speed in listOf(1f, 1.5f)) {
                    for (rebuffer in listOf(false, true)) {
                        for (duration in listOf(0L, 1_000_000L, 3_000_000L)) {
                            assertEquals(reference.start(duration, speed, rebuffer),
                                candidate.start(duration, speed, rebuffer))
                        }
                    }
                }
            }
        }
    }

    @Test fun realDelegateBypassesOptionalHoldOnRebufferLiveAndSelectionReset() {
        Route(guard = true).use { route ->
            route.queueFiveGroups()
            route.qualify()
            assertFalse(route.continueLoading())
            assertTrue(route.continueLoading(rebuffer = true))
            assertTrue(route.continueLoading(lastRebufferMs = SystemClock.elapsedRealtime()))
            assertTrue(route.continueLoading(liveOffset = 5_000_000L))
            route.policy.select(true, 2, -1)
            assertTrue(route.continueLoading())
            assertEquals(10 * C.DEFAULT_BUFFER_SEGMENT_SIZE, route.backing.totalBytesAllocated)
        }
    }
}
