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
    private var checking = false

    fun attach() {
        check(!armed && video !== audio)
        armed = true
        video.addListener(this)
        audio.addListener(this)
        checkReady()
    }

    override fun onEvents(player: Player, events: Player.Events) = checkReady()

    fun checkReady() {
        if (!armed || checking || video.playbackState != Player.STATE_READY ||
            audio.playbackState != Player.STATE_READY) return
        checking = true
        try {
            // A buffered video-only alignment can synchronously send another
            // event, retire this wake or put the renderer back in BUFFERING.
            if (!admit() || !armed || video.playbackState != Player.STATE_READY ||
                audio.playbackState != Player.STATE_READY) return
            close()
            start()
        } finally { checking = false }
    }

    override fun close() {
        if (!armed) return
        armed = false
        video.removeListener(this)
        audio.removeListener(this)
    }
}

/** One local video correction per installation. Never seek the programme,
 * chase an unbuffered timestamp or extend the installed window's budget. */
internal class RollingStartupAlignment {
    private var corrected = false

    fun waitMs(speed: Float, spareMs: Long): Long {
        if (speed <= 0f || !speed.isFinite() || spareMs <= 0) return 0L
        return minOf(spareMs, (300.0 / maxOf(1.0, speed.toDouble())).toLong())
    }

    fun align(lagMs: Long, buffered: Boolean, seekVideo: () -> Unit) {
        if (corrected || !buffered || lagMs !in 61L..300L) return
        corrected = true
        seekVideo()
    }
}
