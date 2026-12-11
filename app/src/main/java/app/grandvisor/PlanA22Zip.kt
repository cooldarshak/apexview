package app.grandvisor

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import org.json.JSONObject
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Stream local, already redacted diagnostic segments without allocating the
 * whole log archive. Missing segments stay visible in the inventory. */
internal object PlanA22Zip {
    fun save(context:Context,run:Long,report:JSONObject) {
        val resolver=context.contentResolver
        val uri=checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.MediaColumns.DISPLAY_NAME,"GrandVisor-A22-$run.zip")
            put(MediaStore.MediaColumns.MIME_TYPE,"application/zip")
            put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/Pitwall/Benchmark/PlanR/")
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }))
        try {
            ZipOutputStream(checkNotNull(resolver.openOutputStream(uri,"w"))).use { zip ->
                fun entry(name:String,text:String){
                    zip.putNextEntry(ZipEntry(name));zip.write(text.toByteArray(Charsets.UTF_8));zip.closeEntry()
                }
                entry("summary.json",report.toString(2))
                for((name,key) in listOf("comparison-results.json" to "comparisons",
                    "playback-continuity.json" to "continuity","playback-transition-timings.json" to "actions",
                    "map-position-results.json" to "mapGeometry","native-activation-results.json" to "cells")){
                    entry(name,report.opt(key)?.toString()?:"null")
                }
                val missing=org.json.JSONArray()
                for((index,segment) in DiagnosticLogs.benchmarkSegments().withIndex()){
                    val input=runCatching{resolver.openInputStream(segment)}.getOrNull()
                    if(input==null){missing.put(index);continue}
                    zip.putNextEntry(ZipEntry("logs/segment-$index.log"))
                    input.use{it.copyTo(zip,64*1024)}
                    zip.closeEntry()
                }
                entry("log-inventory.json",JSONObject().put("missingSegments",missing)
                    .put("scope","CURRENT_DIAGNOSTIC_CAPTURE_NOT_PHYSICAL_WITNESS").toString())
            }
            check(resolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)>0)
        } catch(error:Exception){resolver.delete(uri,null,null);throw error}
    }
}
