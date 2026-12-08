package app.apexview.tiled

import org.junit.Assert.*
import org.junit.Test

class FiniteArchiveMetadataReuseTest{
    @Test fun exactAuthenticationGenerationAndExpiry(){
        var now=1000L
        val cache=FiniteArchiveMetadataReuse{now}
        val first=cache.scope("ua","token-a","entitlement")
        val key=FiniteArchiveMetadataReuse.InitKey("fixture",0L,3L)
        val bytes=byteArrayOf(1,2,3)
        first.rememberInit(key,bytes,5000)
        bytes.fill(0)
        val second=cache.scope("ua","token-a","entitlement")
        val borrowed=second.initialization(key)!!
        borrowed.fill(0)
        assertArrayEquals(byteArrayOf(1,2,3),second.initialization(key))
        assertNull(second.initialization(key.copy(offset=1)))
        now=6000
        assertNull(second.initialization(key))
        first.rememberInit(key,byteArrayOf(1,2,3),5000)
        val changed=cache.scope("ua","token-b","entitlement")
        assertNull(changed.initialization(key))
        first.rememberInit(key,byteArrayOf(1,2,3),5000)
        assertNull(changed.initialization(key))
        changed.rememberInit(key,byteArrayOf(1,2,3),5000)
        cache.clear()
        assertNull(changed.initialization(key))
        changed.rememberInit(key,byteArrayOf(1,2,3),5000)
        assertNull(cache.scope("ua","token-b","entitlement").initialization(key))
    }
    @Test fun clearFragmentsAreExactBoundedAndGenerationScoped(){
        var now=100L
        val cache=FiniteArchiveMetadataReuse{now}
        val scope=cache.scope("ua","auth","entitlement")
        val key=FiniteArchiveMetadataReuse.FragmentKey("https://fixture/one",0,4,"init-a",0,1000,0)
        val bytes=byteArrayOf(1,2,3,4)
        scope.rememberFragment(key,bytes,1000,8)
        bytes.fill(0)
        val borrowed=scope.fragment(key)!!
        borrowed.fill(0)
        assertArrayEquals(byteArrayOf(1,2,3,4),scope.fragment(key))
        assertNull(scope.fragment(key.copy(initDigest="init-b")))
        scope.rememberFragment(key.copy(uri="two"),byteArrayOf(5,6,7,8,9),1000,8)
        assertNull(scope.fragment(key))
        now=1100
        assertNull(scope.fragment(key.copy(uri="two")))
        scope.rememberFragment(key,byteArrayOf(1,2,3,4),1000,8)
        val changed=cache.scope("ua","other","entitlement")
        assertNull(changed.fragment(key))
        scope.rememberFragment(key,byteArrayOf(1,2,3,4),1000,8)
        assertNull(changed.fragment(key))
        changed.rememberFragment(key,byteArrayOf(1,2,3,4),1000,8)
        changed.trimFragments()
        assertNull(changed.fragment(key))
        cache.clear()
    }
    @Test fun pressureInvalidatesInFlightPublicationAndShrinksReadBudget(){
        val cache=FiniteArchiveMetadataReuse{100L}
        val scope=cache.scope("ua","auth","entitlement")
        val key=FiniteArchiveMetadataReuse.FragmentKey("fixture",0,4,"init",0,1000,0)
        val ticket=scope.fragmentTicket()
        scope.rememberFragment(key,byteArrayOf(1,2,3,4),1000,8,ticket)
        assertNotNull(scope.fragment(key))
        cache.constrainMedia(true)
        assertNull(scope.fragment(key))
        assertNull(scope.fragmentTicket())
        cache.constrainMedia(false)
        scope.rememberFragment(key,byteArrayOf(1,2,3,4),1000,8,ticket)
        assertNull(scope.fragment(key))
        scope.rememberFragment(key,byteArrayOf(1,2,3,4),1000,8)
        assertNull(scope.fragment(key,2))
        cache.clear()
    }
    @Test fun redactedLookupTotalsDistinguishHitsMissesAndRetiredScopes() {
        val cache = FiniteArchiveMetadataReuse { 100L }
        val old = cache.scope("ua", "old", "entitlement")
        val key = FiniteArchiveMetadataReuse.InitKey("https://fixture/metadata", 0L, 3L)
        assertNull(old.initialization(key))
        old.rememberInit(key, byteArrayOf(1, 2, 3), 5000L)
        assertNotNull(old.initialization(key))
        cache.scope("ua", "new", "entitlement")
        assertNull(old.initialization(key))
        val totals = cache.lookupTotals()
        assertEquals(1L, totals.getValue("INIT_MISS"))
        assertEquals(1L, totals.getValue("INIT_HIT"))
        assertEquals(1L, totals.getValue("STALE_SCOPE"))
        assertFalse(totals.toString().contains("fixture"))
    }

    @Test fun serverFreshnessIsBoundedAndNeverOverridesNoStore(){
        fun ttl(vararg controls:String)=FiniteArchiveMetadataReuse.freshness(mapOf("Cache-Control" to controls.toList()))
        assertEquals(0L,ttl("no-store, max-age=600"))
        assertEquals(0L,ttl("no-cache","max-age=30"))
        assertEquals(0L,ttl("private"))
        assertEquals(30_000L,ttl("max-age=100000"))
        assertEquals(0L, ttl("max-age=60", "max-age=0"))
        assertEquals(0L, FiniteArchiveMetadataReuse.freshness(
            mapOf("Cache-Control" to listOf("max-age=60"), "Age" to listOf("bad"))))
        assertEquals(5000L,FiniteArchiveMetadataReuse.freshness(mapOf("cache-control" to listOf("max-age=10"),"Age" to listOf("5"))))
        assertEquals(0L,FiniteArchiveMetadataReuse.freshness(mapOf("cache-control" to listOf("max-age=10"),"Age" to listOf("11"))))
    }

    @Test fun speculativeWarmupCountsFirstForegroundUseAndUnusedExpiryOnlyOnce() {
        var now = 100L
        val cache = FiniteArchiveMetadataReuse { now }
        val scope = cache.scope("ua","auth","entitlement")
        val key = FiniteArchiveMetadataReuse.InitKey("fixture",0,3)
        scope.rememberInit(key,byteArrayOf(1,2,3),1000,warmup=true)
        assertNotNull(scope.initialization(key,speculative=true))
        assertEquals(0L,cache.lookupTotals().getValue("WARMED_INIT_USED"))
        repeat(2){assertNotNull(scope.initialization(key))}
        assertEquals(1L,cache.lookupTotals().getValue("WARMED_INIT_USED"))
        val unused=key.copy(uri="another")
        scope.rememberInit(unused,byteArrayOf(1,2,3),1000,warmup=true)
        now=1100
        assertNull(scope.initialization(unused))
        assertEquals(1L,cache.lookupTotals().getValue("WARMED_INIT_DISCARDED"))
        cache.clear()
        assertEquals(1L,cache.lookupTotals().getValue("WARMED_INIT_DISCARDED"))
    }
}
