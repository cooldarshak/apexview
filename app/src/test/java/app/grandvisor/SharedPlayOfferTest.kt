package app.grandvisor

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedPlayOfferTest {
    private class Reply(url:URL,private val status:Int,body:String):HttpURLConnection(url){
        private val bytes=body.toByteArray()
        override fun connect()=Unit
        override fun disconnect()=Unit
        override fun usingProxy()=false
        override fun getResponseCode()=status
        override fun getInputStream()=ByteArrayInputStream(bytes)
        override fun getErrorStream()=ByteArrayInputStream(bytes)
        override fun getContentLengthLong()=bytes.size.toLong()
    }
    private data class Fixture(val owner:F1TvApi,val requests:MutableList<String>)
    private suspend fun fixture(reply:(URL)->HttpURLConnection):Fixture{
        val requests=mutableListOf<String>()
        val owner=F1TvApi("test-agent","0"){url->
            when {
                url.path.endsWith("/config")->Reply(url,200,"{}")
                url.path.endsWith("/USER/ENTITLEMENT")->Reply(url,200,"""{"resultObj":{"entitlementToken":"fixture"}}""")
                url.path.endsWith("/USER/LOCATION")->Reply(url,200,"""{"resultObj":{"userLocation":[{"entitlement":"PREMIUM","groupId":1}]}}""")
                url.path.endsWith("/CONTENT/PLAY")-> { requests.add(url.query);reply(url) }
                else->throw AssertionError("Unexpected test request")
            }
        }
        owner.platform="ANDROID"
        owner.login("fixture")
        return Fixture(owner,requests)
    }

    @Test fun successfulOrdinaryResponseCarriesOnlyItsExactRequestedChannel()=runBlocking {
        val (api,requests)=fixture{url->Reply(url,200,"""{"resultObj":{"url":"https://example.test/feed.m3u8?token=fixture","streamType":"HLS"}}""")}
        val error=runCatching{api.multiPlay(100L,12)}.exceptionOrNull()
        assertTrue(error is SharedPlayOrdinaryOffer)
        val ordinary=error as SharedPlayOrdinaryOffer
        assertEquals(12,ordinary.channelId)
        assertEquals("channel-12",ordinary.offer.profileLabel)
        assertEquals("player_tm",ordinary.offer.playerType)
        assertFalse(ordinary.message.orEmpty().contains("fixture"))
        assertEquals(listOf("contentId=100&player=player_tm&channelId=12"),requests)
    }

    @Test fun normalMultiviewResultRemainsTheSharedSession()=runBlocking {
        val (api,requests)=fixture{url->Reply(url,200,"""{"resultObj":{"streamType":"DASH","tme":{"feeds":[{"metadata":{"channel_id":12},"url":"https://example.test/a.mpd"},{"metadata":{"channel_id":13},"url":"https://example.test/b.mpd"}]}}}""")}
        val shared=api.multiPlay(100L,12)
        assertEquals(setOf(12,13),shared.feeds.keys)
        assertEquals("player_tm",shared.streamsByChannel[13]?.playerType)
        assertEquals(1,requests.size)
    }

    @Test fun sharedTransportHttpAndMalformedResponsesNeverBecomeRefusals()=runBlocking {
        val responses=listOf<(URL)->HttpURLConnection>(
            {throw UnknownHostException("fixture dns")}, {throw ConnectException("fixture connect")},
            {throw SocketTimeoutException("fixture timeout")}, {throw IOException("fixture read")},
            {Reply(it,401,"{}")}, {Reply(it,403,"{}")}, {Reply(it,429,"{}")}, {Reply(it,503,"{}")},
            {Reply(it,200,"not-json")},{Reply(it,200,"""{"resultObj":{"metadata":{"url":"https://example.test/x.mpd"}}}""")},
            {Reply(it,200,"""{"resultObj":{"tme":null,"url":"https://example.test/x.mpd"}}""")},
            {Reply(it,200,"""{"resultObj":{"tme":{"feeds":[]},"url":"https://example.test/x.mpd"}}""")},
            {Reply(it,200,"""{"resultObj":{"errorCode":"ENTITLEMENT","url":"https://example.test/x.mpd"}}""")},
        )
        for(reply in responses){
            val (api,requests)=fixture(reply)
            val failure=runCatching{api.multiPlay(100L,12)}.exceptionOrNull()
            assertNotNull(failure)
            assertFalse(failure is SharedPlayOrdinaryOffer)
            assertEquals(1,requests.size)
        }
    }

    @Test fun ordinaryPredicateRequiresRecognizableSecureOfferAndNoMultiviewField(){
        fun eligible(body:String)=PlaybackOffers.explicitOrdinarySharedResponse(JSONObject(body),"",null,true)
        assertTrue(eligible("""{"url":"https://example.test/feed.mpd"}"""))
        assertTrue(eligible("""{"url":"https://example.test/extensionless","streamType":"DASH_WV"}"""))
        assertFalse(eligible("""{"url":"https://example.test/unknown"}"""))
        assertFalse(eligible("""{"url":"http://example.test/feed.mpd"}"""))
        assertFalse(eligible("""{"url":"https://user@example.test/feed.mpd"}"""))
        assertFalse(eligible("""{"url":"https:///feed.mpd"}"""))
        assertFalse(eligible("""{"url":"https://example.test/feed.mpd","tme":"broken"}"""))
    }
}
