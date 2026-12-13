package app.grandvisor;

import static org.junit.Assert.*;
import org.junit.Test;

public class ProgrammeSeekTraceTest {
    @Test public void needsFreshPcmAndAdvancingAudioAfterBothFlushes() throws Exception {
        ProgrammeSeekTrace a=new ProgrammeSeekTrace(2_000_000);
        assertEquals(-1,a.dispatch(10));
        a.position(100_000,100);
        assertEquals(1_100_000,a.dispatch(110));
        a.accepted(1_100_000);
        a.position(1_200_000,120);
        assertEquals(-1,a.dispatch(130));
        a.flush();
        a.accepted(1_100_000);
        a.position(1_101_000,160);
        a.position(1_210_000,280);
        assertEquals(400_000,a.dispatch(290));
        assertFalse(a.complete());
        a.flush();
        a.accepted(400_000);
        a.position(400_001,330);
        assertTrue(a.complete());
        assertEquals(40,a.report().getJSONObject(1).getLong("dispatchToSinkProgressMs"));
    }

    @Test public void obsoletePtsAndMissingDecoderProgressAreRejected() {
        ProgrammeSeekTrace a=new ProgrammeSeekTrace(2_000_000);
        a.position(100_000,110);
        a.dispatch(120);
        a.flush();
        a.accepted(a.obsolete());
        a.accepted(1_100_000);
        a.position(1_200_000,180);
        assertEquals(-1,a.dispatch(200));
        assertFalse(a.complete());
        assertFalse(ProgrammeSeekTrace.eligible(999_999));
        ProgrammeSeekTrace n=new ProgrammeSeekTrace(2_000_000);
        long[] row={0,1,1,48000,2,0,1,1,1_100_000,40,400_000,-1};
        n.nativeReceipt(row);
        assertFalse(n.complete());
        row[11]=20;
        n.nativeReceipt(row);
        assertTrue(n.complete());
    }
}
