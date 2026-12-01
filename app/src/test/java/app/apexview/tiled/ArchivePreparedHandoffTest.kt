package app.apexview.tiled

import org.junit.Assert.*
import org.junit.Test

class ArchivePreparedHandoffTest {
    @Test fun transferRetainsSameStorageAndReleasesExactlyOnce() {
        var now = 100L
        var closed = 0
        val slot = ArchivePreparedHandoff({ now })
        val bytes = byteArrayOf(1, 2, 3)
        val lease = ArchiveFragmentLease(bytes) { closed++ }
        slot.install(4, 2, lease)
        val taken = slot.take(4, 2)!!
        assertSame(lease, taken)
        assertSame(bytes, taken.storageIdentity)
        assertNull(slot.take(4, 2))
        slot.clear()
        assertEquals(0, closed)
        taken.close()
        taken.close()
        assertEquals(1, closed)
    }

    @Test fun replacementWrongSegmentSeekAndExpiryNeverTransferStaleLease() {
        var now = 0L
        var closed = 0
        val slot = ArchivePreparedHandoff({ now }, 50)
        fun lease() = ArchiveFragmentLease(byteArrayOf(9)) { closed++ }
        slot.install(1, 0, lease())
        slot.install(2, 0, lease())
        assertEquals(1, closed)
        assertNull(slot.take(1, 0))
        assertEquals(2, closed)
        slot.install(2, 0, lease())
        assertNull(slot.take(2, 1))
        slot.install(2, 1, lease())
        now = 50
        slot.expire()
        assertNull(slot.take(2, 1))
        slot.clear()
        assertEquals(4, closed)
    }
}
