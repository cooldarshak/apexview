package app.apexview.cast.local

import org.junit.Assert.*
import org.junit.Test

class CastTimingClockProbeTest {
    @Test fun actualReceiverPositionCorrectsA10SecondStaleSenderClock() {
        var now = 1000L
        val clock = CastTimingClockProbe { now }
        val request = requireNotNull(clock.request("load", 3))
        now += 100
        val reply = requireNotNull(CastTimingClockProbe.reply(request, "load", 3, 20000, true, 1f))
        assertTrue(clock.accept(reply, "load", 3))
        assertEquals(20050L, clock.position("load", 3, true, 1f, 100000))
        now += 200
        assertEquals(20250L, clock.position("load", 3, true, 1f, 100000))
    }

    @Test fun rejectsDelayedWrongLoadWrongEpochAndReplayedReplies() {
        var now = 500L
        val clock = CastTimingClockProbe { now }
        val request = requireNotNull(clock.request("a", 1))
        assertNull(clock.request("a", 1))
        assertNull(CastTimingClockProbe.reply(request, "b", 1, 100, true, 1f))
        assertNull(CastTimingClockProbe.reply(request, "a", 2, 100, true, 1f))
        val reply = requireNotNull(CastTimingClockProbe.reply(request, "a", 1, 100, true, 1f))
        assertFalse(clock.accept(reply, "a", 2))
        now += 501
        assertFalse(clock.accept(reply, "a", 1))
        assertNull(clock.position("a", 1, true, 1f, 0))
        val second = requireNotNull(clock.request("a", 1))
        assertFalse(clock.accept(reply, "a", 1))
        val fresh = requireNotNull(CastTimingClockProbe.reply(second, "a", 1, 10000, true, 1f))
        assertTrue(clock.accept(fresh, "a", 1))
        assertFalse(clock.accept(fresh, "a", 1))
        assertNull(clock.position("a", 2, true, 1f, 0))
        assertNull(clock.position("b", 1, true, 1f, 0))
    }

    @Test fun pauseSpeedSeekAndExpiryDoNotReuseWrongClock() {
        var now = 0L
        val clock = CastTimingClockProbe { now }
        val request = requireNotNull(clock.request("a", 2))
        now += 200
        assertTrue(clock.accept(requireNotNull(CastTimingClockProbe.reply(request, "a", 2, 1000, false, 1f)), "a", 2))
        now += 200
        assertEquals(1000L, clock.position("a", 2, false, 1f, 0))
        assertNull(clock.position("a", 2, true, 1f, 0))
        assertNull(clock.position("a", 2, false, 1.5f, 0))
        assertNull(clock.position("a", 3, false, 1f, 0))
        now += 1000
        assertNull(clock.position("a", 2, false, 1f, 0))
    }

    @Test fun boundedRequestFrequencyAndLegacyPeerFallback() {
        var now = 10L
        val clock = CastTimingClockProbe { now }
        assertNotNull(clock.request("a", 0))
        repeat(100) { now += 10; assertNull(clock.request("a", 0)) }
        assertNull(clock.position("a", 0, true, 1f, 10000))
        now++
        assertNotNull(clock.request("a", 0))
        assertNotNull(clock.request("a", 1))
        assertNotNull(clock.request("b", 0))
    }
}
