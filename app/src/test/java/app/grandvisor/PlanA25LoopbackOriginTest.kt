package app.grandvisor

import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class PlanA25LoopbackOriginTest {
    @Test fun servesExactLocalRangesAndRejectsOtherPaths() {
        val fixture = File.createTempFile("a25-probe", ".mp4")
        val input = ByteArray(160_000) { (it % 253).toByte() }
        fixture.writeBytes(input)
        try {
            PlanA25LoopbackOrigin(fixture).use { origin ->
                val range = URI(origin.url).toURL().openConnection() as HttpURLConnection
                range.connectTimeout = 2000
                range.readTimeout = 2000
                range.setRequestProperty("Range", "bytes=80000-159999")
                assertEquals(206, range.responseCode)
                assertArrayEquals(input.copyOfRange(80000, 160000), range.inputStream.use { it.readBytes() })
                val invalid = URI(origin.url).resolve("/other.mp4").toURL().openConnection() as HttpURLConnection
                invalid.connectTimeout = 2000
                invalid.readTimeout = 2000
                assertEquals(404, invalid.responseCode)
                invalid.disconnect()
                range.disconnect()
            }
        } finally {
            fixture.delete()
        }
    }

    @Test fun controlledSendPauseStillDeliversTheCompleteInput() {
        val fixture = File.createTempFile("a25-gap", ".mp4")
        val input = ByteArray(180_000) { it.toByte() }
        fixture.writeBytes(input)
        try {
            PlanA25LoopbackOrigin(fixture).use { origin ->
                val client = URI(origin.url).toURL().openConnection() as HttpURLConnection
                client.connectTimeout = 2000
                client.readTimeout = 3000
                assertArrayEquals(input, client.inputStream.use { it.readBytes() })
                assertTrue(origin.gapInjected)
                assertTrue(origin.gapAtBytes >= input.size / 2)
                client.disconnect()
            }
        } finally {
            fixture.delete()
        }
    }
}
