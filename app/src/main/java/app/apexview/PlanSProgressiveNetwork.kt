package app.apexview

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONObject

/** Observe the actual OS default route; no process binding or radio toggles. */
internal data class PlanSProgressiveNetwork(val transport:String,val validated:Boolean){
    fun json()=JSONObject().put("transport",transport).put("validated",validated)
    companion object{
        fun observe(context:Context):PlanSProgressiveNetwork=runCatching{
            val cm=context.getSystemService(ConnectivityManager::class.java)
            val cap=cm?.getNetworkCapabilities(cm.activeNetwork)
                ?:return@runCatching PlanSProgressiveNetwork("UNKNOWN",false)
            val transport=when{
                cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)->"VPN"
                cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)->"WIFI"
                cap.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)->"CELLULAR"
                cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)->"ETHERNET"
                else->"OTHER"
            }
            PlanSProgressiveNetwork(transport,cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        }.getOrDefault(PlanSProgressiveNetwork("UNKNOWN",false))
    }
}
