package app.grandvisor

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.test.platform.app.InstrumentationRegistry
import app.grandvisor.scene.SingleDecoderSceneTestActivity
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CampaignButtonsAndroidTest {
    @Test fun fiveStartsAndTwoResumesExplainRefusalsWithoutPlayback() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val target = inst.targetContext
        val ui = inst.uiAutomation
        val activity = inst.startActivitySync(Intent(target, SingleDecoderSceneTestActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SingleDecoderSceneTestActivity
        val folder = File(target.cacheDir, "campaign-buttons-${SystemClock.elapsedRealtime()}").apply { mkdirs() }
        val isolated = object : ContextWrapper(activity) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = folder
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences(if (name == "f1mv") folder.name else name, mode)
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var owner: AppState? = null
        val previous = VideoThermalBudget.adaptationEnabled
        fun waitFor(reason: String, condition: () -> Boolean) {
            val limit = SystemClock.elapsedRealtime() + 10000
            while (!condition()) {
                assertTrue(reason, SystemClock.elapsedRealtime() < limit)
                SystemClock.sleep(75)
            }
        }
        fun tap(label: String, expected: String, count: Int) {
            waitFor(label) {
                var node = ui.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)?.firstOrNull()
                while (node != null && !node.isClickable) node = node.parent
                node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
            waitFor(expected) {
                val events = runCatching { org.json.JSONObject(File(folder,"plan-a22-admission.json").readText())
                    .getJSONArray("events") }.getOrNull()
                events != null && (0 until events.length()).count { events.getJSONObject(it).optString("phase") == "BLOCKED" } == count &&
                    PlanA22Zip.lastLaunchMessage(isolated)?.contains(expected) == true &&
                    ui.rootInActiveWindow?.findAccessibilityNodeInfosByText(expected)?.isNotEmpty() == true
            }
            assertFalse(PlanRBenchmarkRequest.running)
        }
        try {
            inst.runOnMainSync {
                val state = AppState(isolated, scope, "PitwallOfflineProof", "0") {}
                owner = state
                state.setThermalPlaybackAdaptation(false)
                val panel = ComposeView(activity)
                activity.root.addView(panel)
                panel.setContent {
                    AppTheme { CompositionLocalProvider(LocalContext provides isolated) {
                        Column { CampaignDiagnosticsControls(state) }
                    } }
                }
            }
            repeat(5) { tap("Run complete Plan", "Start a recorded replay", it + 1) }
            repeat(2) { tap("Run remaining benchmark", "No saved benchmark", it + 6) }
        } finally {
            inst.runOnMainSync { owner?.close(); scope.cancel(); activity.finish(); VideoThermalBudget.setAdaptation(previous) }
            target.deleteSharedPreferences(folder.name)
            folder.deleteRecursively()
        }
    }
}
