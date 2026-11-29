package app.apexview

internal data class LabelCell(val x: Float, val y: Float, val w: Float, val h: Float)

/** Rigid callout: track clearance guides its target angle, never its visibility. */
internal class CircuitLabels(
    private val outline: FloatArray, private val width: Float, private val height: Float,
    private val labelWidth: Float, private val labelHeight: Float, private val clearance: Float,
    private val exclusions: List<LabelCell> = emptyList(),
    val diagonalX: Float = maxOf(2f, labelHeight * 0.65f),
    val diagonalY: Float = maxOf(clearance + 1f, labelHeight * 0.55f),
    val underlineInset: Float = 1f,
) {
    private val valid = outline.size >= 6 && outline.size % 2 == 0 && outline.all { it.isFinite() } &&
        width > 0f && height > 0f && labelWidth > 0f && labelHeight > underlineInset &&
        diagonalX > 0f && diagonalY > 0f && underlineInset >= 0f && clearance >= 0f
    private val occupied = FloatArray(4 * 64)
    private var used = 0
    private var hardUsed = 0
    private var previousTime = Long.MIN_VALUE
    private data class Pose(var angle: Float, var target: Float)
    private val poses = HashMap<String, Pose>(32)
    private val length = kotlin.math.hypot(diagonalX, diagonalY)
    private val upperLeft = kotlin.math.atan2(-diagonalY, -diagonalX)
    private val lowerLeft = kotlin.math.atan2(diagonalY, -diagonalX)
    private val candidates = floatArrayOf(upperLeft, lowerLeft, -kotlin.math.PI.toFloat(),
        -kotlin.math.PI.toFloat() / 2f, kotlin.math.PI.toFloat() / 2f,
        kotlin.math.atan2(-diagonalY, diagonalX), kotlin.math.atan2(diagonalY, diagonalX), 0f)
    private var stepRadians = 0.28f
    // Y buckets limit exact segment tests to the region touched by the label.
    private val bandHeight = maxOf(1f, height / 32f)
    private val bands = Array(32) { IntArray(0) }
    init {
        if (valid) {
            val lists = Array(32) { ArrayList<Int>() }
            var j = outline.size - 2
            for (i in outline.indices step 2) {
                val first = band(minOf(outline[j + 1], outline[i + 1]) - clearance)
                val last = band(maxOf(outline[j + 1], outline[i + 1]) + clearance)
                for (b in first..last) lists[b].add(i)
                j = i
            }
            for (b in bands.indices) bands[b] = lists[b].toIntArray()
        }
    }
    private fun band(y: Float) = (y / bandHeight).toInt().coerceIn(0, 31)
    fun beginFrame(mediaTimeMs: Long = Long.MIN_VALUE) {
        used = 0
        hardUsed = 0
        if (mediaTimeMs != Long.MIN_VALUE && previousTime != Long.MIN_VALUE) {
            val elapsed = mediaTimeMs - previousTime
            if (elapsed < 0L || elapsed > 350L) poses.clear()
            stepRadians = (elapsed.coerceIn(0L, 50L) * 0.018f)
        } else stepRadians = 0.28f
        previousTime = mediaTimeMs
    }
    fun block(x: Float, y: Float, w: Float, h: Float) {
        occupy(x, y, w, h)
        hardUsed = used
    }
    private fun occupy(x: Float, y: Float, w: Float, h: Float) {
        if (w <= 0f || h <= 0f || used >= occupied.size) return
        occupied[used++] = x - 0.5f
        occupied[used++] = y - 0.5f
        occupied[used++] = x + w + 0.5f
        occupied[used++] = y + h + 0.5f
    }
    private fun clears(cell: LabelCell): Boolean {
        val x = cell.x; val y = cell.y; val r = x + cell.w; val b = y + cell.h
        if (x < 0f || y < 0f || r > width || b > height) return false
        for (band in band(y)..band(b)) for (i in bands[band]) {
            val j = if (i == 0) outline.size - 2 else i - 2
            if (touches(outline[j], outline[j+1], outline[i], outline[i+1],
                    x - clearance, y - clearance, r + clearance, b + clearance)) return false
        }
        return true
    }
    private fun avoidsAnnotations(cell: LabelCell): Boolean {
        val x = cell.x; val y = cell.y; val r = x + cell.w; val b = y + cell.h
        if (exclusions.any { x < it.x + it.w && it.x < r && y < it.y + it.h && it.y < b }) return false
        for (i in 0 until hardUsed step 4)
            if (x < occupied[i+2] && occupied[i] < r && y < occupied[i+3] && occupied[i+1] < b) return false
        return true
    }
    private fun cellAt(x: Float, y: Float, angle: Float) = LabelCell(
        x + length * kotlin.math.cos(angle) - labelWidth,
        y + length * kotlin.math.sin(angle) - labelHeight + underlineInset, labelWidth, labelHeight)

    private fun angleDelta(from: Float, to: Float): Float =
        kotlin.math.atan2(kotlin.math.sin(to - from), kotlin.math.cos(to - from))

    private fun inBounds(cell: LabelCell) = cell.x >= 0f && cell.y >= 0f &&
        cell.x + cell.w <= width && cell.y + cell.h <= height

    fun place(number: String, x: Float, y: Float): LabelCell? {
        if (!valid || !x.isFinite() || !y.isFinite()) return null
        val pose = poses[number]
        val prior = pose?.target ?: upperLeft
        val priorCell = cellAt(x, y, prior)
        var target = prior
        // Retain a clear target to avoid bouncing between inside and outside.
        // During a change, rotate the fixed-length leader through intervening
        // angles. Crossing the track in those frames is explicitly allowed.
        if (!clears(priorCell) || !avoidsAnnotations(priorCell)) {
            var selected = false
            for (pass in 0..2) {
                var score = Float.MAX_VALUE
                for (candidate in candidates) {
                    val cell = cellAt(x, y, candidate)
                    val allowed = when (pass) {
                        0 -> clears(cell) && avoidsAnnotations(cell)
                        1 -> clears(cell)
                        else -> inBounds(cell)
                    }
                    if (!allowed) continue
                    val distance = kotlin.math.abs(angleDelta(prior, candidate))
                    if (distance < score) {
                        score = distance
                        target = candidate
                        selected = true
                    }
                }
                if (selected) break
            }
            // If no fixed placement is clear, retain the driver identity.
            // No clamping, relocation or variable-length leader is allowed.
        }
        val active = pose ?: Pose(target, target).also {
            if (poses.size < 32) poses[number] = it
        }
        active.target = target
        active.angle += angleDelta(active.angle, target).coerceIn(-stepRadians, stepRadians)
        return cellAt(x, y, active.angle)
    }
    companion object {
        /** Segment/expanded-rectangle intersection. Boundary contact is unsafe. */
        private fun touches(ax: Float, ay: Float, bx: Float, by: Float,
            l: Float, t: Float, r: Float, b: Float): Boolean {
            if (maxOf(ax,bx) < l || minOf(ax,bx) > r || maxOf(ay,by) < t || minOf(ay,by) > b) return false
            // Separating axis perpendicular to segment; axis-aligned bounds were checked above.
            val dx = bx - ax; val dy = by - ay
            val cx = (l + r) * 0.5f; val cy = (t + b) * 0.5f
            val distance = kotlin.math.abs(dx * (cy - ay) - dy * (cx - ax))
            val reach = kotlin.math.abs(dx) * (b - t) * 0.5f + kotlin.math.abs(dy) * (r - l) * 0.5f
            return distance <= reach
        }
        fun clearsTrack(outline: FloatArray, cell: LabelCell, clearance: Float): Boolean {
            if (outline.size < 6 || outline.size % 2 != 0 || cell.w <= 0f || cell.h <= 0f) return false
            var j = outline.size - 2
            for (i in outline.indices step 2) {
                if (touches(outline[j], outline[j+1], outline[i], outline[i+1], cell.x - clearance,
                        cell.y - clearance, cell.x + cell.w + clearance, cell.y + cell.h + clearance)) return false
                j = i
            }
            return true
        }
    }
}
