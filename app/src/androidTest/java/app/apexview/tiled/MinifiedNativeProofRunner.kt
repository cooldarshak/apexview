package app.apexview.tiled

import android.app.Activity
import android.os.Bundle
import android.util.Log
import androidx.test.runner.AndroidJUnitRunner

/** AGP registers this one runner for all tests. Only the explicit minified
 * native gate bypasses AndroidJUnitRunner discovery in the R8 target. */
class MinifiedNativeProofRunner : AndroidJUnitRunner() {
    private var minified=false
    override fun onCreate(arguments: Bundle?) {
        minified=arguments?.getString("class")=="app.apexview.tiled.MinifiedNativeRuntimeAndroidTest"
        if(!minified){super.onCreate(arguments);return}
        Log.i("PitwallMinifiedProof","MINIFIED_PLATFORM_RUNNER_CREATE")
        start()
    }
    override fun onStart() {
        if(!minified){super.onStart();return}
        Log.i("PitwallMinifiedProof","MINIFIED_PLATFORM_RUNNER_START")
        try{
            verifyMinifiedNativeRuntime(this)
            finish(Activity.RESULT_OK,Bundle().apply{putString("stream","\nOK (1 test)\n")})
        }catch(failure:Throwable){
            Log.e("PitwallMinifiedProof","MINIFIED_PLATFORM_RUNNER_FAILED",failure)
            finish(Activity.RESULT_CANCELED,Bundle().apply{putString("stream","\nFAILURES!!!\n"+Log.getStackTraceString(failure))})
        }
    }
}
