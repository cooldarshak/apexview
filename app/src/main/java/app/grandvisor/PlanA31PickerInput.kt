package app.grandvisor

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import org.json.JSONObject

/** Observe dispatch before the button handles it. Let Compose retain gesture ownership. */
internal class PlanA31PickerInput(private val onUnaccepted: (Touch) -> Unit = {}) {
    data class Touch(val downUptimeMs:Long,val upUptimeMs:Long,val upDispatchUptimeMs:Long,val upDispatchNs:Long)
    private var touch:Touch? = null

    fun observe(modifier: Modifier): Modifier = modifier.pointerInput(this) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            touch = null
            val up = waitForUpOrCancellation(PointerEventPass.Initial)
            if (up != null && up.id == down.id && up.uptimeMillis >= down.uptimeMillis) {
                val completed = Touch(down.uptimeMillis, up.uptimeMillis, SystemClock.uptimeMillis(), System.nanoTime())
                touch = completed
                try {
                    // Android's button consumes Main between these two passes.
                    // Drop an unclaimed up so a later key or accessibility action
                    // cannot inherit a gesture the button did not accept.
                    awaitPointerEvent(PointerEventPass.Final)
                } finally {
                    if (touch === completed) {
                        touch = null
                        onUnaccepted(completed)
                    }
                }
            }
        }
    }

    fun take(nowNs:Long):Touch? {
        val observed = touch
        touch = null
        return observed?.takeIf { nowNs >= it.upDispatchNs }
    }
}

internal class PlanA31InputReceipt(private val touch:PlanA31PickerInput.Touch?,private val handlerNs:Long,
                                   private val source:String) {
    @Volatile private var committedNs:Long? = null
    fun frameCommitted(nowNs:Long) {
        if (nowNs >= handlerNs && committedNs == null) committedNs = nowNs
    }
    fun handlerToFrameMs(frameNs: Long): Double? =
        frameNs.takeIf { it >= handlerNs }?.let { (it - handlerNs) / 1_000_000.0 }

    fun json(disposition:String):JSONObject {
        val commit = committedNs
        return JSONObject().put("source",source).put("result",disposition)
            .put("touchDownUptimeMs",touch?.downUptimeMs ?: JSONObject.NULL)
            .put("touchUpUptimeMs",touch?.upUptimeMs ?: JSONObject.NULL)
            .put("touchDispatchScope",if (touch == null) JSONObject.NULL else "ANDROID_POINTER_OR_INJECTED")
            .put("touchUpDispatchNs",touch?.upDispatchNs ?: JSONObject.NULL)
            .put("touchUpDispatchUptimeMs",touch?.upDispatchUptimeMs ?: JSONObject.NULL)
            .put("gestureMs",touch?.let { it.upUptimeMs-it.downUptimeMs } ?: JSONObject.NULL)
            .put("handlerNs",handlerNs).put("feedbackFrameCommitNs",commit ?: JSONObject.NULL)
            .put("feedbackScope",if (commit == null) JSONObject.NULL else "VIEWER_HWUI_FRAME_SUBMITTED_AFTER_PICKER_CLOSED")
            .put("touchUpDispatchToHandlerMs",touch?.let { (handlerNs-it.upDispatchNs)/1_000_000.0 } ?: JSONObject.NULL)
            .put("handlerToFrameCommitMs",commit?.let { (it-handlerNs)/1_000_000.0 } ?: JSONObject.NULL)
            .put("touchUpDispatchToFrameCommitMs",if (commit != null && touch != null)
                (commit-touch.upDispatchNs)/1_000_000.0 else JSONObject.NULL)
    }
}
