package app.grandvisor

/** Stable presentation identity, not a per-poll timing data wrapper.
 * Unknown owner fails closed: never retain another session's rows.
 * Archive clock-origin changes keep the existing invalidation semantics.
 * Live timestamps are absolute; a refresh of the live origin is not a new race.
 */
internal data class TimingOverlayKey(
    val sessionOwner: Any,
    val radioBase: String,
    val live: Boolean,
    val archiveStartUtcMs: Long?,
)

internal fun timingOverlayKey(
    owner: Any?, source: Any, radioBase: String, live: Boolean, startUtcMs: Long,
): TimingOverlayKey = TimingOverlayKey(owner ?: source, radioBase, live,
    if (live) null else startUtcMs)
