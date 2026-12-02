package app.apexview.tiled

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.util.Log

/** Avoid AndroidJUnitRunner's debug-only discovery/classpath initialization against
 * the R8 target. Execute the SAME native, upgrade, Cast and real-window assertions. */
class MinifiedNativeProofRunner : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        Log.i("PitwallMinifiedProof", "MINIFIED_PLATFORM_RUNNER_CREATE")
        start()
    }

    override fun onStart() {
        Log.i("PitwallMinifiedProof", "MINIFIED_PLATFORM_RUNNER_START")
        try {
            verifyMinifiedNativeRuntime(this)
            finish(Activity.RESULT_OK, Bundle().apply { putString("stream", "\nOK (1 test)\n") })
        } catch (failure: Throwable) {
            Log.e("PitwallMinifiedProof", "MINIFIED_PLATFORM_RUNNER_FAILED", failure)
            finish(Activity.RESULT_CANCELED, Bundle().apply {
                putString("stream", "\nFAILURES!!!\n" + Log.getStackTraceString(failure))
            })
        }
    }
}
