package app.apexview.tiled

import android.graphics.ImageFormat
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real finite archive path from the same clear generated HEVC fixture,
 * through actual HLS parsing, CmafHttpReader, archive composition/leases,
 * Media3 DASH and an output Surface. No F1 credentials or protected pixels.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class ArchiveStartupPlaybackAndroidTest {
    private data class Fixture(val init: ByteArray, val media: List<ByteArray>, val playlist: HlsMediaPlaylist)
    private fun fixture(dir: File): Fixture {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val bytes = instrument.context.assets.open("hevc_tizen_cmaf_grid.mp4").use { it.readBytes() }
        val boxes = mutableListOf<Triple<String, Int, Int>>()
        var at = 0
        while (at < bytes.size) {
            require(at + 8 <= bytes.size)
            val size = ByteBuffer.wrap(bytes, at, 4).int
            require(size >= 8 && size <= bytes.size - at)
            boxes += Triple(String(bytes, at + 4, 4, Charsets.US_ASCII), at, at + size)
            at += size
        }
        val first = boxes.indexOfFirst { it.first == "moof" }
        require(first > 0)
        val init = bytes.copyOfRange(0, boxes[first].second)
        val report = CmafBoxInspector.inspect(init)
        val fragments = boxes.drop(first).chunked(2).map {
            require(it.size == 2 && it[0].first == "moof" && it[1].first == "mdat")
            bytes.copyOfRange(it[0].second, it[1].third)
        }
        val durationUs = fragments.map { media ->
            val fragment = CmafBoxInspector.inspect(media, report).fragments.single()
            require(fragment.sampleTimings.first().sampleFlags?.let { it and 0x10000L == 0L } == true)
            (requireNotNull(fragment.totalDurationTicks) * 1_000_000L / requireNotNull(fragment.timescale))
        }
        File(dir, "init.mp4").writeBytes(init)
        fragments.forEachIndexed { i, b -> File(dir, "source-$i.m4s").writeBytes(b) }
        val playlist = buildString {
            append("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-INDEPENDENT-SEGMENTS\n")
            append("#EXT-X-TARGETDURATION:${(durationUs.maxOrNull()!! + 999_999L) / 1_000_000L}\n")
            append("#EXT-X-MAP:URI=\"init.mp4\"\n")
            durationUs.forEachIndexed { i, us ->
                append("#EXTINF:${String.format(Locale.US, "%.6f", us / 1_000_000.0)},\nsource-$i.m4s\n")
            }
            append("#EXT-X-ENDLIST\n")
        }
        val parsed = HlsPlaylistParser().parse(Uri.fromFile(File(dir, "fixture.m3u8")),
            ByteArrayInputStream(playlist.toByteArray())) as HlsMediaPlaylist
        return Fixture(init, fragments, parsed)
    }

    @Test fun matchedActualArchiveHandoffRetainsOnlyOneDecoderAndMeasuresFirstFrame() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val dir = java.nio.file.Files.createTempDirectory(instrument.targetContext.cacheDir.toPath(), "archive-handoff").toFile()
        val samples = mutableListOf<Pair<Boolean, Long>>()
        try {
            val fixture = fixture(dir)
            fun session() = HevcArchiveVodSession(CmafHttpReader(FileDataSource.Factory()), listOf(
                HevcArchiveVodSession.Input("fixture", fixture.playlist, null, fixture.init.copyOf(),
                    CmafBoxInspector.inspect(fixture.init), requireNotNull(fixture.playlist.segments.first().initializationSegment))
            ), "fixture")
            // Alternate matched conditions to avoid always warming the same candidate last.
            for (retain in listOf(false, true, true, false)) {
                session().use { archive ->
                    val startup = ArchiveCompositionStartup(stage = { stage, elapsed ->
                        Log.i("PitwallArchiveProof", "ARCHIVE_MATCHED_STAGE retain=$retain stage=$stage elapsedMs=$elapsed")
                    })
                    var host: ExoPlayer? = null
                    var sink: ImageReader? = null
                    val drain = HandlerThread("PitwallArchiveMatched").apply { start() }
                    val decoded = CountDownLatch(1)
                    val error = AtomicReference<String?>(null)
                    val active = AtomicInteger()
                    val peak = AtomicInteger()
                    val initializations = AtomicInteger()
                    val releasedAt = AtomicLong()
                    val frameAt = AtomicLong()
                    try {
                        runBlocking {
                            startup.start(preflight = {
                                archive.prepare(0L)
                                archive.prepareHandoffAt(0L, retainForDecoder = retain)
                                archive
                            }, releaseSources = {
                                releasedAt.set(SystemClock.elapsedRealtime())
                            }, replaceHost = { prepared ->
                                instrument.runOnMainSync {
                                    val reader = ImageReader.newInstance(prepared.width, prepared.height,
                                        ImageFormat.YUV_420_888, 3)
                                    sink = reader
                                    reader.setOnImageAvailableListener({ available ->
                                        while (true) {
                                            val image = available.acquireNextImage() ?: break
                                            image.close()
                                            if (frameAt.compareAndSet(0L, SystemClock.elapsedRealtime())) decoded.countDown()
                                        }
                                    }, Handler(drain.looper))
                                    val player = ExoPlayer.Builder(instrument.targetContext).build()
                                    host = player
                                    player.addListener(object : Player.Listener {
                                        override fun onPlayerError(failure: PlaybackException) {
                                            error.set(failure.errorCodeName)
                                            decoded.countDown()
                                        }
                                    })
                                    player.addAnalyticsListener(object : AnalyticsListener {
                                        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime,
                                            decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                                            initializations.incrementAndGet()
                                            val count = active.incrementAndGet()
                                            peak.updateAndGet { maxOf(it, count) }
                                        }
                                        override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                                            active.decrementAndGet()
                                        }
                                    })
                                    player.setVideoSurface(reader.surface)
                                    player.setMediaSource(DashMediaSource.Factory(prepared.dataSourceFactory())
                                        .createMediaSource(MediaItem.fromUri(HevcArchiveVodSession.MANIFEST_URI)))
                                    player.prepare()
                                    player.playWhenReady = true
                                }
                                assertTrue("Archive never produced a real frame", decoded.await(30, TimeUnit.SECONDS))
                                error.get()?.let { throw AssertionError(it) }
                                assertTrue(frameAt.get() >= releasedAt.get())
                                prepared.finishPreparedHandoff()
                            }, restoreSources = { instrument.runOnMainSync { host?.release(); host = null } },
                                dispose = { it.finishPreparedHandoff() })
                        }
                        assertEquals(1, initializations.get())
                        assertEquals(1, peak.get())
                        val blankMs = frameAt.get() - releasedAt.get()
                        samples += retain to blankMs
                        Log.i("PitwallArchiveProof", "ARCHIVE_MATCHED_FIRST_FRAME retain=$retain blankMs=$blankMs decoderInitializations=${initializations.get()} peakDecoders=${peak.get()}")
                    } finally {
                        instrument.runOnMainSync { host?.release(); sink?.setOnImageAvailableListener(null, null) }
                        drain.quitSafely(); drain.join(5000L); sink?.close()
                    }
                }
            }
            assertEquals(2, samples.count { it.first })
            assertEquals(2, samples.count { !it.first })
            // Raw matched timings, not a claimed speedup on unqualified devices.
            Log.i("PitwallArchiveProof", "ARCHIVE_MATCHED_SUMMARY cold=${samples.filterNot { it.first }.map { it.second }} retained=${samples.filter { it.first }.map { it.second }}")

            // Supersession occurs after real archive preparation, before any decoder ownership.
            session().use { archive ->
                val startup = ArchiveCompositionStartup()
                try {
                    runBlocking {
                        startup.start(preflight = { archive.prepare(0L); archive.prepareHandoffAt(0L, true); archive },
                            releaseSources = { fail("Obsolete real archive touched decoder") },
                            replaceHost = { fail("Obsolete real archive installed a host") },
                            restoreSources = { fail("Untouched source was rolled back") },
                            dispose = { it.finishPreparedHandoff() },
                            validatePrepared = { throw CancellationException("fixture superseded") })
                    }
                    fail("Expected supersession")
                } catch (_: CancellationException) {}
                assertFalse(startup.sourceDecodersTouched)
                assertFalse(startup.hostReplaced)
            }
        } finally { dir.deleteRecursively() }
    }
}
