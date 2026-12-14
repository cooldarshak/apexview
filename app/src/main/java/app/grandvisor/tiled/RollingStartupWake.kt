package app.grandvisor.tiled

import androidx.media3.common.Player

/** One-shot main-looper rendezvous. Either renderer can become ready during
 * the next producer read. Disarm before touching playback to avoid reentry. */
internal class RollingStartupWake(
    private val video: Player,
    private val audio: Player,
    private val admit: () -> Boolean,
    private val start: () -> Unit,
) : Player.Listener, AutoCloseable {
    private var armed = false

    fun attach() {
        check(!armed && video !== audio)
        armed = true
        video.addListener(this)
        audio.addListener(this)
        checkReady()
    }

    override fun onEvents(player: Player, events: Player.Events) = checkReady()

    fun checkReady() {
        if (!armed || video.playbackState != Player.STATE_READY ||
            audio.playbackState != Player.STATE_READY || !admit()) return
        close()
        start()
    }

    override fun close() {
        if (!armed) return
        armed = false
        video.removeListener(this)
        audio.removeListener(this)
    }
}
