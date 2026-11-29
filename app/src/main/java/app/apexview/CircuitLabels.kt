package app.apexview

internal data class LabelCell(val x: Float, val y: Float, val w: Float, val h: Float)

/** Fixed-size left-facing callout. No independent label movement or variable leader length. */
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
    private val below = HashMap<String, Boolean>(32)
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
        if (mediaTimeMs != Long.MIN_VALUE && previousTime != Long.MIN_VALUE &&
            (mediaTimeMs < previousTime || mediaTimeMs - previousTime > 350L)) below.clear()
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
    private fun available(cell: LabelCell, avoidNames: Boolean): Boolean {
        val x = cell.x; val y = cell.y; val r = x + cell.w; val b = y + cell.h
        if (x < 0f || y < 0f || r > width || b > height) return false
        if (exclusions.any { x < it.x + it.w && it.x < r && y < it.y + it.h && it.y < b }) return false
        for (i in 0 until (if (avoidNames) used else hardUsed) step 4)
            if (x < occupied[i+2] && occupied[i] < r && y < occupied[i+3] && occupied[i+1] < b) return false
        for (band in band(y)..band(b)) for (i in bands[band]) {
            val j = if (i == 0) outline.size - 2 else i - 2
            if (touches(outline[j], outline[j+1], outline[i], outline[i+1],
                    x - clearance, y - clearance, r + clearance, b + clearance)) return false
        }
        return true
    }
    fun place(number: String, x: Float, y: Float): LabelCell? {
        if (!valid || !x.isFinite() || !y.isFinite()) return null
        // Always the same left offset and line length. Only the sign of the
        // diagonal may flip, and only when the previous fixed pose is blocked.
        val preferred = below[number] ?: false
        // Prefer non-overlap. Like the reference, allow crowded driver names
        // to overlap rather than detach or disappear merely because cars bunch.
        for (pass in 0..1) for (attempt in 0..1) {
            val avoidNames = pass == 0
            val lower = if (attempt == 0) preferred else !preferred
            val elbowY = y + if (lower) diagonalY else -diagonalY
            val cell = LabelCell(x - diagonalX - labelWidth,
                elbowY - labelHeight + underlineInset, labelWidth, labelHeight)
            if (!available(cell, avoidNames)) continue
            if (below.size < 32 || number in below) below[number] = lower
            occupy(cell.x, cell.y, cell.w, cell.h)
            return cell
        }
        // Never stretch, detach or put the abbreviation over the racing line.
        return null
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
