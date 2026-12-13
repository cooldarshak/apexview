package app.grandvisor.scene

import org.junit.Assert.*
import org.junit.Test

class SceneAtlasFrameFenceTest {
    private fun descriptor(id: String, labels: List<String> = listOf("main", "onboard")) =
        InstalledAtlasDescriptor(Any(), labels, 1920, 1080, 1920, 1088, 2,
            960, 1088, 960, 1080, emptyList(), 50.0, id)

    @Test fun everyUniqueScheduledReleaseCanDrawWhenOffscreenDecoderLatchesEarly() {
        val fence = SceneAtlasFrameFence()
        val atlas = descriptor("archive-grid-1")
        val surface = Any()
        fence.install(atlas)
        fence.attach(surface, atlas.generation)
        fence.acknowledgeOutput(surface)
        repeat(250) { frame ->
            val ptsUs = frame * 20_000L
            val latch = 9_000_000_000L + ptsUs * 1000L
            val release = latch + 65_000_000L
            fence.codecFrame(atlas.codecFormatId, 1920, 1080, ptsUs, release, latch - 1)
            assertFalse(fence.allows(surface, atlas.generation, ptsUs * 1000L, latch))
            assertTrue(fence.allows(surface, atlas.generation, release, latch))
            assertTrue(fence.recordSubmission(surface, atlas.generation, latch))
        }
    }

    @Test fun sameDimensionsAndReusedPtsCannotIdentifyReplacement() {
        val fence = SceneAtlasFrameFence()
        val old = descriptor("archive-grid-1")
        val next = descriptor("archive-grid-2", listOf("onboard", "main"))
        val oldSurface = Any()
        val newSurface = Any()
        fence.install(old)
        assertTrue(fence.attach(oldSurface, old.generation))
        assertTrue(fence.acknowledgeOutput(oldSurface))
        fence.codecFrame("archive-grid-1", 1920, 1080, 10, 100_000, 90_000)
        assertNull(fence.submittedGeneration())
        assertTrue(fence.allows(oldSurface, old.generation, 100_000, 110_000))
        assertFalse(fence.recordSubmission(oldSurface, old.generation, 110_001))
        assertTrue(fence.recordSubmission(oldSurface, old.generation, 110_000))
        assertEquals(old.generation, fence.submittedGeneration() ?: -1L)
        fence.install(next)
        assertNull(fence.submittedGeneration())
        assertFalse(fence.recordSubmission(oldSurface, old.generation, 110_000))
        assertFalse(fence.current(old.generation))
        assertFalse(fence.attach(oldSurface, old.generation))
        assertFalse(fence.allows(oldSurface, next.generation, 100_000, 110_000))
        assertFalse(fence.attach(oldSurface, next.generation))
        assertTrue(fence.attach(newSurface, next.generation))
        assertFalse(fence.acknowledgeOutput(oldSurface))
        assertTrue(fence.acknowledgeOutput(newSurface))
        fence.detach(oldSurface)
        fence.codecFrame("archive-grid-1", 1920, 1080, 10, 200_000, 190_000)
        fence.codecFrame("archive-grid-2", 1920, 1088, 10, 300_000, 290_000)
        assertFalse(fence.allows(newSurface, next.generation, 10_000, 310_000))
        assertFalse(fence.allows(newSurface, next.generation, 200_000, 310_000))
        assertTrue(fence.allows(newSurface, next.generation, 300_000, 310_000))
        assertTrue(fence.recordSubmission(newSurface, next.generation, 310_000))
        assertEquals(next.generation, fence.submittedGeneration() ?: -1L)
    }

    @Test fun rollbackAndRetirementNeverRelabelQueuedOutput() {
        val fence = SceneAtlasFrameFence()
        val old = descriptor("archive-grid-1")
        val next = descriptor("archive-grid-2")
        val surface = Any()
        fence.install(old)
        fence.attach(surface, old.generation)
        fence.acknowledgeOutput(surface)
        fence.codecFrame(old.codecFormatId, 1920, 1080, 10, 100_000, 90_000)
        fence.install(next)
        fence.install(old)
        assertTrue(fence.acknowledgeOutput(surface))
        assertFalse(fence.allows(surface, old.generation, 100_000, 110_000))
        fence.codecFrame(old.codecFormatId, 1920, 1080, 20, 200_000, 190_000)
        assertTrue(fence.allows(surface, old.generation, 200_000, 210_000))
        fence.detach(surface)
        assertFalse(fence.allows(surface, old.generation, 200_000, 210_000))
        fence.install(null)
        assertFalse(fence.attach(Any(), old.generation))
    }

    @Test fun wrongFormatMissingIdentityAndFutureCallbackAreRejected() {
        val fence = SceneAtlasFrameFence()
        val atlas = descriptor("protected-grid-1")
        val surface = Any()
        fence.install(atlas)
        var woke = 0
        fence.attach(surface, atlas.generation) { woke++ }
        fence.codecFrame(null, 1920, 1080, 1, 100_000, 90_000)
        fence.codecFrame(atlas.codecFormatId, 1280, 720, 2, 200_000, 190_000)
        fence.codecFrame(atlas.codecFormatId, 1920, 1080, 3, 300_000, 290_000)
        assertFalse(fence.allows(surface, atlas.generation, 100_000, 110_000))
        assertFalse(fence.allows(surface, atlas.generation, 200_000, 210_000))
        assertFalse(fence.allows(surface, atlas.generation, 300_000, 280_000))
        assertFalse(fence.allows(surface, atlas.generation, 300_000, 310_000))
        assertFalse(fence.acknowledgeOutput(Any()))
        assertTrue(fence.acknowledgeOutput(surface))
        assertTrue(fence.acknowledgeOutput(surface))
        assertEquals(1, woke)
        assertTrue(fence.allows(surface, atlas.generation, 300_000, 310_000))
    }

    @Test fun seekOrDecoderResetRetiresSubmissionAndLegacyGenerationCannotBypassAtlas() {
        val fence = SceneAtlasFrameFence()
        val atlas = descriptor("archive-grid-1")
        val surface = Any()
        fence.install(atlas)
        assertFalse(fence.current(0))
        assertFalse(fence.attach(Any(), 0))
        assertFalse(fence.allows(null, 0, 100_000, 110_000))
        assertFalse(fence.recordSubmission(null, 0, 110_000))
        assertTrue(fence.attach(surface, atlas.generation))
        assertTrue(fence.acknowledgeOutput(surface))
        fence.codecFrame(atlas.codecFormatId, 1920, 1080, 10, 100_000, 90_000)
        assertTrue(fence.allows(surface, atlas.generation, 100_000, 110_000))
        assertTrue(fence.recordSubmission(surface, atlas.generation, 110_000))
        fence.clearFrames()
        assertNull(fence.submittedGeneration())
        assertFalse(fence.recordSubmission(surface, atlas.generation, 110_000))
        assertFalse(fence.allows(surface, atlas.generation, 100_000, 110_000))
        fence.codecFrame(atlas.codecFormatId, 1920, 1080, 20, 200_000, 190_000)
        assertTrue(fence.allows(surface, atlas.generation, 200_000, 210_000))
        assertTrue(fence.recordSubmission(surface, atlas.generation, 210_000))
    }

    @Test fun compatibleLabelPublicationKeepsTheLiveDecoderInputAndItsReceipts() {
        val old = descriptor("archive-grid-1")
        val next = InstalledAtlasDescriptor(old.owner, listOf("main", "new-camera"), 1920, 1080, 1920, 1088, 2,
            960, 1088, 960, 1080, emptyList(), 50.0, old.codecFormatId, old.generation)
        val fence = SceneAtlasFrameFence()
        val surface = Any()
        fence.install(old)
        fence.attach(surface, old.generation)
        assertFalse(fence.relabelCompatible(old, next, 10L))
        assertTrue(fence.acknowledgeOutput(surface))
        val receipt = mutableListOf<Pair<Long, Long>>()
        fence.compatibleSubmission = { pts, callback -> receipt += pts to callback }
        fence.codecFrame(old.codecFormatId, 1920, 1080, 10, 100_000, 90_000)
        assertTrue(fence.allows(surface, old.generation, 100_000, 110_000))
        assertTrue(receipt.isEmpty())
        assertTrue(fence.recordSubmission(surface, old.generation, 110_000))
        assertEquals(listOf(10L to 90_000L), receipt)
        assertTrue(fence.relabelCompatible(old, next, 10L))
        assertTrue(fence.attachedTo(surface, next))
        assertSame(next, fence.installedDescriptor())
        assertEquals(1L, fence.submittedFrameCount())
        fence.codecFrame(old.codecFormatId, 1920, 1080, 4L, 120_000, 115_000)
        assertFalse(fence.allows(surface, next.generation, 120_000, 125_000))
        fence.clearFrames()
        fence.codecFrame(old.codecFormatId, 1920, 1080, 5L, 130_000, 128_000)
        assertFalse(fence.allows(surface, next.generation, 130_000, 135_000))
    }

    @Test fun cancelledLatchAndRetiredSurfaceCannotAuthorizeAnAdaptiveRetry() {
        val fence = SceneAtlasFrameFence()
        val previous = descriptor("archive-grid-1")
        val target = InstalledAtlasDescriptor(previous.owner, listOf("main"), 960, 1080, 960, 1088,
            1, 960, 1088, 960, 1080, emptyList(), 50.0, "archive-grid-2", previous.generation)
        val surface = Any()
        fence.install(previous)
        assertTrue(fence.attach(surface, previous.generation))
        assertTrue(fence.acknowledgeOutput(surface))
        val windows = listOf(VideoWindow(1,0,0f,0f,960f,540f,1f))
        val old = previous.scene(960f,540f,windows)
        val next = target.scene(960f,540f,windows)
        assertTrue(fence.stageAdaptive(previous, target, next, 20L))
        fence.codecFrame(target.codecFormatId,960,1080,30L,300_000L,290_000L)
        assertTrue(fence.allows(surface,previous.generation,300_000L,310_000L))
        assertSame(next,fence.sceneForSample(old))
        assertFalse(fence.allows(surface,previous.generation,301_000L,315_000L))
        assertFalse(fence.recordSubmission(surface,previous.generation,310_000L))
        assertTrue(fence.allows(surface,previous.generation,300_000L,316_000L))
        fence.cancelAdaptive()
        assertSame(old,fence.sceneForSample(old))
        assertTrue(fence.stageAdaptive(previous,target,next,20L))
        assertFalse(fence.recordSubmission(surface,previous.generation,316_000L))
        assertFalse(fence.allows(surface,previous.generation,300_000L,320_000L))
        assertNull(fence.publishAdaptive("archive-grid-2",30L))
        fence.codecFrame(target.codecFormatId,960,1080,40L,400_000L,390_000L)
        assertTrue(fence.allows(surface,previous.generation,400_000L,410_000L))
        assertTrue(fence.recordSubmission(surface,previous.generation,410_000L))
        fence.detach(surface)
        val replacement=Any()
        assertTrue(fence.attach(replacement,previous.generation))
        assertTrue(fence.acknowledgeOutput(replacement))
        assertSame(old,fence.sceneForSample(old))
        assertNull(fence.publishAdaptive("archive-grid-2",40L))
        fence.codecFrame(target.codecFormatId,960,1080,50L,500_000L,490_000L)
        assertTrue(fence.allows(replacement,previous.generation,500_000L,510_000L))
        assertTrue(fence.recordSubmission(replacement,previous.generation,510_000L))
        assertSame(target,fence.publishAdaptive("archive-grid-2",50L))
    }

    @Test fun adaptiveShrinkUsesNewCoordinatesOnFirstNewImageWithoutChangingSurface() {
        val fence = SceneAtlasFrameFence()
        val previous = descriptor("archive-grid-1")
        val target = InstalledAtlasDescriptor(previous.owner, listOf("main"), 960, 1080, 960, 1088,
            1, 960, 1088, 960, 1080, emptyList(), 50.0, "archive-grid-2", previous.generation)
        val surface = Any()
        fence.install(previous)
        assertTrue(fence.attach(surface, previous.generation))
        assertTrue(fence.acknowledgeOutput(surface))
        val windows = listOf(VideoWindow(1,0,0f,0f,960f,540f,1f))
        val old = previous.scene(960f,540f,windows)
        val next = target.scene(960f,540f,windows)
        assertTrue(fence.stageAdaptive(previous, target, next, 20L))
        var published = 0L
        fence.compatibleSubmission = { pts, _ -> published = pts }
        fence.codecFrame(previous.codecFormatId,1920,1080,10L,100_000L,90_000L)
        assertTrue(fence.allows(surface, previous.generation,100_000L,110_000L))
        assertSame(old,fence.sceneForSample(old))
        assertTrue(fence.recordSubmission(surface, previous.generation,110_000L))
        assertEquals(0L,published)
        // The old stream can cross the requested boundary if preparation misses.
        fence.codecFrame(previous.codecFormatId,1920,1080,21L,150_000L,140_000L)
        assertTrue(fence.allows(surface, previous.generation,150_000L,160_000L))
        assertTrue(fence.recordSubmission(surface, previous.generation,160_000L))
        assertNull(fence.publishAdaptive("archive-grid-2",21L))
        fence.codecFrame(target.codecFormatId,1920,1080,20L,200_000L,190_000L)
        assertFalse(fence.allows(surface, previous.generation,200_000L,210_000L))
        fence.codecFrame(target.codecFormatId,960,1080,30L,300_000L,290_000L)
        assertTrue(fence.allows(surface, previous.generation,300_000L,310_000L))
        assertSame(next, fence.sceneForSample(old))
        assertTrue(fence.recordSubmission(surface, previous.generation,310_000L))
        assertEquals(30L,published)
        assertFalse(fence.continuesInput(old,next))
        assertSame(target, fence.publishAdaptive("archive-grid-2", published))
        assertTrue(fence.continuesInput(old,next))
        assertFalse(fence.continuesInput(next,old))
        assertSame(next, fence.sceneForSample(old))
        assertTrue(fence.attachedTo(surface, target))
        assertFalse(fence.allows(surface, previous.generation,100_000L,320_000L))
    }
}
