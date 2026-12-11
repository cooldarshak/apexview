package app.grandvisor.playerpilot;

/** Monotonic stage deadlines, independent of the playback dispatcher. */
final class PilotDeadline {
    private PilotDeadline(){}
    static long after(long now,long budgetMs){
        if(now<0||budgetMs<=0)throw new IllegalArgumentException("Invalid stage deadline");
        return Math.addExact(now,budgetMs);
    }
    static boolean expired(boolean finished,long now,long deadline){
        return !finished&&now>=deadline;
    }
}
