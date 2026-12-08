package app.apexview.tiled

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec

/** Bounded authorised reads only. Does not request keys or interpret licence endpoints. */
internal class CmafHttpReader(private val factory: DataSource.Factory) {
    class Response(val uri: Uri, val bytes: ByteArray, val coalescedCopyBytes: Long = 0,
                   val metadataTtlMs: Long = 0)

    fun read(uri: Uri, limit: Int, offset: Long = 0, length: Long = C.LENGTH_UNSET.toLong(),
             speculative: Boolean = false, cacheMetadata: Boolean = false,
             validateClearFraming:Boolean=false, progressive:ProgressiveReadObserver?=null,
             validateContainerFraming:Boolean=false,
             protectedPrefix:((ByteArray,Int)->Unit)?=null): Response {
        require(offset >= 0 && (length == C.LENGTH_UNSET.toLong() || length in 1..limit.toLong())) {
            "CMAF byte range is invalid or exceeds its capture limit"
        }
        return read(DataSpec.Builder().setUri(uri).setPosition(offset).setLength(length).build(), limit,
            speculative = speculative, cacheMetadata = cacheMetadata,
            validateClearFraming=validateClearFraming,progressive=progressive,
            validateContainerFraming=validateContainerFraming,protectedPrefix=protectedPrefix)
    }

    /** Shared DASH/HLS path; don't reconstruct a DASH DataSpec and lose request flags. */
    fun read(spec: DataSpec, limit: Int, verifyEnd: Boolean = false, speculative: Boolean = false,
             cacheMetadata: Boolean = false,validateClearFraming:Boolean=false,
             progressive:ProgressiveReadObserver?=null,
             validateContainerFraming:Boolean=false,
             protectedPrefix:((ByteArray,Int)->Unit)?=null): Response {
        val uri = spec.uri
        val length = spec.length
        require(spec.position >= 0 && (length == C.LENGTH_UNSET.toLong() || length in 1..limit.toLong())) {
            "CMAF byte range is invalid or exceeds its capture limit"
        }
        require(limit > 0) { "CMAF capture budget must be positive" }
        val planRTrial=app.apexview.PlanRProduction.current
        if(validateClearFraming&&!speculative&&planRTrial!=null)
            PlanRRangeReader.tryRead(factory,spec,limit,cacheMetadata,planRTrial)?.let{
                progressive?.decline()
                return it
            }
        val source = if (factory is app.apexview.MediaOriginRecovery.Factory) factory.create(speculative)
            else factory.createDataSource()
        try {
            // Protected CMAF may use the same top-level extent validator.
            // Range experiments and progressive native clear rewriting stay
            // restricted to the explicitly clear, verified source path above.
            val validateFraming=validateClearFraming||validateContainerFraming
            val framing=if(validateFraming&&app.apexview.PlanRProduction.earlyInspection)CmafStreamingFraming(limit)else null
            fun verifyDeferred(bytes:ByteArray,count:Int){
                if(!validateFraming||framing!=null)return
                try{
                    CmafStreamingFraming(limit).also{it.accept(bytes,0,count);it.finish()}
                }catch(error:IllegalArgumentException){throw PermanentCaptureException("Invalid complete clear CMAF framing")}
            }
            fun observe(buffer:ByteArray,offset:Int,count:Int){
                try{framing?.accept(buffer,offset,count)}
                catch(error:IllegalArgumentException){throw PermanentCaptureException("Invalid clear CMAF framing")}
            }
            fun finishFraming(){
                try{framing?.finish()}
                catch(error:IllegalArgumentException){throw PermanentCaptureException("Truncated clear CMAF framing")}
            }
            val size = source.open(spec)
            val metadataTtl = if(cacheMetadata)FiniteArchiveMetadataReuse.freshness(source.responseHeaders)else 0L
            val freshnessStart=if(metadataTtl>0)android.os.SystemClock.elapsedRealtime()else 0L
            // A missing/redirected final URI can be used for the current
            // authorized read, but not promoted into a requested-URI cache.
            fun remainingFreshness():Long=if(metadataTtl<=0 || source.uri != uri)0L else
                (metadataTtl-(android.os.SystemClock.elapsedRealtime()-freshnessStart).coerceAtLeast(0L)).coerceAtLeast(0L)
            if (size > limit) throw PermanentCaptureException("CMAF response exceeds its capture limit")
            if(length!=C.LENGTH_UNSET.toLong()&&size>=0L&&size!=length)
                throw PermanentCaptureException("CMAF response does not match the requested byte range")
            // Media3 DataSource.open() reports the exact transfer length when
            // Content-Length or DataSpec range bounds are known. Avoid the
            // ByteArrayOutputStream growth + toByteArray full copy for every
            // large clear or CBCS CMAF segment. This buffer owns the response
            // until it passes to the authorized composition/cast consumer.
            // A bounded DataSpec range remains exact even if open reports
            // unknown size. Verify EOF as before, without coalescing chunks.
            val expectedSize = if (size >= 0L) size else length
            if (expectedSize >= 0L) {
                val exact = ByteArray(expectedSize.toInt())
                try {
                    progressive?.declaredBuffer(exact, size >= 0L || length != C.LENGTH_UNSET.toLong())
                    var readAt = 0
                    while (readAt < exact.size) {
                        if (Thread.currentThread().isInterrupted) {
                            throw java.io.InterruptedIOException("CMAF read cancelled")
                        }
                        progressive?.beforeRead()
                        val count = source.read(exact, readAt, exact.size - readAt)
                        if (count <= 0) {
                            throw PermanentCaptureException(
                                "Known-length CMAF response was truncated or made no progress"
                            )
                        }
                        val arrivedAt=System.nanoTime()
                        observe(exact,readAt,count)
                        progressive?.read(exact,readAt,count,arrivedAt)
                        readAt += count
                        protectedPrefix?.invoke(exact,readAt)
                    }
                    finishFraming()
                    verifyDeferred(exact,exact.size)
                    if (length != C.LENGTH_UNSET.toLong() && exact.size.toLong() != length) {
                        throw PermanentCaptureException("HLS byte-range response was truncated")
                    }
                    if (verifyEnd || size < 0L) {
                        val probe = ByteArray(1)
                        try {
                            if (Thread.currentThread().isInterrupted)
                                throw java.io.InterruptedIOException("CMAF read cancelled")
                            if (source.read(probe, 0, 1) != C.RESULT_END_OF_INPUT)
                                throw PermanentCaptureException("Known-length CMAF response did not end at its declared size")
                        } finally { probe.fill(0) }
                    }
                    return Response(source.uri ?: uri, exact, metadataTtlMs = remainingFreshness())
                } catch (error: Exception) {
                    // Zero partly received CBCS ciphertext on I/O cancellation,
                    // transport failure, or invalid byte-range metadata.
                    // Stop any native reader borrowing an already committed
                    // prefix before the caller's array can be zeroed.
                    progressive?.decline()
                    exact.fill(0)
                    throw error
                }
            }
            // Unknown-length source: collect bounded chunks, then copy each
            // byte once into the final response. No repeated full-buffer growth
            // or duplicate ByteArrayOutputStream.toByteArray clone.
            // Do not decline a clear prefix merely because the transport is
            // chunked. The bounded top-level extent may identify its owner.
            val chunks = ArrayList<ByteArray>()
            var active: ByteArray? = null
            var total = 0
            var eof = false
            var provisionalCopyBytes = 0L
            var attemptedDeclaredExtent = false
            var provisionalTransferred=false
            try {
                while (!eof) {
                    // One-byte overflow probe even at an exact chunk/budget boundary.
                    val capacity = minOf(32 * 1024L, limit.toLong() - total + 1L).toInt()
                    val block = ByteArray(capacity)
                    active = block
                    var used = 0
                    while (used < block.size) {
                        if (Thread.currentThread().isInterrupted) {
                            throw java.io.InterruptedIOException("CMAF read cancelled")
                        }
                        val count = source.read(block, used, block.size - used)
                        if (count == C.RESULT_END_OF_INPUT) {
                            eof = true
                            break
                        }
                        if (count <= 0) {
                            throw PermanentCaptureException("CMAF data source made no progress")
                        }
                        if (count > limit - total) {
                            throw PermanentCaptureException("CMAF response exceeds its capture limit")
                        }
                        observe(block,used,count)
                        used += count
                        total += count
                    }
                    if (used > 0) chunks.add(block) else block.fill(0)
                    active = null
                    // Chunked HTTP can still carry a fully declared terminal
                    // CMAF mdat. Its bounded extent is sufficient to allocate
                    // a provisional exact owner, not to accept the response.
                    // Both clear and protected candidates need actual EOF
                    // plus their ordinary complete-fragment proof.
                    val extent=framing?.declaredTerminalMdatExtent
                    if(!eof&&!attemptedDeclaredExtent&&(protectedPrefix!=null||progressive!=null&&validateClearFraming)&&
                        extent!=null&&extent.toLong() in (total.toLong()+1L)..limit.toLong()){
                        attemptedDeclaredExtent=true
                        val candidate=ByteArray(extent)
                        active=candidate
                        var copied=0
                        for(chunk in chunks){
                            val amount=minOf(chunk.size,total-copied)
                            chunk.copyInto(candidate,copied,0,amount)
                            copied+=amount
                            chunk.fill(0)
                        }
                        chunks.clear()
                        check(copied==total)
                        provisionalCopyBytes+=copied.toLong()
                        val arrivedAt=System.nanoTime()
                        progressive?.declaredBuffer(candidate,false)
                        progressive?.read(candidate,0,total,arrivedAt)
                        protectedPrefix?.invoke(candidate,total)
                        while(total<candidate.size){
                            if(Thread.currentThread().isInterrupted)
                                throw java.io.InterruptedIOException("CMAF read cancelled")
                            progressive?.beforeRead()
                            val count=source.read(candidate,total,candidate.size-total)
                            if(count<=0||count>candidate.size-total)
                                throw PermanentCaptureException("Declared CMAF mdat was truncated or made no progress")
                            val readAt=System.nanoTime()
                            observe(candidate,total,count)
                            progressive?.read(candidate,total,count,readAt)
                            total+=count
                            protectedPrefix?.invoke(candidate,total)
                        }
                        val probe=ByteArray(1)
                        var transferredProbe=false
                        try{
                            if(Thread.currentThread().isInterrupted)
                                throw java.io.InterruptedIOException("CMAF read cancelled")
                            val extra=source.read(probe,0,1)
                            if(extra==C.RESULT_END_OF_INPUT){
                                finishFraming()
                                verifyDeferred(candidate,candidate.size)
                                val response=Response(source.uri?:uri,candidate,provisionalCopyBytes,remainingFreshness())
                                active=null
                                provisionalTransferred=true
                                return response
                            }
                            if(extra!=1||total==limit)
                                throw PermanentCaptureException("CMAF response exceeds its capture limit or made no progress")
                            // Revoke the clear reader before the old owner can
                            // be wiped. No speculative result from a shorter
                            // candidate can reach the complete-input path.
                            progressive?.decline()
                            // A trailing box is legal for the complete path.
                            // Keep every received byte. The later independent
                            // proof sees a different array identity, discards
                            // prefix candidates, and uses complete validation.
                            observe(probe,0,1)
                            chunks.add(candidate)
                            active=null
                            chunks.add(probe)
                            transferredProbe=true
                            total++
                        }finally{if(!transferredProbe)probe.fill(0)}
                    }
                }
                finishFraming()
                if (length != C.LENGTH_UNSET.toLong() && total.toLong() != length) {
                    throw PermanentCaptureException("HLS byte-range response was truncated")
                }
                // Transfer ownership directly if the only chunk is already exact.
                // Removing it from the cleanup list prevents wiping the caller's data.
                if (chunks.size == 1 && chunks[0].size == total) {
                    verifyDeferred(chunks.single(),total)
                    return Response(source.uri ?: uri, chunks.removeAt(0), provisionalCopyBytes, remainingFreshness())
                }
                val complete = ByteArray(total)
                var copied = 0
                for (chunk in chunks) {
                    val amount = minOf(chunk.size, total - copied)
                    chunk.copyInto(complete, destinationOffset = copied, endIndex = amount)
                    copied += amount
                }
                try{
                    verifyDeferred(complete,total)
                    return Response(source.uri ?: uri, complete, provisionalCopyBytes+copied.toLong(), remainingFreshness())
                }catch(error:Exception){complete.fill(0);throw error}
            } finally {
                // Stop native readers before clearing any borrowed owner.
                // A provisional owner transfers only after exact actual EOF.
                try{if(!provisionalTransferred)progressive?.decline()}finally{
                    active?.fill(0)
                    chunks.forEach { it.fill(0) }
                }
            }
        } finally { runCatching { source.close() } }
    }
}
