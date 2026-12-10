package app.grandvisor
import app.grandvisor.tiled.ArchiveCompositionStartup
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class InstalledClearTileBindingTest {
    @Test fun removedSurvivorCanRelayoutButRetargetedTileCannotRelabelCurrentAtlas() {
        val binding = InstalledClearTileBinding(listOf("main","nor","ver"), listOf(2 to "ver",3 to "main",4 to "nor"))
        assertEquals(0,binding.source(3,"main"))
        assertEquals(2,binding.source(2,"ver"))
        assertTrue(binding.matches(listOf(3 to "main")))
        assertFalse(binding.matches(listOf(3 to "nor")))
        assertNull(binding.source(3,"nor"))
        assertNull(binding.source(999,"main"))
    }
    @Test fun missingOrDuplicateInstalledIdentityCannotBePublished() {
        assertThrows(IllegalArgumentException::class.java) {
            InstalledClearTileBinding(listOf("a","b"), listOf(0 to "a",0 to "b"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InstalledClearTileBinding(listOf("a","b"),listOf(0 to "a",1 to "a"))
        }
    }

    @Test fun invalidCandidateMappingFailsBeforeTheIncumbentDecoderIsTouched() = runBlocking {
        var disposed = false
        val startup = ArchiveCompositionStartup()
        try {
            startup.start(preflight = { listOf("main", "other") },
                beforeRelease = { labels -> InstalledClearTileBinding(labels, listOf(1 to "main", 1 to "other")); Unit },
                releaseSources = { fail("Invalid mapping released the incumbent") },
                replaceHost = { fail("Invalid mapping replaced the incumbent") },
                restoreSources = { fail("Untouched incumbent must not be rebuilt") },
                dispose = { disposed = true })
            fail("Invalid mapping was accepted")
        } catch (_: IllegalArgumentException) { }
        assertFalse(startup.sourceDecodersTouched)
        assertTrue(disposed)
    }
}
