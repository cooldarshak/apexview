package app.grandvisor

/** Immutable chrome identity for a picture in an installed clear atlas. */
internal data class InstalledClearTilePresentation(
    val id: Int, val sourceLabel: String, val channel: Channel,
    val pinned: Boolean, val main: Boolean,
)

/** A validated atlas source is installed for a particular tile identity.
 * Requested camera changes cannot relabel a picture already submitted by
 * that atlas, even if the requested label also exists in a different tile. */
internal class InstalledClearTileBinding(
    sourceLabels: List<String>,
    installed: List<Pair<Int, String>>,
) {
    private data class Source(val label: String, val index: Int)
    private val byTile: Map<Int, Source>
    init {
        require(sourceLabels.isNotEmpty() && sourceLabels.distinct().size == sourceLabels.size)
        require(installed.size == sourceLabels.size && installed.map { it.first }.distinct().size == installed.size &&
            installed.map { it.second }.toSet() == sourceLabels.toSet())
        val indices = sourceLabels.withIndex().associate { it.value to it.index }
        byTile = installed.associate { (id, label) -> id to Source(label, indices.getValue(label)) }
    }
    fun source(id: Int, label: String): Int? = byTile[id]?.takeIf { it.label == label }?.index
    fun matches(requested: Iterable<Pair<Int, String>>): Boolean = requested.all { (id,label) -> source(id,label) != null }
}
