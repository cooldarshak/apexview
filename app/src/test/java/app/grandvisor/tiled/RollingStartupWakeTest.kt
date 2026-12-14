package app.grandvisor.tiled

import androidx.media3.common.Player
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class RollingStartupWakeTest {
    private class Owner {
        var state = Player.STATE_BUFFERING
        var listener: Player.Listener? = null
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
            when (method.name) {
                "getPlaybackState" -> state
                "addListener" -> { assertNull(listener); listener = args!![0] as Player.Listener; null }
                "removeListener" -> { assertSame(listener, args!![0]); listener = null; null }
                else -> error(method.name)
            }
        } as Player
    }

    @Test fun eitherReadyOrderAndAlreadyReadyStartOnceAfterCoverage() {
        for (order in 0..2) {
            val video = Owner()
            val audio = Owner()
            if (order != 0) video.state = Player.STATE_READY
            if (order != 1) audio.state = Player.STATE_READY
            var covered = order != 2
            var starts = 0
            lateinit var wake: RollingStartupWake
            wake = RollingStartupWake(video.player, audio.player, { covered }) {
                assertNull(video.listener)
                assertNull(audio.listener)
                starts++
                wake.checkReady()
            }
            wake.attach()
            assertEquals(0, starts)
            video.state = Player.STATE_READY
            audio.state = Player.STATE_READY
            covered = true
            wake.checkReady()
            wake.checkReady()
            wake.close()
            assertEquals(1, starts)
        }
    }

    @Test fun retiredAttemptCannotRestartEvenAfterLateReadiness() {
        val video = Owner()
        val audio = Owner()
        val wake = RollingStartupWake(video.player, audio.player, { true }) { fail() }
        wake.attach()
        wake.close()
        video.state = Player.STATE_READY
        audio.state = Player.STATE_READY
        wake.checkReady()
        assertNull(video.listener)
        assertNull(audio.listener)
    }
}
