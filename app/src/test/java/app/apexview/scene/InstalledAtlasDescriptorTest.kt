package app.apexview.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class InstalledAtlasDescriptorTest {
    @Test fun sameOwnerReplacementIsVisibleEvenWhenEncodedDimensionsMatch() {
        val host = Any()
        val old = atlas(host, listOf("main", "onboard"))
        val replacement = atlas(host, listOf("onboard", "main"))
        val windows = listOf(VideoWindow(1, 0, 0f, 0f, 100f, 100f, 0f))
        val before = old.scene(100f, 100f, windows)
        val after = replacement.scene(100f, 100f, windows)

        assertSame(old.owner, replacement.owner)
        assertTrue(replacement.generation > old.generation)
        assertFalse(before == after)
        assertFalse(before.sameEncodedAtlasAs(after))
        assertEquals(1, replacement.sourceLabels.indexOf("main"))
        assertEquals(after.atlasGeneration, after.copy(width = 120f).atlasGeneration)
    }

    @Test fun installedDescriptorRetainsOrderedLabelsAndExactCrops() {
        val labels = mutableListOf("main", "onboard")
        val crops = mutableListOf(VideoSourceRect(8, 4, 956, 536), VideoSourceRect(976, 0, 960, 540))
        val installed = atlas(Any(), labels, crops)
        labels.reverse()
        crops.clear()

        assertEquals(listOf("main", "onboard"), installed.sourceLabels)
        assertEquals(VideoSourceRect(8, 4, 956, 536), installed.sourceRects.first())
        assertEquals(1952, installed.codedWidth)
        assertEquals(1936, installed.displayWidth)
        val scene = installed.scene(100f, 100f, emptyList())
        assertEquals(installed.sourceRects, scene.sourceRects)
        assertEquals(installed.generation, scene.atlasGeneration)
        assertEquals(50.0, scene.sourceFrameRate, 0.0)
    }

    private fun atlas(owner: Any, labels: List<String>, crops: List<VideoSourceRect> = emptyList()) =
        InstalledAtlasDescriptor(owner, labels, 1936, 540, 1952, 544, 2,
            976, 544, 960, 540, crops, 50.0)
}
