package app.grandvisor

import android.content.Context
import android.widget.Toast
import org.json.JSONObject
import java.io.File

/** Main-process receipt handles ordinary return and isolated worker death. */
internal object PlanA23ReplayProbeReturn {
    var pendingToken:String?=null
    fun notifyIfPending(context:Context) {
        val token=pendingToken?:return
        pendingToken=null
        val report=runCatching{JSONObject(File(context.filesDir,"a23-last.json").readText())}.getOrNull()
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
        val message=resultMessage(token,report)
        Toast.makeText(context,message,Toast.LENGTH_LONG).show()
    }
    internal fun resultMessage(token:String,report:JSONObject?):String {
        val result=report?.takeIf{it.optString("token")==token}?.optString("result")
        return when(result){
            "COMPLETE_SCREEN_ONLY"->"Replay player A/B test complete"
            "COMPLETE_WITH_UNVERIFIED_PAIRS"->"Replay player A/B complete; some pairs unverified"
            else->"Replay player A/B test failed or was interrupted"
        }
    }
}
