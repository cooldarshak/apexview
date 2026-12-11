package app.grandvisor.playerpilot;

import android.app.Activity;
import android.graphics.SurfaceTexture;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Isolated, video-only, bundled synthetic fixture. No network or production playback access. */
@UnstableApi
public final class PilotActivity extends Activity {
    static { System.loadLibrary("grandvisor_player_pilot"); }
    private static native long[] nativePlay(int fd, long length, Surface surface, String codec, String logPath);
    private PilotJournal journal;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean destroyed;
    private boolean started;
    private Surface surface;
    private TextView status;
    private android.widget.Button shareReport;
    private volatile Observation current;
    private static final String TAG = "GrandVisorPlayerPilot";
    private static final class Observation {
        final long start = SystemClock.elapsedRealtime();
        volatile long first = -1, lastTimestamp = Long.MIN_VALUE;
        volatile int frames;
        void update(long timestamp) {
            if (timestamp == lastTimestamp || timestamp <= 0) return;
            lastTimestamp = timestamp;
            if (first < 0) first = SystemClock.elapsedRealtime() - start;
            frames++;
        }
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        journal=new PilotJournal(this);
        // A fresh run is explicit from the launcher; preserve prior report until
        // this point. The watchdog lives outside the worker and UI threads.
        boolean resumeRequested=getIntent().getBooleanExtra("resume",false);
        JSONObject previous=resumeRequested?journal.readPrevious():null;
        if(resumeRequested&&previous==null){finish();return;}
        if(!resumeRequested)journal.events().delete();
        journal.stage("WAITING_FOR_SURFACE",15_000);
        try { journal.snapshot(previous!=null?previous:new JSONObject().put("result","IN_PROGRESS").put("stage","WAITING_FOR_SURFACE").put("sourceSha",BuildConfig.SOURCE_SHA).put("device",android.os.Build.FINGERPRINT)); }
        catch(Exception ignored){}
        new Thread(()->{
            while(!journal.finished){
                if(journal.stopIfExpired(SystemClock.elapsedRealtime())){
                    android.os.Process.killProcess(android.os.Process.myPid());
                    return;
                }
                SystemClock.sleep(200);
            }
        },"pilot-watchdog").start();
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        TextureView video = new TextureView(this);
        root.addView(video, new FrameLayout.LayoutParams(-1,-1));
        status = new TextView(this);
        status.setTextColor(android.graphics.Color.WHITE);
        status.setBackgroundColor(0x99000000);
        status.setText("Preparing synthetic A/B pilot");
        android.widget.LinearLayout chrome=new android.widget.LinearLayout(this);
        chrome.setOrientation(android.widget.LinearLayout.VERTICAL);
        chrome.addView(status,new android.widget.LinearLayout.LayoutParams(-1,-2));
        shareReport=new android.widget.Button(this);
        shareReport.setText("Share benchmark report");
        shareReport.setEnabled(false);
        chrome.addView(shareReport,new android.widget.LinearLayout.LayoutParams(-2,-2));
        android.widget.Button stop=new android.widget.Button(this);
        stop.setText("Stop benchmark");
        stop.setOnClickListener(v->{
            if(!journal.finished){journal.abort("USER_STOP");android.os.Process.killProcess(android.os.Process.myPid());}
            else finish();
        });
        chrome.addView(stop,new android.widget.LinearLayout.LayoutParams(-2,-2));
        root.addView(chrome,new FrameLayout.LayoutParams(-1,-2));
        setContentView(root);
        video.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture texture,int width,int height) {
                if (started) return;
                started = true;
                texture.setDefaultBufferSize(320,180);
                surface = new Surface(texture);
                final Surface output = surface;
                new Thread(() -> campaign(output,previous), "a21-player-pilot").start();
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture,int w,int h) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                destroyed = true;
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {
                Observation observation = current;
                if (observation != null) observation.update(texture.getTimestamp());
            }
        });
    }
    private static String hardwareCodec(String expectedMime) {
        for (MediaCodecInfo codec : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (codec.isEncoder() || !codec.isHardwareAccelerated() || codec.getName().endsWith(".secure")) continue;
            for (String mime:codec.getSupportedTypes()) if (mime.equalsIgnoreCase(expectedMime)) return codec.getName();
        }
        return null;
    }
    private <T> T onMain(java.util.concurrent.Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        if (!main.post(task)) throw new IllegalStateException("UI dispatcher unavailable");
        try { return task.get(5,TimeUnit.SECONDS); }
        catch (java.util.concurrent.TimeoutException failure) { task.cancel(false); throw failure; }
    }
    private void campaign(Surface output,JSONObject previous) {
        boolean forceRetire=false;
        boolean preservePrevious=previous!=null;
        JSONArray results = new JSONArray();
        JSONObject report = new JSONObject();
        try {
            journal.stage("FIXTURE_SETUP",20_000);
            report.put("device",android.os.Build.FINGERPRINT)
                .put("sdk",android.os.Build.VERSION.SDK_INT)
                .put("abi",android.os.Build.SUPPORTED_ABIS[0])
                .put("apkSha256",hashApk())
                .put("sourceSha",BuildConfig.SOURCE_SHA)
                .put("processPid",android.os.Process.myPid())
                .put("scope","SYNTHETIC_AVC_AND_HEVC_VIDEO_ONLY_TEXTURE_UPDATE")
                .put("physicalPresentation","UNVERIFIED").put("promotion","NONE");
            if(previous!=null&&!PilotResume.sameIdentity(previous,report)){
                preservePrevious=true;
                throw new IllegalStateException("Resume identity mismatch; previous report preserved");
            }
            preservePrevious=false;
            JSONArray resumedPairs=new JSONArray();
            report.put("resumedPairs",resumedPairs);
            JSONArray unavailable = new JSONArray();
            report.put("unavailableFixtures",unavailable);
            for (String fixtureName : new String[]{"single-feed-motion.mp4","synthetic-hevc-50fps.mp4"}) {
            journal.stage("OPEN_FIXTURE "+fixtureName,20_000);
            String expectedMime = fixtureName.equals("single-feed-motion.mp4") ? "video/avc" : "video/hevc";
            int expectedFrames = expectedMime.equals("video/avc") ? 40 : 200;
            String codec = hardwareCodec(expectedMime);
            if (codec == null) { unavailable.put(expectedMime); continue; }
            File fixture = new File(getCacheDir(),fixtureName);
            byte[] bytes;
            try (InputStream source = getAssets().open(fixtureName);
                 ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[8192];
                for (int n; (n=source.read(chunk))!=-1;) {
                    if (buffer.size()+n>2_000_000) throw new IllegalStateException("Synthetic fixture too large");
                    buffer.write(chunk,0,n);
                }
                bytes=buffer.toByteArray();
            }
            try (FileOutputStream target = new FileOutputStream(fixture)) { target.write(bytes); }
            StringBuilder sha = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) sha.append(String.format("%02x",b&255));

            boolean[] order = {false,true,true,false,false,true};
            for(int armIndex=0;armIndex<order.length;armIndex++){
                boolean nativeArm=order[armIndex];
                if(previous!=null&&armIndex%2==0){
                    JSONArray priorPair=PilotResume.pair(previous,fixtureName,sha.toString(),codec,armIndex/2,nativeArm);
                    if(priorPair!=null){
                        for(int j=0;j<2;j++)results.put(priorPair.getJSONObject(j));
                        resumedPairs.put(new JSONObject().put("fixture",fixtureName).put("pairIndex",armIndex/2)
                            .put("originProcessPid",priorPair.getJSONObject(0).optInt("originProcessPid")));
                        report.put("result","IN_PROGRESS").put("arms",results);
                        journal.snapshot(report);
                        journal.event("RESUMED_MATCHED_PAIR "+fixtureName+" pair="+(armIndex/2));
                        armIndex++;
                        continue;
                    }
                }
                journal.stage((nativeArm?"RUST":"MEDIA3")+" ARM "+(results.length()+1)+" "+fixtureName,35_000);
                report.put("result","IN_PROGRESS").put("arms",results).put("activeArm",nativeArm?"B_RUST_NDK":"A_MEDIA3").put("activeFixture",fixtureName);
                journal.snapshot(report);
                if (destroyed || !output.isValid()) throw new IllegalStateException("Surface unavailable");
                Thread.sleep(300); // settle callbacks from previously released decoder
                onMain(() -> { status.setText("Arm "+(results.length()+1)+" of 12 · "+(nativeArm?"B: Rust NDK":"A: Media3")+" · "+fixtureName); return null; });
                Observation observation = new Observation();
                current = observation;
                long cpuStart=android.os.Process.getElapsedCpuTime();
                JSONObject row=new JSONObject().put("arm",nativeArm?"B_RUST_NDK":"A_MEDIA3")
                    .put("fixture",fixtureName).put("fixtureSha256",sha.toString())
                    .put("pairIndex",armIndex/2).put("originProcessPid",android.os.Process.myPid())
                    .put("mime",expectedMime).put("codecRequested",codec)
                    .put("expectedFrames",expectedFrames).put("thermalStart",thermal())
                    .put("pssBeforeKiB",pss());
                try {
                    if (nativeArm) {
                        // ParcelFileDescriptor supplies an owned descriptive handle; native does not close it.
                        long[] nativeResult;
                        try (android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(fixture,
                                android.os.ParcelFileDescriptor.MODE_READ_ONLY)) {
                            nativeResult=nativePlay(fd.getFd(),fixture.length(),output,codec,journal.events().getAbsolutePath());
                        }
                        if (nativeResult==null || nativeResult.length!=4 || nativeResult[0]!=0)
                            throw new IllegalStateException("Native arm failed: "+java.util.Arrays.toString(nativeResult));
                        row.put("firstReleaseRequestMs",nativeResult[1]).put("nativeReleasedFrames",nativeResult[2])
                            .put("nativeElapsedMs",nativeResult[3]).put("codecActual",codec)
                            .put("decodedOutputCount",nativeResult[2]);
                    } else media3(fixture,output,codec,expectedMime,row);
                    row.put("result",observation.first>=0 && observation.frames >= expectedFrames*9/10 &&
                        row.optLong("decodedOutputCount",-1)>=expectedFrames*9/10 &&
                        codec.equals(row.optString("codecActual"))
                        ? "OBSERVED" : "UNVERIFIED_TEXTURE_OR_CODEC");
                } catch (Exception failure) {
                    row.put("result","FAILED").put("reason",failure.getClass().getSimpleName()+": "+failure.getMessage());
                    throw failure; // do not start a new decoder after any unconfirmed failure/retirement
                } finally {
                    current=null;
                    row.put("firstTextureUpdateMs",observation.first).put("textureUpdates",observation.frames)
                        .put("processCpuMs",android.os.Process.getElapsedCpuTime()-cpuStart)
                        .put("elapsedMs",SystemClock.elapsedRealtime()-observation.start)
                        .put("thermalEnd",thermal()).put("pssAfterKiB",pss());
                    results.put(row);
                    journal.snapshot(report);
                    journal.event("ARM_COMPLETE "+row.optString("result"));
                }
            }
            }
            JSONArray pairs=PilotComparison.compare(results);
            report.put("pairs",pairs);
            boolean complete=unavailable.length()==0 && pairs.length()==6;
            for (int i=0;i<pairs.length();i++) complete &= "MATCHED_SCREEN_ONLY".equals(pairs.getJSONObject(i).optString("status"));
            report.put("result",complete?"COMPLETE_SCREEN_ONLY":"INCOMPLETE_OR_UNQUALIFIED");
        } catch (Throwable failure) {
            forceRetire=true;
            try { report.put("result","INCOMPLETE").put("reason",failure.toString()); } catch (Exception ignored) {}
        } finally {
            try {
                if(preservePrevious){
                    journal.abort("RESUME_IDENTITY_MISMATCH");
                    android.os.Process.killProcess(android.os.Process.myPid());
                    return;
                }
                report.put("arms",results);
                journal.snapshot(report);
                if(forceRetire){journal.abort("CAMPAIGN_FAILED_RETIRE_WORKER");android.os.Process.killProcess(android.os.Process.myPid());return;}
                journal.stage("SURFACE_RELEASE",10_000);
                output.release();
                journal.complete(report);
                String json=report.toString(2);
                try(FileOutputStream file=openFileOutput("player-pilot.json",MODE_PRIVATE)) { file.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
                Log.i(TAG,json);
                main.post(() -> {
                    if(destroyed)return;
                    status.setText("Pilot finished: "+report.optString("result"));
                    shareReport.setOnClickListener(view -> {
                        android.content.Intent intent=new android.content.Intent(android.content.Intent.ACTION_SEND);
                        intent.setType("text/plain");
                        intent.putExtra(android.content.Intent.EXTRA_SUBJECT,"GrandVisor A2.1 player pilot");
                        intent.putExtra(android.content.Intent.EXTRA_TEXT,json);
                        startActivity(android.content.Intent.createChooser(intent,"Export benchmark report"));
                    });
                    shareReport.setEnabled(true);
                });
            } catch (Exception failure) { Log.e(TAG,"Report failure",failure); }
        }
    }
    private void media3(File fixture,Surface output,String codec,String expectedMime,JSONObject row) throws Exception {
        CountDownLatch completed=new CountDownLatch(1);
        PlaybackException[] error={null};
        long[] first={-1};
        String[] actualCodec={null};
        long start=SystemClock.elapsedRealtime();
        journal.stage("MEDIA3_CREATE_CONFIGURE_PREPARE",15_000);
        ExoPlayer player=onMain(() -> {
            DefaultRenderersFactory factory=new DefaultRenderersFactory(this).setMediaCodecSelector((mime,secure,tunnel) -> {
                ArrayList<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> list=new ArrayList<>();
                if (!secure && !tunnel && mime.equals(expectedMime))
                    for (var info:MediaCodecSelector.DEFAULT.getDecoderInfos(mime,false,false)) if (info.name.equals(codec)) list.add(info);
                return list;
            });
            ExoPlayer p=new ExoPlayer.Builder(this,factory).build();
            try {
                p.addAnalyticsListener(new androidx.media3.exoplayer.analytics.AnalyticsListener() {
                    @Override public void onVideoDecoderInitialized(EventTime time,String decoderName,long initializedTimestampMs,long initializationDurationMs) {
                        actualCodec[0]=decoderName;
                    }
                });
                p.addListener(new Player.Listener() {
                    @Override public void onRenderedFirstFrame() { if(first[0]<0)first[0]=SystemClock.elapsedRealtime()-start; }
                    @Override public void onPlaybackStateChanged(int state) { if(state==Player.STATE_ENDED)completed.countDown(); }
                    @Override public void onPlayerError(PlaybackException e) { error[0]=e; completed.countDown(); }
                });
                p.setVideoSurface(output);
                p.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(fixture)));
                p.prepare(); p.play();
                return p;
            } catch (RuntimeException e) { p.release(); throw e; }
        });
        try {
            journal.stage("MEDIA3_DECODE",20_000);
            if (!completed.await(15,TimeUnit.SECONDS)) throw new IllegalStateException("Media3 completion timeout");
            if (error[0]!=null) throw error[0];
            row.put("firstRenderedCallbackMs",first[0])
                .put("codecActual",actualCodec[0])
                .put("decodedOutputCount",onMain(() -> {
                    var counters=player.getVideoDecoderCounters();
                    if(counters==null)return -1;
                    counters.ensureUpdated();
                    return counters.renderedOutputBufferCount;
                }));
        } finally { journal.stage("MEDIA3_RELEASE",10_000); onMain(() -> { player.release(); return null; }); }
    }
    private String hashApk() throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new java.io.FileInputStream(getApplicationInfo().sourceDir)){
            byte[] bytes=new byte[65536];int n;
            while((n=in.read(bytes))!=-1)digest.update(bytes,0,n);
        }
        StringBuilder text=new StringBuilder();
        for(byte b:digest.digest())text.append(String.format("%02x",b&255));
        return text.toString();
    }
    private int thermal() {
        android.os.PowerManager power=getSystemService(android.os.PowerManager.class);
        return power==null?-1:power.getCurrentThermalStatus();
    }
    private static int pss() {
        android.os.Debug.MemoryInfo memory=new android.os.Debug.MemoryInfo();
        android.os.Debug.getMemoryInfo(memory);
        return memory.getTotalPss();
    }
    @Override public void onDestroy() {
        destroyed=true;
        if(journal!=null&&!journal.finished){journal.abort("PLAYBACK_ACTIVITY_DESTROYED");android.os.Process.killProcess(android.os.Process.myPid());}
        super.onDestroy();
    }
}
