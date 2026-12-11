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
    private static native long[] nativePlay(int fd, long length, Surface surface, String codec);
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean destroyed;
    private boolean started;
    private Surface surface;
    private TextView status;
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
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        TextureView video = new TextureView(this);
        root.addView(video, new FrameLayout.LayoutParams(-1,-1));
        status = new TextView(this);
        status.setTextColor(android.graphics.Color.WHITE);
        status.setBackgroundColor(0x99000000);
        status.setText("Preparing synthetic A/B pilot");
        root.addView(status,new FrameLayout.LayoutParams(-1,-2));
        setContentView(root);
        video.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture texture,int width,int height) {
                if (started) return;
                started = true;
                texture.setDefaultBufferSize(320,180);
                surface = new Surface(texture);
                final Surface output = surface;
                new Thread(() -> campaign(output), "a21-player-pilot").start();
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
    private void campaign(Surface output) {
        JSONArray results = new JSONArray();
        JSONObject report = new JSONObject();
        try {
            report.put("device",android.os.Build.FINGERPRINT)
                .put("scope","SYNTHETIC_AVC_AND_HEVC_VIDEO_ONLY_TEXTURE_UPDATE")
                .put("physicalPresentation","UNVERIFIED").put("promotion","NONE");
            JSONArray unavailable = new JSONArray();
            report.put("unavailableFixtures",unavailable);
            for (String fixtureName : new String[]{"single-feed-motion.mp4","synthetic-hevc-50fps.mp4"}) {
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
            for (boolean nativeArm:order) {
                if (destroyed || !output.isValid()) throw new IllegalStateException("Surface unavailable");
                Thread.sleep(300); // settle callbacks from previously released decoder
                onMain(() -> { status.setText(nativeArm?"B: Rust NDK":"A: Media3"); return null; });
                Observation observation = new Observation();
                current = observation;
                long cpuStart=android.os.Process.getElapsedCpuTime();
                JSONObject row=new JSONObject().put("arm",nativeArm?"B_RUST_NDK":"A_MEDIA3")
                    .put("fixture",fixtureName).put("fixtureSha256",sha.toString())
                    .put("mime",expectedMime).put("codecRequested",codec)
                    .put("expectedFrames",expectedFrames).put("thermalStart",thermal())
                    .put("pssBeforeKiB",pss());
                try {
                    if (nativeArm) {
                        // ParcelFileDescriptor supplies an owned descriptive handle; native does not close it.
                        long[] nativeResult;
                        try (android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(fixture,
                                android.os.ParcelFileDescriptor.MODE_READ_ONLY)) {
                            nativeResult=nativePlay(fd.getFd(),fixture.length(),output,codec);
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
                }
            }
            }
            JSONArray pairs=compare(results);
            report.put("pairs",pairs);
            boolean complete=unavailable.length()==0 && pairs.length()==6;
            for (int i=0;i<pairs.length();i++) complete &= "MATCHED_SCREEN_ONLY".equals(pairs.getJSONObject(i).optString("status"));
            report.put("result",complete?"COMPLETE_SCREEN_ONLY":"INCOMPLETE_OR_UNQUALIFIED");
        } catch (Throwable failure) {
            try { report.put("result","INCOMPLETE").put("reason",failure.toString()); } catch (Exception ignored) {}
        } finally {
            try {
                report.put("arms",results);
                String json=report.toString(2);
                try(FileOutputStream file=openFileOutput("player-pilot.json",MODE_PRIVATE)) { file.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
                Log.i(TAG,json);
                main.post(() -> status.setText("Pilot finished: "+report.optString("result")+" — export player-pilot.json"));
            } catch (Exception failure) { Log.e(TAG,"Report failure",failure); }
            output.release();
        }
    }
    private void media3(File fixture,Surface output,String codec,String expectedMime,JSONObject row) throws Exception {
        CountDownLatch completed=new CountDownLatch(1);
        PlaybackException[] error={null};
        long[] first={-1};
        String[] actualCodec={null};
        long start=SystemClock.elapsedRealtime();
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
        } finally { onMain(() -> { player.release(); return null; }); }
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
    /** Balanced consecutive pairs only; never claim a score for unmatched,
     * failed, under-rendered or thermally changed arms. */
    static JSONArray compare(JSONArray rows) throws Exception {
        JSONArray result=new JSONArray();
        for(int i=0;i+1<rows.length();i+=2) {
            JSONObject left=rows.getJSONObject(i), right=rows.getJSONObject(i+1);
            JSONObject a="A_MEDIA3".equals(left.optString("arm"))?left:right;
            JSONObject b=a==left?right:left;
            boolean qualified="A_MEDIA3".equals(a.optString("arm")) &&
                "B_RUST_NDK".equals(b.optString("arm")) &&
                "OBSERVED".equals(a.optString("result")) && "OBSERVED".equals(b.optString("result")) &&
                a.getString("fixtureSha256").equals(b.getString("fixtureSha256")) &&
                a.getString("codecActual").equals(b.getString("codecActual")) &&
                a.optInt("thermalStart",-1)>=0 &&
                a.optInt("thermalStart") == a.optInt("thermalEnd") &&
                a.optInt("thermalStart") == b.optInt("thermalStart") &&
                b.optInt("thermalStart") == b.optInt("thermalEnd") &&
                a.optLong("elapsedMs")>0 && b.optLong("elapsedMs")>0;
            JSONObject pair=new JSONObject().put("fixture",left.optString("fixture"))
                .put("status",qualified?"MATCHED_SCREEN_ONLY":"UNVERIFIED")
                .put("physicalPresentation","UNVERIFIED");
            if(qualified)pair.put("firstTextureUpdateDeltaMs",b.getLong("firstTextureUpdateMs")-a.getLong("firstTextureUpdateMs"))
                .put("cpuPercentagePointDelta",100d*b.getLong("processCpuMs")/b.getLong("elapsedMs")-
                    100d*a.getLong("processCpuMs")/a.getLong("elapsedMs"));
            result.put(pair);
        }
        return result;
    }
    @Override public void onDestroy() {
        destroyed=true;
        super.onDestroy();
    }
}
