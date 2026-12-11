package app.grandvisor.playerpilot;

import android.content.Context;
import android.os.SystemClock;
import android.util.AtomicFile;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Only synthetic fixture diagnostics. One writer process, atomic report and
 * append-only stage log. A blocked playback thread cannot block the watchdog. */
final class PilotJournal {
    private final File directory;
    volatile long deadline;
    volatile String stage = "SETUP";
    volatile boolean finished;
    private String lastSnapshot = "{}";
    PilotJournal(Context context) {
        directory = new File(context.getFilesDir(), "pilot-run");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IllegalStateException("Journal unavailable");
    }
    File directory() { return directory; }
    File events() { return new File(directory, "player-pilot-events.log"); }
    synchronized void stage(String name, long timeoutMs) {
        if(finished)return;
        stage = name;
        deadline = PilotDeadline.after(SystemClock.elapsedRealtime(),timeoutMs);
        event(name);
    }
    synchronized void event(String text) {
        try (FileOutputStream stream = new FileOutputStream(events(), true)) {
            stream.write((SystemClock.elapsedRealtime()+" "+text+"\n").getBytes(StandardCharsets.UTF_8));
            stream.getFD().sync();
        } catch (Exception e) { android.util.Log.e("GrandVisorPlayerPilot","Journal event failed",e); }
    }
    synchronized void snapshot(JSONObject report) {
        if(finished)return;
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
            partial.put("result","INCOMPLETE").put("reason",reason).put("lastStage",stage);
            write(partial.toString());
        }catch(Exception ignored){}
    }
    synchronized void complete(JSONObject report) {
        if(finished)return;
        snapshot(report);
        event("CAMPAIGN_COMPLETE");
        finished=true;
    }
}
