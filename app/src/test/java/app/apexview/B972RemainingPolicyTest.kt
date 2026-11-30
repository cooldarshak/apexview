package app.apexview

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import app.apexview.cast.BakedCastStartupPolicy
import app.apexview.cast.local.BakedLiveWindowRecoveryBudget
import app.apexview.scene.BakedCastCapturePacing
import java.io.IOException
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import org.junit.Assert.*
import org.junit.Test

class B972RemainingPolicyTest {
    @Test fun dnsAndTimeoutRetriesBackOffAndTerminate() {
        val dns = IOException("transport", UnknownHostException())
        val expected = listOf(1000L, 2000L, 4000L, 8000L, 16000L, 16000L, 16000L, 16000L)
        assertEquals(expected, (1..8).map { NetworkRetryBudget.delayFor(dns, it) })
        assertEquals(C.TIME_UNSET, NetworkRetryBudget.delayFor(dns, 9))
        assertEquals(C.TIME_UNSET, NetworkRetryBudget.delayFor(SocketTimeoutException(), 100))
        assertNull(NetworkRetryBudget.delayFor(IOException("not a classified network failure"), 9))
    }

    @Test fun cancellationAndPermanentErrorsTakePrecedenceOverNestedTimeout() {
        val timeout = SocketTimeoutException()
        assertNull(NetworkRetryBudget.delayFor(java.io.InterruptedIOException().apply { initCause(timeout) }, 2))
        assertNull(NetworkRetryBudget.delayFor(java.io.FileNotFoundException().apply { initCause(timeout) }, 2))
        assertNull(NetworkRetryBudget.delayFor(InterruptedException().apply { initCause(timeout) }, 2))
        assertEquals(1000L, NetworkRetryBudget.delayFor(IOException("new load", timeout), 1))
    }

    @Test fun serviceRestartSurvivesLateDestructionAndStaleStart() {
        val gate = app.apexview.cast.local.CastServiceLifecycleGate()
        val first = Any()
        val second = Any()
        val old = requireNotNull(gate.request(0))
        assertNull(gate.request(100))
        assertTrue(gate.claim(old, first))
        assertNull(gate.request(6000))
        gate.stop()
        val next = requireNotNull(gate.request(7000))
        assertFalse(gate.destroy(first))
        assertFalse(gate.claim(old, first))
        gate.failed(old)
        assertTrue(gate.claim(next, second))
        assertFalse(gate.destroy(first))
        assertTrue(gate.owns(second))
        assertTrue(gate.destroy(second))
    }

    @Test fun failedAndExpiredServiceRequestsCannotClearReplacement() {
        val gate = app.apexview.cast.local.CastServiceLifecycleGate()
        val old = requireNotNull(gate.request(0))
        val replacement = requireNotNull(gate.request(6000))
        gate.failed(old)
        assertFalse(gate.claim(old, Any()))
        assertTrue(gate.claim(replacement, Any()))
        gate.stop()
        val retry = requireNotNull(gate.request(8000))
        gate.failed(retry)
        assertNotNull(gate.request(8001))
    }

    @Test fun bakedWindowRetainsExistingCeilingAndStartupThreshold() {
        assertEquals(12_000_000L, BakedCastStartupPolicy.STARTUP_MEDIA_US)
        assertEquals(20_000_000L, BakedCastStartupPolicy.ADVERTISED_MEDIA_US)
        assertEquals(28_000_000L, BakedCastStartupPolicy.RETAINED_MEDIA_US)
        assertTrue(BakedCastStartupPolicy.ready(3, 12_000_000L))
        assertFalse(BakedCastStartupPolicy.ready(2, 12_000_000L))
    }

    @Test fun bakedRecoveryIsSpecificToLiveWindowAndBoundedAcrossReadyCycles() {
        val budget = BakedLiveWindowRecoveryBudget()
        val code = PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
        assertFalse(budget.tryRecover(code, false, 0))
        assertFalse(budget.tryRecover(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, true, 0))
        assertTrue(budget.tryRecover(code, true, 0))
        assertFalse(budget.tryRecover(code, true, 6000))
        budget.ready()
        assertFalse(budget.tryRecover(code, true, 4999))
        assertTrue(budget.tryRecover(code, true, 6000))
        budget.ready()
        assertTrue(budget.tryRecover(code, true, 12000))
        budget.ready()
        assertFalse(budget.tryRecover(code, true, 18000))
        assertTrue(budget.tryRecover(code, true, 60000))
    }

    @Test fun fastCaptureUsesTwentyFiveFpsBudgetWithoutArtificialWarmupDelay() {
        val pacing = BakedCastCapturePacing.Controller()
        assertEquals(30L, pacing.nextDelayMs(0L, 10_000_000L))
        repeat(100) { assertEquals(30L, pacing.nextDelayMs(0L, 10_000_000L)) }
        val overloaded = BakedCastCapturePacing.Controller()
        assertTrue(overloaded.nextDelayMs(0L, 50_000_000L) >= 4L)
        assertEquals(0L, overloaded.nextDelayMs(0L, 50_000_000L, true))
    }
}
