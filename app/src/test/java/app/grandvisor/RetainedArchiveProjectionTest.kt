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

    @Test fun rejectsRelabelingSingleFeedAndExcessHiddenSources() {
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, listOf(main, one.copy(label = "two")), 1080, 1080))
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, listOf(main, main), 1080, 1080))
        assertFalse(RetainedArchiveProjection.admitted(binding, 4, listOf(main), 1080, 1080))
        assertFalse(RetainedArchiveProjection.admitted(binding, 5, listOf(main, one), 1080, 1080))
    }
}
