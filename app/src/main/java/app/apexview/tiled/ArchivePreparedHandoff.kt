package app.apexview.tiled

/** Transfers one existing cache-reader lease, never copies a CMAF fragment.
 * All calls are serialized by the session's cacheLock. */
internal class ArchivePreparedHandoff(private val nowMs: () -> Long, private val ttlMs: Long = 10_000L) {
    private data class Entry(val number: Int, val epoch: Long, val expires: Long, val lease: ArchiveFragmentLease)
    private var entry: Entry? = null

    fun install(number: Int, epoch: Long, lease: ArchiveFragmentLease) {
        clear()
        entry = Entry(number, epoch, nowMs() + ttlMs, lease)
    }

    fun expire() {
        if (entry?.let { nowMs() >= it.expires } == true) clear()
    }

    /** Non-consuming check: only an unexpired exact retained lease can authorize a handoff. */
    fun matches(number: Int, epoch: Long): Boolean = entry?.let {
        it.number == number && it.epoch == epoch && nowMs() < it.expires
    } == true

    fun take(number: Int, epoch: Long): ArchiveFragmentLease? {
        expire()
        val current = entry ?: return null
        if (current.epoch != epoch) {
            clear()
            return null
        }
        // Media3 may ask for an adjacent segment before the pinned target.
        // Keep the exact target lease until its own read, expiry or new epoch.
        if (current.number != number) return null
        entry = null
        return current.lease
    }

    fun clear() {
        val current = entry
        entry = null
        current?.lease?.close()
    }
}
