package app.apexview.scene

import org.junit.Assert.*
import org.junit.Test

class BakedSupplementalRevisionsTest {
    @Test fun supplementalOwnersCannotSubstituteForRequiredMap(){
        val tree=BakedViewerRevisions();val bad=Any()
        tree.configure(listOf(640,480),setOf("map"))
        tree.addSupplemental(bad,"map"){1}
        tree.recorded()
        assertNull(tree.revision())
        tree.remove(bad,true)
        val map=Any();val caption=Any()
        var cap:Long?=2
        tree.add(map,"map"){1}
        tree.addSupplemental(caption,"captions"){cap}
        tree.recorded()
        val initial=tree.revision()
        assertNotNull(initial)
        cap=3
        assertNull(tree.revision())
        tree.recorded()
        assertNotEquals(initial,tree.revision())
        cap=null
        tree.recorded()
        assertNull(tree.revision())
        tree.remove(caption,true)
        tree.recorded()
        assertNotNull(tree.revision())
    }
    @Test fun duplicateAndFailingOwnerCannotCertify(){
        val tree=BakedViewerRevisions()
        tree.configure(listOf(1),emptySet())
        val a=Any();val b=Any()
        tree.addSupplemental(a,"badge"){2}
        tree.addSupplemental(b,"badge"){3}
        tree.recorded();assertNull(tree.revision())
        tree.remove(b,true)
        tree.recorded();assertNotNull(tree.revision())
        tree.addSupplemental(b,"caption"){error("retired source")}
        tree.recorded();assertNull(tree.revision())
    }

    @Test fun incompleteRealPlanePreventsFreshCaptureButUnknownDoesNot(){
        val tree=BakedViewerRevisions()
        tree.configure(listOf(1),setOf("map"))
        val map=Any()
        var ready=false
        var revision:Long?=null
        tree.addFrameOwner(map,"map",{revision},{ready})
        tree.recorded()
        assertFalse(tree.captureReady())
        assertNull(tree.revision())
        ready=true;revision=1L
        tree.childChanged();tree.recorded()
        assertTrue(tree.captureReady());assertNotNull(tree.revision())
        val unknown=Any()
        tree.add(unknown,null){null}
        tree.recorded()
        assertTrue(tree.captureReady());assertNull(tree.revision())
        tree.remove(unknown,true);tree.recorded()
        assertNotNull(tree.revision())
    }
}
