package app.grandvisor

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanVPickerComparisonTest {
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
