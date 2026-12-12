package app.grandvisor.tiled

/** One in-place video change for a finite Media3 graph. A segment already opened
 * by the loader keeps its source. Publication requires output from the new
 * boundary with a timestamp obtained after the new data was opened. */
internal class ArchiveVideoSplice<T : Any> {
    data class Spec<T>(val source: T, val group: Int, val startUs: Long, val endUs: Long,
                       val retainedSlots: Set<Int>)
    private var highestOpened = -1
    private var pending: Spec<T>? = null
    private var claimed = false
    private var openedAtNs = 0L
    private var firstSubmittedUs = -1L
    @Volatile private var publishedSource: T? = null
    private var retired = false

    @Synchronized fun nextAfter(group: Int): Int? =
        if (retired || pending != null) null else maxOf(group, highestOpened) + 1

    @Synchronized fun arm(spec: Spec<T>): Boolean {
        if (retired || pending != null || spec.group <= highestOpened || spec.startUs >= spec.endUs ||
            spec.retainedSlots.isEmpty()) return false
        pending = spec
        return true
    }

    @Synchronized fun sourceFor(group: Int): T? {
        check(!retired)
        highestOpened = maxOf(highestOpened, group)
        val route = pending ?: return null
        if (group < route.group) return null
        claimed = true
        return route.source
    }

    @Synchronized fun opened(source: T, group: Int, atNs: Long) {
        val route = pending ?: return
        if (route.source === source && group == route.group && claimed && openedAtNs == 0L)
            openedAtNs = atNs
    }

    @Synchronized fun submitted(ptsUs: Long, codecCallbackNs: Long): Boolean {
        val route = pending ?: return false
        if (firstSubmittedUs >= 0 || openedAtNs <= 0 || codecCallbackNs < openedAtNs ||
            ptsUs < route.startUs || ptsUs >= route.endUs) return false
        firstSubmittedUs = ptsUs
        return true
    }

    @Synchronized fun firstSubmission(source: T): Long? =
        firstSubmittedUs.takeIf { it >= 0 && pending?.source === source }

    @Synchronized fun publish(source: T): Boolean {
        if (firstSubmission(source) == null || publishedSource != null) return false
        publishedSource = source
        return true
    }

    @Synchronized fun visibleOldSlots(): Set<Int>? = pending?.retainedSlots?.takeUnless { publishedSource != null }

    fun active(): T? = publishedSource

    @Synchronized fun sourceForSeekReset(targetUs: Long): T? =
        pending?.takeIf { claimed && (publishedSource == null || targetUs <= maxOf(it.startUs, firstSubmittedUs)) }?.source

    @Synchronized fun cancelBeforeRead(source: T): Boolean {
        if (pending?.source !== source || claimed) return false
        pending = null
        return true
    }

    @Synchronized fun closeExcept(retained: T?): T? {
        retired = true
        publishedSource = null
        val removed = pending?.source?.takeUnless { it === retained }
        pending = null
        return removed
    }
}
