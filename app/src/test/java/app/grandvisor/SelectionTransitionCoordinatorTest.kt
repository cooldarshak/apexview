package app.grandvisor

import org.junit.Assert.*
import org.junit.Test

class SelectionTransitionCoordinatorTest {
    @Test fun deferredRestoreConsumesOnlyTheCurrentInstallationOnce() {
        val coordinator=SelectionTransitionCoordinator<Any,String>()
        val original=Any()
        val token=coordinator.begin(original,"recover")
        assertFalse(coordinator.claimRestore(token,Any()))
        coordinator.publishInstalled(Any())
        coordinator.publishInstalled(original)
        assertFalse(coordinator.claimRestore(token,original))
        val newer=coordinator.begin(original,"supersede")
        assertFalse(coordinator.claimRestore(token,original))
        assertTrue(coordinator.claimRestore(newer,original))
        assertFalse(coordinator.claimRestore(newer,original))
        assertTrue(coordinator.accept(newer))
        assertFalse(coordinator.accept(newer))
        val stopped=coordinator.begin(null,"no scene")
        coordinator.cancel(stopped)
        assertFalse(coordinator.claimRestore(stopped,null))
    }

    @Test fun acceptedIntentDoesNotPretendTheNewPictureIsInstalled() {
        val coordinator = SelectionTransitionCoordinator<String, String>()
        val token = coordinator.begin("old picture", "new camera")
        assertTrue(coordinator.accept(token))
        assertEquals("old picture", coordinator.installed)
        assertNull(coordinator.pending)
        coordinator.publishInstalled("new picture")
        assertEquals("new picture", coordinator.installed)
    }

    @Test fun explicitStopCancelsPendingIntentButNotInstalledUntilPublication() {
        val coordinator=SelectionTransitionCoordinator<String,String>()
        val first=coordinator.begin("incumbent","add")
        coordinator.cancelPending()
        assertFalse(coordinator.accept(first))
        assertEquals("incumbent",coordinator.installed)
        val next=coordinator.begin("incumbent","replace")
        coordinator.cancel(first)
        assertTrue(coordinator.isPending(next))
        coordinator.publishInstalled(null)
        assertTrue(coordinator.isPending(next))
        assertNull(coordinator.installed)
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
