package app.grandvisor

/** A non-null fused sample has already presented its markers, including
 * a valid empty roster. Do not sample or project that frame again. */
internal inline fun <T:Any> dispatchMapPose(fused:()->T?, sample:()->T?,
    packet:(T)->Boolean, reference:(T)->Unit):T? {
    val submitted=fused()
    if (submitted!=null) {
        PlanA2ActivationEvidence.record(PlanA2ActivationEvidence.Metric.MAP_POSE_FUSED_FRAME)
        return submitted
    }
    val cars=sample() ?: return null
    if (packet(cars)) {
        PlanA2ActivationEvidence.record(PlanA2ActivationEvidence.Metric.MAP_POSE_PACKET_FRAME)
        return cars
    }
    reference(cars)
    PlanA2ActivationEvidence.record(PlanA2ActivationEvidence.Metric.MAP_POSE_REFERENCE_FRAME)
    return cars
}
