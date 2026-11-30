package app.apexview

import android.content.Context
import android.content.Intent
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.apexview.scene.SingleDecoderSceneTestActivity
import app.apexview.scene.ProtectedDecoderSceneView
import app.apexview.scene.VideoScene
import app.apexview.scene.VideoWindow
import app.apexview.tiled.HevcComposedPlayback
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong
import androidx.media3.common.Format
import android.media.MediaFormat
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Matched production map + native tower row comparison, with the existing
 * clear synthetic two-tile HEVC decoder fixture. No F1 account or DRM data.
 * Software emulator timings are relative evidence, never physical TV FPS.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class OverlayProductionComparisonAndroidTest {
    private enum class MapTrial { TRACK, EDGE, PIT }
    private enum class OverlayScope(val map: Boolean, val tower: Boolean) {
        BOTH(true, true), MAP(true, false), TOWER(false, true), OFF(false, false);
        val panels: Int get() = (if (map) 1 else 0) + (if (tower) 1 else 0)
    }
    private data class Trial(val mode: OverlayRendererMode, val hints: Boolean, val ordinal: Int, val map: MapTrial = MapTrial.TRACK)
    private data class FrameSample(val total: Long, val deadline: Long, val gpu: Long)
    private class Measurements {
        private val values = ArrayList<FrameSample>(512)
        private var droppedReports = 0
        @Synchronized fun add(sample: FrameSample, dropped: Int) {
            if (values.size < 4096) values.add(sample)
            droppedReports += dropped
        }
        @Synchronized fun snapshot(): Pair<List<FrameSample>, Int> = values.toList() to droppedReports
    }

    @Test fun pairedProductionMapAndTowerTrialsWithClearVideo() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val scope = OverlayScope.valueOf(InstrumentationRegistry.getArguments().getString("overlayScope") ?: "BOTH")
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext,
            SingleDecoderSceneTestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SingleDecoderSceneTestActivity
        val preferences = activity.getSharedPreferences("f1mv", Context.MODE_PRIVATE)
        val oldHints = preferences.getBoolean("overlayPerformanceHints", false)
        val trial = mutableStateOf(Trial(OverlayRendererMode.COMPOSE, false, 0))
        val measurement = AtomicReference<Measurements?>(null)
        val metricsThread = HandlerThread("OverlayComparisonMetrics").apply { start() }
        val frameListener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
            measurement.get()?.add(FrameSample(metrics.getMetric(FrameMetrics.TOTAL_DURATION),
                metrics.getMetric(FrameMetrics.DEADLINE), metrics.getMetric(FrameMetrics.GPU_DURATION)), dropped)
        }
        val failure = AtomicReference<String?>(null)
        val ready = CountDownLatch(1)
        val codecCallbacks = AtomicLong()
        val videoSubmissions = AtomicLong()
        var videoScene: VideoScene? = null
        var playback: HevcComposedPlayback? = null
        var video: ProtectedDecoderSceneView? = null
        var overlay: ComposeView? = null
        try {
            val full = instrumentation.context.assets.open("hevc_tizen_cmaf_grid.mp4").use { it.readBytes() }
            val boxes = splitBoxes(full)
            val firstMoof = boxes.first { it.first == "moof" }.second
            val media = boxes.filter { it.second >= firstMoof }.chunked(2).map {
                require(it.size == 2 && it[0].first == "moof" && it[1].first == "mdat")
                full.copyOfRange(it[0].second, it[1].third)
            }
            instrumentation.runOnMainSync {
                activity.window.addOnFrameMetricsAvailableListener(frameListener, Handler(metricsThread.looper))
                val source = HevcComposedPlayback(activity, full.copyOfRange(0, firstMoof), media)
                playback = source
                source.player.repeatMode = Player.REPEAT_MODE_ONE
                // Media3 DecoderCounters can be replaced at a loop/seek. Count
                // real codec callbacks and successful new-image EGL submissions
                // independently across the entire fixture lifetime.
                source.player.setVideoFrameMetadataListener(object : VideoFrameMetadataListener {
                    override fun onVideoFrameAboutToBeRendered(presentationTimeUs: Long,
                        releaseTimeNs: Long, format: Format, mediaFormat: MediaFormat?) {
                        codecCallbacks.incrementAndGet()
                    }
                })
                source.player.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        failure.set(error.errorCodeName); ready.countDown()
                    }
                })
                video = ProtectedDecoderSceneView(activity, protectedOutput = false).apply {
                    onFirstFrame = { ready.countDown() }
                    onClearVideoSubmittedForTest = { videoSubmissions.incrementAndGet() }
                    onFailure = { failure.set(it); ready.countDown() }
                }
                activity.root.addView(video, FrameLayout.LayoutParams(-1, -1))
                videoScene = VideoScene(800f, 600f, source.outputWidth,
                    source.outputHeight, 2, listOf(VideoWindow(10, 0, 0f, 0f, 400f, 225f, 0f),
                        VideoWindow(11, 1, 400f, 300f, 400f, 225f, 1f)))
                video!!.bind(source.player, requireNotNull(videoScene))
                overlay = ComposeView(activity).apply {
                    setContent { AppTheme { val selection = trial.value; key(selection) { Fixture(selection.mode, selection.map, scope) } } }
                }
                activity.root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
                source.prepare()
                source.player.play()
            }
            assertTrue("Clear video never presented", ready.await(30, TimeUnit.SECONDS))
            failure.get()?.let { throw AssertionError(it) }
            fun startPhase(positionMs: Long, speed: Float): Pair<Long, Long> {
                var before = 0L to 0L
                instrumentation.runOnMainSync {
                    val player = requireNotNull(playback).player
                    player.pause()
                    before = codecCallbacks.get() to videoSubmissions.get()
                    player.seekTo(positionMs)
                    player.setPlaybackSpeed(speed)
                    requireNotNull(video).bind(player, requireNotNull(videoScene), speed)
                    player.play()
                }
                return before
            }
            fun requireFreshOutput(candidate: Trial, phase: String, before: Pair<Long, Long>): Pair<Long, Long> {
                val deadline = SystemClock.elapsedRealtime() + 10_000L
                var codec: Long
                var submitted: Long
                do {
                    failure.get()?.let { throw AssertionError(it) }
                    codec = codecCallbacks.get() - before.first
                    submitted = videoSubmissions.get() - before.second
                    if (codec >= 2L && submitted >= 2L) return codec to submitted
                    SystemClock.sleep(50L)
                } while (SystemClock.elapsedRealtime() < deadline)
                var state = ""
                instrumentation.runOnMainSync {
                    val player = requireNotNull(playback).player
                    state = "state=${player.playbackState} playing=${player.isPlaying} " +
                        "positionMs=${player.currentPosition} durationMs=${player.duration} speed=${player.playbackParameters.speed}"
                }
                val detail = "backend=${candidate.mode} map=${candidate.map} trial=${candidate.ordinal} " +
                    "phase=$phase codecCallbacks=$codec newVideoSubmissions=$submitted $state"
                Log.e("PitwallOverlayTrial", "OUTPUT_FAILURE $detail")
                throw AssertionError("No fresh decoded video submitted during playback phase: $detail")
            }
            // Reverse the candidate order on the second pass to reduce warm-cache bias.
            val trials = listOf(Trial(OverlayRendererMode.COMPOSE, false, 1),
                Trial(OverlayRendererMode.NATIVE, false, 2), Trial(OverlayRendererMode.GLES, false, 3),
                Trial(OverlayRendererMode.GLES, true, 4), Trial(OverlayRendererMode.NATIVE, false, 5),
                Trial(OverlayRendererMode.COMPOSE, false, 6))
            val selectedTrials = when (scope) {
                OverlayScope.BOTH, OverlayScope.MAP -> MapTrial.entries.flatMapIndexed { i, map ->
                    trials.map { it.copy(ordinal = it.ordinal + i * trials.size, map = map) }
                }
                OverlayScope.TOWER -> trials
                OverlayScope.OFF -> listOf(trials.first(), trials.last())
            }
            for (candidate in selectedTrials) {
                instrumentation.runOnMainSync {
                    preferences.edit().putBoolean("overlayPerformanceHints", candidate.hints).apply()
                    playback?.player?.pause()
                    trial.value = candidate
                }
                SystemClock.sleep(2_000)
                instrumentation.runOnMainSync {
                    val root = requireNotNull(overlay)
                    assertEquals("Native map + tower selection or fallback", if (candidate.mode == OverlayRendererMode.NATIVE) scope.panels else 0,
                        countViews(root, OverlayNativeMarkerView::class.java))
                    assertEquals("GLES map + tower selection or fallback", if (candidate.mode == OverlayRendererMode.GLES) scope.panels else 0,
                        countViews(root, OverlayGlMarkerView::class.java))
                }
                val samples = Measurements()
                val cpu = Process.getElapsedCpuTime()
                val started = SystemClock.elapsedRealtime()
                val memoryBefore = memory()
                measurement.set(samples)
                val normalStarted = SystemClock.elapsedRealtime()
                val normalBefore = startPhase(0L, 1f)
                SystemClock.sleep(1_500)
                val normal = requireFreshOutput(candidate, "1x", normalBefore)
                val normalElapsed = SystemClock.elapsedRealtime() - normalStarted
                instrumentation.runOnMainSync { playback?.player?.pause() }
                SystemClock.sleep(500)
                val fastStarted = SystemClock.elapsedRealtime()
                val fastBefore = startPhase(100L, 1.5f)
                SystemClock.sleep(4_000)
                val fast = requireFreshOutput(candidate, "seek_1.5x", fastBefore)
                val fastElapsed = SystemClock.elapsedRealtime() - fastStarted
                measurement.set(null)
                val elapsed = SystemClock.elapsedRealtime() - started
                val cpuMs = Process.getElapsedCpuTime() - cpu
                val memoryAfter = memory()
                val (frames, missed) = samples.snapshot()
                val durations = frames.map { it.total }.filter { it > 0L }.sorted()
                if (scope != OverlayScope.OFF)
                    assertTrue("No actual window animation for ${candidate.mode} / $scope", durations.size >= 10)
                // Separate SurfaceView video can update without host-window FrameMetrics.
                val deadlineMisses = frames.count { it.deadline > 0L && it.total > it.deadline }
                val gpu = frames.map { it.gpu }.filter { it >= 0L }.sorted()
                instrumentation.runOnMainSync {
                    val root = requireNotNull(overlay)
                    assertEquals(if (candidate.mode == OverlayRendererMode.NATIVE) scope.panels else 0, countViews(root, OverlayNativeMarkerView::class.java))
                    assertEquals(if (candidate.mode == OverlayRendererMode.GLES) scope.panels else 0, countViews(root, OverlayGlMarkerView::class.java))
                    val counters = playback?.player?.videoDecoderCounters
                    counters?.ensureUpdated()
                    // These generation-scoped counters remain diagnostic only.
                    // Both playback phases independently proved fresh codec and EGL output above.
                    assertNotNull("Missing decoder counters", counters)
                    Log.i("PitwallOverlayTrial", "backend=${candidate.mode} hints=${candidate.hints} trial=${candidate.ordinal} " +
                        "frames=${durations.size} elapsedMs=$elapsed cpuMs=$cpuMs p50Ns=${percentile(durations,50)} " +
                        "p95Ns=${percentile(durations,95)} p99Ns=${percentile(durations,99)} maxNs=${durations.lastOrNull() ?: -1L} deadlineMisses=$deadlineMisses " +
                        "gpuP95Ns=${percentile(gpu,95)} missedReports=$missed pssBeforeKiB=${memoryBefore.first} " +
                        "pssAfterKiB=${memoryAfter.first} graphicsBeforeKiB=${memoryBefore.second} graphicsAfterKiB=${memoryAfter.second} " +
                        "videoRenderedCumulative=${counters?.renderedOutputBufferCount ?: -1} " +
                        "videoDroppedCumulative=${counters?.droppedBufferCount ?: -1} " +
                        "videoCodecCallbacks1x=${normal.first} videoSubmitted1x=${normal.second} " +
                        "videoCodecCallbacks15x=${fast.first} videoSubmitted15x=${fast.second} " +
                        "videoPhase1xMs=$normalElapsed videoPhase15xMs=$fastElapsed " +
                        "map=${candidate.map} fixture=22drivers_22rows_clear2tile scope=$scope")
                }
                failure.get()?.let { throw AssertionError(it) }
            }
        } finally {
            measurement.set(null)
            instrumentation.runOnMainSync {
                activity.window.removeOnFrameMetricsAvailableListener(frameListener)
                overlay?.let { it.disposeComposition(); activity.root.removeView(it) }
                video?.release()
                playback?.release()
                preferences.edit().putBoolean("overlayPerformanceHints", oldHints).apply()
                activity.finish()
            }
            metricsThread.quitSafely()
            metricsThread.join(2_000)
        }
    }

    private fun memory(): Pair<Int, String> {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss to (info.getMemoryStat("summary.graphics") ?: "unavailable")
    }

    private fun percentile(sorted: List<Long>, percent: Int): Long =
        if (sorted.isEmpty()) -1L else sorted[((sorted.size * percent + 99) / 100 - 1).coerceIn(0, sorted.lastIndex)]

    private fun countViews(view: View, type: Class<*>): Int =
        (if (type.isInstance(view)) 1 else 0) + (if (view is ViewGroup)
            (0 until view.childCount).sumOf { countViews(view.getChildAt(it), type) } else 0)

    private fun splitBoxes(bytes: ByteArray): List<Triple<String, Int, Int>> {
        val boxes = mutableListOf<Triple<String, Int, Int>>()
        var cursor = 0
        while (cursor < bytes.size) {
            require(cursor + 8 <= bytes.size)
            val size = ByteBuffer.wrap(bytes, cursor, 4).int
            require(size >= 8 && size <= bytes.size - cursor)
            boxes += Triple(String(bytes, cursor + 4, 4, Charsets.US_ASCII), cursor, cursor + size)
            cursor += size
        }
        return boxes
    }

    @Composable
    private fun Fixture(mode: OverlayRendererMode, map: MapTrial, scope: OverlayScope) {
        val timing = remember {
            val outline = FloatArray(600) { index ->
                val angle = (index / 2) * Math.PI * 2.0 / 300
                if (index % 2 == 0) (cos(angle) * 5000).toFloat() else (sin(angle) * 3500).toFloat()
            }
            val drivers = (1..22).associate { number ->
                number.toString() to DriverInfo(number.toString(), "D" + number.toString().padStart(2, '0'),
                    android.graphics.Color.HSVToColor(floatArrayOf(number * 15f, .8f, .95f)))
            }
            SessionTiming("Qualifying", drivers, emptyMap(), emptyMap(), outline, true,
                listOf(Corner(1, 5000f, 0f), Corner(2, 0f, 3500f)), 0L,
                marshalSectors = listOf(Corner(1, 5000f, 0f), Corner(2, 0f, 3500f), Corner(3, -5000f, 0f)))
        }
        val position = remember { mutableLongStateOf(0L) }
        var tick by remember { mutableIntStateOf(0) }
        val pitTick by remember { derivedStateOf { position.longValue / 33L } }
        if (scope != OverlayScope.OFF) LaunchedEffect(Unit) {
            var start = -1L
            while (true) withFrameNanos { nanos ->
                if (start < 0L) start = nanos
                val elapsed = (nanos - start) / 1_000_000L
                // The same seeded motion, speed change and one backward seek in every trial.
                position.longValue = if (elapsed < 4_000) elapsed else 1_000L + (elapsed - 4_000) * 3 / 2
                tick = (elapsed / 200L).toInt()
            }
        }
        val motion = remember(timing, position) {
            val cars = timing.drivers.keys.map { OverlayDrawCar(it) }
            OverlayMotionSource(position) { time ->
                cars.forEachIndexed { index, car ->
                    val angle = index * Math.PI * 2 / 22 + time * .0004
                    car.x = (cos(angle) * 5000).toFloat(); car.y = (sin(angle) * 3500).toFloat()
                    car.state = if (index == 2) LapState.PIT else if (index == 4) LapState.PUSH else LapState.OUT_LAP
                }
                cars
            }
        }
        val initial = remember(motion) { motion.carsAt(0L).map { Car(it.number, it.x, it.y, it.state) } }
        Row(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                if (scope.map) {
                val flags = remember(tick / 5) {
                    when ((tick / 5) % 4) {
                        1 -> FlagPicture(TrackCondition.CLEAR, mapOf(2 to 2))
                        2 -> FlagPicture(TrackCondition.SAFETY_CAR, emptyMap())
                        3 -> FlagPicture(TrackCondition.SAFETY_CAR_ENDING, emptyMap())
                        else -> FlagPicture(TrackCondition.CLEAR, emptyMap())
                    }
                }
                val density = LocalDensity.current
                if (map == MapTrial.PIT) {
                    val w = with(density) { maxWidth.toPx() }; val h = with(density) { maxHeight.toPx() }
                    val f = (pitTick * .003f).mod(1f)
                    val data = PitCircleData(85_000L, initial.filter { it.number != "3" }.mapIndexed { i, car ->
                        OnCircle(car, (i / 21f + f).mod(1f), i.toFloat())
                    }, mapOf("3" to f), initial.associate { it.number to "+0.321" },
                        "1", (f + .35f).mod(1f), "4" to 500L, 1f, .1f, .2f,
                        listOf(1 to .2f, 2 to .6f), 15, 3, 22_000L, 2, true, false, flags.track)
                    PitCircleDrawing(timing, data, w, h, androidx.compose.ui.geometry.Offset(w / 2, h / 2),
                        (minOf(w, h) / 2 - with(density) { 56.dp.toPx() }).coerceAtLeast(1f),
                        if (tick >= 20) .7f else 1f, rendererMode = mode)
                } else if (map == MapTrial.EDGE) EdgeDrawingContent(timing, with(density) { maxWidth.toPx() },
                    with(density) { maxHeight.toPx() }, with(density) { 30.dp.toPx() }, 0f,
                    if (tick >= 20) .7f else 1f, tick * 200L, initial, null, flags, leader = "1",
                    dotSizeDp = 5f, labelSizeSp = 10f, motion = motion, rendererMode = mode)
                else TrackDrawingContent(timing, with(density) { maxWidth.toPx() },
                    with(density) { maxHeight.toPx() }, if (tick >= 25) 0.15f else 0f,
                    if (tick >= 20) .7f else 1f, 5f, 10f, tick * 200L, initial,
                    null, flags, leader = "1", motion = motion, rendererMode = mode)
                }
            }
            Column(Modifier.width(220.dp).fillMaxHeight()) {
                if (scope.tower) {
                val rows = timing.drivers.values.mapIndexed { index, driver ->
                    val sectors = remember(index, tick / 2) {
                        List(3) { sector -> SectorCell("28.123", Pace.entries[(sector + index) % Pace.entries.size],
                            List(6) { (it + sector + tick / 2) % 4 }) }
                    }
                    val state = CardState(index + 1, sectors, sectors, tick * 200L,
                        SectorCell("1:24.123", Pace.GREEN), "+0.321", index == 2,
                        toLeader = "+${index}.321", ahead = "+0.321", bestLap = SectorCell("1:23.123", Pace.PURPLE),
                        positionChange = index % 3 - 1, stopped = index == 3)
                    driver.number to state
                }
                val tyres = timing.drivers.keys.mapIndexed { index, number -> number to Tyre("SOFT", index + 1) }.toMap()
                val speeds = timing.drivers.keys.mapIndexed { index, number -> number to (250 + index + tick % 3 to 6) }.toMap()
                TimingTowerContents(timing, rows, towerSessionHeader(timing, tick * 200L), tyres, speeds,
                    "1", "km/h", true, rendererMode = mode) {}
                }
            }
        }
    }
}
