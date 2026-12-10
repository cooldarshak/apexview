package app.grandvisor

import org.junit.Assert.*
import org.junit.Test

class PlanRNativeFallbackPolicyTest {
    private fun c(id:Int,active:Int,audible:Boolean=false)=PlanRNativeFallbackPolicy.Candidate(id,active,audible)
    @Test fun activeOwnerWinsOverAudiblePreference(){
        assertEquals(2,PlanRNativeFallbackPolicy.choose(listOf(c(1,0,true),c(2,1)),1))
    }
    @Test fun noSecondDecoderWhenOwnershipUncertain(){
        assertNull(PlanRNativeFallbackPolicy.choose(listOf(c(1,1),c(2,1)),1))
        assertNull(PlanRNativeFallbackPolicy.choose(listOf(c(1,-1)),1))
    }
    @Test fun preferredOrAudibleWhenAllRetired(){
        val rows=listOf(c(1,0),c(2,0,true))
        assertEquals(1,PlanRNativeFallbackPolicy.choose(rows,1))
        assertEquals(2,PlanRNativeFallbackPolicy.choose(rows,null))
        assertNull(PlanRNativeFallbackPolicy.choose(emptyList(),null))
    }
}
