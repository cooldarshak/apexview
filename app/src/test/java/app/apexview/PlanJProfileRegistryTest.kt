package app.apexview

import org.junit.Assert.*
import org.junit.Test

class PlanJProfileRegistryTest {
    @Test fun preservesApprovedMenuCountsAndLegacyIdentity() {
        val r = PlanJProfileRegistry
        assertEquals(8,r.mobile.size)
        assertEquals(7,r.tv.size)
        assertEquals(r.find("J-MOB-00")!!.canonical,r.find("J-TV-00")!!.canonical)
        assertNull(r.find("J-MOB-00")!!.vector)
        assertNotEquals(r.find("J-TV-06")!!.canonical,r.find("J-TV-00")!!.canonical)
        assertNull(r.find("future-unknown"))
    }
    @Test fun exactSharedAliasesAndDistinctAtlasProfiles() {
        val r = PlanJProfileRegistry
        assertEquals(r.find("J-MOB-03")!!.vector,r.find("J-TV-02")!!.vector)
        assertEquals(r.find("J-MOB-04")!!.vector,r.find("J-TV-04")!!.vector)
        val mobile = r.find("J-MOB-06")!!.vector!!
        val tv = r.find("J-TV-03")!!.vector!!
        assertTrue(mobile.atlas && mobile.plainTower && !mobile.instancing)
        assertTrue(tv.atlas && tv.instancing && !tv.plainTower)
        assertNotEquals(mobile,tv)
        assertTrue((r.mobile+r.tv).mapNotNull { it.vector }.all { it.dependencyErrors().isEmpty() })
    }
    @Test fun pendingGranularIsNeverInventedAndInvalidVectorsAreRejected() {
        val r = PlanJProfileRegistry
        assertEquals(PlanJProfileRegistry.Kind.DESIGN_PENDING,r.find("J-MOB-01")!!.kind)
        assertNull(r.find("J-MOB-01")!!.vector)
        assertTrue(PlanJProfileRegistry.Vector(instancing=true).dependencyErrors().isNotEmpty())
        assertTrue(PlanJProfileRegistry.Vector(combinedRaw=true).dependencyErrors().isNotEmpty())
        assertTrue(PlanJProfileRegistry.Vector(plainTower=true).dependencyErrors().isNotEmpty())
    }
}
