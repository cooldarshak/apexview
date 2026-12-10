package app.grandvisor

import androidx.media3.common.C
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 36])
class DeferredFeedPlayerTest {
    private fun descriptor() = FeedPlayer(RuntimeEnvironment.getApplication(),
        PlayInfo("https://127.0.0.1:1/unused.mpd", null, "DASH"),
        "", "", "Pitwall-test", false, false, "en", startWithVideo = false,
        deferClearOrdinaryPrepare = true, descriptorOnly = true)

    @Test fun parkedDescriptorDoesNotAllocateAndReleaseIsTerminal() {
        val feed = descriptor()
        assertTrue(feed.isDescriptorOnly)
        assertNull(feed.playerOrNull)
        feed.setAudible(false)
        feed.setProtectedCompositionVideoRole(false, 1, 1)
        feed.setBaseSpeed(1.25f)
        feed.refresh()
        feed.suspendForArchiveComposition()
        assertTrue(feed.isParkedArchiveProgramme)
        assertTrue(feed.deferredClearOrdinarySource)
        assertNull(feed.playerOrNull)
        feed.release()
        feed.release()
        assertNull(feed.playerOrNull)
        assertFalse(feed.isDescriptorOnly)
    }

    @Test fun diagnosticsNeverMaterializeOrDereferenceDescriptor() {
        val feed=descriptor()
        try {
            feed.logPlaybackSample()
            assertUnmaterializedDiagnostics(feed, "DESCRIPTOR_ONLY")
            assertTrue(feed.isDescriptorOnly)
            assertNull(feed.playerOrNull)
        }finally{feed.release()}
        feed.logPlaybackSample()
        assertUnmaterializedDiagnostics(feed, "RETIRED")
        assertNull(feed.playerOrNull)
    }

    private fun assertUnmaterializedDiagnostics(feed: FeedPlayer, scope: String) {
        feed.refresh()
        assertNull(feed.wallClockMs())
        assertNull(feed.windowStartMs())
        assertFalse(feed.participatesInClockSync)
        assertEquals(0, feed.renderedVideoFrames)
        assertTrue(feed.compositionPlaybackEvidence().contains("scope=$scope"))
        val programme = feed.planSProgrammeEvidence("English", false, false)
        assertEquals(scope, programme.getString("scope"))
        assertEquals("UNVERIFIED", programme.getString("verdict"))
    }

    @Test fun deferredSettingsAreAppliedWhenMaterialized() {
        val feed = descriptor()
        try {
            feed.setCaptions(true, "fr")
            feed.setVideoQuality(VideoQuality.P720)
            feed.setBaseSpeed(1.25f)
            assertNull(feed.playerOrNull)
            feed.materializeDeferredSource(500L, playWhenReady = false, enableVideo = false)
            val player = requireNotNull(feed.playerOrNull)
            assertEquals(listOf("fr"), player.trackSelectionParameters.preferredTextLanguages)
            assertFalse(C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes)
            assertEquals(720, player.trackSelectionParameters.maxVideoHeight)
            assertEquals(1.25f, player.playbackParameters.speed, 0f)
        } finally { feed.release() }
    }

    @Test fun descriptorProgrammeWarmKeepsEveryTrackDisabledUntilHandoff() {
        val feed=descriptor()
        try {
            feed.setAudible(true)
            feed.setCaptions(true,"fr")
            feed.setBaseSpeed(1.25f)
            assertNull(feed.playerOrNull)
            feed.warmParkedArchiveProgramme(500L)
            val player=requireNotNull(feed.playerOrNull)
            assertEquals(1,player.mediaItemCount)
            assertFalse(player.playWhenReady)
            assertEquals(0f,player.volume,0f)
            for(type in listOf(C.TRACK_TYPE_VIDEO,C.TRACK_TYPE_AUDIO,C.TRACK_TYPE_TEXT))
                assertTrue(type in player.trackSelectionParameters.disabledTrackTypes)
            assertEquals(1.25f,player.playbackParameters.speed,0f)
            // Mirror the admitted rolling handoff: apply audible owner and caption
            // preference after the old scene has relinquished ownership.
            feed.setAudible(true)
            feed.setCaptions(true,"fr")
            assertFalse(C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
            assertFalse(C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes)
            assertTrue(C.TRACK_TYPE_VIDEO in player.trackSelectionParameters.disabledTrackTypes)
            assertEquals(listOf("fr"),player.trackSelectionParameters.preferredTextLanguages)
            assertEquals(1f,player.volume,0f)
        }finally{feed.release()}
    }

    @Test fun explicitFallbackMaterializesOnceWithTracksDisabled() {
        val feed = descriptor()
        try {
            feed.materializeDeferredSource(500L, playWhenReady = false, enableVideo = false)
            val player = requireNotNull(feed.playerOrNull)
            assertFalse(feed.isDescriptorOnly)
            assertFalse(feed.deferredClearOrdinarySource)
            assertEquals(1, player.mediaItemCount)
            assertFalse(player.playWhenReady)
            assertTrue(C.TRACK_TYPE_VIDEO in player.trackSelectionParameters.disabledTrackTypes)
            assertTrue(C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
            assertThrows(IllegalStateException::class.java) {
                feed.materializeDeferredSource(500L, false, false)
            }
            assertSame(player, feed.playerOrNull)
        } finally { feed.release() }
        assertUnmaterializedDiagnostics(feed, "RETIRED")
    }
}
