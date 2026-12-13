package app.grandvisor

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanVPickerComparisonTest {
    @Test fun onlyExactPromotedGroupPublicationGetsNativeCredit() {
        val trace=SelectionPresentationTrace(1,42,System.nanoTime(),setOf("selected"),null)
        val input=PlanVPickerComparison.Input(250,true)
        trace.recordWarmedMetadataConsumption(9,1,1,1,10,true)
        fun proof():String {
            val row=trace.report("screen")
            return PlanVPickerComparison.fragmentProof(input,true,row.optJSONObject("warmedMetadataConsumption"),
                row.optJSONObject("verifiedPickerOutput"))
        }
        trace.recordPickerOutput(10,9,11,0,3,1,"other",128,true)
        assertEquals("TRANSFER_WITHOUT_PUBLICATION",proof())
        trace.recordPickerOutput(10,9,11,0,3,1,"selected",128,true)
        assertEquals("VERIFIED_NATIVE_GROUP",proof())
        trace.recordWarmedMetadataConsumption(9,1,1,1,11,true)
        assertEquals("MISMATCHED_PICKER_OUTPUT",proof())
        trace.recordWarmedMetadataConsumption(12,1,1,1,10,true)
        assertEquals("MISMATCHED_PICKER_OUTPUT",proof())
    }

    @Test fun onlyExactPromotedReceiptProvesWarmSelectionConsumption(){
        val warm=PlanVPickerComparison.Input(0,true)
        val exact=JSONObject().put("scope","EXACT_PROMOTED_PICKER_RECEIPT")
            .put("cacheEpoch",2).put("playlists",1).put("initializations",0)
        assertEquals("EXACT_PROMOTED_PICKER_RECEIPT_USED",
            PlanVPickerComparison.warmUseProof(warm,true,exact,1,0))
        assertEquals("UNSCOPED_CACHE_COUNTERS_ONLY_NOT_CONSUMPTION_PROOF",
            PlanVPickerComparison.warmUseProof(warm,true,null,1,0))
        assertEquals("NO_VERIFIED_WARM_HIT",
            PlanVPickerComparison.warmUseProof(warm,false,exact,0,0))
    }

    @Test fun coldAndExplicitInvalidationHaveSeparateReceipts(){
        assertEquals("CONTROL_NO_SPECULATIVE_PICKER_WARMUP",
            PlanVPickerComparison.warmUseProof(PlanVPickerComparison.Input(0,false),false,null,0,0))
        assertEquals("GLOBAL_DISCARD_COUNTER_ONLY_NOT_SOURCE_PROOF",
            PlanVPickerComparison.warmUseProof(PlanVPickerComparison.Input(2500,true,true),false,null,0,1))
        assertEquals("EXPLICIT_INVALIDATION_NO_MATCHED_DISCARD_EVIDENCE",
            PlanVPickerComparison.warmUseProof(PlanVPickerComparison.Input(2500,true,true),false,null,0,0))
    }
}
