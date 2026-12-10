package app.grandvisor.scene

import org.junit.Assert.*
import org.junit.Test

class BakedViewerRevisionsTest {
    @Test fun missingUnknownOrChangedChildCannotReuse() {
        val tree=BakedViewerRevisions()
        var map=1L
        var tower=2L
        val a=Any();val b=Any();val unknown=Any()
        tree.configure(listOf(640,480),setOf("map","tower"))
        assertTrue(tree.add(a,"map"){map})
        tree.recorded()
        assertNull(tree.revision())
        assertTrue(tree.add(b,"tower"){tower})
        tree.recorded()
        val initial=tree.revision()
        assertNotNull(initial)
        tree.invalidate();tree.recorded()
        assertEquals(initial,tree.revision())
        tower++
        assertNull(tree.revision())
        tree.recorded()
        assertNotEquals(initial,tree.revision())
        tree.add(unknown,null){null}
        tree.recorded()
        assertNull(tree.revision())
        tree.remove(unknown,true)
        tree.recorded()
        assertNotNull(tree.revision())
        tree.configure(listOf(480,640),setOf("map","tower"))
        assertNull(tree.revision())
        tree.recorded()
        assertNotEquals(initial,tree.revision())
    }
}
