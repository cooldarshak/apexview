package app.apexview

import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import app.apexview.scene.SingleDecoderSceneTestActivity
import java.io.File
import kotlin.math.roundToInt
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SingleFeedRelayoutAndroidTest {
    @Test
    fun removingTheMainTileRefitsTheSurvivingDirectFeedAndKeepsItFittedOnResize() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val prefsName = "single_feed_relayout_test"
        target.deleteSharedPreferences(prefsName)
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences(if (name == "f1mv") prefsName else name, mode)
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        instrumentation.runOnMainSync {
            val app = AppState(context, scope, "PitwallOfflineProof", "0") {}
            try {
                val width = 1536f
                val height = 716f
                app.installOfflineHudProof(offlineHudTiming(), 0L, width, height,
                    withTower = false, mode = MapMode.OFF)
                fun addTile(id: Int): Tile {
                    val player = FeedPlayer(context, PlayInfo("https://offline.invalid/hud.mpd", null, "DASH"),
                        "", "", "PitwallOfflineProof", false, false, "en",
                        startWithVideo = false, offlineHudProof = true)
                    return Tile(id, 900_001L, Channel("Camera $id", id, id == 1), player)
                        .also { app.tiles.add(it) }
                }

                val first = addTile(1)
                val survivor = addTile(2)
                app.chooseLayout(LayoutMode.FEATURED)
                app.layoutIfRequested(width, height)
                val oldWidth = survivor.w

                app.remove(first)
                assertSame(survivor, app.tiles.single())
                assertTrue(app.automaticSingleFeedLayout)
                assertTrue(survivor.w > oldWidth)
                assertFitted(survivor, width, height)

                for ((resizedWidth, resizedHeight) in listOf(1536f to 700f, 716f to 1536f)) {
                    app.onCanvasResized(resizedWidth, resizedHeight)
                    app.layoutIfRequested(resizedWidth, resizedHeight)
                    assertFitted(survivor, resizedWidth, resizedHeight)
                }
            } finally {
                scope.cancel()
                app.stopAll()
                target.deleteSharedPreferences(prefsName)
            }
        }
    }

    @Test
    fun removingFourOnboardsPresentsBroadcastOutToTheTowerWithoutTogglingIt() {
        assertBroadcastEdges(initialCount = 1)
        assertBroadcastEdges(initialCount = 5)
        assertBroadcastEdges(initialCount = 5, individualRemovals = true)
    }

    private fun assertBroadcastEdges(initialCount: Int, individualRemovals: Boolean = false) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(target, SingleDecoderSceneTestActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SingleDecoderSceneTestActivity
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val prefsName = "five_feed_relayout_test"
        target.deleteSharedPreferences(prefsName)
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences(if (name == "f1mv") prefsName else name, mode)
        }
        val clip = File.createTempFile("broadcast-edges", ".mp4", target.cacheDir)
        var app: AppState? = null
        val points = mutableListOf<Pair<Int, Int>>()
        try {
            instrumentation.context.assets.open("single-feed-fit.mp4").use { input ->
                clip.outputStream().use { input.copyTo(it) }
            }
            instrumentation.waitForIdleSync()
            lateinit var state: AppState
            lateinit var tiles: List<Tile>
            val width = minOf(activity.root.width, 1000).toFloat()
            val height = minOf(activity.root.height, (width * 1080 / 2316).roundToInt()).toFloat()
            instrumentation.runOnMainSync {
                state = AppState(context, scope, "PitwallOfflineProof", "0") {}
                app = state
                state.installOfflineHudProof(offlineHudTiming(), 0L, width, height)
                state.chooseLayout(LayoutMode.FEATURED)
                state.chooseSnap(true)
                tiles = (1..initialCount).map { id ->
                    val feed = FeedPlayer(context, PlayInfo("https://offline.invalid/hud.mpd", null, "DASH"),
                        "", "", "PitwallOfflineProof", false, false, "en", startWithVideo = false, offlineHudProof = true)
                    Tile(id, 900_001L, Channel("Camera $id", id, id == 1), feed).also { state.tiles.add(it) }
                }
                state.layoutIfRequested(width, height)
                val view = ComposeView(activity)
                activity.root.addView(view, FrameLayout.LayoutParams(width.toInt(), height.toInt()))
                view.setContent {
                    AppTheme { Box(Modifier.fillMaxSize()) { PlaybackVideoCanvas(state, width, height) } }
                }

            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                val broadcast = tiles.first()
                val oldWidth = broadcast.w
                val origin = IntArray(2)
                activity.root.getLocationOnScreen(origin)
                when {
                    initialCount == 1 -> state.applyVideoBudget()
                    individualRemovals -> tiles.drop(1).forEach(state::remove)
                    else -> state.applyPickedFeedBatch(broadcast.contentId, tiles.drop(1), emptyList(), false)
                }
                assertTrue("Fixture broadcast must have its video track enabled", broadcast.feed.showingVideo)
                assertSame(broadcast, state.tiles.single())
                assertTrue(state.towerOpen && state.mapMode == MapMode.TRACK)
                val expectedWidth = minOf(state.towerSpot.x, height * 16f / 9f)
                if (initialCount > 1) assertTrue("Expected growth into the old onboard area", expectedWidth > oldWidth)
                assertEquals(expectedWidth, broadcast.w, 1f)
                val expectedHeight = expectedWidth * 9f / 16f
                val left = origin[0] + (state.towerSpot.x - expectedWidth) / 2
                val top = origin[1] + (height - expectedHeight) / 2
                // The synthetic clip has a yellow border on all four sides.
                for ((x, y) in listOf(.02f to .5f, .98f to .5f, .5f to .02f, .5f to .98f)) {
                    points.add((left + expectedWidth * x).roundToInt() to (top + expectedHeight * y).roundToInt())
                }
                broadcast.feed.player.apply {
                    setMediaSource(ProgressiveMediaSource.Factory(FileDataSource.Factory())
                        .createMediaSource(MediaItem.fromUri(Uri.fromFile(clip))))
                    repeatMode = Player.REPEAT_MODE_ONE
                    prepare()
                    play()
                }
            }
            var sampledColors = emptyList<Int>()
            val deadline = SystemClock.elapsedRealtime() + 45_000
            do {
                val screenshot = instrumentation.uiAutomation.takeScreenshot() ?: continue
                val edgesVisible = try {
                    sampledColors = points.map { (x, y) -> screenshot.getPixel(x, y) }
                    sampledColors.all { pixel ->
                        Color.red(pixel) > 160 && Color.green(pixel) > 160 && Color.blue(pixel) < 100
                    }
                } finally { screenshot.recycle() }
                if (edgesVisible) return
                SystemClock.sleep(100)
            } while (SystemClock.elapsedRealtime() < deadline)
            throw AssertionError("Broadcast from $initialCount feeds: individualRemovals=$individualRemovals, missing picture edges at $points, colors=$sampledColors")
        } finally {
            instrumentation.runOnMainSync {
                activity.root.removeAllViews()
                scope.cancel()
                app?.stopAll()
                activity.finish()
            }
            check(activity.awaitDestroyed())
            clip.delete()
            target.deleteSharedPreferences(prefsName)
        }
    }

    private fun assertFitted(tile: Tile, width: Float, height: Float) {
        val pictureWidth = minOf(width, height * 16f / 9f)
        assertTrue(tile.hasLayoutSlot)
        assertEquals(pictureWidth, tile.w, 0.01f)
        assertEquals(pictureWidth * 9f / 16f, tile.h, 0.01f)
        assertEquals((width - tile.w) / 2f, tile.x, 0.01f)
        assertEquals((height - tile.h) / 2f, tile.y, 0.01f)
    }
}
