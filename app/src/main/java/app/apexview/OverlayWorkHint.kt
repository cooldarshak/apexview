package app.apexview

import android.content.Context
import android.os.PerformanceHintManager
import android.os.Process
import android.util.Log

/** Trial only. The session belongs to the dedicated GL worker; no hint changes
 * to decoder, UI, system thermal policies or CPU affinity. Never include swap
 * wait in the reported submission work duration. Unsupported devices run normally. */
internal class OverlayWorkHint(context: Context) : AutoCloseable {
    private val enabled = context.getSharedPreferences("f1mv", Context.MODE_PRIVATE)
        .getBoolean("overlayPerformanceHints", false)
    private val manager = if (enabled) context.getSystemService(PerformanceHintManager::class.java) else null
    private var attempted = false
    private var session: PerformanceHintManager.Session? = null
    val active:Boolean get()=session!=null

    fun report(workNs: Long) {
        if (!enabled || workNs <= 0L) return
        if (!attempted) {
            attempted = true
            session = runCatching {
                manager?.createHintSession(intArrayOf(Process.myTid()), TARGET_NS)
            }.getOrNull()
            Log.i("PitwallOverlayPerf", "OVERLAY_ADPF enabled=true available=" + (session != null))
        }
        val active = session ?: return
        try { active.reportActualWorkDuration(workNs) } catch (failure: RuntimeException) {
            Log.w("PitwallOverlayPerf", "OVERLAY_ADPF_DISABLED " + failure.javaClass.simpleName)
            close()
        }
    }

    override fun close() {
        val active = session
        session = null
        runCatching { active?.close() }
    }

    companion object {
        // Renderer is capped at ~60 updates/s. This is a trial budget, not a
        // claim that the GPU or physical display can meet the deadline.
        const val TARGET_NS = 16_666_667L
    }
}
