package app.grandvisor

/** Called on the playback owner thread. Decide before touching the platform.
 * A consumer exception propagates. It never retries via the reference policy. */
internal class PlaybackControlRouter(
    private val selectionTransitions: SelectionTransitionCoordinator<*, *>,
    private val candidate: () -> Boolean,
    private val shadow: () -> Boolean,
    private val nativeSelectionCandidateEligible: () -> Boolean,
    private val disableNativeSelection: () -> Unit,
) {
    private val rustSelectionCandidateEnabled get() = candidate()
    private val rustSelectionShadowEnabled get() = shadow()

    fun dispatch(op: Int, a: Int = 0, b: Int = 0, flags: Int,
                 fallback: () -> PlaybackControlEffectPolicy.Decision,
                 apply: () -> Unit): PlaybackControlEffectPolicy.Decision {
        val result = controlDecision(op, a, b, flags, fallback)
        if (result == PlaybackControlEffectPolicy.Decision.APPLY) apply()
        return result
    }

    private fun controlDecision(op:Int,a:Int=0,b:Int=0,flags:Int,
        fallback:()->PlaybackControlEffectPolicy.Decision):PlaybackControlEffectPolicy.Decision {
        // Rust owns eligible clear scalar pre-effects. Cast and protected,
        // live, or retired routes remain the established platform policy.
        if(PlaybackControlEffectPolicy.retireNativeSelection(rustSelectionCandidateEnabled,
            nativeSelectionCandidateEligible(),op)){
            PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.SELECTION_FALLBACK)
            if(DiagnosticLogs.recording)android.util.Log.i("PitwallPlanA2",
                "A3_SESSION verdict=ROUTE_FALLBACK reason=${if(op==5)"CAST_PREPARE" else "INELIGIBLE_CONTROL_ROUTE"}")
            disableNativeSelection()
        }
        fun native():Int {
            val start=PlanA2ActivationEvidence.boundaryStart()
            val result=try{NativeSessionShadow.nativeControlDecision(NativeSessionShadow.VERSION,op,a,b,flags)}
                catch(_:Exception){0}catch(_:LinkageError){0}
            PlanA2ActivationEvidence.boundaryFinish(PlanA2ActivationEvidence.BoundaryOp.CONTROL_JNI,
                start,result in 1..4,20L,4L)
            return result
        }
        if(rustSelectionCandidateEnabled){
            val started = PlanA2ActivationEvidence.boundaryStart()
            val wire = selectionTransitions.reduceControl(op,a,b,flags)
            PlanA2ActivationEvidence.boundaryFinish(PlanA2ActivationEvidence.BoundaryOp.CONTROL_JNI,
                started,wire in 1..4,44L,4L)
            if (wire == -1) return PlaybackControlEffectPolicy.Decision.STALE
            val result=PlaybackControlEffectPolicy.nativeReceipt(op,a,b,flags,wire)
            if (result != null && !nativeSelectionCandidateEligible()) {
                disableNativeSelection()
                return PlaybackControlEffectPolicy.Decision.STALE
            }
            if(result!=null){
                PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.CONTROL_CANDIDATE_MATCH)
                if(DiagnosticLogs.recording)android.util.Log.i("PitwallPlanA2",
                    "A3_CONTROL op=$op first=$a second=$b flags=$flags actual=$wire verdict=AUTHORITATIVE scope=PRE_EFFECT_ONLY kotlin_reference_decisions=0")
                // A real decoder transition may leave the clear route; retire
                // this exact selection owner BEFORE changing platform objects.
                if(op==4&&result==PlaybackControlEffectPolicy.Decision.APPLY){
                    if(DiagnosticLogs.recording)android.util.Log.i("PitwallPlanA2","A3_CONTROL_ROUTE_TRANSFER owner=RETIRED_BEFORE_DECODER_EFFECT")
                    disableNativeSelection()
                }
                return result
            }
            PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.SELECTION_FALLBACK)
            if(DiagnosticLogs.recording)android.util.Log.i("PitwallPlanA2","A3_CONTROL op=$op verdict=UNQUALIFIED reason=NATIVE_RECEIPT")
            disableNativeSelection()
        }
        PlanA2ActivationEvidence.record(PlanA2ActivationEvidence.Metric.CONTROL_REFERENCE_DECISION)
        val decision=fallback()
        if(rustSelectionShadowEnabled){
            val expected=decision.ordinal+1
            val result=native()
            if(DiagnosticLogs.recording)android.util.Log.i("PitwallPlanA2",
                "A2_CONTROL_SHADOW op=$op first=$a second=$b flags=$flags expected=$expected verdict=${if(result==expected)"MATCH" else "UNQUALIFIED"} scope=PRE_EFFECT_ONLY authority=SHADOW")
            if(result==expected)PlanA2ActivationEvidence.mark(PlanA2ActivationEvidence.Event.CONTROL_SHADOW_MATCH)
            if(result!=expected&&rustSelectionShadowEnabled)disableNativeSelection()
        }
        return decision
    }
}
