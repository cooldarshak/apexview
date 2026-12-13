package app.grandvisor;

/** Bounded evidence for the isolated two-seek replay script. Media3 supplies
 * the exact render timestamp through its frame metadata listener. NDK uses
 * the buffer PTS as the Surface timestamp on the boolean render path. A
 * device using a different clock cannot qualify via estimated positions. */
final class SeekTextureTrace {
    private static final int LIMIT=2048;
    private final long[] releases=new long[LIMIT], pts=new long[LIMIT], textures=new long[LIMIT];
    private int sent,latched;
    private boolean overflow;

    synchronized void scheduled(long timestampNs,long mediaUs) {
        if (sent==LIMIT) { overflow=true; return; }
        releases[sent]=timestampNs;
        pts[sent++]=mediaUs;
    }

    synchronized void updated(long timestampNs) {
        if (latched==LIMIT) { overflow=true; return; }
        textures[latched++]=timestampNs;
    }

    synchronized String verify(boolean ndk,long[] trigger,long[] target,long[] first) {
        if (overflow) return "SEEK_TEXTURE_OVERFLOW";
        int cursor=0,phase=0,advances=0;
        long previous=-1;
        long tolerance=PlanA25PlayerComparison.SEEK_TOLERANCE_US;
        for (int i=0;i<latched;i++) {
            long stamp=textures[i], picture;
            if (ndk) {
                if (stamp<=0 || stamp%1000!=0) return "SEEK_TEXTURE_CLOCK_UNVERIFIED";
                picture=stamp/1000;
            } else {
                while (cursor<sent && releases[cursor]!=stamp) cursor++;
                if (cursor==sent || stamp<=0) return "SEEK_TEXTURE_TIMESTAMP_UNMATCHED";
                picture=pts[cursor++];
            }
            boolean forward=phase==0 && picture>trigger[0]+tolerance;
            boolean backward=phase==1 && picture<previous;
            if (forward || backward) {
                if (previous<0 || previous<trigger[phase]-tolerance ||
                    !PlanA25PlayerComparison.targetFrame(target[phase],picture))
                    return "SEEK_OBSOLETE_OR_WRONG_TEXTURE";
                if (backward && advances<1) return "SEEK_FORWARD_MOTION_MISSING";
                first[phase++]=picture;
                advances=0;
            } else {
                if (picture<=previous) return "SEEK_STALE_TEXTURE";
                if (phase>0 && picture-previous>tolerance)
                    return "SEEK_TARGET_MOTION_GAP";
                if (phase==1 && picture>trigger[1]+tolerance) return "SEEK_REVERSE_OVERSHOOT";
                advances++;
            }
            previous=picture;
        }
        return phase==2 && advances>0 ? null : "SEEK_TARGET_TEXTURE_MISSING";
    }
}
