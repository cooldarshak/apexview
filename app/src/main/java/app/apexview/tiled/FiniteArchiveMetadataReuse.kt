package app.apexview.tiled

import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import java.security.MessageDigest

/** Short-lived metadata only, owned by the current AppState playback lifetime.
 * Exact request/authentication generation; never store video, keys or PSSH.
 * A reused playlist/init still requires fresh authorized media and full proof. */
internal class FiniteArchiveMetadataReuse(private val nowMs:()->Long={android.os.SystemClock.elapsedRealtime()}){
    data class PlaylistKey(val uri:String,val master:HlsMultivariantPlaylist?)
    data class InitKey(val uri:String,val offset:Long,val length:Long)
    private data class PlaylistEntry(val value:HlsPlaylist,val expires:Long,val weight:Int)
    private data class InitEntry(val bytes:ByteArray,val expires:Long)
    private val playlists=LinkedHashMap<PlaylistKey,PlaylistEntry>(16,.75f,true)
    private val inits=LinkedHashMap<InitKey,InitEntry>(8,.75f,true)
    private var auth:ByteArray?=null
    private var generation=0L
    private fun clearLocked(){
        generation++
        auth?.fill(0);auth=null
        playlists.clear()
        inits.values.forEach{it.bytes.fill(0)};inits.clear()
    }
    @Synchronized fun clear(){clearLocked()}
    @Synchronized fun scope(userAgent:String,ascendon:String,entitlement:String):Scope{
        val digest=MessageDigest.getInstance("SHA-256")
        for(value in listOf(userAgent,ascendon,entitlement)){
            val bytes=value.toByteArray(Charsets.UTF_8)
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
            digest.update(bytes);bytes.fill(0)
        }
        val key=digest.digest()
        if(auth?.contentEquals(key)!=true){clearLocked();auth=key}else key.fill(0)
        return Scope(this,generation)
    }
    class Scope internal constructor(private val owner:FiniteArchiveMetadataReuse,private val epoch:Long){
        fun playlist(key:PlaylistKey):HlsPlaylist?=owner.playlist(epoch,key)
        fun rememberPlaylist(key:PlaylistKey,playlist:HlsPlaylist,ttl:Long)=owner.rememberPlaylist(epoch,key,playlist,ttl)
        fun initialization(key:InitKey):ByteArray?=owner.initialization(epoch,key)
        fun rememberInit(key:InitKey,bytes:ByteArray,ttl:Long)=owner.rememberInit(epoch,key,bytes,ttl)
    }
    @Synchronized private fun playlist(epoch:Long,key:PlaylistKey):HlsPlaylist?{
        if(epoch!=generation)return null
        prune()
        return playlists[key]?.value
    }
    @Synchronized private fun initialization(epoch:Long,key:InitKey):ByteArray?{
        if(epoch!=generation)return null
        prune()
        return inits[key]?.bytes?.copyOf()
    }
    private fun prune(){
        val now=nowMs()
        playlists.entries.removeAll{it.value.expires<=now}
        val iterator=inits.entries.iterator()
        while(iterator.hasNext()){
            val entry=iterator.next()
            if(entry.value.expires<=now){entry.value.bytes.fill(0);iterator.remove()}
        }
    }
    @Synchronized private fun rememberPlaylist(epoch:Long,key:PlaylistKey,value:HlsPlaylist,ttl:Long){
        if(epoch!=generation||ttl<=0)return
        if(value.tags.any{it.startsWith("#EXT-X-SESSION-KEY:")||
            (it.startsWith("#EXT-X-KEY:")&&!it.contains("METHOD=NONE"))})return
        if(value is HlsMultivariantPlaylist && value.sessionKeyDrmInitData.isNotEmpty())return
        if(value is HlsMediaPlaylist && value.segments.any{it.drmInitData!=null||
            it.fullSegmentEncryptionKeyUri!=null||it.initializationSegment?.drmInitData!=null||
            it.initializationSegment?.fullSegmentEncryptionKeyUri!=null})return
        // Master parsing context is part of the key. A growing playlist is
        // never admitted, even if a caller accidentally attempts to publish it.
        val weight=when(value){
            is HlsMediaPlaylist->if(value.hasEndTag)value.segments.size+1 else return
            is HlsMultivariantPlaylist->value.variants.size+value.audios.size+value.subtitles.size+1
            else->return
        }
        if(weight>MAX_PLAYLIST_WEIGHT)return
        prune()
        playlists[key]=PlaylistEntry(value,nowMs()+ttl.coerceAtMost(MAX_TTL),weight)
        while(playlists.size>24||playlists.values.sumOf{it.weight}>MAX_PLAYLIST_WEIGHT){
            val i=playlists.entries.iterator();i.next();i.remove()
        }
    }
    @Synchronized private fun rememberInit(epoch:Long,key:InitKey,bytes:ByteArray,ttl:Long){
        if(epoch!=generation||ttl<=0||bytes.size !in 1..64*1024)return
        // Fail closed even if protection metadata was outside the parsed track.
        if((0..bytes.size-4).any{i->bytes[i]==112.toByte()&&bytes[i+1]==115.toByte()&&
            bytes[i+2]==115.toByte()&&bytes[i+3]==104.toByte()})return
        prune()
        inits.put(key,InitEntry(bytes.copyOf(),nowMs()+ttl.coerceAtMost(MAX_TTL)))?.bytes?.fill(0)
        while(inits.size>8){
            val i=inits.entries.iterator();i.next().value.bytes.fill(0);i.remove()
        }
    }
    companion object {
        private const val MAX_PLAYLIST_WEIGHT=12_000
        const val MAX_TTL=30_000L
        /** Only explicitly cacheable metadata; no-store/no-cache and absent
         * freshness stay on the original network path. Respect Age. */
        fun freshness(headers:Map<String,List<String>>):Long{
            fun header(name:String)=headers.entries.filter{it.key.equals(name,ignoreCase=true)}.flatMap{it.value}
            if(header("Vary").flatMap{it.split(',')}.any{it.trim().lowercase(java.util.Locale.ROOT) !in
                setOf("accept-encoding","user-agent","ascendontoken","entitlementtoken")})return 0L
            val directives=header("Cache-Control").flatMap{it.split(',')}.map{it.trim()}
            if(directives.any{it.substringBefore('=').equals("no-cache",true)||it.substringBefore('=').equals("no-store",true)})return 0L
            if(header("Pragma").any{it.contains("no-cache",true)})return 0L
            val maxAge=directives.firstOrNull{it.substringBefore('=').trim().equals("max-age",true)}
                ?.substringAfter('=',"")?.trim()?.trim('"')?.toLongOrNull()?.takeIf{it>=0}?:return 0L
            val age=header("Age").firstOrNull()?.trim()?.toLongOrNull()?.coerceAtLeast(0L)?:0L
            return (maxAge-age.coerceAtMost(maxAge)).coerceIn(0L,MAX_TTL/1000L)*1000L
        }
    }
}
