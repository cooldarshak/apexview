package app.grandvisor
import org.junit.Assert.*
import org.junit.Test
class HudPanelEligibilityTest {
    @Test fun rawAdmitsSupportedFractionalPaintersButNotInteractiveOverlaps(){
        for(alpha in listOf(-.1f,1.1f,Float.NaN,Float.POSITIVE_INFINITY))
            assertEquals(HudRawIneligibility.ALPHA,hudRawIneligibility(alpha,false))
        assertEquals(HudRawIneligibility.INTERACTIVE,hudRawIneligibility(1f,true))
        for(alpha in listOf(0f,.25f,.9f,1f))assertEquals(HudRawIneligibility.NONE,hudRawIneligibility(alpha,false))
    }
}
