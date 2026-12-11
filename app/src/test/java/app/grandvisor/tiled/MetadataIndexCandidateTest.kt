package app.grandvisor.tiled

import android.net.Uri
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MetadataIndexCandidateTest {
    /** Independent injected result at the JNI boundary. The native index now
     * owns hit/miss; Kotlin still supplies only its exact membership keys and
     * payload owner. */
    private class Backend:MetadataIndexShadow.Backend {
        data class Entry(val kind:Int,val scope:Long,val expiry:Long)
        val entries=mutableMapOf<Long,Entry>()
        var lookupOverride:Int?=null
        var failLookup=false
        var opens=0
        var closes=0
        var legacyLookups=0
        var candidateLookups=0
        var lastPrune=0L
        var lastCandidateAt=-1L
        override fun open():Long { opens++;return opens.toLong() }
        override fun close(handle:Long):Boolean { closes++;entries.clear();return true }
        override fun command(handle:Long,op:Int,kind:Int,key:Long,scope:Long,at:Long,weight:Long,flags:Int,ids:LongArray):Int {
            when(op){
                1 -> entries[key]=Entry(kind,scope,at)
                3 -> {lastPrune=at;entries.entries.removeAll{it.value.expiry<=at}}
                2,5,6 -> {
                    if(op==2)legacyLookups++ else {candidateLookups++;lastCandidateAt=at}
                    if(op==6)assertTrue(ids.isEmpty()) else assertEquals(entries.keys,ids.toSet())
                    if(failLookup)throw LinkageError("fixture")
                    val entry=entries[key]?.takeIf{it.kind==kind&&(op==2||it.expiry>at)}
                    return lookupOverride?:if(entry!=null&&(flags and 1==0||scope!=0L&&entry.scope==scope))2 else 3
                }
                else -> error("unexpected command $op")
            }
            assertEquals(entries.keys,ids.toSet())
            return 1
        }
    }
    private class Fixture {
        var now=100L
        var mode=FiniteArchiveMetadataReuse.IndexMode.CANDIDATE
        val backend=Backend()
        val cache=FiniteArchiveMetadataReuse(indexMode={mode},indexFactory={MetadataIndexShadow(backend)},nowMs={now})
        val scope=cache.scope("ua","auth","entitlement")
        val key=FiniteArchiveMetadataReuse.InitKey("fixture",0,3)
    }
    @Test fun nativeHitAndMissAreConsumedByExactOwnerOnly() {
        val f=Fixture()
        val (warm,receipt)=f.scope.withWarmReceipt()
        assertTrue(warm.rememberInit(f.key,byteArrayOf(1,2,3),50,true,"wifi"))
        assertEquals(0,f.backend.candidateLookups)
        val hit=f.scope.expectingReceipt(receipt).initializationHit(f.key,networkScope="wifi")!!
        assertArrayEquals(byteArrayOf(1,2,3),hit.bytes)
        hit.bytes.fill(0)
        assertEquals(0,receipt.consumedInitializations())
        hit.confirmValidated("wifi")
        assertEquals(1,receipt.consumedInitializations())
        assertEquals(1L,f.cache.lookupTotals()["INDEX_CANDIDATE_HIT"])
        assertEquals(100L,f.backend.lastCandidateAt)
        assertNull(f.scope.initialization(f.key.copy(offset=1)))
        f.now=150L
        assertNull(f.scope.initialization(f.key))
        assertEquals(150L,f.backend.lastCandidateAt)
        assertEquals(2L,f.cache.lookupTotals()["INDEX_CANDIDATE_MISS"])
        assertEquals(0L,f.cache.lookupTotals()["INDEX_CANDIDATE_FALLBACK"])
        f.cache.clear()
        assertEquals(1,f.backend.closes)
        assertNull(f.scope.initialization(f.key))
        assertEquals(3,f.backend.candidateLookups)
    }
    @Test fun unqualifiedIndexAndLinkageFailureRetireCandidateAndPreserveOriginalOwner() {
        for(fail in listOf(false,true)){
            val f=Fixture()
            assertTrue(f.scope.rememberInit(f.key,byteArrayOf(7,8,9),100))
            f.backend.lookupOverride=1 // invalid native answer declines before payload lookup
            f.backend.failLookup=fail
            assertArrayEquals(byteArrayOf(7,8,9),f.scope.initialization(f.key))
            assertEquals(1,f.backend.closes)
            assertEquals(1L,f.cache.lookupTotals()["INDEX_CANDIDATE_FALLBACK"])
            f.backend.lookupOverride=2 // retired observer cannot authorize unknown key
            f.backend.failLookup=false
            assertNull(f.scope.initialization(f.key.copy(offset=1)))
            assertEquals(1,f.backend.candidateLookups)
            assertEquals(2L,f.cache.lookupTotals()["INDEX_CANDIDATE_FALLBACK"])
            f.cache.clear()
        }
        val absent=Fixture()
        absent.backend.lookupOverride=2
        assertNull(absent.scope.initialization(absent.key))
        assertEquals(1L,absent.cache.lookupTotals()["INDEX_CANDIDATE_FALLBACK"])
        assertEquals(1,absent.backend.closes)
    }
    @Test fun candidateRespectsExactPlaylistNetworkAndWarmReceipt() {
        val f=Fixture()
        val (warm,receipt)=f.scope.withWarmReceipt()
        val uri=Uri.parse("https://fixture.test/playlist.m3u8")
        val raw="#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\ns.m4s\n#EXT-X-ENDLIST\n".toByteArray()
        val playlist=HlsPlaylistParser().parse(uri,raw.inputStream())
        val key=FiniteArchiveMetadataReuse.PlaylistKey(uri.toString(),null)
        assertTrue(warm.rememberPlaylistUntil(key,playlist,200,true,raw,"wifi"))
        val expected=f.scope.expectingReceipt(receipt)
        assertNull(expected.playlistHit(key,networkScope="mobile",requireNetworkScope=true))
        assertNull(expected.playlistHit(key,networkScope=null,requireNetworkScope=true))
        assertEquals(0,receipt.consumedPlaylists())
        assertNotNull(expected.playlistHit(key,speculative=true,networkScope="wifi",requireNetworkScope=true))
        assertEquals(0,receipt.consumedPlaylists())
        assertNotNull(expected.playlistHit(key,networkScope="wifi",requireNetworkScope=true))
        assertEquals(1,receipt.consumedPlaylists())
        assertEquals(2L,f.cache.lookupTotals()["INDEX_CANDIDATE_HIT"])
        assertEquals(2L,f.cache.lookupTotals()["INDEX_CANDIDATE_MISS"])
        f.cache.scope("ua","other","entitlement")
        assertNull(expected.playlistHit(key,networkScope="wifi",requireNetworkScope=true))
        assertEquals(4,f.backend.candidateLookups)
    }
    @Test fun staggeredPlaylistAndInitExpiryReconcilesBeforeSurvivingNativeHit() {
        for (playlistFirst in listOf(true,false)) {
            val f=Fixture()
            val (warm,_)=f.scope.withWarmReceipt()
            val uri=Uri.parse("https://fixture.test/playlist.m3u8")
            val raw="#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\ns.m4s\n#EXT-X-ENDLIST\n".toByteArray()
            val playlist=HlsPlaylistParser().parse(uri,raw.inputStream())
            val key=FiniteArchiveMetadataReuse.PlaylistKey(uri.toString(),null)
            assertTrue(warm.rememberPlaylistUntil(key,playlist,if(playlistFirst)150 else 200,true,raw,"wifi"))
            assertTrue(warm.rememberInitUntil(f.key,byteArrayOf(1,2,3),if(playlistFirst)200 else 150,true,"wifi"))
            f.now=149
            assertNotNull(f.scope.playlistHit(key,speculative=true,networkScope="wifi",requireNetworkScope=true))
            assertNotNull(f.scope.initialization(f.key,speculative=true))
            assertEquals(100L,f.backend.lastPrune)
            f.now=150
            if(playlistFirst) {
                assertNull(f.scope.playlistHit(key,networkScope="wifi",requireNetworkScope=true))
                assertArrayEquals(byteArrayOf(1,2,3),f.scope.initialization(f.key))
                assertEquals(1L,f.cache.lookupTotals()["WARMED_PLAYLIST_DISCARDED"])
            } else {
                assertNull(f.scope.initialization(f.key))
                assertArrayEquals(raw,f.scope.playlistHit(key,networkScope="wifi",requireNetworkScope=true)!!.raw)
                assertEquals(1L,f.cache.lookupTotals()["WARMED_INIT_DISCARDED"])
            }
            assertEquals(150L,f.backend.lastPrune)
            assertEquals(0L,f.cache.lookupTotals()["INDEX_CANDIDATE_FALLBACK"])
            f.now=200
            assertNull(f.scope.initialization(f.key))
            assertNull(f.scope.playlistHit(key,networkScope="wifi",requireNetworkScope=true))
            assertEquals(200L,f.backend.lastPrune)
        }
    }
    @Test fun defaultOffAndLateEnableDoNotInventIndexMembership() {
        val f=Fixture()
        f.mode=FiniteArchiveMetadataReuse.IndexMode.OFF
        assertTrue(f.scope.rememberInit(f.key,byteArrayOf(1,2,3),100))
        assertNotNull(f.scope.initialization(f.key))
        assertEquals(0,f.backend.opens)
        f.mode=FiniteArchiveMetadataReuse.IndexMode.CANDIDATE
        assertNotNull(f.scope.initialization(f.key))
        assertEquals(0,f.backend.opens)
        assertEquals(1L,f.cache.lookupTotals()["INDEX_CANDIDATE_FALLBACK"])
        f.now=200
        assertNull(f.scope.initialization(f.key))
        assertEquals(1,f.backend.opens)
        assertEquals(1,f.backend.candidateLookups)
        f.mode=FiniteArchiveMetadataReuse.IndexMode.SHADOW
        assertNull(f.scope.initialization(f.key))
        assertEquals(1,f.backend.legacyLookups)
        f.mode=FiniteArchiveMetadataReuse.IndexMode.OFF
        assertNull(f.scope.initialization(f.key))
        assertEquals(1,f.backend.closes)
    }
    @Test fun metadataByteLedgerTracksExactCacheOwnershipAcrossReplacementExpiryAndClear(){
        val ledger=app.grandvisor.MediaMemoryAccounting()
        var now=100L
        val cache=FiniteArchiveMetadataReuse(memoryLedger=ledger,nowMs={now})
        val scope=cache.scope("ua","account","entitlement")
        val uri=Uri.parse("https://fixture.test/playlist.m3u8")
        val raw="#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\nseg.ts\n#EXT-X-ENDLIST\n".toByteArray()
        val playlist=HlsPlaylistParser().parse(uri,raw.inputStream())
        val key=FiniteArchiveMetadataReuse.PlaylistKey(uri.toString(),null)
        val init=FiniteArchiveMetadataReuse.InitKey("init",0,3)
        val kind=app.grandvisor.MediaMemoryAccounting.Kind.ARCHIVE_CACHE
        fun bytes()=ledger.snapshot()[kind]?.owned?:0L
        assertTrue(scope.rememberPlaylistUntil(key,playlist,200,true,raw,"wifi"))
        assertTrue(scope.rememberInitUntil(init,byteArrayOf(1,2,3),150,false))
        assertEquals(raw.size+3L,bytes())
        assertArrayEquals(raw,scope.playlistHit(key,networkScope="wifi",requireNetworkScope=true)!!.raw)
        assertEquals(raw.size+3L,bytes()) // borrowed copy is not retained cache ownership
        assertTrue(scope.rememberInitUntil(init,byteArrayOf(1,2,3,4),150,false))
        assertEquals(raw.size+4L,bytes())
        now=150
        assertNull(scope.initialization(init))
        assertEquals(raw.size.toLong(),bytes())
        assertTrue(scope.rememberPlaylistUntil(key,playlist,210,true,raw,"wifi"))
        cache.discardUnusedPickerWarmups()
        assertEquals(0L,bytes())
        repeat(9){scope.rememberInit(init.copy(offset=it.toLong()),ByteArray(it+1),100)}
        assertEquals((2..9).sum().toLong(),bytes())
        cache.scope("ua","new","entitlement")
        assertEquals(0L,bytes())
        assertNull(scope.initialization(init))
        cache.clear()
        assertTrue(ledger.snapshot().isEmpty())
    }
}
