package app.grandvisor

import org.junit.Assert.*
import org.junit.Test

class PlanAThreadCpuSamplerTest {
    @Test fun statParserHandlesSpacesAndParentheses(){
        val fields=(3..22).map { if(it==22) "1234" else "0" }.joinToString(" ")
        assertEquals(1234L,PlanAThreadCpuSampler.startTicks("9 (name ) with spaces) $fields"))
        assertNull(PlanAThreadCpuSampler.startTicks("invalid"))
    }
    @Test fun reusedTidResetAndForegroundUnknownNeverQualify(){
        fun snapshot(start:Long,cpu:Long)=PlanAThreadCpuSampler.Snapshot(mapOf(8 to PlanAThreadCpuSampler.ThreadSample(8,start,cpu,5)),1,0,0)
        val good=PlanAThreadCpuSampler.compare(snapshot(1,10),snapshot(1,20),"NO_FOREGROUND_TRANSITION_OBSERVED")
        assertEquals("COMPLETE_ENDPOINTS",good.getString("status"));assertEquals(10L,good.getJSONArray("threads").getJSONObject(0).getLong("cpuNs"))
        assertEquals("PARTIAL_OR_UNKNOWN",PlanAThreadCpuSampler.compare(snapshot(1,10),snapshot(2,20),"NO_FOREGROUND_TRANSITION_OBSERVED").getString("status"))
        assertEquals("PARTIAL_OR_UNKNOWN",PlanAThreadCpuSampler.compare(snapshot(1,10),snapshot(1,9),"NO_FOREGROUND_TRANSITION_OBSERVED").getString("status"))
        assertEquals("PARTIAL_OR_UNKNOWN",PlanAThreadCpuSampler.compare(snapshot(1,10),snapshot(1,20),"FOREGROUND_UNKNOWN_OR_INACTIVE").getString("status"))
    }
    @Test fun emptyInventoryCannotQualify(){
        val empty=PlanAThreadCpuSampler.Snapshot(emptyMap(),0,0,0)
        assertEquals("PARTIAL_OR_UNKNOWN",PlanAThreadCpuSampler.compare(empty,empty,"NO_FOREGROUND_TRANSITION_OBSERVED").getString("status"))
    }
    @Test fun backgroundRevisionAndSuspendDoNotQualify(){
        val a=PlanAForegroundFence.Edge(true,1,100,100)
        assertEquals("NO_FOREGROUND_TRANSITION_OBSERVED",PlanAForegroundFence.verdict(a,PlanAForegroundFence.Edge(true,1,200,200)))
        assertEquals("LIFECYCLE_CHANGED",PlanAForegroundFence.verdict(a,PlanAForegroundFence.Edge(true,2,200,200)))
        assertEquals("SUSPEND_OBSERVED",PlanAForegroundFence.verdict(a,PlanAForegroundFence.Edge(true,1,300,200)))
        assertEquals("FOREGROUND_UNKNOWN_OR_INACTIVE",PlanAForegroundFence.verdict(a,PlanAForegroundFence.Edge(null,1,200,200)))
    }
}
