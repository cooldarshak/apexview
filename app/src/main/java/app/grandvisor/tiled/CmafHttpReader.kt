package app.grandvisor.tiled

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec

/** Bounded authorised reads only. Does not request keys or interpret licence endpoints. */
internal class CmafHttpReader(private val factory: DataSource.Factory) {
    internal class ReadCharge {
        private var bytes = 0L
        fun add(count: Int) { bytes = Math.addExact(bytes,count.toLong()); record() }
        fun remove(count: Int) { bytes -= count; check(bytes >= 0); record() }
        private fun record() = app.grandvisor.MediaMemoryAccounting.process.record(this,
            app.grandvisor.MediaMemoryAccounting.Kind.CLEAR_SOURCE,bytes)
        fun transfer(owner: Any) {
            app.grandvisor.MediaMemoryAccounting.process.transfer(this,owner,
                app.grandvisor.MediaMemoryAccounting.Kind.CLEAR_SOURCE,bytes)
            bytes=0
        }
        fun close() { bytes=0; record() }
    }
    class Response private constructor(val uri: Uri, val bytes: ByteArray, val coalescedCopyBytes: Long,
                   val metadataTtlMs: Long, private val charge: ReadCharge?, internal val metadataExpiresAtMs:Long) {
        constructor(uri: Uri, bytes: ByteArray, coalescedCopyBytes: Long = 0, metadataTtlMs: Long = 0):
            this(uri,bytes,coalescedCopyBytes,metadataTtlMs,null,0L)
        internal fun closeCharge() { charge?.close() }
        internal fun transferCharge(owner: Any): Boolean {
            charge ?: return false
            charge.transfer(owner)
            return true
        }
        companion object {
            internal fun tracked(uri: Uri, bytes: ByteArray, copied: Long, ttl: Long, charge: ReadCharge?, expiresAt:Long) =
                Response(uri,bytes,copied,ttl,charge,expiresAt)
        }
    }

    fun read(uri: Uri, limit: Int, offset: Long = 0, length: Long = C.LENGTH_UNSET.toLong(),
             speculative: Boolean = false, cacheMetadata: Boolean = false,
             validateClearFraming:Boolean=false, progressive:ProgressiveReadObserver?=null,
             validateContainerFraming:Boolean=false,
             protectedPrefix:((ByteArray,Int)->Unit)?=null, trackClearMemory:Boolean=false,
             optionalReceipt: app.grandvisor.OptionalGroupReceipt? = null): Response {
        require(offset >= 0 && (length == C.LENGTH_UNSET.toLong() || length in 1..limit.toLong())) {
            "CMAF byte range is invalid or exceeds its capture limit"
        }
        return read(DataSpec.Builder().setUri(uri).setPosition(offset).setLength(length).build(), limit,
            speculative = speculative, cacheMetadata = cacheMetadata,
            validateClearFraming=validateClearFraming,progressive=progressive,
            validateContainerFraming=validateContainerFraming,protectedPrefix=protectedPrefix,trackClearMemory=trackClearMemory,
            optionalReceipt=optionalReceipt)
    }

    /** Shared DASH/HLS path; don't reconstruct a DASH DataSpec and lose request flags. */
    fun read(spec: DataSpec, limit: Int, verifyEnd: Boolean = false, speculative: Boolean = false,
             cacheMetadata: Boolean = false,validateClearFraming:Boolean=false,
             progressive:ProgressiveReadObserver?=null,
             validateContainerFraming:Boolean=false,
             protectedPrefix:((ByteArray,Int)->Unit)?=null, trackClearMemory:Boolean=false,
             optionalReceipt: app.grandvisor.OptionalGroupReceipt? = null): Response {
        val uri = spec.uri
        val length = spec.length
        require(spec.position >= 0 && (length == C.LENGTH_UNSET.toLong() || length in 1..limit.toLong())) {
            "CMAF byte range is invalid or exceeds its capture limit"
        }
        require(limit > 0) { "CMAF capture budget must be positive" }
        val planRTrial=app.grandvisor.PlanRProduction.current
        if(validateClearFraming&&!speculative&&planRTrial!=null && !trackClearMemory)
            PlanRRangeReader.tryRead(factory,spec,limit,cacheMetadata,planRTrial)?.let{
                progressive?.decline()
                return it
            }
        val charge = if(trackClearMemory) ReadCharge() else null
        var transferred = false
        fun allocate(size:Int):ByteArray {
            charge?.add(size)
            try { return ByteArray(size) } catch (failure:Throwable) { charge?.remove(size); throw failure }
        }
        fun release(bytes:ByteArray) { bytes.fill(0); charge?.remove(bytes.size) }
        fun response(uri:Uri, bytes:ByteArray, copied:Long=0, ttl:Long=0, expiresAt:Long=0):Response {
            transferred=true
            return Response.tracked(uri,bytes,copied,ttl,charge,expiresAt)
        }
        val source = if (factory is app.grandvisor.MediaOriginRecovery.Factory) factory.create(speculative, optionalReceipt)
            else factory.createDataSource()
        try {
            // Protected CMAF may use the same top-level extent validator.
            // Range experiments and progressive native clear rewriting stay
            // restricted to the explicitly clear, verified source path above.
            val validateFraming=validateClearFraming||validateContainerFraming
            val framing=if(validateFraming&&app.grandvisor.PlanRProduction.earlyInspection)CmafStreamingFraming(limit)else null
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
            fun freshnessExpiry():Long=if(metadataTtl<=0 || source.uri != uri)0L else freshnessStart+metadataTtl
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
                val exact = allocate(expectedSize.toInt())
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
                        val probe = allocate(1)
                        try {
                            if (Thread.currentThread().isInterrupted)
                                throw java.io.InterruptedIOException("CMAF read cancelled")
                            if (source.read(probe, 0, 1) != C.RESULT_END_OF_INPUT)
                                throw PermanentCaptureException("Known-length CMAF response did not end at its declared size")
                        } finally { release(probe) }
                    }
                    return response(source.uri ?: uri, exact, ttl = remainingFreshness(), expiresAt = freshnessExpiry())
                } catch (error: Exception) {
                    // Zero partly received CBCS ciphertext on I/O cancellation,
                    // transport failure, or invalid byte-range metadata.
                    // Stop any native reader borrowing an already committed
                    // prefix before the caller's array can be zeroed.
                    progressive?.decline()
                    release(exact)
                    throw error
                }
            }
            // Unknown-length source: collect bounded chunks, then copy each
            // byte once into the final response. No repeated full-buffer growth
            // or duplicate ByteArrayOutputStream.toByteArray clone.
            // Do not decline a clear prefix merely because the transport is
            // chunked. The bounded top-level extent may identify its owner.
            val chunks = ArrayDeque<ByteArray>()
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
                    val block = allocate(capacity)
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
                    if (used > 0) chunks.add(block) else release(block)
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
                        val candidate=allocate(extent)
                        active=candidate
                        var copied=0
                        while(chunks.isNotEmpty()){
                            val chunk=chunks.removeFirst()
                            val amount=minOf(chunk.size,total-copied)
                            chunk.copyInto(candidate,copied,0,amount)
                            copied+=amount
                            release(chunk)
                        }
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
                        val probe=allocate(1)
                        var transferredProbe=false
                        try{
                            if(Thread.currentThread().isInterrupted)
                                throw java.io.InterruptedIOException("CMAF read cancelled")
                            val extra=source.read(probe,0,1)
                            if(extra==C.RESULT_END_OF_INPUT){
                                finishFraming()
                                verifyDeferred(candidate,candidate.size)
                                val response=response(source.uri?:uri,candidate,provisionalCopyBytes,remainingFreshness(),freshnessExpiry())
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
                        }finally{if(!transferredProbe)release(probe)}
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
                    return response(source.uri ?: uri, chunks.removeFirst(), provisionalCopyBytes, remainingFreshness(),freshnessExpiry())
                }
                val complete = allocate(total)
                var copied = 0
                for (chunk in chunks) {
                    val amount = minOf(chunk.size, total - copied)
                    chunk.copyInto(complete, destinationOffset = copied, endIndex = amount)
                    copied += amount
                }
                try{
                    verifyDeferred(complete,total)
                    return response(source.uri ?: uri, complete, provisionalCopyBytes+copied.toLong(), remainingFreshness(),freshnessExpiry())
                }catch(error:Exception){release(complete);throw error}
            } finally {
                // Stop native readers before clearing any borrowed owner.
                // A provisional owner transfers only after exact actual EOF.
                try{if(!provisionalTransferred)progressive?.decline()}finally{
                    active?.let(::release)
                    chunks.forEach(::release)
                }
            }
        } finally { runCatching { source.close() }; if(!transferred) charge?.close() }
    }
}
