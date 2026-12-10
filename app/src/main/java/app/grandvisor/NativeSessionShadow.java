package app.grandvisor;

/** Versioned A2 shadow diagnostic ABI. No platform playback effects. */
public final class NativeSessionShadow {
    public static final int VERSION = 1;
    public static final int SNAPSHOT_WORDS = 5;
    static { System.loadLibrary("pitwall_g0"); }
    private NativeSessionShadow() {}
    public static native long nativeOpen(int version);
    public static native int nativeCommand(int version, long handle, int opcode,
        long argument, long request, long[] snapshot);
    public static native int nativeControlDecision(int version,int op,int first,int second,int flags);
    public static native int nativeSeekCommand(int version,long handle,int op,long target,long[] snapshot);
    public static native int nativeRetireAfterDrain(int version,long handle);
    public static native int nativeClose(int version, long handle);
}
