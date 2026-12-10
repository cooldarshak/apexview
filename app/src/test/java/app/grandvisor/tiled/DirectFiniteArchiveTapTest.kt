package app.grandvisor.tiled

import org.junit.Assert.*
import org.junit.Test

class DirectFiniteArchiveTapTest{
    private fun headers(vararg extra:Pair<String,List<String>>) =
        mapOf("Content-Length" to listOf("100"),"Cache-Control" to listOf("max-age=30"))+extra.toMap()

    @Test fun exactFullResponseNeedsFreshIdentityAndNoAlternateHeaderVariance(){
        val check=DirectFiniteArchiveTap.Companion::directResponseFreshness
        assertEquals(30_000L,check(headers(),0,-1,100))
        assertEquals(0L,check(headers("Vary" to listOf("entitlementtoken")),0,-1,100))
        assertEquals(0L,check(headers("Vary" to listOf("*")),0,-1,100))
        assertEquals(0L,check(headers("Content-Encoding" to listOf("gzip")),0,-1,100))
        assertEquals(0L,check(headers("Cache-Control" to listOf("no-store")),0,-1,100))
        assertEquals(0L,check(headers(),0,-1,99))
        assertEquals(0L,check(headers(),1,-1,100))
    }
    @Test fun exactRangesRequireMatchingContentRangeAndEntityLength(){
        val check=DirectFiniteArchiveTap.Companion::directResponseFreshness
        assertEquals(30_000L,check(headers("Content-Range" to listOf("bytes 100-199/1000")),100,100,100))
        assertEquals(0L,check(headers(),100,100,100))
        assertEquals(0L,check(headers("Content-Range" to listOf("bytes 101-200/1000")),100,100,100))
        assertEquals(0L,check(headers("Content-Range" to listOf("bytes 100-199/199")),100,100,100))
        assertEquals(0L,check(headers("Content-Range" to listOf("bytes 0-99/100")),0,-1,100))
    }
}
