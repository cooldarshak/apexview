package app.grandvisor.scene

/**
 * Production atlas identity is independent of codec dimensions, player identity and
 * EGL output lifetime. A descriptor is admitted only on its own decoder input.
 * The bounded ring contains metadata only; protected samples are never read.
 *
 * Keep wrong-representation callbacks in the ring so a reused PTS cannot be
 * attributed to a new representation when both candidates are outstanding.
 */
internal class SceneAtlasFrameFence {
    private var installed: InstalledAtlasDescriptor? = null
    private var surface: Any? = null
    private var surfaceGeneration = 0L
    private var outputAcknowledged = false
    private var wake: (() -> Unit)? = null
    private var next = 0L
    private var eligibleLatch = 0L
    private var eligiblePtsUs = -1L
    private var eligibleCallbackNs = 0L
    private var compatibleFloorPtsNs = 0L
    @Volatile var compatibleSubmission: ((Long, Long) -> Unit)? = null
    private var submitted = 0L
    private var lastSubmittedLatch = 0L
    private var uniqueSubmissions = 0L
    private val pts = LongArray(128) { Long.MIN_VALUE }
    private val releases = LongArray(128)
    private val callbacks = LongArray(128)
    private val representations = arrayOfNulls<String>(128)
    private val dimensionsMatch = BooleanArray(128)

    @Synchronized fun installedDescriptor(): InstalledAtlasDescriptor? = installed
    @Synchronized fun attachedTo(owner:Any, descriptor:InstalledAtlasDescriptor):Boolean =
        installed === descriptor && surface === owner && surfaceGeneration == descriptor.generation

    @Synchronized fun install(descriptor: InstalledAtlasDescriptor?) {
        if (installed === descriptor) return
        require(descriptor == null || !descriptor.codecFormatId.isNullOrBlank())
        installed = descriptor
        compatibleSubmission = null
        compatibleFloorPtsNs = 0L
        submitted = 0L
        // A rollback may return to the still-attached old Surface. Its actual
        // output acknowledgement remains valid, but none of its old frame metadata does.
        clearFrames()
    }

    /** The encoded image, Media3 format ID and attached Surface stay the same.
     * The caller may publish new labels only after observing the new media. */
    @Synchronized fun relabelCompatible(
        previous: InstalledAtlasDescriptor, next: InstalledAtlasDescriptor, firstCandidatePtsUs: Long,
    ): Boolean {
        if (firstCandidatePtsUs !in 0..(Long.MAX_VALUE / 1000L) ||
            firstCandidatePtsUs * 1000L < compatibleFloorPtsNs ||
            installed !== previous || next.owner !== previous.owner ||
            next.generation != previous.generation || !outputAcknowledged ||
            next.codedWidth != previous.codedWidth || next.codedHeight != previous.codedHeight ||
            !previous.scene(1f, 1f, emptyList()).sameEncodedAtlasAs(next.scene(1f, 1f, emptyList())) ||
            previous.codecFormatId != next.codecFormatId) return false
        installed = next
        compatibleFloorPtsNs = firstCandidatePtsUs * 1000L
        compatibleSubmission = null
        return true
    }

    @Synchronized fun current(generation: Long): Boolean =
        if (generation == 0L) installed == null else installed?.generation == generation

    @Synchronized fun attach(owner: Any, generation: Long, onOutput: () -> Unit = {}): Boolean {
        if (!current(generation)) return false
        if (surface === owner) return surfaceGeneration == generation
        surface = owner
        surfaceGeneration = generation
        outputAcknowledged = false
        submitted = 0L
        wake = onOutput
        clearFrames()
        return true
    }

    @Synchronized fun detach(owner: Any) {
        if (surface !== owner) return
        surface = null
        surfaceGeneration = 0L
        outputAcknowledged = false
        submitted = 0L
        wake = null
        clearFrames()
    }

    /** Media3 reports the actual Surface, not the player or the declared size.
     * Wake a paused renderer even when its first picture was latched before this event. */
    fun acknowledgeOutput(owner: Any): Boolean {
        val notify = synchronized(this) {
            if (surface !== owner || installed?.generation != surfaceGeneration) return false
            if (outputAcknowledged) return true
            outputAcknowledged = true
            wake
        }
        notify?.invoke()
        return true
    }

    @Synchronized fun clearFrames() {
        lastSubmittedLatch = 0L
        next = 0L
        eligibleLatch = 0L
        submitted = 0L
        pts.fill(Long.MIN_VALUE)
        representations.fill(null)
    }

    @Synchronized fun codecFrame(id: String?, width: Int, height: Int,
                                 ptsUs: Long, releaseNs: Long, callbackNs: Long) {
        val atlas = installed ?: return
        if (surface == null || surfaceGeneration != atlas.generation ||
            ptsUs < 0L || ptsUs > Long.MAX_VALUE / 1000L || callbackNs <= 0L) return
        val slot = (next++ % pts.size).toInt()
        pts[slot] = ptsUs * 1000L
        releases[slot] = releaseNs
        callbacks[slot] = callbackNs
        representations[slot] = id
        dimensionsMatch[slot] = (width == atlas.displayWidth && height == atlas.displayHeight) ||
            (width == atlas.codedWidth && height == atlas.codedHeight)
    }

    /** Called while the sampled OES image is owned by the render context.
     * Require an exact, unique release/PTS match, not notification order.
     * An unmatched image may be drained but must never be sampled. */
    @Synchronized fun allows(owner: Any?, generation: Long, timestampNs: Long, latchNs: Long): Boolean {
        if (generation == 0L) return installed == null // fixtures only, never an installed atlas
        val atlas = installed ?: return false
        if (owner == null || surface !== owner || surfaceGeneration != generation ||
            atlas.generation != generation || !outputAcknowledged || timestampNs <= 0L || latchNs <= 0L) return false
        var match = -1
        for (offset in 0 until minOf(next, pts.size.toLong()).toInt()) {
            val slot = ((next - 1 - offset) % pts.size).toInt()
            if (callbacks[slot] > latchNs ||
                !matchesCodecSurfaceTimestamp(timestampNs, pts[slot], releases[slot], latchNs)) continue
            if (match >= 0) return false
            match = slot
        }
        val allowed = match >= 0 && dimensionsMatch[match] &&
            representations[match] == atlas.codecFormatId && pts[match] >= compatibleFloorPtsNs
        if (allowed) {
            eligibleLatch = latchNs
            eligiblePtsUs = pts[match] / 1000L
            eligibleCallbackNs = callbacks[match]
        }
        return allowed
    }

    /** Evidence only after successful EGL swap; not a physical scanout claim. */
    @Synchronized fun recordSubmission(owner: Any?, generation: Long, latchNs: Long): Boolean {
        if (generation == 0L) return installed == null
        if (owner == null || surface !== owner || surfaceGeneration != generation ||
            installed?.generation != generation || !outputAcknowledged || latchNs <= 0L ||
            latchNs != eligibleLatch) return false
        if (latchNs > lastSubmittedLatch) {
            lastSubmittedLatch = latchNs
            uniqueSubmissions++
            compatibleSubmission?.invoke(eligiblePtsUs, eligibleCallbackNs)
        }
        submitted = generation
        return true
    }

    @Synchronized fun submittedFrameCount(): Long = uniqueSubmissions

    @Synchronized fun submittedGeneration(): Long? = submitted.takeIf { it > 0L && installed?.generation == it }
}
