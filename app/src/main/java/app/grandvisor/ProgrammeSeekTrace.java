package app.grandvisor;

import org.json.JSONArray;
import org.json.JSONObject;

/** One audio-only comparison arm. Position comes from the PCM sink, never the seek request. */
final class ProgrammeSeekTrace {
    private final long durationMs;
    private final long[] steps = {-1,-1,-1,-1};
    private int step;
    private long dispatched, position=-1;
    private boolean flushed, invalid;

    ProgrammeSeekTrace(long durationUs) {
        if (!eligible(durationUs)) throw new IllegalArgumentException("programme seek duration");
        durationMs=durationUs/1000;
    }

    static boolean eligible(long durationUs) { return durationUs>=1_000_000 && durationUs<=6_000_000; }
    private long target(int n) { return durationMs*(n==1?55:20)/100*1000; }
    long obsolete() { return durationMs*85/100*1000; }

    synchronized long dispatch(long nowMs) {
        if (invalid || step>=2 || position < (step==0?0:target(step))+100_000 ||
                (step>0 && steps[1]<0)) return -1;
        flushed=false;
        position=-1;
        dispatched=nowMs;
        return target(++step);
    }

    synchronized void flush() {
        if (step>0 && steps[2*step-1]<0) {
            flushed=true;
            steps[2*step-2]=-1;
        }
    }

    synchronized void accepted(long ptsUs) {
        if (!flushed || step==0 || steps[2*step-2]>=0) return;
        // Reject PCM from an obsolete seek even if a later callback matches.
        if (ptsUs<target(step)-40_000 || ptsUs>target(step)+40_000) invalid=true;
        else steps[2*step-2]=ptsUs;
    }

    synchronized void position(long mediaUs,long nowMs) {
        if (mediaUs<0 || invalid) return;
        if (step>0 && steps[2*step-1]<0) {
            long first=steps[2*step-2];
            if (!flushed || first<0 || mediaUs<=first || nowMs<dispatched) return;
            if (mediaUs>target(step)+120_000) { invalid=true; return; }
            steps[2*step-1]=nowMs-dispatched;
        }
        position=mediaUs;
    }

    synchronized void nativeReceipt(long[] values) {
        if (values.length!=12 || values[0]!=0) { invalid=true; return; }
        step=2;
        System.arraycopy(values,8,steps,0,4);
    }

    synchronized boolean complete() {
        if (invalid || step!=2) return false;
        for(int n=1;n<=2;n++) if(steps[2*n-2]<target(n)-40_000 ||
            steps[2*n-2]>target(n)+40_000 || steps[2*n-1]<0) return false;
        return true;
    }

    synchronized JSONArray report() throws org.json.JSONException {
        JSONArray result=new JSONArray();
        for(int n=1;n<=2;n++) result.put(new JSONObject().put("targetUs",target(n))
            .put("obsoleteUs",obsolete()).put("firstAcceptedPcmPtsUs",steps[2*n-2])
            .put("dispatchToSinkProgressMs",steps[2*n-1]));
        return result;
    }
}
