package app.grandvisor.tiled

/** Increase only the finite foreground network lane on capable devices.
 * No increase for TV/low RAM, severe heat, unknown headroom or speculation.
 * This controls requests, not decoders, quality, allocation ceilings or DRM. */
internal object ArchiveNetworkParallelism {
    fun workers(feeds:Int,cores:Int,lowRam:Boolean,lowMemory:Boolean,thermal:Int,
                osSurplus:Long,jvmHeadroom:Long):Int {
        val baseline=feeds.coerceIn(1,4)
        if(lowRam||lowMemory||thermal !in 0..2||cores<6||
            osSurplus<512L*1024*1024||jvmHeadroom<192L*1024*1024)return baseline
        return feeds.coerceIn(1,8)
    }
    fun measured(context:android.content.Context?,feeds:Int):Int{
        if(context==null)return feeds.coerceIn(1,4)
        val tv=(context.getSystemService(android.app.UiModeManager::class.java)?.currentModeType==
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION)
        if(tv)return feeds.coerceIn(1,4)
        val h=runCatching{NativeStitchingDeviceBudget.sample(context)}.getOrNull()?:return feeds.coerceIn(1,4)
        val thermal=runCatching{context.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus?:-1}.getOrDefault(-1)
        if(NativeStitchingDeviceBudget.observePressure(h))return feeds.coerceIn(1,4)
        return workers(feeds,Runtime.getRuntime().availableProcessors(),h.lowRam,h.lowMemory,thermal,
            (h.available-h.threshold).coerceAtLeast(0),h.jvmHeadroom)
    }
}
