package app.apexview

import org.junit.Assert.*
import org.junit.Test

class DirectSurfaceRecoveryTest {
    @Test fun duplicateCreatedDoesNotInvalidateAnAlreadyAttachedProducer() {
        val epoch = DirectSurfaceEpoch()
        assertTrue(epoch.created(100))
        assertFalse(epoch.created(120))
        assertTrue(epoch.accepts(true, 110))
        epoch.rebind(130)
        assertFalse(epoch.accepts(true, 120))
        assertFalse(epoch.created(140))
        assertTrue(epoch.accepts(true, 135))
        epoch.destroyed()
        assertTrue(epoch.created(150))
        assertFalse(epoch.accepts(true, 135))
    }
    @Test fun destroyedOrReboundSurfaceRejectsOldRendererAcknowledgements() {
        val epoch = DirectSurfaceEpoch()
        assertFalse(epoch.accepts(true, 10))
        epoch.created(100)
        assertFalse(epoch.accepts(true, 99))
        assertFalse(epoch.accepts(false, 101))
        assertTrue(epoch.accepts(true, 101))
        epoch.destroyed()
        assertFalse(epoch.available)
        assertFalse(epoch.accepts(true, 150))
        epoch.rebind(151)
        assertFalse(epoch.available)
        epoch.created(200)
        assertFalse(epoch.accepts(true, 150))
        assertTrue(epoch.accepts(true, 201))
        epoch.rebind(300)
        assertFalse(epoch.accepts(true, 201))
        assertTrue(epoch.accepts(true, 301))
    }
    @Test fun oneRetryThenFailureOnlyForReadyVideo() {
        val r = DirectSurfaceRecovery()
        assertEquals(DirectSurfaceRecovery.Action.NONE, r.observe(0, false))
        assertEquals(DirectSurfaceRecovery.Action.NONE, r.observe(20_000, true))
        assertEquals(DirectSurfaceRecovery.Action.NONE, r.observe(27_999, true))
        assertEquals(DirectSurfaceRecovery.Action.REBIND, r.observe(28_000, true))
        assertEquals(DirectSurfaceRecovery.Action.NONE, r.observe(36_000, false))
        assertEquals(DirectSurfaceRecovery.Action.NONE, r.observe(60_000, true))
        assertEquals(DirectSurfaceRecovery.Action.FAILED, r.observe(68_000, true))
        r.acknowledge()
        assertEquals(DirectSurfaceRecovery.Action.NONE, r.observe(100_000, true))
        r.newTarget()
        assertEquals(DirectSurfaceRecovery.Action.NONE, r.observe(101_000, true))
        assertEquals(DirectSurfaceRecovery.Action.REBIND, r.observe(109_000, true))
    }
    @Test fun healthyOutputNeverRebinds() {
        val r=DirectSurfaceRecovery()
        r.acknowledge()
        for(i in 0..100) assertEquals(DirectSurfaceRecovery.Action.NONE,r.observeProgress(i*1000L,true,i*50,i*1000L))
        assertEquals("CODEC_OUTPUT_PROGRESSING",r.stage)
    }
    @Test fun sustainedOutputGapRebindsOnceAndDoesNotLoop() {
        val r=DirectSurfaceRecovery()
        r.acknowledge()
        for(i in 0..7) assertEquals(DirectSurfaceRecovery.Action.NONE,r.observeProgress(i*1000L,true,10,i*1000L))
        assertEquals(DirectSurfaceRecovery.Action.REBIND,r.observeProgress(8000,true,10,8000))
        assertEquals("SUSTAINED_CODEC_OUTPUT_STALL",r.stage)
        assertEquals(DirectSurfaceRecovery.Action.NONE,r.observe(9000,true))
        assertEquals(DirectSurfaceRecovery.Action.FAILED,r.observe(16000,true))
        assertEquals(DirectSurfaceRecovery.Action.NONE,r.observe(24000,true))
    }
    @Test fun pauseSeekCounterResetAndObserverGapDoNotSpendRetry() {
        val r=DirectSurfaceRecovery()
        r.acknowledge()
        for(i in 0..6) assertEquals(DirectSurfaceRecovery.Action.NONE,r.observeProgress(i*1000L,true,100,i*1000L))
        assertEquals(DirectSurfaceRecovery.Action.NONE,r.observeProgress(7000,false,100,6000))
        assertEquals(DirectSurfaceRecovery.Action.NONE,r.observeProgress(20000,true,100,6000))
        assertEquals(DirectSurfaceRecovery.Action.NONE,r.observeProgress(21000,true,100,100))
        assertEquals(DirectSurfaceRecovery.Action.NONE,r.observeProgress(22000,true,0,1100))
        r.resetProgress()
        assertEquals(DirectSurfaceRecovery.Action.NONE,r.observeProgress(30000,true,0,10000))
        assertEquals(DirectSurfaceRecovery.Action.NONE,r.observeProgress(34000,true,0,14000))
        assertEquals(DirectSurfaceRecovery.Action.NONE,r.observeProgress(35000,true,50,15000))
        assertEquals("CODEC_OUTPUT_PROGRESSING",r.stage)
    }
}
