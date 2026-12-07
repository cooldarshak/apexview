package app.apexview.tiled

/** Scalar-only evidence from already inspected clear sample extents. Exact
 * normalized DTS/PTS and sample index must agree; no fractional rounding.
 * Even aligned IDRs do not prove range support, publication or safe decode. */
internal object PlanSRapEvidence {
    data class Candidate(val index: Int, val dts: Long, val pts: Long)
    data class Source(val scale: Long, val baseDts: Long, val syncCount: Int,
                      val inspected: Int, val idrs: List<Candidate>)
    private data class Ratio(val n: Long, val d: Long)
    private data class Key(val index: Int, val dts: Ratio, val pts: Ratio)
    private fun ratio(n: Long, d: Long): Ratio {
        require(d > 0 && n != Long.MIN_VALUE)
        var a = kotlin.math.abs(n)
        var b = d
        while (b != 0L) { val next = a % b; a = b; b = next }
        return Ratio(n / a, d / a)
    }
    private fun keys(source: Source): Set<Key> = source.idrs.map { candidate ->
        Key(candidate.index, ratio(Math.subtractExact(candidate.dts, source.baseDts), source.scale),
            ratio(Math.subtractExact(candidate.pts, source.baseDts), source.scale))
    }.toSet()
    fun hasAlignedInitialIdr(sources: List<Source>): Boolean =
        sources.isNotEmpty() && sources.map(::keys).reduce { a, b -> a.intersect(b) }.any {
            it.index == 0 && it.dts.n == 0L
        }

    fun describe(sources: List<Source>): String {
        require(sources.isNotEmpty())
        val aligned = sources.map(::keys).reduce { a, b -> a.intersect(b) }
        return "feeds=${sources.size} syncFlags=${sources.joinToString(",") { it.syncCount.toString() }} " +
            "inspected=${sources.joinToString(",") { it.inspected.toString() }} idrs=${sources.joinToString(",") { it.idrs.size.toString() }} " +
            "alignedIdrCandidates=${aligned.size} alignedInternalIdrCandidates=${aligned.count { it.index > 0 }} " +
            "sampleCapped=${sources.any { it.inspected < it.syncCount }} " +
            "scope=RELATIVE_DTS_PTS_IDR_CANDIDATE rangeAvailability=UNVERIFIED progressivePublication=NOT_TESTED"
    }
}
