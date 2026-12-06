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
    @Test fun serverFreshnessIsBoundedAndNeverOverridesNoStore(){
        fun ttl(vararg controls:String)=FiniteArchiveMetadataReuse.freshness(mapOf("Cache-Control" to controls.toList()))
        assertEquals(0L,ttl("no-store, max-age=600"))
        assertEquals(0L,ttl("no-cache","max-age=30"))
        assertEquals(0L,ttl("private"))
        assertEquals(30_000L,ttl("max-age=100000"))
        assertEquals(5000L,FiniteArchiveMetadataReuse.freshness(mapOf("cache-control" to listOf("max-age=10"),"Age" to listOf("5"))))
        assertEquals(0L,FiniteArchiveMetadataReuse.freshness(mapOf("cache-control" to listOf("max-age=10"),"Age" to listOf("11"))))
    }
}
