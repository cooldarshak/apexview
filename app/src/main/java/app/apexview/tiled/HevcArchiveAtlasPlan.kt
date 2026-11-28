package app.apexview.tiled

import kotlin.math.abs
import kotlin.math.ln

/** A rectangular encoded atlas. Extra cells duplicate the last source and are never displayed. */
internal data class HevcArchiveAtlasPlan(val columns: Int, val rows: Int) {
    companion object {
        // Two 1080p rows can each carry eight coded padding lines.
        const val MAX_CODED_HEIGHT = 2176

        /** Isolated candidate only: return a strictly smaller uniform atlas, or null
         * to retain the existing route. The caller must independently admit exact
         * source partitions and the actual selected codec/rate/protection. The
         * callback is mandatory; this geometry search is not HEVC legality proof. */
        fun smallerCandidate(feeds: Int, width: Int, height: Int, maxWidth: Int, maxHeight: Int,
                             eligible: (HevcArchiveAtlasPlan, Int, Int) -> Boolean): HevcArchiveAtlasPlan? {
            // The current uniform domain is at most 24 sources. Unsupported or
            // unproven workloads stay on the existing route.
            if (feeds !in 1..24 || width <= 0 || height <= 0 || maxWidth <= 0 || maxHeight <= 0) return null
            val baseline = choose(feeds, width, height, maxWidth, maxHeight) ?: return null
            val baselineCells = baseline.columns * baseline.rows
            if (baselineCells == feeds) return null
            val candidates = ArrayList<HevcArchiveAtlasPlan>()
            for (columns in 1..minOf(feeds, maxWidth / width)) {
                val minRows = (feeds + columns - 1) / columns
                val maxRows = minOf(feeds, maxHeight / height, (baselineCells - 1) / columns)
                for (rows in minRows..maxRows) candidates.add(HevcArchiveAtlasPlan(columns, rows))
            }
            // Products passed to eligible are bounded by the caller's Int
            // envelope. Equal-area alternatives are never adopted over baseline.
            candidates.sortWith(compareBy<HevcArchiveAtlasPlan> { it.columns * it.rows }
                .thenBy { if (it.columns == 1 || it.rows == 1) 1 else 0 }
                .thenBy { abs(ln((width.toDouble() * it.columns / (height.toDouble() * it.rows)) / (16.0 / 9.0))) }
                .thenBy { it.columns })
            return candidates.firstOrNull { eligible(it, width * it.columns, height * it.rows) }
        }

        fun choose(feeds: Int, width: Int, height: Int, maxWidth: Int, maxHeight: Int): HevcArchiveAtlasPlan? {
            require(feeds > 0 && width > 0 && height > 0 && maxWidth > 0 && maxHeight > 0)
            if (width.toLong() * feeds <= maxWidth && height <= maxHeight) return HevcArchiveAtlasPlan(feeds, 1)
            return (1..feeds).mapNotNull { columns ->
                val rows = (feeds + columns - 1) / columns
                if (width.toLong() * columns > maxWidth || height.toLong() * rows > maxHeight) null
                else HevcArchiveAtlasPlan(columns, rows)
            }.minWithOrNull(compareBy<HevcArchiveAtlasPlan> { if (it.columns == 1 || it.rows == 1) 1 else 0 }
                .thenBy { it.columns * it.rows - feeds }
                .thenBy { abs(ln((width.toDouble() * it.columns / (height.toDouble() * it.rows)) / (16.0 / 9.0))) })
        }
    }
}

/** The uniform baseline and smaller candidate must use the exact same feed/row
 * mapping as the existing writer. This is a source-grid feasibility check,
 * not sample-level conformance or selected decoder acceptance. */
internal object HevcUniformArchiveLayout {
    data class Candidate(val atlas: HevcArchiveAtlasPlan, val grid: HevcOutputGridDimensions,
                         val cells: List<HevcTizenGridComposer.CellSelection>,
                         val geometry: HevcOutputPictureGeometry)

    fun cells(atlas: HevcArchiveAtlasPlan, feeds: Int, columns: Int,
              rows: Int): List<HevcTizenGridComposer.CellSelection> {
        require(feeds > 0 && columns > 0 && rows > 0 &&
            atlas.columns > 0 && atlas.rows > 0 && atlas.columns.toLong() * atlas.rows >= feeds)
        val count = atlas.columns.toLong() * atlas.rows * columns * rows
        require(count in 1..256L)
        return (0 until atlas.columns * atlas.rows).flatMap { slot ->
            val feed = slot.coerceAtMost(feeds - 1)
            (0 until rows).flatMap { row -> (0 until columns).map { column ->
                HevcTizenGridComposer.CellSelection(feed, row * columns + column,
                    (slot % atlas.columns) * columns + column,
                    (slot / atlas.columns) * rows + row)
            } }
        }
    }

    /** No production caller may use a candidate without an independently
     * admitted exact selected decoder and sample-level compatibility. The
     * callback receives only a successfully validated actual source grid. */
    fun candidate(sources: List<HevcMixedArchiveAtlasPlan.Source>, maxWidth: Int, maxHeight: Int,
                  admitted: (Candidate) -> Boolean): Candidate? {
        if (sources.size !in 2..8) return null
        val first = sources.first()
        val columns = if (first.pps.tilesEnabled) first.pps.numTileColumns else 1
        val rows = if (first.pps.tilesEnabled) first.pps.numTileRows else 1
        if (columns <= 0 || rows <= 0 || columns.toLong()*rows > 256L) return null
        // A uniform plan requires identical coded/display geometry and tile
        // partition shapes; the mixed planner owns all other legal cases.
        if (sources.any {
                it.sps.width != first.sps.width || it.sps.height != first.sps.height ||
                    it.sps.displayWidth != first.sps.displayWidth ||
                    it.sps.displayHeight != first.sps.displayHeight ||
                    it.pps.tileColumnWidthsInCtbs != first.pps.tileColumnWidthsInCtbs ||
                    it.pps.tileRowHeightsInCtbs != first.pps.tileRowHeightsInCtbs
            }) return null
        val sourceCells = sources.mapIndexed { index, source ->
            val widths = source.pps.tileColumnWidthsInCtbs ?: return null
            val heights = source.pps.tileRowHeightsInCtbs ?: return null
            if (widths.size != columns || heights.size != rows ||
                widths.any { it <= 0 } || heights.any { it <= 0 } ||
                widths.sumOf { it.toLong() } != source.sps.picWidthInCtbs.toLong() ||
                heights.sumOf { it.toLong() } != source.sps.picHeightInCtbs.toLong()) return null
            val picture = HevcSourcePicture(HevcSourceFeedIdentity("source-$index"),
                HevcSourcePictureGeometry.from(source.sps),
                HevcSourceParameterSets(source.vps,source.sps,source.pps))
            heights.flatMapIndexed { y,h -> widths.mapIndexed { x,w ->
                HevcSourceCellSelection(picture,widths.take(x).sum(),heights.take(y).sum(),w,h)
            } }
        }
        var selected: Candidate? = null
        HevcArchiveAtlasPlan.smallerCandidate(sources.size,first.sps.width,first.sps.height,maxWidth,maxHeight) { atlas,w,h ->
            if (atlas.columns.toLong()*atlas.rows*columns*rows > 256L) false else {
                val mapping = cells(atlas,sources.size,columns,rows)
                val grid = HevcOutputGridDimensions(atlas.columns*columns,atlas.rows*rows)
                val checked = HevcOutputGridValidator.validate(grid,mapping.map {
                    HevcOutputCellPlacement(sourceCells[it.feedIndex][it.sourceTileIndex],it.outputColumn,it.outputRow)
                })
                val geometry = checked.geometry
                if (!checked.compatible || geometry == null ||
                    geometry.codedWidth != w || geometry.codedHeight != h) false
                else Candidate(atlas,grid,mapping,geometry).let {
                    if (admitted(it)) { selected = it; true } else false
                }
            }
        }
        return selected
    }
}
