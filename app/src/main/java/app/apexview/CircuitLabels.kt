package app.apexview

internal data class LabelCell(val x: Float, val y: Float, val w: Float, val h: Float)

/** Cached, non-overlapping exterior label cells with clearance from the entire closed outline. */
internal class CircuitLabels(
    outline: FloatArray, width: Float, height: Float,
    private val labelWidth: Float, private val labelHeight: Float, clearance: Float,
) {
    private val cells: List<LabelCell>
    private val occupied: BooleanArray
    private val previous = HashMap<String, Int>(24)
    val capacity get() = cells.size

    init {
        val found = ArrayList<LabelCell>()
        if (outline.size >= 6 && width > 0f && height > 0f && labelWidth > 0f && labelHeight > 0f) {
            val stepX = maxOf(labelWidth + 2f, width / 48f)
            val stepY = maxOf(labelHeight + 2f, height / 48f)
            val cols = (width / stepX).toInt().coerceAtMost(48)
            val rows = (height / stepY).toInt().coerceAtMost(48)
            val left = (width - cols * stepX) / 2f + (stepX - labelWidth) / 2f
            val top = (height - rows * stepY) / 2f + (stepY - labelHeight) / 2f
            for (row in 0 until rows) for (col in 0 until cols) {
                val cell = LabelCell(left + col * stepX, top + row * stepY, labelWidth, labelHeight)
                if (outside(outline, cell, clearance)) found.add(cell)
            }
        }
        cells = found
        occupied = BooleanArray(cells.size)
    }

    fun beginFrame() { occupied.fill(false) }
    fun place(number: String, x: Float, y: Float): LabelCell? {
        if (!x.isFinite() || !y.isFinite()) return null
        var best = -1
        var bestDistance = Float.MAX_VALUE
        fun distance(c: LabelCell): Float {
            val dx = c.x + c.w / 2 - x; val dy = c.y + c.h / 2 - y
            return dx * dx + dy * dy
        }
        for (i in cells.indices) {
            if (occupied[i]) continue
            val d = distance(cells[i])
            if (d < bestDistance) { best = i; bestDistance = d }
        }
        if (best < 0) return null
        val old = previous[number]
        if (old != null && old in cells.indices && !occupied[old] &&
            distance(cells[old]) <= bestDistance * 1.20f + labelHeight * labelHeight) best = old
        occupied[best] = true
        previous[number] = best
        return cells[best]
    }

    companion object {
        /** Reject inside labels and any rectangle which a segment may touch.
         * Segment bounding-box rejection is intentionally conservative. */
        fun outside(outline: FloatArray, cell: LabelCell, clearance: Float): Boolean {
            if (outline.size < 6 || outline.size % 2 != 0) return false
            val l = cell.x - clearance; val r = cell.x + cell.w + clearance
            val t = cell.y - clearance; val b = cell.y + cell.h + clearance
            val x = cell.x + cell.w / 2; val y = cell.y + cell.h / 2
            var inside = false
            var j = outline.size - 2
            for (i in outline.indices step 2) {
                val ax = outline[j]; val ay = outline[j + 1]
                val bx = outline[i]; val by = outline[i + 1]
                if (maxOf(ax, bx) >= l && minOf(ax, bx) <= r &&
                    maxOf(ay, by) >= t && minOf(ay, by) <= b) return false
                if ((ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax)
                    inside = !inside
                j = i
            }
            return !inside
        }
    }
}
