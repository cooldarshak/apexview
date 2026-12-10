package app.grandvisor

/** Main selection intent and installed presentation have separate lifetimes.
 * Completion of an offer is not proof that a replacement picture was installed. */
internal class SelectionTransitionCoordinator<Installed, Request> {
    data class Pending<Request>(val epoch: Long, val request: Request)
    private var epoch = 0L
    @Volatile var installed: Installed? = null
        private set
    @Volatile var pending: Pending<Request>? = null
        private set

    @Synchronized fun begin(actual: Installed?, request: Request): Long {
        installed = actual
        val next = ++epoch
        pending = Pending(next, request)
        return next
    }

    @Synchronized fun isPending(token: Long): Boolean = pending?.epoch == token

    /** A requested selection can be accepted while the old atlas remains visible. */
    @Synchronized fun accept(token: Long): Boolean {
        if (pending?.epoch != token) return false
        pending = null
        return true
    }

    @Synchronized fun cancel(token: Long) {
        if (pending?.epoch == token) pending = null
    }

    @Synchronized fun publishInstalled(actual: Installed?) { installed = actual }
}
