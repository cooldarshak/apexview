package app.apexview

import org.junit.Assert.*
import org.junit.Test

class OverlayRendererComparisonTest {
    @Test fun existingUsersStayOnControlAndAllModesRoundTrip() {
        assertEquals(OverlayRendererMode.COMPOSE, OverlayRendererMode.fromPreference(null))
        assertEquals(OverlayRendererMode.COMPOSE, OverlayRendererMode.fromPreference("unsupported"))
        OverlayRendererMode.entries.forEach { assertEquals(it, OverlayRendererMode.fromPreference(it.name)) }
    }
    @Test fun terminalMailboxCannotBeReopenedByRacingPublisher() {
        repeat(50) {
            val queue = OverlayLatestFrame<Int>()
            val start = java.util.concurrent.CountDownLatch(1)
            val writer = Thread {
                start.await()
                repeat(1_000) { queue.publish(it) }
            }
            writer.start()
            start.countDown()
            queue.close()
            writer.join(2_000)
            assertFalse(writer.isAlive)
            queue.clear()
            assertFalse(queue.publish(5))
            assertFalse(queue.hasFrame())
            assertNull(queue.take())
        }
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
