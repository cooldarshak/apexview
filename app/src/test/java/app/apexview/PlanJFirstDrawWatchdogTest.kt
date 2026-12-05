package app.apexview
import org.junit.Assert.*
import org.junit.Test
class PlanJFirstDrawWatchdogTest{
    @Test fun independentRoleAndDataReadiness(){
        val w=PlanJFirstDrawWatchdog(15000)
        assertNull(w.check(setOf("tower"),setOf("tower"),0))
        assertNull(w.check(setOf("map"),emptySet(),14000))
        assertNull(w.check(setOf("map"),setOf("map"),20000))
        assertNull(w.check(setOf("map"),setOf("map"),34999))
        assertEquals("map",w.check(setOf("map"),setOf("map"),35000))
    }
    @Test fun surfaceReplacementAndCoverageLossResetOnlyAffectedRole(){
        val w=PlanJFirstDrawWatchdog(15000)
        w.check(setOf("map","tower"),setOf("map","tower"),0)
        w.reset("map")
        assertNull(w.check(setOf("map","tower"),setOf("map","tower"),14000))
        assertEquals("tower",w.check(setOf("map","tower"),setOf("map","tower"),15000))
        assertNull(w.check(setOf("map"),emptySet(),16000))
        assertNull(w.check(setOf("map"),setOf("map"),30000))
    }
    @Test fun unqualifiedSurfaceReplacementGetsFullWindow(){
        val w=PlanJFirstDrawWatchdog(15000)
        assertNull(w.check(setOf("map"),setOf("map"),0))
        w.reset("map")
        assertNull(w.check(setOf("map"),setOf("map"),14999))
        assertNull(w.check(setOf("map"),setOf("map"),29998))
        assertEquals("map",w.check(setOf("map"),setOf("map"),29999))
    }
}
