package app.grandvisor.playerpilot;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
public final class PilotComparisonTest {
    private JSONObject row(boolean nativeArm) throws Exception {
        return new JSONObject().put("arm",nativeArm?"B_RUST_NDK":"A_MEDIA3").put("result","OBSERVED")
            .put("fixture","synthetic").put("fixtureSha256","fixture-hash").put("codecActual","hardware")
            .put("thermalStart",1).put("thermalEnd",1).put("elapsedMs",4000)
            .put("processCpuMs",nativeArm?800:1200).put("firstTextureUpdateMs",nativeArm?100:250);
    }
    @Test public void balancedOrderProducesSameMatchedScore() throws Exception {
        for(boolean reversed:new boolean[]{false,true}) {
            JSONObject score=PilotComparison.compare(new JSONArray().put(row(reversed)).put(row(!reversed))).getJSONObject(0);
            assertEquals("MATCHED_SCREEN_ONLY",score.getString("status"));
            assertEquals(-150,score.getLong("firstTextureUpdateDeltaMs"));
            assertEquals(-10d,score.getDouble("cpuPercentagePointDelta"),0.001);
            assertEquals("UNVERIFIED",score.getString("physicalPresentation"));
        }
    }
    @Test public void invalidEvidenceNeverGetsScore() throws Exception {
        for(JSONObject bad:new JSONObject[]{row(true).put("thermalEnd",2),row(true).put("codecActual","other"),
            row(true).put("result","UNVERIFIED_TEXTURE_OR_CODEC"),row(true).put("fixtureSha256","other"),
            row(true).put("firstTextureUpdateMs",-1),row(true).put("arm","A_MEDIA3")}) {
            JSONObject score=PilotComparison.compare(new JSONArray().put(row(false)).put(bad)).getJSONObject(0);
            assertEquals("UNVERIFIED",score.getString("status"));
            assertFalse(score.has("cpuPercentagePointDelta"));
        }
        assertEquals(0,PilotComparison.compare(new JSONArray().put(row(false))).length());
    }
}
