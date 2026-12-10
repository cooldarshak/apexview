package app.grandvisor
import org.junit.Assert.*
import org.junit.Test

class HudDeadlineQueueTest {
    @Test fun sameDeadlineDispatchedTogetherAndCancelledNotDispatched() {
        val q=HudDeadlineQueue<String>()
        q.schedule("map",10);q.schedule("tower",10);q.schedule("hidden",12)
        q.cancel("hidden")
        assertEquals(10L,q.next())
        assertTrue(q.due(9).isEmpty())
        assertEquals(listOf("map","tower"),q.due(10))
        assertNull(q.next())
    }
    @Test fun repeatedWakeReplacesNotQueuesAndDelayedOwnerDoesNotBlock() {
        val q=HudDeadlineQueue<String>()
        repeat(1000) {q.schedule("map",20)}
        q.schedule("tower",10)
        assertEquals(listOf("tower"),q.due(10))
        q.schedule("map",11)
        assertEquals(listOf("map"),q.due(11))
        assertTrue(q.due(20).isEmpty())
    }
}
