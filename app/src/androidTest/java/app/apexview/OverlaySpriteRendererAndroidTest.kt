package app.apexview

import android.opengl.GLES20 as GL
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class OverlaySpriteRendererAndroidTest {
    private fun sprite() = OverlaySpriteAsset(16, 16, Density(1f), LayoutDirection.Ltr) {
        drawRect(Color.Red)
        drawCircle(Color.Blue, 3f, Offset(8f, 8f))
    }
    @Test fun nativeRecordingSurvivesTransformOnlyFrames() {
        val retained = OverlayNativeSpriteCache()
        val assets = List(22) { sprite() }
        try {
            repeat(600) { frame ->
                assets.forEachIndexed { i, asset ->
                    val node = retained.node(asset)
                    node.translationX = (frame + i).toFloat()
                    node.translationY = i.toFloat()
                    assertTrue(node.hasDisplayList())
                }
            }
            assertEquals(22L, retained.recordings)
            retained.node(assets.first()).discardDisplayList()
            assertTrue(retained.node(assets.first()).hasDisplayList())
            assertEquals(23L, retained.recordings)
        } finally { retained.clear() }
    }
    @Test fun transformedConnectorHasMatchingOpaqueInteriorAndTransparentExterior() {
        val asset = OverlaySpriteAsset(8, 4, Density(1f), LayoutDirection.Ltr) { drawRect(Color.Red) }
        asset.bitmap()
        val placement = OverlaySpritePlacement(asset, 30f, 10f, scaleX = 2f, rotationDegrees = 90f)
        val bitmap = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            val canvas = android.graphics.Canvas(bitmap)
            placement.transform(canvas)
            asset.paint(canvas)
            assertEquals(android.graphics.Color.RED, bitmap.getPixel(28, 20))
            assertEquals(0, android.graphics.Color.alpha(bitmap.getPixel(31, 20)))
            val task = FutureTask {
                OverlayGlSprites(null, 64, 64).use { gl ->
                    gl.draw(OverlaySpriteFrame(64, 64, listOf(placement)), swap = false)
                    val pixel = ByteBuffer.allocateDirect(4)
                    for ((x, y) in listOf(28 to 20, 31 to 20, 28 to 27)) {
                        pixel.clear()
                        GL.glReadPixels(x, 63 - y, 1, 1, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, pixel)
                        assertEquals(android.graphics.Color.alpha(bitmap.getPixel(x, y)), pixel.get(3).toInt() and 255)
                        if (x == 28 && y == 20) assertTrue((pixel.get(0).toInt() and 255) > 200)
                    }
                }
            }
            val thread = Thread(task, "OverlayConnectorPixels").apply { start() }
            try { task.get(45, TimeUnit.SECONDS) } finally { thread.join(1000) }
        } finally { bitmap.recycle() }
    }

    @Test fun dedicatedGlesThreadDrawsPixelsAndReusesTextures() {
        val assets = List(22) { sprite().also { it.bitmap() } }
        val task = FutureTask {
            OverlayGlSprites(null, 128, 128).use { gl ->
                val first = OverlaySpriteFrame(128, 128, assets.mapIndexed { i, a ->
                    OverlaySpritePlacement(a, (i % 6 * 18).toFloat(), (i / 6 * 18).toFloat())
                })
                gl.draw(first, swap = false)
                val pixel = ByteBuffer.allocateDirect(4)
                GL.glReadPixels(1, 126, 1, 1, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, pixel)
                assertTrue((pixel.get(0).toInt() and 255) > 200)
                assertTrue((pixel.get(3).toInt() and 255) > 200)
                repeat(120) { n ->
                    gl.draw(first.copy(sprites = first.sprites.map { it.copy(x = it.x + n % 8) }), swap = false)
                }
                assertEquals(22L, gl.uploads)
                GL.glReadPixels(127, 0, 1, 1, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, pixel)
                assertEquals(0, pixel.get(3).toInt() and 255)
                // Adjacent identical assets batch; intervening assets never reorder.
                val red = assets[0]
                val blue = OverlaySpriteAsset(16, 16, Density(1f), LayoutDirection.Ltr) {
                    drawRect(Color.Blue)
                }
                val ordered = listOf(OverlaySpritePlacement(red, 0f, 0f),
                    OverlaySpritePlacement(red, 16f, 0f),
                    OverlaySpritePlacement(blue, 0f, 0f),
                    OverlaySpritePlacement(red, 0f, 0f))
                gl.draw(OverlaySpriteFrame(128, 128, ordered), swap = false)
                assertEquals(3, gl.lastDrawCalls)
                pixel.clear()
                GL.glReadPixels(1, 126, 1, 1, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, pixel)
                assertTrue((pixel.get(0).toInt() and 255) > 200)
                assertTrue((pixel.get(2).toInt() and 255) < 20)
                gl.draw(OverlaySpriteFrame(128, 128, emptyList()), swap = false)
                assertEquals(0, gl.lastDrawCalls)
                pixel.clear()
                GL.glReadPixels(1, 126, 1, 1, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, pixel)
                assertEquals(0, pixel.get(3).toInt() and 255)
            }
        }
        val thread = Thread(task, "OverlayGlesInstrumentation").apply { start() }
        try { task.get(45, TimeUnit.SECONDS) } finally { thread.join(1000) }
    }
}
