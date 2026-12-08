package app.apexview

import android.content.ContextWrapper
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
                app.layoutIfRequested(width, height)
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

    private fun assertFitted(tile: Tile, width: Float, height: Float) {
        val pictureWidth = minOf(width, height * 16f / 9f)
        assertTrue(tile.hasLayoutSlot)
        assertEquals(pictureWidth, tile.w, 0.01f)
        assertEquals(pictureWidth * 9f / 16f, tile.h, 0.01f)
        assertEquals((width - tile.w) / 2f, tile.x, 0.01f)
        assertEquals((height - tile.h) / 2f, tile.y, 0.01f)
    }
}
