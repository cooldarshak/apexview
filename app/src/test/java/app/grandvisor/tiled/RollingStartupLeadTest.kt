package app.grandvisor.tiled

import org.junit.Assert.*
import org.junit.Test
class RollingStartupLeadTest{
    @Test fun onlySustainedFastCoverageCanReduceOriginalLead(){
        val lead=RollingStartupLead()
        assertEquals(6_000_000L,lead.minimumUs(1f))
        lead.observe(5_760_000L,500,1f,true)
        lead.observe(11_520_000L,500,1f,true)
        assertEquals(6_000_000L,lead.minimumUs(1f))
        lead.observe(17_280_000L,500,1f,true)
        assertEquals(3_000_000L,lead.minimumUs(1f))
        lead.observe(23_040_000L,3000,1f,true)
        assertEquals(6_000_000L,lead.minimumUs(1f))
        assertEquals(9_000_000L,lead.minimumUs(1.5f))
    }
    @Test fun repeatedCoverageAndFailedCaptureCannotQualify(){
        val lead=RollingStartupLead()
        repeat(10){lead.observe(5_760_000L,100,1f,true)}
        assertEquals(6_000_000L,lead.minimumUs(1f))
        lead.observe(11_520_000L,100,1f,true)
        lead.observe(17_280_000L,100,1f,true)
        assertEquals(3_000_000L,lead.minimumUs(1f))
        lead.observe(null,100,1f,false)
        assertEquals(6_000_000L,lead.minimumUs(1f))
    }
}
