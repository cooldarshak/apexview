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
        val result=report?.takeIf{it.optString("token")==token}?.optString("result")
        File(context.cacheDir,"a23-$token.fmp4").delete()
        File(context.cacheDir,"a23-$token.mp4").delete()
        val message=when(result){
            "COMPLETE_SCREEN_ONLY"->"Replay player A/B test complete"
            "COMPLETE_WITH_UNVERIFIED_PAIRS"->"Replay player A/B complete; some pairs unverified"
            else->"Replay player A/B test failed or was interrupted"
        }
        Toast.makeText(context,message,Toast.LENGTH_LONG).show()
    }
}
