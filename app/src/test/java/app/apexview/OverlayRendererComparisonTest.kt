package app.apexview

import org.junit.Assert.*
import org.junit.Test

class OverlayRendererComparisonTest {
    @Test fun existingUsersStayOnControlAndAllModesRoundTrip() {
        assertEquals(OverlayRendererMode.COMPOSE, OverlayRendererMode.fromPreference(null))
        assertEquals(OverlayRendererMode.COMPOSE, OverlayRendererMode.fromPreference("unsupported"))
        OverlayRendererMode.entries.forEach { assertEquals(it, OverlayRendererMode.fromPreference(it.name)) }
    }
    @Test fun latestFrameWinsAndPauseDoesNotReplayOldFrames() {
        val queue = OverlayLatestFrame<Int>()
        repeat(10_000) { queue.publish(it) }
        assertTrue(queue.hasFrame())
        assertEquals(9_999, queue.take())
        assertFalse(queue.hasFrame())
        assertNull(queue.take())
        queue.publish(1); queue.clear()
        assertNull(queue.take())
    }
}
