package app.apexview

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.FileNotFoundException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OriginRecoveryDataSourceTest {
    private val uri = Uri.parse("https://fixture/media.m4s")
    private val spec = DataSpec.Builder().setUri(uri).setPosition(3).setLength(2).build()
    private val sequence = AtomicLong()
    private val key = "https://fixture:443"
    private fun observe() = OriginRecoveryGate.Observation(sequence.incrementAndGet(), 1L)
    private class Source(private val uri: Uri, private val failure: Exception? = null,
                         private val onRead: Exception? = null) : DataSource {
        var opened: DataSpec? = null
        var reads = 0
        var closes = 0
        override fun open(dataSpec: DataSpec): Long {
            opened = dataSpec
            failure?.let { throw it }
            return 2L
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            onRead?.let { throw it }
            if (reads++ != 0) return C.RESULT_END_OF_INPUT
            buffer[offset] = 17
            buffer[offset + 1] = 18
            return 2
        }
        override fun getUri(): Uri = uri
        override fun addTransferListener(transferListener: TransferListener) = Unit
        var closeFailure: Exception? = null
        override fun close() { closes++; closeFailure?.let { throw it } }
    }
    private fun wrap(source: Source, gate: OriginRecoveryGate, speculative: Boolean = false) =
        OriginRecoveryDataSource(source, gate, ::observe, speculative)

    @Test fun transportFailureEntersOutageAndProbeUsesOriginalSpecAndBytes() {
        val gate = OriginRecoveryGate(cooldownMs = 0)
        val timeout = SocketTimeoutException("fixture")
        val failure = Source(uri, onRead = timeout)
        val first = wrap(failure, gate)
        first.open(spec)
        assertSame(timeout, assertThrows(SocketTimeoutException::class.java) { first.read(ByteArray(2), 0, 2) })
        first.close()
        val warm = Source(uri)
        val deferred = wrap(warm, gate, true)
        assertThrows(ConnectException::class.java) { deferred.open(spec) }
        deferred.close()
        assertNull(warm.opened)
        val upstream = Source(uri)
        val probe = wrap(upstream, gate)
        assertEquals(2L, probe.open(spec))
        assertSame(spec, upstream.opened)
        val bytes = ByteArray(2)
        assertEquals(2, probe.read(bytes, 0, 2))
        assertArrayEquals(byteArrayOf(17,18), bytes)
        probe.close()
        assertEquals(1, upstream.closes)
        assertFalse(gate.acquire(key, ::observe).probe)
    }

    @Test fun fatalAndCancelledOpenDoNotManufactureTransportOutages() {
        val gate = OriginRecoveryGate(cooldownMs = 0)
        for (failure in listOf(FileNotFoundException("fixture"), InterruptedIOException("fixture"))) {
            val source = Source(uri, failure)
            val wrapped = wrap(source, gate)
            assertSame(failure, assertThrows(java.io.IOException::class.java) { wrapped.open(spec) })
            wrapped.close()
            assertFalse(gate.acquire(key, ::observe).probe)
        }
    }

    @Test fun postRequestsNeverParticipateInMediaRecoveryAdmission() {
        val gate = OriginRecoveryGate(cooldownMs = 0)
        gate.complete(gate.acquire(key, ::observe), OriginRecoveryGate.Outcome.TRANSIENT_FAILURE, observe())
        val source = Source(uri)
        val wrapped = wrap(source, gate, true)
        val post = DataSpec.Builder().setUri(uri).setHttpMethod(DataSpec.HTTP_METHOD_POST).build()
        assertEquals(2L, wrapped.open(post))
        wrapped.close()
        assertSame(post, source.opened)
        assertTrue(gate.acquire(key, ::observe).probe)
    }
    @Test fun failedCloseDoesNotReleaseProbeUntilVerifiedRetry() {
        val gate = OriginRecoveryGate(cooldownMs = 0)
        gate.complete(gate.acquire(key, ::observe), OriginRecoveryGate.Outcome.TRANSIENT_FAILURE, observe())
        val source = Source(uri)
        val probe = wrap(source, gate)
        probe.open(spec)
        probe.read(ByteArray(2), 0, 2)
        source.closeFailure = java.io.IOException("fixture close failure")
        assertThrows(java.io.IOException::class.java) { probe.close() }
        assertThrows(ConnectException::class.java) { gate.acquire(key, ::observe, speculative = true) }
        source.closeFailure = null
        probe.close()
        assertEquals(2, source.closes)
        assertFalse(gate.acquire(key, ::observe).probe)
    }

    @Test fun eofDoesNotReleaseProbeUntilTransportCloses() {
        val gate=OriginRecoveryGate(cooldownMs=0)
        gate.complete(gate.acquire(key,::observe),OriginRecoveryGate.Outcome.TRANSIENT_FAILURE,observe())
        val source=Source(uri)
        val probe=wrap(source,gate)
        probe.open(spec)
        probe.read(ByteArray(2),0,2)
        assertEquals(C.RESULT_END_OF_INPUT,probe.read(ByteArray(2),0,2))
        assertThrows(ConnectException::class.java){gate.acquire(key,::observe,speculative=true)}
        probe.close();probe.close()
        assertEquals(1,source.closes)
        assertFalse(gate.acquire(key,::observe).probe)
    }
}
