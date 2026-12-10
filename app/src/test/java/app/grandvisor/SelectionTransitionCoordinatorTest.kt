package app.grandvisor

import org.junit.Assert.*
import org.junit.Test

class SelectionTransitionCoordinatorTest {
    @Test fun acceptedIntentDoesNotPretendTheNewPictureIsInstalled() {
        val coordinator = SelectionTransitionCoordinator<String, String>()
        val token = coordinator.begin("old picture", "new camera")
        assertTrue(coordinator.accept(token))
        assertEquals("old picture", coordinator.installed)
        assertNull(coordinator.pending)
        coordinator.publishInstalled("new picture")
        assertEquals("new picture", coordinator.installed)
    }

    @Test fun staleCompletionCannotAcceptOrCancelNewerIntent() {
        val coordinator = SelectionTransitionCoordinator<String, String>()
        val old = coordinator.begin("old", "first")
        val latest = coordinator.begin("old", "second")
        assertFalse(coordinator.accept(old))
        coordinator.cancel(old)
        assertTrue(coordinator.isPending(latest))
        assertEquals("second", coordinator.pending?.request)
        coordinator.cancel(latest)
        assertEquals("old", coordinator.installed)
    }
}
