package app.apexview.cast
import app.apexview.*
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class CastOvertakeWireTest {
    @Test fun optionalRoundTrip(){
        val event=OvertakeEvent(OvertakeKind.CONFIRMED,"1","44",1000,fromRank=4,toRank=3)
        val payload=CastOvertakeWire.Payload(100,90,false,listOf(event))
        assertEquals(payload,CastOvertakeWire.decode(CastOvertakeWire.encode(payload)))
        assertNull(CastOvertakeWire.decode(null))
        assertNull(CastOvertakeWire.decode(JSONObject("""{"version":2}""")))
        assertNull(CastOvertakeWire.decode(JSONObject("""{"version":1,"size":100,"opacity":90,"sound":false,"events":[[1,"1","1",1000,null,4,3,0]]}""")))
    }
}
