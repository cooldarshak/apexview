package app.grandvisor.tiled

import kotlinx.coroutines.withTimeoutOrNull

/** Preparation never owns the running decoder. Each successive unclaimed
 * boundary gets an independent, bounded chance to obtain an exact lease. */
internal object ArchiveCameraChange {
    const val QUEUE_LEAD_MS = 350L
    const val MAX_PREPARATIONS = 2

    fun queueLeadUs(speed: Float): Long {
        require(speed.isFinite() && speed > 0)
        return (QUEUE_LEAD_MS * 1000.0 * speed.coerceAtLeast(1f)).toLong()
    }

    fun preparationMs(durationUs: Long, speed: Float): Long {
        require(speed.isFinite() && speed > 0 && durationUs > 0)
        return (durationUs / (speed.toDouble() * 1000)).toLong().coerceIn(3_000L, 6_000L)
    }

    /** The first group can finish after the admissible point has passed.
     * Never repeat a failed group or transfer a stale lease to the renderer. */
    suspend fun <T : Any> prepare(
        next: () -> ArchiveVideoSplice.Spec<T>?,
        speed: Float,
        current: () -> Unit,
        load: suspend (ArchiveVideoSplice.Spec<T>) -> Boolean,
        report: (String, Int, Long) -> Unit,
    ): ArchiveVideoSplice.Spec<T>? {
        current()
        var target = next() ?: return null
        repeat(MAX_PREPARATIONS) {
            val spec = target
            val budget = if (spec.adaptive) preparationMs(spec.endUs - spec.startUs, speed) else 2_500L
            val loaded = withTimeoutOrNull(budget) { load(spec) }
            current()
            val remaining = next()
            val outcome = when {
                loaded == null -> "TIMEOUT"
                !loaded -> "LEASE_MISSING"
                remaining == null -> "END_OF_TIMELINE"
                remaining.group != spec.group -> "BOUNDARY_MOVED"
                else -> "READY"
            }
            report(outcome, spec.group, budget)
            if (remaining == null) return null
            if (loaded == true && remaining.group == spec.group) return spec
            if (!spec.adaptive || remaining.group <= spec.group || loaded == false) return null
            target = remaining
        }
        return null
    }

    /** A global 1080p preference can exceed the HEVC picture envelope from
     * five sources onward. Keep every explicit feed at its selected height.
     * Only reduce inherited values on this local composition, never in prefs. */
    fun localHeights(requested: Map<String, Int>, pinned: Set<String>): Map<String, Int> {
        if (requested.size <= 4 || requested.values.any { it != 1080 }) return requested
        return requested.mapValues { (label, height) -> if (label in pinned) height else 540 }
    }
}
