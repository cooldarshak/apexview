package app.grandvisor

import org.junit.Assert.*
import org.junit.Test

class RetainedArchiveProjectionTest {
    private val binding = InstalledClearTileBinding(
        listOf("main", "one", "two", "three"),
        listOf(1 to "main", 2 to "one", 3 to "two", 4 to "three")
    )
    private val main = RetainedArchiveProjection.Feed(1, "main", 0, 1080)
    private val one = RetainedArchiveProjection.Feed(2, "one", 0, 1080)

    @Test fun admitsExactMappedSubsetWithoutRenditionChange() {
        assertTrue(RetainedArchiveProjection.admitted(binding, 4, listOf(main, one), 1080, 1080))
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, listOf(main, one), 540, 1080))
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, listOf(main, one.copy(actualHeight = null)), 1080, 1080))
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, listOf(main, one.copy(requestedHeight = 720)), 1080, 1080))
    }

    @Test fun readditionCanUseAllInstalledWindowsButStillRequiresExactIdentityAndQuality() {
        val all = listOf(main, one, one.copy(tileId = 3, label = "two"), one.copy(tileId = 4, label = "three"))
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, all, 1080, 1080))
        assertTrue(RetainedArchiveProjection.admitted(binding, 4, all, 1080, 1080, restoring = true))
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, all, 1080, 720, restoring = true))
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, all.dropLast(1) + all.first(), 1080, 1080, restoring = true))
    }

    @Test fun rejectsRelabelingSingleFeedAndExcessHiddenSources() {
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, listOf(main, one.copy(label = "two")), 1080, 1080))
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, listOf(main, main), 1080, 1080))
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, listOf(main), 1080, 1080))
        assertFalse(RetainedArchiveProjection.admitted(binding, 5, listOf(main, one), 1080, 1080))
    }

    @Test fun fixedAtlasCanHideAndRestoreOneCameraWithoutAnAtlasChange() {
        val fixed = InstalledClearTileBinding(listOf("main", "one"), listOf(1 to "main", 2 to "one"))
        assertTrue(RetainedArchiveProjection.admitted(fixed, 2, listOf(main), 1080, 1080, allowSingle = true))
        assertFalse(RetainedArchiveProjection.admitted(fixed, 2, listOf(main), 1080, 540, allowSingle = true))
        assertTrue(RetainedArchiveProjection.admitted(fixed, 2, listOf(main, one), 1080, 1080,
            restoring = true, allowSingle = true))
    }

    @Test fun fixedEightCameraAtlasCanHideBackToProgrammeAndRestoreAllDecodedCameras() {
        val names = (1..8).map { "camera-$it" }
        val binding = InstalledClearTileBinding(names,names.mapIndexed { index,name -> (index+1) to name })
        val all = names.mapIndexed { index,name -> RetainedArchiveProjection.Feed(index+1,name,0,540) }
        assertFalse(RetainedArchiveProjection.admitted(binding,8,all.take(1),540,540,allowSingle=true))
        assertTrue(RetainedArchiveProjection.admitted(binding,8,all.take(1),540,540,allowSingle=true,maximumHidden=7))
        assertTrue(RetainedArchiveProjection.admitted(binding,8,all,540,540,restoring=true,allowSingle=true,maximumHidden=7))
        assertFalse(RetainedArchiveProjection.admitted(binding,8,all.take(1),540,1080,allowSingle=true,maximumHidden=7))
    }
}
