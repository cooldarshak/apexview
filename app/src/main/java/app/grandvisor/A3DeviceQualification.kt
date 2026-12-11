package app.grandvisor

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

/** Device families are independent test identities, not a promotion policy.
 * Advertised capabilities do not prove the GPU/decoder/secure output route. */
internal object A3DeviceQualification {
    fun family(tv:Boolean,manufacturer:String,device:String,sdk:Int):String = when {
        tv && manufacturer.equals("TCL",true) && device.equals("G09",true) && sdk==31 -> "TCL_G09_API31_TV"
        !tv && manufacturer.equals("Samsung",true) -> "SAMSUNG_PHONE_FAMILY"
        tv -> "OTHER_TV"
        else -> "OTHER_PHONE"
    }
    fun snapshot(context:Context,tv:Boolean):JSONObject {
        val manager=context.getSystemService(ActivityManager::class.java)
        val info=runCatching{ActivityManager.MemoryInfo().also{manager?.getMemoryInfo(it)}}.getOrNull()
        val advertisedGles=runCatching{manager?.deviceConfigurationInfo?.reqGlEsVersion?.takeIf{it>0}}.getOrNull()
        return JSONObject().put("family",family(tv,Build.MANUFACTURER,Build.DEVICE,Build.VERSION.SDK_INT))
            .put("fingerprint",Build.FINGERPRINT).put("model",Build.MODEL).put("hardware",Build.HARDWARE)
            .put("sdk",Build.VERSION.SDK_INT).put("supportedAbis",JSONArray(Build.SUPPORTED_ABIS.toList()))
            .put("advertisedGlesVersion",advertisedGles?:JSONObject.NULL)
            .put("lowRam",manager?.isLowRamDevice?:JSONObject.NULL)
            .put("totalMemoryBytes",info?.totalMem?.takeIf{it>0}?:JSONObject.NULL)
            .put("availableMemoryBytes",info?.availMem?.takeIf{it>0}?:JSONObject.NULL)
            .put("appMemoryClassMiB",manager?.memoryClass?:JSONObject.NULL)
            .put("physicalQualification","PENDING").put("policy","EXISTING_DEVICE_PROFILE_NO_PROMOTION")
    }
}
