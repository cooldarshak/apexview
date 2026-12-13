package app.grandvisor

import android.content.Context
import android.widget.Toast
import org.json.JSONObject
import java.io.File

/** Main-process receipt handles ordinary return and isolated worker death. */
internal object PlanA23ReplayProbeReturn {
    private fun pending(context:Context) = context.getSharedPreferences("replay-probe-return",Context.MODE_PRIVATE)
    fun remember(context:Context, token:String?) {
        pending(context).edit().putString("token",token).apply()
    }

    fun notifyIfPending(context:Context) {
        val token=pending(context).getString("token",null) ?: return
        if (!token.matches(Regex("[0-9a-f-]{36}"))) { remember(context,null); return }
        collect(context,token,0)
    }

    private fun collect(context:Context,token:String,attempt:Int) {
        if (pending(context).getString("token",null)!=token) return
        val lease=runCatching { ReplayWorkerLease.acquire(context.filesDir) }.getOrNull()
        if (lease==null) {
            // A return from multi-window can precede the worker's final
            // export or exit. A locked or unreadable journal is never ours.
            val activity=context as? android.app.Activity ?: return
            if (attempt<20) activity.window.decorView.postDelayed({
                if (!activity.isFinishing && !activity.isDestroyed && activity.hasWindowFocus())
                    collect(activity,token,attempt+1)
            },250)
            return
        }
        try { collectOwned(context,token) }
        finally { runCatching { lease.close() } }
    }

    private fun collectOwned(context:Context,token:String) {
        remember(context,null)
        val file = android.util.AtomicFile(File(context.filesDir,"a23-last.json"))
        val report=runCatching{JSONObject(file.readFully().toString(Charsets.UTF_8))}.getOrNull()
        if (report?.optString("token")==token && report.optString("result")=="IN_PROGRESS") {
            val pid = report.optInt("workerPid",-1)
            val started = report.optLong("startedUtcMs",-1)
            val exit = if (pid>0 && started>0) runCatching {
                context.getSystemService(android.app.ActivityManager::class.java)
                    ?.getHistoricalProcessExitReasons(context.packageName,pid,4)
                    ?.firstOrNull { it.processName == context.packageName+":a23_player_probe" && it.timestamp>=started }
            }.getOrNull() else null
            val cause = when(val reason = exit?.reason) {
                android.app.ApplicationExitInfo.REASON_CRASH -> "WORKER_CRASH"
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "WORKER_NATIVE_CRASH"
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "WORKER_LOW_MEMORY"
                android.app.ApplicationExitInfo.REASON_ANR -> "WORKER_ANR"
                null -> "WORKER_RETURN_UNCONFIRMED"
                else -> "WORKER_EXIT_$reason"
            }
            // A journal with a lease was never relinquished while in progress.
            // For older snapshots consult process liveness conservatively.
            if (exit == null && !report.optBoolean("workerJournalLease")) {
                if (pid>0 && runCatching {
                    context.getSystemService(android.app.ActivityManager::class.java)?.runningAppProcesses
                        ?.any { it.pid==pid && it.processName==context.packageName+":a23_player_probe" }
                }.getOrNull()!=false) {
                    remember(context,token)
                    return
                }
            } else {
                report.put("result","INCOMPLETE").put("reason",cause)
                runCatching {
                    val output = file.startWrite()
                    try { output.write(report.toString().toByteArray());file.finishWrite(output) }
                    catch (error:Exception) { file.failWrite(output);throw error }
                }
            }
        }
        File(context.cacheDir,"a23-$token.fmp4").delete()
        File(context.cacheDir,"a23-$token.mp4").delete()
        File(context.cacheDir,"a23-$token-extra.fmp4").delete()
        File(context.cacheDir,"a23-$token-extra.mp4").delete()
        File(context.cacheDir,"a23-$token-programme.fmp4").delete()
        File(context.cacheDir,"a23-$token-programme.m4a").delete()
        File(context.cacheDir,"a23-$token-programme-av.mp4").delete()
        File(context.cacheDir,"a23-$token-switch.fmp4").delete()
        File(context.cacheDir,"a23-$token-switch.mp4").delete()
        File(context.cacheDir,"a23-$token-rendition.fmp4").delete()
        File(context.cacheDir,"a23-$token-rendition.mp4").delete()
        File(context.cacheDir,"a23-$token-adaptive").deleteRecursively()
        val published = File(context.filesDir,"a23-$token-exported")
        val message = if (published.isFile) resultMessage(token,report)
            else resultMessage(token,report) + ". ZIP export unconfirmed"
        published.delete()
        Toast.makeText(context,message,Toast.LENGTH_LONG).show()
    }
    internal fun resultMessage(token:String,report:JSONObject?):String {
        val result=report?.takeIf{it.optString("token")==token}?.optString("result")
        return when(result){
            "COMPLETE_SCREEN_ONLY"->"Replay player A/B test complete"
            "COMPLETE_WITH_UNVERIFIED_PAIRS"->"Replay player A/B complete; some pairs unverified"
            else->when(report?.takeIf { it.optString("token")==token }?.optString("reason")) {
                "USER_STOP" -> "Replay player A/B test stopped"
                "WORKER_LOW_MEMORY" -> "Android stopped the replay test because memory was low"
                "WORKER_NATIVE_CRASH","WORKER_CRASH" -> "Replay player test process crashed"
                "WORKER_ANR","WATCHDOG_TIMEOUT" -> "Replay player test timed out"
                "BACKGROUND_SURFACE_LOST" -> "Replay player test stopped in the background"
                else -> "Replay player A/B test failed or was interrupted"
            }
        }
    }
}
