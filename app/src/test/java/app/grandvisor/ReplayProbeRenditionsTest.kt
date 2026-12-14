package app.grandvisor

import org.junit.Test

class ReplayProbeRenditionsTest {
    @Test fun mixedAtlasKeepsEverySlotHeight() {
        val sizes = mapOf("main" to (1920 to 1080), "a" to (960 to 540), "b" to (960 to 540))
        val labels = sizes.keys.toList()
        check(ReplayProbeRenditions.replacement(labels, sizes, 2, "c") ==
            mapOf("main" to 1080, "a" to 540, "c" to 540))
        check(ReplayProbeRenditions.replacement(labels, sizes, 2, "a") == null)
        check(ReplayProbeRenditions.replacement(labels, sizes - "a", 2, "c") == null)
    }

    @Test fun alternateRequiresConsistentDirectionAcrossAllSlots() {
        check(ReplayProbeRenditions.alternate(listOf(1080,540,540), setOf(540,720,1080)) == 540)
        check(ReplayProbeRenditions.alternate(listOf(540,1080), setOf(720)) == null)
        check(ReplayProbeRenditions.alternate(listOf(540,540), setOf(540,1080)) == 1080)
        check(ReplayProbeRenditions.alternate(listOf(540), setOf(540)) == null)
    }
}
