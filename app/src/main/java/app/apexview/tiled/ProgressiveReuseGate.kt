package app.apexview.tiled

/** Worker-confined qualification for completed progressive Rust output.
 * Cold, changed, failed and periodically sampled routes must independently
 * compare against the complete native worker. Never authorizes pre-EOF output. */
internal class ProgressiveReuseGate(private val maxDirect: Int = 7) {
    init { require(maxDirect in 1..32) }
    private var owner: Any? = null
    private var epoch = -1L
    private var directCount = 0

    fun allows(owner: Any, epoch: Long, exactInputsAndGeometry: Boolean): Boolean =
        exactInputsAndGeometry && this.owner === owner && this.epoch == epoch && directCount < maxDirect

    fun compared(owner: Any, epoch: Long, exact: Boolean) {
        reset()
        if (exact) { this.owner = owner; this.epoch = epoch }
    }

    fun direct() {
        check(owner != null && directCount < maxDirect)
        directCount++
    }

    fun reset() { owner = null; epoch = -1L; directCount = 0 }
}
