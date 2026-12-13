package app.grandvisor

/**
 * Bounded per-row cache for native Canvas text measurement. A timing tower redraw can
 * use the same labels many times per second even when its data has not changed.
 * Typeface, size and text are all part of the key; no cached width survives a style change.
 */
internal class TowerTextWidthCache(private val capacity: Int = 96) {
    private data class Key(val text: String, val size: Float, val bold: Boolean)

    init { require(capacity > 0) }

    private val widths = object : LinkedHashMap<Key, Float>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Float>): Boolean {
            if (size<=capacity) return false
            PlanA2ActivationEvidence.record(PlanA2ActivationEvidence.Metric.TOWER_WIDTH_EVICT)
            return true
        }
    }

    fun width(text: String, size: Float, bold: Boolean, measure: () -> Float): Float {
        val key=Key(text,size,bold)
        widths[key]?.let {
            PlanA2ActivationEvidence.record(PlanA2ActivationEvidence.Metric.TOWER_WIDTH_HIT)
            return it
        }
        PlanA2ActivationEvidence.record(PlanA2ActivationEvidence.Metric.TOWER_WIDTH_MEASURE)
        return measure().also { widths[key]=it }
    }

    internal fun entries(): Int = widths.size
}
