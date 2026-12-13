package app.grandvisor.playerpilot;

import android.content.Context;
import android.os.SystemClock;
import android.util.AtomicFile;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/** Only synthetic fixture diagnostics. One writer process, atomic report and
 * append-only stage log. A blocked playback thread cannot block the watchdog. */
final class PilotJournal {
    private final File directory;
    volatile long deadline;
    volatile String stage = "SETUP";
    volatile boolean finished;
    private long nativeOuterDeadline;
    private long nativeOffset;
    private volatile String nativePhase="";
    private volatile String lastNativePhase="NO_NATIVE_STAGE_OBSERVED";
    String nativePhase(){return nativePhase;}
    private String lastSnapshot = "{}";
    private final long probeStartedMs = SystemClock.elapsedRealtime();
    PilotJournal(Context context) {
        directory = new File(context.getFilesDir(), "pilot-run");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IllegalStateException("Journal unavailable");
    }
    File directory() { return directory; }
    JSONObject readPrevious(){
        try(java.io.FileInputStream in=new AtomicFile(new File(directory,"player-pilot-summary.json")).openRead()){
            if(in.getChannel().size()>2_000_000)return null;
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            byte[] buffer=new byte[8192];
            for(int n;(n=in.read(buffer))!=-1;){
                if(out.size()+n>2_000_000)return null;
                out.write(buffer,0,n);
            }
            return new JSONObject(out.toString("UTF-8"));
        }catch(Exception ignored){return null;}
    }
    File events() { return new File(directory, "player-pilot-events.log"); }
    synchronized void stage(String name, long timeoutMs) {
        if(finished)return;
        stage = name;
        deadline = PilotDeadline.after(SystemClock.elapsedRealtime(),timeoutMs);
        event(name);
        nativeOuterDeadline=name.startsWith("RUST ARM ")?deadline:0;
        nativeOffset=events().length();
        nativePhase="";
    }
    synchronized void event(String text) {
        try (FileOutputStream stream = new FileOutputStream(events(), true)) {
            stream.write((SystemClock.elapsedRealtime()+" "+text+"\n").getBytes(StandardCharsets.UTF_8));
            stream.getFD().sync();
        } catch (Exception e) { android.util.Log.e("GrandVisorPlayerPilot","Journal event failed",e); }
    }
    synchronized void snapshot(JSONObject report) {
        if(finished)return;
        try {
            report.put("probeElapsedMs",SystemClock.elapsedRealtime()-probeStartedMs).put("lastStage",stage);
        } catch (org.json.JSONException e) { android.util.Log.e("GrandVisorPlayerPilot","Missing run time",e); }
        lastSnapshot = report.toString();
        write(lastSnapshot);
    }
    private void write(String json) {
        AtomicFile file = new AtomicFile(new File(directory,"player-pilot-summary.json"));
        FileOutputStream out=null;
        try { out=file.startWrite();out.write(json.getBytes(StandardCharsets.UTF_8));file.finishWrite(out); }
        catch(Exception error){if(out!=null)file.failWrite(out);android.util.Log.e("GrandVisorPlayerPilot","Journal write failed",error);}
    }
    synchronized boolean stopIfExpired(long now) {
        // Never refresh an unchanged phase or extend the outer arm budget.
        // Read only complete new lines, so an interrupted append cannot
        // accidentally grant another deadline or reuse a previous arm.
        if(!finished&&nativeOuterDeadline>0&&now<deadline){
            try(RandomAccessFile file=new RandomAccessFile(events(),"r")){
                if(file.length()-nativeOffset<=8192){
                    file.seek(nativeOffset);
                    while(file.getFilePointer()<file.length()){
                        long start=file.getFilePointer();
                        String line=file.readLine();
                        long end=file.getFilePointer();
                        file.seek(end-1);
                        if(file.read()!='\n'){nativeOffset=start;break;}
                        nativeOffset=end;
                        if(line!=null&&line.startsWith("native elapsedMs=")){
                            String phase=line.substring(line.lastIndexOf(' ')+1);
                            if(!phase.equals(nativePhase)&&PilotDeadline.nativeBudget(phase)>0){
                                nativePhase=phase;
                                lastNativePhase=phase;
                                deadline=PilotDeadline.boundedStage(now,nativeOuterDeadline,phase);
                            }
                        }
                    }
                }
            }catch(Exception ignored){} // Outer watchdog remains armed.
        }
        if(!PilotDeadline.expired(finished,now,deadline))return false;
        abort("WATCHDOG_TIMEOUT");
        return true;
    }
    synchronized void abort(String reason) {
        if(finished)return;
        finished=true;
        event(reason+" stage="+stage);
        try {
            JSONObject partial=new JSONObject(lastSnapshot);
            if(partial.has("reason"))partial.put("priorReason",partial.optString("reason"));
            partial.put("result","INCOMPLETE").put("reason",reason).put("lastStage",stage).put("lastNativeStage",lastNativePhase);
            partial.put("probeElapsedMs",SystemClock.elapsedRealtime()-probeStartedMs);
            write(partial.toString());
        }catch(Exception ignored){}
    }
    synchronized void complete(JSONObject report) {
        if(finished)return;
        try {
            report.put("stage", "CAMPAIGN_COMPLETE").put("lastStage",stage).put("lastNativeStage",lastNativePhase);
        } catch (org.json.JSONException error) {
            android.util.Log.e("GrandVisorPlayerPilot", "Could not record terminal stage", error);
        }
        snapshot(report);
        event("CAMPAIGN_COMPLETE");
        finished=true;
    }
}
