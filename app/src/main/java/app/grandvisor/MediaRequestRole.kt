package app.grandvisor

/** Role is captured synchronously at the real open; it makes no claim about
 * later cancellation or owner retirement. Nested opens restore their caller. */
internal object MediaRequestRole {
    private data class Context(val role: PlanVRequestRole, val receipt: OptionalGroupReceipt?)
    private val role = ThreadLocal<Context>()
    fun current(): PlanVRequestRole = role.get()?.role ?: PlanVRequestRole.UNCLASSIFIED
    fun receipt(): OptionalGroupReceipt? = role.get()?.receipt
    fun <T> withRole(value: PlanVRequestRole, receipt: OptionalGroupReceipt? = null, open: () -> T): T {
        val prior = role.get()
        role.set(Context(value, receipt))
        try { return open() } finally {
            if (prior == null) role.remove() else role.set(prior)
        }
    }
}
