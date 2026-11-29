package app.apexview

/** Bounded presentation geometry, independent of the playback/decoder lifecycle. */
internal object AdaptiveFeedResize {
    private fun contains(a: Area, s: Slot) = s.x >= a.x - 0.01f && s.y >= a.y - 0.01f &&
        s.x + s.w <= a.x + a.w + 0.01f && s.y + s.h <= a.y + a.h + 0.01f
    private fun intersects(a: Area, b: Area) = a.x < b.x + b.w - 0.01f &&
        b.x < a.x + a.w - 0.01f && a.y < b.y + b.h - 0.01f && b.y < a.y + a.h - 0.01f

    private fun subtract(a: Area, cut: Area, horizontal: Boolean): List<Area> {
        if (!intersects(a, cut)) return listOf(a)
        val l = maxOf(a.x, cut.x); val r = minOf(a.x + a.w, cut.x + cut.w)
        val t = maxOf(a.y, cut.y); val b = minOf(a.y + a.h, cut.y + cut.h)
        return (if (horizontal) listOf(
            Area(a.x, a.y, a.w, t - a.y), Area(a.x, b, a.w, a.y + a.h - b),
            Area(a.x, t, l - a.x, b - t), Area(r, t, a.x + a.w - r, b - t)
        ) else listOf(
            Area(a.x, a.y, l - a.x, a.h), Area(r, a.y, a.x + a.w - r, a.h),
            Area(l, a.y, r - l, t - a.y), Area(l, b, r - l, a.y + a.h - b)
        )).filter { it.w > 0.01f && it.h > 0.01f }
    }
    private data class Fit(val cols: Int, val w: Float)
    private fun fit(a: Area, n: Int, cap: Float): Fit {
        var best = Fit(1, 0f)
        for (cols in 1..n) {
            val rows = (n + cols - 1) / cols
            val w = minOf(a.w / cols, a.h / rows * 16f / 9f, cap)
            if (w > best.w) best = Fit(cols, w)
        }
        return best
    }
    private fun slots(a: Area, n: Int, f: Fit): List<Slot> {
        val rows = (n + f.cols - 1) / f.cols
        val h = f.w * 9f / 16f
        val y = a.y + (a.h - rows * h) / 2
        return List(n) { i ->
            val count = minOf(f.cols, n - i / f.cols * f.cols)
            Slot(a.x + (a.w - count * f.w) / 2 + i % f.cols * f.w,
                y + i / f.cols * h, f.w)
        }
    }
    /** Anchor first; if anchor is an onboard, main second. Null retains last legal geometry. */
    fun solve(area: Area, anchor: Slot, count: Int, anchorIsMain: Boolean,
              obstacles: List<Area>, minimumWidth: Float): List<Slot>? {
        if (count !in 1..8 || !anchor.w.isFinite() || anchor.w <= 0f || !contains(area, anchor)) return null
        val anchorArea = Area(anchor.x, anchor.y, anchor.w, anchor.h)
        if (obstacles.any { intersects(it, anchorArea) }) return null
        if (count == 1) return listOf(anchor)
        val minWidth = minimumWidth.coerceAtLeast(1f)
        val n = count - 1
        val cap = if (anchorIsMain) anchor.w * 0.99f else Float.MAX_VALUE
        var best: List<Slot>? = null
        var scoreBest = -1.0
        for (horizontal in listOf(true, false)) {
            var regions = subtract(area, anchorArea, horizontal)
            for (obstacle in obstacles) regions = regions.flatMap { subtract(it, obstacle, horizontal) }
            regions = regions.filter { minOf(it.w, it.h * 16f / 9f) >= minWidth }
            if (regions.isEmpty()) continue
            val fits = Array(regions.size) { r -> Array(n + 1) { k -> fit(regions[r], k, cap) } }
            // For an onboard, require one region to contain a tile larger than the anchor.
            for (mainRegion in if (anchorIsMain) -1..-1 else regions.indices) {
                val dp = Array(regions.size + 1) { DoubleArray(n + 1) { -1.0 } }
                val choice = Array(regions.size + 1) { IntArray(n + 1) { -1 } }
                dp[0][0] = 0.0
                for (r in regions.indices) for (used in 0..n) {
                    if (dp[r][used] < 0) continue
                    for (k in 0..n - used) {
                        val w = fits[r][k].w
                        if (k > 0 && w < minWidth || r == mainRegion && (k == 0 || w <= anchor.w + 0.01f)) continue
                        val score = dp[r][used] + k * w.toDouble() * w
                        if (score > dp[r + 1][used + k]) {
                            dp[r + 1][used + k] = score
                            choice[r + 1][used + k] = k
                        }
                    }
                }
                if (dp[regions.size][n] < 0) continue
                var used = n
                val packed = ArrayList<Slot>(n)
                for (r in regions.indices.reversed()) {
                    val k = choice[r + 1][used]
                    if (k > 0) packed.addAll(slots(regions[r], k, fits[r][k]))
                    used -= k
                }
                packed.sortByDescending { it.w }
                if (!anchorIsMain) {
                    val main = packed.first()
                    if (main.w <= anchor.w + 0.01f) continue
                    for (i in 1 until packed.size) {
                        val s = packed[i]
                        if (s.w >= main.w) {
                            val w = main.w * 0.99f
                            packed[i] = Slot(s.x + (s.w - w) / 2, s.y + (s.h - w * 9f / 16f) / 2, w)
                        }
                    }
                }
                val candidate = listOf(anchor) + packed
                val score = candidate.sumOf { it.w.toDouble() * it.w } +
                    packed.minOf { it.w }.let { it.toDouble() * it * n * 0.15 }
                if (score > scoreBest) { scoreBest = score; best = candidate }
            }
        }
        return best
    }
}
