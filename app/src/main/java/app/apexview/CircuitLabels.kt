package app.apexview

internal data class LabelCell(val x: Float, val y: Float, val w: Float, val h: Float)

/** Prefer the reference fixed left callout; use a track-clear fallback instead of hiding names. */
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
    private val fallbackOffsets = HashMap<String, LabelCell>(32)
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
            (mediaTimeMs < previousTime || mediaTimeMs - previousTime > 350L)) {
            below.clear()
            fallbackOffsets.clear()
        }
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
    // Calculated once per map geometry, and only if all local candidates fail.
    // The grid is a last-resort safe-area catalogue, not a set of driver slots.
    private val safeFallbackCells: List<LabelCell> by lazy {
        if (!valid || labelWidth > width || labelHeight > height) emptyList()
        else buildList {
            val cols = kotlin.math.ceil((width - labelWidth) / maxOf(1f, labelWidth / 4f)).toInt().coerceIn(1, 48)
            val rows = kotlin.math.ceil((height - labelHeight) / maxOf(1f, labelHeight / 4f)).toInt().coerceIn(1, 48)
            for (row in 0..rows) for (col in 0..cols) {
                val cell = LabelCell((width - labelWidth) * col / cols,
                    (height - labelHeight) * row / rows, labelWidth, labelHeight)
                if (clears(cell)) add(cell)
            }
        }
    }
    private fun cellAt(x: Float, y: Float, dx: Float, dy: Float) =
        LabelCell(x + dx - labelWidth, y + dy - labelHeight + underlineInset, labelWidth, labelHeight)

    fun place(number: String, x: Float, y: Float): LabelCell? {
        if (!valid || !x.isFinite() || !y.isFinite() || labelWidth > width || labelHeight > height) return null
        val preferred = below[number] ?: false
        fun fixed(lower: Boolean) = cellAt(x, y, -diagonalX, if (lower) diagonalY else -diagonalY)
        fun publish(cell: LabelCell, fixedSide: Boolean? = null): LabelCell {
            if (fixedSide != null) {
                if (below.size < 32 || number in below) below[number] = fixedSide
                fallbackOffsets.remove(number)
            } else if (fallbackOffsets.size < 32 || number in fallbackOffsets) {
                fallbackOffsets[number] = LabelCell(cell.x - x, cell.y - y, cell.w, cell.h)
            }
            return cell
        }

        // Reference style permits names to overlap other names when cars are close.
        // Prefer the rigid left callout before trying any alternative geometry.
        // Static turn numbers/captions are lower priority than a visible driver name.
        for (pass in 0..1) {
            val avoidAnnotations = pass == 0
            for (attempt in 0..1) {
                val lower = if (attempt == 0) preferred else !preferred
                val cell = fixed(lower)
                if (clears(cell) && (!avoidAnnotations || avoidsAnnotations(cell))) return publish(cell, lower)
            }
            // Keep the diagonal length constant while exploring additional angles.
            val length = kotlin.math.hypot(diagonalX, diagonalY)
            val old = fallbackOffsets[number]
            if (old != null) {
                val translated = LabelCell(x + old.x, y + old.y, labelWidth, labelHeight)
                if (clears(translated) && (!avoidAnnotations || avoidsAnnotations(translated))) return publish(translated)
            }
            for (i in 0 until 6) {
                val dx = when (i) { 0 -> -length; 1, 2 -> 0f; 3, 4 -> diagonalX; else -> length }
                val dy = when (i) { 1 -> -length; 2 -> length; 3 -> -diagonalY; 4 -> diagonalY; else -> 0f }
                val cell = cellAt(x, y, dx, dy)
                if (clears(cell) && (!avoidAnnotations || avoidsAnnotations(cell))) return publish(cell)
            }
        }

        // Both fixed left poses and the alternate fixed-length angles are blocked.
        // Search nearby driver-relative positions before using the cached safe area.
        // This is the only case in which the connector may need to be longer.
        val target = fixed(preferred)
        for (ring in 1..8) {
            val step = maxOf(2f, labelHeight / 2f) * ring
            for (i in 0 until 8) {
                val dx = when (i) { 0, 3, 5 -> -step; 1, 6 -> 0f; else -> step }
                val dy = when (i) { 0, 1, 2 -> -step; 3, 4 -> 0f; else -> step }
                val cell = LabelCell((target.x + dx).coerceIn(0f, width - labelWidth),
                    (target.y + dy).coerceIn(0f, height - labelHeight), labelWidth, labelHeight)
                if (clears(cell)) return publish(cell)
            }
        }
        var best: LabelCell? = null
        var bestDistance = Float.MAX_VALUE
        for (cell in safeFallbackCells) {
            val dx = cell.x - target.x; val dy = cell.y - target.y
            val score = dx * dx + dy * dy
            if (score < bestDistance) { bestDistance = score; best = cell }
        }
        // A panel with no track-clear rectangle of the requested text size is
        // physically impossible. Do not paint over the racing line in that case.
        return best?.let { publish(it) }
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
