package app.apexview

import kotlin.math.ceil
import kotlin.math.floor

internal data class LabelCell(val x: Float, val y: Float, val w: Float, val h: Float)

/** Cached, non-overlapping exterior label cells with clearance from the entire closed outline. */
internal class CircuitLabels(
    outline: FloatArray, width: Float, height: Float,
    private val labelWidth: Float, private val labelHeight: Float, clearance: Float,
    exclusions: List<LabelCell> = emptyList(),
) {
    private val cells: List<LabelCell>
    private val occupied: BooleanArray
    private val previous = HashMap<String, Int>(24)
    val capacity get() = cells.size

    init {
        val found = ArrayList<LabelCell>()
        if (outline.size >= 6 && outline.size % 2 == 0 && width > 0f && height > 0f && labelWidth > 0f && labelHeight > 0f) {
            val stepX = maxOf(labelWidth + 2f, width / 32f)
            val stepY = maxOf(labelHeight + 2f, height / 32f)
            val cols = (width / stepX).toInt().coerceAtMost(32)
            val rows = (height / stepY).toInt().coerceAtMost(32)
            val left = (width - cols * stepX) / 2f + (stepX - labelWidth) / 2f
            val top = (height - rows * stepY) / 2f + (stepY - labelHeight) / 2f
            val blocked = BooleanArray(cols)
            val crossings = FloatArray(outline.size / 2)
            for (row in 0 until rows) {
                blocked.fill(false)
                var crossingCount = 0
                val y = top + row * stepY
                val midY = y + labelHeight / 2f
                var j = outline.size - 2
                // Scan each segment once per row, rather than once per cell.
                for (i in outline.indices step 2) {
                    val ax = outline[j]; val ay = outline[j + 1]
                    val bx = outline[i]; val by = outline[i + 1]
                    if (maxOf(ay, by) >= y - clearance && minOf(ay, by) <= y + labelHeight + clearance) {
                        val first = ceil((minOf(ax, bx) - left - labelWidth - clearance) / stepX)
                            .toInt().coerceAtLeast(0)
                        val last = floor((maxOf(ax, bx) - left + clearance) / stepX)
                            .toInt().coerceAtMost(cols - 1)
                        for (col in first..last) blocked[col] = true
                    }
                    if ((ay > midY) != (by > midY)) crossings[crossingCount++] =
                        (bx - ax) * (midY - ay) / (by - ay) + ax
                    j = i
                }
                java.util.Arrays.sort(crossings, 0, crossingCount)
                var crossing = 0
                for (col in 0 until cols) {
                    val x = left + col * stepX
                    while (crossing < crossingCount && crossings[crossing] <= x + labelWidth / 2f) crossing++
                    if (!blocked[col] && (crossingCount - crossing) % 2 == 0)
                        found.add(LabelCell(x, y, labelWidth, labelHeight))
                }
            }
        }
        cells = if (exclusions.isEmpty()) found else found.filter { cell ->
            exclusions.none { overlaps(cell, it) }
        }
        occupied = BooleanArray(cells.size)
    }

    fun beginFrame() { occupied.fill(false) }
    fun block(x: Float, y: Float, w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        for (i in cells.indices) {
            val c = cells[i]
            if (c.x < x + w && x < c.x + c.w && c.y < y + h && y < c.y + c.h) occupied[i] = true
        }
    }
    private fun overlaps(a: LabelCell, b: LabelCell): Boolean =
        a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h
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
