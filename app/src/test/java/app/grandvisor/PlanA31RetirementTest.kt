package app.grandvisor

import org.junit.Assert.*
import org.junit.Test

class PlanA31RetirementTest {
    private val engine=LongArray(12).also { it[11]=1 }
    private val fragments=LongArray(38).also { it[0]=5000 }
    private val hud=LongArray(5)

    @Test fun idlePoolIsSeparateAndUnknownInputsNeverClaimZero() {
        val result=PlanA31Retirement.sample(engine,fragments,hud,0 to 0L,0)
        assertEquals("ZERO_OBSERVED",result.getString("result"))
        assertEquals(5000,result.getInt("fragmentIdleBytes"))
        for (row in listOf(
            PlanA31Retirement.sample(null,fragments,hud,0 to 0L,0),
            PlanA31Retirement.sample(engine,null,hud,0 to 0L,0),
            PlanA31Retirement.sample(engine,fragments,null,0 to 0L,0),
            PlanA31Retirement.sample(engine,fragments,hud,null,0),
            PlanA31Retirement.sample(engine,fragments,hud,0 to 0L,-1),
            PlanA31Retirement.sample(LongArray(12),fragments,hud,0 to 0L,0)))
            assertEquals("UNVERIFIED",row.getString("result"))
    }

    @Test fun anyRemainingAllocationOrDecoderKeepsRetirementOpen() {
        for (array in listOf(engine,fragments,hud)) {
            val i=if(array===fragments) 1 else 0
            array[i]=1
            assertEquals("STILL_LIVE",PlanA31Retirement.sample(engine,fragments,hud,0 to 0L,0).getString("result"))
            array[i]=0
        }
        for (pair in listOf(1 to 0L,0 to 200L))
            assertEquals("STILL_LIVE",PlanA31Retirement.sample(engine,fragments,hud,pair,0).getString("result"))
        assertEquals("STILL_LIVE",PlanA31Retirement.sample(engine,fragments,hud,0 to 0L,1).getString("result"))
    }
}
