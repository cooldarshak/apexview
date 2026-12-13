package app.grandvisor

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Admission stays observable even when the campaign logger is off. */
internal object PlanA22Launch {
    enum class Phase { CHECKING, STARTING, RUNNING, BLOCKED, FINISHED }
    enum class Action { COMPLETE, REMAINING, QUICK, EXTENDED }

    class Attempt(context: Context, val action: Action) {
        val context: Context = context.applicationContext
        val id: String = UUID.randomUUID().toString()
        val tapMs: Long = SystemClock.elapsedRealtime()
    }

    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    var message by mutableStateOf<String?>(null)
        private set

    fun record(attempt: Attempt, phase: Phase, reason: String, visible: Boolean = true) {
        if (visible) message = reason
        val row = JSONObject().put("request", attempt.id).put("action", attempt.action.name)
            .put("tapElapsedMs", attempt.tapMs).put("eventElapsedMs", SystemClock.elapsedRealtime())
            .put("phase", phase.name).put("reason", reason)
        Log.i("PitwallPlanR", "PLAN_A22_ADMISSION $row")
        writer.launch {
            runCatching { PlanA22Zip.recordLaunch(attempt.context, row) }.onFailure {
                Log.w("PitwallPlanR", "PLAN_A22_ADMISSION_SAVE_FAILED request=${attempt.id} type=${it.javaClass.simpleName}")
            }
        }
    }
}
