package app.apexview

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONObject
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Only sealed, renderer-scoped log segments are compressed. Keep the old
 * checkpoint URI as a durable lookup key; publish both digests before deletion. */
internal object PlanJCompressedLogs {
    private const val PREFS="plan_j_compressed_logs_v1"
    private fun prefs(context:Context)=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
    private fun metadata(d:PlanJDiagnosticCompression.Digest)=JSONObject().put("bytes",d.bytes).put("sha256",d.sha256)
    private fun decode(o:JSONObject)=PlanJDiagnosticCompression.Digest(o.getLong("bytes"),o.getString("sha256"))
    fun open(context:Context,original:Uri):InputStream{
        val resolver=context.contentResolver
        runCatching{resolver.openInputStream(original)}.getOrNull()?.let{return it}
        val entry=JSONObject(checkNotNull(prefs(context).getString(original.toString(),null)){"Missing log or archive"})
        val archive=Uri.parse(entry.getString("uri"))
        val raw=decode(entry.getJSONObject("raw"))
        val compressed=decode(entry.getJSONObject("compressed"))
        check(raw.bytes in 1L..PlanJDiagnosticCompression.RAW_LOG_MAX)
        val actual=PlanJDiagnosticCompression.verify({checkNotNull(resolver.openInputStream(archive))},raw,
            PlanJDiagnosticCompression.COMPRESSED_LOG_MAX)
        check(actual.compressed==compressed){"Archived log hash mismatch"}
        val stream=checkNotNull(resolver.openInputStream(archive))
        return try{GZIPInputStream(stream,64*1024)}catch(e:Exception){stream.close();throw e}
    }
    @Synchronized fun compress(context:Context,original:Uri):Boolean{
        val resolver=context.contentResolver
        val collection=MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val info=resolver.query(original,arrayOf(MediaStore.MediaColumns.DISPLAY_NAME,MediaStore.MediaColumns.RELATIVE_PATH),null,null,null)?.use{
            if(it.moveToFirst())it.getString(0) to it.getString(1) else null
        }?:return true // already archived or missing; resume checks evidence separately
        val (name,path)=info
        if(!name.endsWith(".log")||!path.matches(Regex("Download/Pitwall/Benchmark/J-MOB-0[0-6]/")))return true
        val archiveName="$name.gz"
        var archive:Uri?=null
        var manifest:Uri?=null
        var committed=false
        try{
            val outUri=checkNotNull(resolver.insert(collection,ContentValues().apply{
                put(MediaStore.MediaColumns.DISPLAY_NAME,archiveName)
                put(MediaStore.MediaColumns.RELATIVE_PATH,path)
                put(MediaStore.MediaColumns.MIME_TYPE,"application/gzip")
                put(MediaStore.MediaColumns.IS_PENDING,1)
            }))
            archive=outUri
            val raw=checkNotNull(resolver.openInputStream(original)).use{input->
                checkNotNull(resolver.openOutputStream(outUri,"w")).use{out->
                    PlanJDiagnosticCompression.gzip(out).use{gz->
                        PlanJDiagnosticCompression.digest(input,PlanJDiagnosticCompression.RAW_LOG_MAX,gz)
                    }
                }
            }
            val proof=PlanJDiagnosticCompression.verify({checkNotNull(resolver.openInputStream(outUri))},raw,
                PlanJDiagnosticCompression.COMPRESSED_LOG_MAX)
            // A sealed source must not have changed while being compressed.
            check(checkNotNull(resolver.openInputStream(original)).use{
                PlanJDiagnosticCompression.digest(it,PlanJDiagnosticCompression.RAW_LOG_MAX)
            }==raw)
            check(resolver.update(outUri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)>0)
            val actualName=resolver.query(outUri,arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),null,null,null)?.use{
                check(it.moveToFirst());it.getString(0)
            }?:error("Archive name unavailable")
            val entry=JSONObject().put("schema",1).put("compression","gzip").put("file",actualName)
                .put("originalFile",name).put("uri",outUri.toString()).put("raw",metadata(raw))
                .put("compressed",metadata(proof.compressed))
            val metaUri=checkNotNull(resolver.insert(collection,ContentValues().apply{
                put(MediaStore.MediaColumns.DISPLAY_NAME,"$actualName.integrity.json")
                put(MediaStore.MediaColumns.RELATIVE_PATH,path)
                put(MediaStore.MediaColumns.MIME_TYPE,"application/json")
                put(MediaStore.MediaColumns.IS_PENDING,1)
            }))
            manifest=metaUri
            checkNotNull(resolver.openOutputStream(metaUri,"w")).use{it.write(entry.toString(2).toByteArray(Charsets.UTF_8))}
            check(resolver.update(metaUri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)>0)
            check(prefs(context).edit().putString(original.toString(),entry.toString()).commit())
            committed=true
            // Only delete after archive, integrity metadata and URI mapping are durable.
            check(resolver.delete(original,null,null)>0){"Raw log retained"}
            return true
        }catch(e:Exception){
            if(!committed){
                manifest?.let{runCatching{resolver.delete(it,null,null)}}
                archive?.let{runCatching{resolver.delete(it,null,null)}}
            }
            return false
        }
    }
}
