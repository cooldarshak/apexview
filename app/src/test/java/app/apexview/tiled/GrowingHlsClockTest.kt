package app.apexview.tiled

import org.junit.Assert.*
import org.junit.Test

class GrowingHlsClockTest {
    private val start = 1_700_000_000_000_000L
    private val reference = GrowingHlsClock.Reference("main", start)
    private fun playlist(label: String, ended: Boolean = false) =
        GrowingHlsClock.Playlist(label, ended, true, start, 10, 0, 2, 2_000_000, 1_000_000)
    private val main = playlist("main", true)
    private val data = playlist("data")

    @Test fun onlyCompleteReplayNeedsNoGrowingClock() {
        assertNull(GrowingHlsClock().resolve(null, listOf(main, data.copy(ended = true))))
        assertThrows(ArchivePlaylistPending::class.java) {
            GrowingHlsClock().resolve(null, listOf(main, data))
        }
        assertThrows(ArchivePlaylistPending::class.java) {
            GrowingHlsClock().resolve(reference, listOf(main, data.copy(hasPdt = false)))
        }
        assertThrows(ArchivePlaylistPending::class.java) {
            GrowingHlsClock().resolve(reference, listOf(main, data.copy(count = 0)))
        }
        assertThrows(ArchivePlaylistPending::class.java) {
            GrowingHlsClock().resolve(reference.copy(startUs = start + 1000), listOf(main, data))
        }
        assertEquals(start + 999, GrowingHlsClock().resolve(
            reference.copy(startUs = start + 999), listOf(main, data)))
    }

    @Test fun appendingAndFinalizingKeepTheSameClock() {
        val clock = GrowingHlsClock()
        assertEquals(start, clock.resolve(reference, listOf(main, data)))
        val appended = data.copy(count = 3, durationUs = 3_000_000)
        assertEquals(start, clock.resolve(reference, listOf(main, appended)))
        assertEquals(start, clock.resolve(reference, listOf(main, appended.copy(ended = true))))
        clock.reset()
        assertNull(clock.resolve(null, listOf(main, appended.copy(ended = true))))
    }

    @Test fun movingOrRewrittenWindowsNeverReuseOldDecoderTimeline() {
        for (changed in listOf(data.copy(mediaSequence = 11), data.copy(startUs = start + 1),
                data.copy(discontinuity = 1), data.copy(count = 1), data.copy(durationUs = 1),
                data.copy(firstDurationUs = 2))) {
            val clock = GrowingHlsClock()
            clock.resolve(reference, listOf(main, data))
            assertThrows(PermanentCaptureException::class.java) {
                clock.resolve(reference, listOf(main, changed))
            }
        }
        val clock = GrowingHlsClock()
        clock.resolve(reference, listOf(main, data))
        assertThrows(PermanentCaptureException::class.java) {
            clock.resolve(reference.copy(startUs = start + 1000), listOf(main, data))
        }
    }
}
