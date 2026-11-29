package app.apexview

import kotlin.math.ceil
import kotlin.math.floor

internal data class LabelCell(val x: Float, val y: Float, val w: Float, val h: Float)

/** Driver-relative callouts. Cache conservative track-stroke-clear top-left regions, not label slots. */
internal class CircuitLabels(
    outline: FloatArray, private val width: Float, private val height: Float,
    private val labelWidth: Float, private val labelHeight: Float, private val clearance: Float,
    exclusions: List<LabelCell> = emptyList(),
) {
    private val cells: List<LabelCell>
    private data class Run(val left: Float, val right: Float, val top: Float, val bottom: Float)
    private class Pose(var x: Float, var y: Float, var carX: Float, var carY: Float, var frame: Long)
    private val previous = HashMap<String, Pose>(32)
    private var frame = 0L
    private var previousTime = Long.MIN_VALUE
    private val rangeX = (width - labelWidth).coerceAtLeast(0f)
    private val rangeY = (height - labelHeight).coerceAtLeast(0f)
    private val stepX = maxOf(1f, rangeX / 128f)
    private val stepY = maxOf(1f, rangeY / 128f)
    private val columns = ceil(rangeX / stepX).toInt().coerceIn(1, 128)
    private val rows = ceil(rangeY / stepY).toInt().coerceIn(1, 128)
    private val safe = BooleanArray(columns * rows)
    private val runs = ArrayList<Run>()
    private val rowStarts = IntArray(rows + 1)
    private val occupied = FloatArray(4 * 64)
    private var used = 0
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
            for (row in 0 until rows) {
                blocked.fill(false)
                val y = top + row * stepY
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
                    j = i
                }
                for (col in 0 until cols) {
                    val x = left + col * stepX
                    if (!blocked[col])
                        found.add(LabelCell(x, y, labelWidth, labelHeight))
                }
            }
        }
        cells = if (exclusions.isEmpty()) found else found.filter { cell ->
            exclusions.none { overlaps(cell, it) }
        }
        buildContinuousRegions(outline, clearance, exclusions)
    }

    /** A region is safe only if the union of ALL possible label rectangles
     * in that region clears the racing line and static annotations. Open space
     * on either side of the line is valid, including the circuit interior. */
    private fun buildContinuousRegions(outline: FloatArray, clearance: Float, exclusions: List<LabelCell>) {
        if (outline.size < 6 || outline.size % 2 != 0 || width < labelWidth ||
            height < labelHeight || labelWidth <= 0f || labelHeight <= 0f) return
        val blocked = BooleanArray(columns)
        for (row in 0 until rows) {
            rowStarts[row] = runs.size
            blocked.fill(false)
            val top = row * stepY
            val bottom = minOf(rangeY, top + stepY)
            var j = outline.size - 2
            for (i in outline.indices step 2) {
                val ax = outline[j]; val ay = outline[j + 1]
                val bx = outline[i]; val by = outline[i + 1]
                if (maxOf(ay, by) >= top - clearance && minOf(ay, by) <= bottom + labelHeight + clearance) {
                    val first = ceil((minOf(ax, bx) - labelWidth - clearance - stepX) / stepX)
                        .toInt().coerceAtLeast(0)
                    val last = floor((maxOf(ax, bx) + clearance) / stepX).toInt().coerceAtMost(columns - 1)
                    for (col in first..last) blocked[col] = true
                }
                j = i
            }
            var runStart = -1
            for (col in 0..columns) {
                var available = false
                if (col < columns) {
                    val left = col * stepX
                    val right = minOf(rangeX, left + stepX)
                    available = !blocked[col] &&
                        exclusions.none { e -> left < e.x + e.w && e.x < right + labelWidth &&
                            top < e.y + e.h && e.y < bottom + labelHeight }
                    safe[row * columns + col] = available
                }
                if (available && runStart < 0) runStart = col
                if (!available && runStart >= 0) {
                    runs.add(Run(runStart * stepX, minOf(rangeX, col * stepX), top, bottom))
                    runStart = -1
                }
            }
        }
        rowStarts[rows] = runs.size
    }

    fun beginFrame(mediaTimeMs: Long = Long.MIN_VALUE) {
        used = 0
        frame++
        if (mediaTimeMs != Long.MIN_VALUE && previousTime != Long.MIN_VALUE &&
            (mediaTimeMs < previousTime || mediaTimeMs - previousTime > 350L)) previous.clear()
        previousTime = mediaTimeMs
    }
    fun block(x: Float, y: Float, w: Float, h: Float) {
        if (w <= 0f || h <= 0f || used >= occupied.size) return
        occupied[used++] = x - 0.5f
        occupied[used++] = y - 0.5f
        occupied[used++] = x + w + 0.5f
        occupied[used++] = y + h + 0.5f
    }
    private fun overlaps(a: LabelCell, b: LabelCell): Boolean =
        a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h
    private fun free(x: Float, y: Float): Boolean {
        for (i in 0 until used step 4)
            if (x < occupied[i+2] && occupied[i] < x + labelWidth &&
                y < occupied[i+3] && occupied[i+1] < y + labelHeight) return false
        return true
    }
    private fun safeAt(x: Float, y: Float): Boolean {
        if (x < 0f || x > rangeX || y < 0f || y > rangeY) return false
        val col = (x / stepX).toInt().coerceIn(0, columns - 1)
        val row = (y / stepY).toInt().coerceIn(0, rows - 1)
        return safe[row * columns + col]
    }

    /** Slide to the nearest unoccupied continuous x. Each collision advances
     * past a rectangle edge, rather than jumping to a fixed label cell. */
    private fun slide(run: Run, y: Float, preferred: Float, right: Boolean): Float {
        var x = preferred.coerceIn(run.left, run.right)
        repeat(used / 4 + 1) {
            var next = x
            for (i in 0 until used step 4)
                if (y < occupied[i+3] && occupied[i+1] < y + labelHeight &&
                    x < occupied[i+2] && occupied[i] < x + labelWidth)
                    next = if (right) maxOf(next, occupied[i+2]) else minOf(next, occupied[i] - labelWidth)
            if (next == x) return x
            if (next < run.left || next > run.right) return Float.NaN
            x = next
        }
        return Float.NaN
    }
    fun place(number: String, x: Float, y: Float): LabelCell? {
        if (!x.isFinite() || !y.isFinite()) return null
        val old = previous[number]?.takeIf { it.frame == frame - 1 || it.frame == frame }
        // Reference-style upper-left callout: the underline ends near the dot.
        // Translate the previous pose with the driver; prefer nearby clear space
        // rather than anchoring names to the exterior perimeter.
        val anchorGap = maxOf(2f, clearance * 0.65f)
        val targetX = x - labelWidth - anchorGap
        val targetY = y - labelHeight - anchorGap
        val predictedX = old?.let { it.x + x - it.carX } ?: targetX
        val predictedY = old?.let { it.y + y - it.carY } ?: targetY
        val preferredX = targetX * 0.80f + predictedX * 0.20f
        val preferredY = targetY * 0.80f + predictedY * 0.20f
        var bestX = Float.NaN
        var bestY = Float.NaN
        var best = Float.MAX_VALUE
        fun consider(px: Float, py: Float) {
            if (!px.isFinite() || !py.isFinite()) return
            val dx = px - preferredX; val dy = py - preferredY
            val score = dx * dx + dy * dy
            if (score < best && free(px, py)) { best = score; bestX = px; bestY = py }
        }
        // Search nearby rows first. Once the vertical lower bound exceeds
        // the best squared distance, farther rows cannot improve the result.
        fun searchRow(row: Int) {
            for (r in rowStarts[row] until rowStarts[row + 1]) {
                val run = runs[r]
            val py = preferredY.coerceIn(run.top, run.bottom)
            val px = preferredX.coerceIn(run.left, run.right)
            val dx = px - preferredX; val dy = py - preferredY
            if (dx * dx + dy * dy >= best) continue
            if (free(px, py)) consider(px, py)
            else {
                consider(slide(run, py, px, true), py)
                consider(slide(run, py, px, false), py)
                for (i in 0 until used step 4) {
                    val upper = occupied[i+1] - labelHeight
                    val lower = occupied[i+3]
                    if (upper in run.top..run.bottom) {
                        consider(slide(run, upper, px, true), upper)
                        consider(slide(run, upper, px, false), upper)
                    }
                    if (lower in run.top..run.bottom) {
                        consider(slide(run, lower, px, true), lower)
                        consider(slide(run, lower, px, false), lower)
                    }
                }
            }
            }
        }
        val centerRow = (preferredY / stepY).toInt().coerceIn(0, rows - 1)
        var above = centerRow
        var below = centerRow + 1
        fun distanceToRow(row: Int): Float {
            val top = row * stepY
            val bottom = minOf(rangeY, top + stepY)
            val dy = preferredY - preferredY.coerceIn(top, bottom)
            return dy * dy
        }
        while (above >= 0 || below < rows) {
            val upperDistance = if (above >= 0) distanceToRow(above) else Float.MAX_VALUE
            val lowerDistance = if (below < rows) distanceToRow(below) else Float.MAX_VALUE
            if (minOf(upperDistance, lowerDistance) >= best) break
            if (upperDistance <= lowerDistance) searchRow(above--) else searchRow(below++)
        }
        // Safe coarse positions are only a last resort for narrow slivers.
        if (!bestX.isFinite()) for (cell in cells) consider(cell.x, cell.y)
        if (!bestX.isFinite()) return null
        if (old != null) {
            val smoothX = predictedX + (bestX - predictedX) * 0.45f
            val smoothY = predictedY + (bestY - predictedY) * 0.45f
            // Never publish an interpolated position unless it clears the racing line.
            if (safeAt(smoothX, smoothY) && free(smoothX, smoothY)) {
                bestX = smoothX; bestY = smoothY
            }
            old.x = bestX; old.y = bestY; old.carX = x; old.carY = y; old.frame = frame
        } else {
            if (previous.size >= 32) previous.entries.removeAll { it.value.frame < frame - 1 }
            if (previous.size < 32) previous[number] = Pose(bestX, bestY, x, y, frame)
        }
        block(bestX, bestY, labelWidth, labelHeight)
        return LabelCell(bestX, bestY, labelWidth, labelHeight)
    }

    companion object {
        /** Conservative full-callout rectangle check, including the underline.
         * No polygon-interior restriction: only the racing line is forbidden. */
        fun clearsTrack(outline: FloatArray, cell: LabelCell, clearance: Float): Boolean {
            if (outline.size < 6 || outline.size % 2 != 0 || cell.w <= 0f || cell.h <= 0f) return false
            val l = cell.x - clearance; val r = cell.x + cell.w + clearance
            val t = cell.y - clearance; val b = cell.y + cell.h + clearance
            var j = outline.size - 2
            for (i in outline.indices step 2) {
                val ax = outline[j]; val ay = outline[j + 1]
                val bx = outline[i]; val by = outline[i + 1]
                if (maxOf(ax, bx) >= l && minOf(ax, bx) <= r &&
                    maxOf(ay, by) >= t && minOf(ay, by) <= b) return false
                j = i
            }
            return true
        }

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
