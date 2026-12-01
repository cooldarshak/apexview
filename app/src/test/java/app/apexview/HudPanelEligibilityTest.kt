package app.apexview
import org.junit.Assert.*
import org.junit.Test
class HudPanelEligibilityTest {
    @Test fun topmostRawNeverClaimsFractionalOrInteractiveParity(){
        for(alpha in listOf(0f,.25f,.9f,Float.NaN,Float.POSITIVE_INFINITY))
            assertEquals(HudRawIneligibility.ALPHA,hudRawIneligibility(alpha,false))
        assertEquals(HudRawIneligibility.INTERACTIVE,hudRawIneligibility(1f,true))
        assertEquals(HudRawIneligibility.NONE,hudRawIneligibility(1f,false))
    }
}
