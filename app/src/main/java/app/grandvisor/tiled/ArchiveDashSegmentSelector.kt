package app.grandvisor.tiled

import kotlin.math.abs

/**
 * Picks time-aligned VOD segments without jumping to the end of a finite DASH presentation.
 * After the first segment, only the next segment after [previousStartUs] is eligible. The
 * caller's maximum lead bounds prefetch. Startup always selects a segment at/before the clock.
 */
internal object ArchiveDashSegmentSelector {
    data class Candidate(val number: Long, val absoluteStartUs: Long)

    /** Immutable playlist starts; offset stays separate and does not rebuild
     * the source array on a growing-clock update. Only winning candidates
     * are allocated on an ordered timeline. */
    internal class IndexedWindow(private val starts: LongArray, private val offset: Long = 0L) {
        val size get()=starts.size
        fun start(index:Int)=starts[index]+offset
        fun candidate(index:Int)=Candidate(index.toLong(),start(index))
        val ordered: Boolean by lazy(LazyThreadSafetyMode.NONE) {
            // Test the actual adjusted sequence, including malformed overflow.
            (1 until size).all { start(it-1)<=start(it) }
        }
        fun lastAtOrBefore(value:Long):Int {
            if(!ordered) return (size-1 downTo 0).firstOrNull { start(it)<=value } ?: -1
            return upperBound(value)-1
        }
        private fun lowerBound(value:Long):Int {
            var lo=0;var hi=size
            while(lo<hi){val mid=(lo+hi) ushr 1;if(start(mid)<value)lo=mid+1 else hi=mid}
            return lo
        }
        private fun upperBound(value:Long):Int {
            var lo=0;var hi=size
            while(lo<hi){val mid=(lo+hi) ushr 1;if(start(mid)<=value)lo=mid+1 else hi=mid}
            return lo
        }
        fun firstAfter(value:Long)=upperBound(value)
        fun firstAt(value:Long)=lowerBound(value)
        fun nearest(value:Long):Int {
            val right=lowerBound(value)
            if(right==0)return 0
            if(right==size)return lowerBound(start(size-1))
            val left=lowerBound(start(right-1))
            // Earlier source index wins exactly equal distances.
            return if(abs(start(left)-value)<=abs(start(right)-value))left else right
        }
        fun asCandidates()=List(size,::candidate)
    }

    fun selectIndexed(
        windows:List<IndexedWindow>, targetTimeUs:Long, previousStartUs:Long?,
        toleranceUs:Long,maximumLeadUs:Long=750_000L
    ):List<Candidate>? {
        if(windows.size<2||windows.any{it.size==0})return null
        require(toleranceUs>=0&&maximumLeadUs>=0)
        if(windows.any{!it.ordered})return selectAligned(windows.map{it.asCandidates()},
            targetTimeUs,previousStartUs,toleranceUs,maximumLeadUs)
        val master=windows.first()
        val latest=if(previousStartUs==null)targetTimeUs else Math.addExact(targetTimeUs,maximumLeadUs)
        var index=if(previousStartUs==null)master.lastAtOrBefore(latest) else master.firstAfter(previousStartUs)
        while(index in 0 until master.size){
            val start=master.start(index)
            if(start>latest)return null
            // Duplicate master start: original stable sort/min selects the
            // first original index. Don't try identical timestamps twice.
            index=master.firstAt(start)
            val matches=ArrayList<Candidate>(windows.size)
            matches.add(master.candidate(index))
            for(i in 1 until windows.size){
                val peer=windows[i];val nearest=peer.nearest(start)
                if(abs(peer.start(nearest)-start)>toleranceUs)break
                matches.add(peer.candidate(nearest))
            }
            if(matches.size==windows.size)return matches
            if(previousStartUs!=null)return null
            index--
        }
        return null
    }

    fun selectAligned(
        candidateWindows: List<List<Candidate>>,
        targetTimeUs: Long,
        previousStartUs: Long?,
        toleranceUs: Long,
        maximumLeadUs: Long = 750_000L
    ): List<Candidate>? {
        if (candidateWindows.size < 2 || candidateWindows.any { it.isEmpty() }) return null
        require(toleranceUs >= 0L && maximumLeadUs >= 0L)

        val latestAllowedStartUs = if (previousStartUs == null) targetTimeUs
            else Math.addExact(targetTimeUs, maximumLeadUs)
        val masterCandidates = candidateWindows.first().asSequence()
            .filter { it.absoluteStartUs <= latestAllowedStartUs }
            .filter { previousStartUs == null || it.absoluteStartUs > previousStartUs }

        // Steady-state capture only needs the next chronological master fragment.
        // Do not allocate and sort the entire archive candidate list every time
        // one six-second CMAF segment is requested, especially at 8 feeds/1.5x.
        // Startup/seek still orders earlier fallback windows by clock proximity.
        val eligible = if (previousStartUs == null) {
            masterCandidates.sortedBy { abs(it.absoluteStartUs - targetTimeUs) }
        } else {
            listOfNotNull(masterCandidates.minByOrNull { it.absoluteStartUs }).asSequence()
        }
        // Continuing across an unmatched fragment would skip HEVC references.
        for (master in eligible) {
            val matches = candidateWindows.drop(1).map { window ->
                window.minByOrNull { abs(it.absoluteStartUs - master.absoluteStartUs) }
            }
            if (matches.all {
                    it != null && abs(it.absoluteStartUs - master.absoluteStartUs) <= toleranceUs
                }) {
                return listOf(master) + matches.filterNotNull()
            }
        }
        return null
    }
}
