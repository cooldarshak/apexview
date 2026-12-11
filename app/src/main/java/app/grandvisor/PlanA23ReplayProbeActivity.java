package app.grandvisor;

import android.app.Activity;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.Keep;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Actual bounded clear-replay video sample, same encoded frames and codec
 * on sequential Media3 and Rust NDK arms. No streaming/audio/DRM authority. */
@Keep @androidx.annotation.OptIn(markerClass=UnstableApi.class)
public final class PlanA23ReplayProbeActivity extends Activity {
    private static native long[] nativePlay(int fd,long length,Surface surface,String codec,String logPath);
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicBoolean finished=new AtomicBoolean();
    private volatile long deadline;
    private volatile String stage="SETUP";
    private volatile Observation current;
    private File raw,normalized,events,reportFile;
    private TextView status;
    private String snapshot="{}";
    private boolean started,admitted;
    private static class Observation {
        final long start=SystemClock.elapsedRealtime();
        volatile long first=-1,last=Long.MIN_VALUE;
        volatile int frames;
        void update(long timestamp){
            if(timestamp<=0||timestamp==last)return;
            last=timestamp;if(first<0)first=SystemClock.elapsedRealtime()-start;frames++;
        }
    }
    private synchronized void checkpoint(JSONObject report) throws Exception{
        if(finished.get())return;
        snapshot=report.toString();
        android.util.AtomicFile file=new android.util.AtomicFile(reportFile);
        FileOutputStream out=file.startWrite();
        try{out.write(snapshot.getBytes(java.nio.charset.StandardCharsets.UTF_8));file.finishWrite(out);}
        catch(Exception e){file.failWrite(out);throw e;}
    }
    private void phase(String name,long budget){
        stage=name;deadline=SystemClock.elapsedRealtime()+budget;
        main.post(()->{if(!finished.get())status.setText(name);});
        try(FileOutputStream out=new FileOutputStream(events,true)){
            out.write((SystemClock.elapsedRealtime()+" "+name+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }catch(Exception ignored){}
    }
    private <T>T onMain(Callable<T> f)throws Exception{
        FutureTask<T> task=new FutureTask<>(f);
        if(!main.post(task))throw new IOException("Main dispatcher unavailable");
        try{return task.get(8,TimeUnit.SECONDS);}
        catch(TimeoutException failure){task.cancel(false);throw failure;}
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        String token=getIntent().getStringExtra("token");
        String codec=getIntent().getStringExtra("codec");
        if(token==null||!token.matches("[0-9a-f-]{36}")||codec==null||codec.isEmpty()){finish();return;}
        raw=new File(getCacheDir(),"a23-"+token+".fmp4");
        normalized=new File(getCacheDir(),"a23-"+token+".mp4");
        events=new File(getFilesDir(),"a23-"+token+"-events.log");
        reportFile=new File(getFilesDir(),"a23-last.json");
        if(!raw.isFile()||raw.length()>32_000_000){finish();return;}
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root=new FrameLayout(this);
        TextureView video=new TextureView(this);root.addView(video,new FrameLayout.LayoutParams(-1,-1));
        status=new TextView(this);status.setTextColor(-1);status.setBackgroundColor(0xcc000000);
        android.widget.LinearLayout chrome=new android.widget.LinearLayout(this);chrome.setOrientation(android.widget.LinearLayout.VERTICAL);
        chrome.addView(status);android.widget.Button stop=new android.widget.Button(this);stop.setText("Stop replay A/B test");
        stop.setOnClickListener(v->abort("USER_STOP"));chrome.addView(stop);
        root.addView(chrome,new FrameLayout.LayoutParams(-1,-2));
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets safe=i.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom);return android.view.WindowInsets.CONSUMED;
        });
        try{
            checkpoint(new JSONObject().put("result","IN_PROGRESS").put("scope","ACTUAL_CLEAR_REPLAY_ENCODED_VIDEO_SAMPLE_ONLY")
                .put("token",token).put("sourceSha",BuildConfig.SOURCE_SHA).put("device",android.os.Build.FINGERPRINT)
                .put("requestedCodec",codec).put("feedCount",getIntent().getIntExtra("feedCount",-1))
                .put("replayPositionMs",getIntent().getLongExtra("replayPositionMs",-1)).put("group",getIntent().getIntExtra("group",-1))
                .put("physicalPresentation","UNVERIFIED").put("promotion","NONE"));
        }catch(Exception e){raw.delete();finish();return;}
        admitted=true;phase("Waiting for output surface",15000);
        new Thread(()->{while(!finished.get()){
            if(SystemClock.elapsedRealtime()>=deadline){abort("WATCHDOG_TIMEOUT");return;}
            SystemClock.sleep(150);
        }},"a23-watchdog").start();
        video.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
            public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){
                if(started)return;started=true;Surface surface=new Surface(t);
                new Thread(()->campaign(surface,codec),"a23-replay-compare").start();
            }
            public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
            public boolean onSurfaceTextureDestroyed(SurfaceTexture t){if(!finished.get())abort("SURFACE_DESTROYED");return true;}
            public void onSurfaceTextureUpdated(SurfaceTexture t){Observation o=current;if(o!=null)o.update(t.getTimestamp());}
        });
        setContentView(root);root.requestApplyInsets();
    }
    /** Remux exact clear samples to a zero-time local MP4. Never decrypt,
     * transcode or store the replay outside private temporary cache. */
    private int normalize()throws Exception{
        MediaExtractor ex=new MediaExtractor();MediaMuxer mux=null;boolean begun=false;
        try{
            ex.setDataSource(raw.getAbsolutePath());
            if(ex.getTrackCount()!=1)throw new IOException("Expected video-only composed sample");
            MediaFormat format=ex.getTrackFormat(0);
            if(!"video/hevc".equals(format.getString(MediaFormat.KEY_MIME)))throw new IOException("Not clear HEVC video");
            if(format.containsKey("drm-init-data"))throw new IOException("Protected sample not admitted");
            ex.selectTrack(0);
            mux=new MediaMuxer(normalized.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int track=mux.addTrack(format);mux.start();begun=true;
            ByteBuffer buffer=ByteBuffer.allocateDirect(8_000_000);
            long origin=-1;int count=0;
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            for(;;){
                int flags=ex.getSampleFlags();long time=ex.getSampleTime();
                if(time<0)break;
                if((flags&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)throw new IOException("Encrypted sample rejected");
                if(count==0&&(flags&MediaExtractor.SAMPLE_FLAG_SYNC)==0)throw new IOException("Source fragment lacks sync sample");
                if(origin<0)origin=time;
                long relative=time-origin;if(relative<0||relative>10_000_000)throw new IOException("Sample time outside bounded window");
                buffer.clear();int size=ex.readSampleData(buffer,0);
                if(size<=0||size>buffer.capacity())throw new IOException("Invalid sample size");
                info.set(0,size,relative,(flags&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);
                mux.writeSampleData(track,buffer,info);count++;
                if(count>1200||normalized.length()>32_000_000)throw new IOException("Sample budget exceeded");
                if(!ex.advance())break;
            }
            mux.stop();begun=false;
            if(count<10||normalized.length()>32_000_000)throw new IOException("Incomplete sample");
            return count;
        }finally{ex.release();if(mux!=null){if(begun)try{mux.stop();}catch(Exception ignored){}mux.release();}}
    }
    private void campaign(Surface surface,String codec){
        try{
            phase("Preparing actual clear replay sample",20000);
            System.loadLibrary("pitwall_g0");
            int count=normalize();raw.delete();
            JSONObject report=new JSONObject(snapshot).put("apkSha256",sha(new File(getApplicationInfo().sourceDir))).put("sampleFrames",count)
                .put("sampleBytes",normalized.length()).put("sampleSha256",sha(normalized));
            JSONArray rows=new JSONArray();report.put("arms",rows);
            boolean[] order={false,true,true,false,false,true};
            for(int i=0;i<order.length;i++){
                boolean rust=order[i];phase("Arm "+(i+1)+"/6 "+(rust?"Rust NDK":"Media3"),35000);
                report.put("activeArm",i+1);checkpoint(report);
                Thread.sleep(300);
                Observation obs=new Observation();current=obs;
                long cpu=android.os.Process.getElapsedCpuTime();
                int thermal=thermal();long pssBefore=android.os.Debug.getPss();long decoded;String actual;long firstRelease=-1;
                if(rust){
                    long[] r;
                    try(android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(normalized,android.os.ParcelFileDescriptor.MODE_READ_ONLY)){
                        r=nativePlay(fd.getFd(),normalized.length(),surface,codec,events.getAbsolutePath());
                    }
                    if(r==null||r.length!=4||r[0]!=0)throw new IOException("Rust decoder failed "+java.util.Arrays.toString(r));
                    decoded=r[2];actual=codec;firstRelease=r[1];
                }else{
                    JSONObject result=media3(surface,codec);decoded=result.getLong("decoded");actual=result.optString("actual");
                }
                current=null;
                rows.put(new JSONObject().put("arm",rust?"RUST_NDK":"MEDIA3").put("codecActual",actual)
                    .put("decodedFrames",decoded).put("textureUpdates",obs.frames).put("firstTextureUpdateMs",obs.first)
                    .put("elapsedMs",SystemClock.elapsedRealtime()-obs.start)
                    .put("processCpuMs",android.os.Process.getElapsedCpuTime()-cpu)
                    .put("thermalStart",thermal).put("thermalEnd",thermal())
                    .put("pssBeforeKiB",pssBefore).put("pssAfterKiB",android.os.Debug.getPss()).put("nativeFirstReleaseRequestMs",firstRelease)
                    .put("result",codec.equals(actual)&&obs.first>=0&&decoded>=count*9/10&&obs.frames>=count*9/10?"OBSERVED":"UNVERIFIED"));
                checkpoint(report);
            }
            JSONArray pairs=new JSONArray();
            for(int i=0;i<rows.length();i+=2){
                JSONObject x=rows.getJSONObject(i),y=rows.getJSONObject(i+1);
                JSONObject a=x.optString("arm").equals("MEDIA3")?x:y,b=a==x?y:x;
                boolean matched=a.optString("result").equals("OBSERVED")&&b.optString("result").equals("OBSERVED")&&
                    a.optInt("thermalStart",-1)>=0&&a.optInt("thermalStart")==a.optInt("thermalEnd")&&
                    a.optInt("thermalStart")==b.optInt("thermalStart")&&b.optInt("thermalStart")==b.optInt("thermalEnd");
                JSONObject pair=new JSONObject().put("status",matched?"MATCHED_SCREEN_ONLY":"UNVERIFIED");
                if(matched)pair.put("firstTextureUpdateDeltaMs",b.getLong("firstTextureUpdateMs")-a.getLong("firstTextureUpdateMs"))
                    .put("cpuPercentagePointDelta",100.0*b.getLong("processCpuMs")/b.getLong("elapsedMs")-
                        100.0*a.getLong("processCpuMs")/a.getLong("elapsedMs"));
                pairs.put(pair);
            }
            boolean qualified=true;for(int i=0;i<pairs.length();i++)qualified&=pairs.getJSONObject(i).optString("status").equals("MATCHED_SCREEN_ONLY");
            report.put("pairs",pairs).put("result",qualified?"COMPLETE_SCREEN_ONLY":"COMPLETE_WITH_UNVERIFIED_PAIRS");
            phase("Retiring output",10000);surface.release();checkpoint(report);
            if(finished.compareAndSet(false,true)){cleanup();
                new Thread(()->{SystemClock.sleep(10_000);if(!isFinishing())android.os.Process.killProcess(android.os.Process.myPid());},"a23-export-watchdog").start();
                exportReport();main.post(()->{
                finish();
            });}
        }catch(Throwable error){abort(error.getClass().getSimpleName()+": "+String.valueOf(error.getMessage()));}
    }
    private JSONObject media3(Surface surface,String codec)throws Exception{
        CountDownLatch ended=new CountDownLatch(1);String[] actual={""};PlaybackException[] error={null};
        ExoPlayer player=onMain(()->{
            DefaultRenderersFactory factory=new DefaultRenderersFactory(this).setMediaCodecSelector((mime,secure,tunnel)->{
                ArrayList<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> list=new ArrayList<>();
                if(!secure&&!tunnel&&"video/hevc".equals(mime))for(var info:MediaCodecSelector.DEFAULT.getDecoderInfos(mime,false,false))
                    if(info.name.equals(codec))list.add(info);
                return list;
            });
            ExoPlayer p=new ExoPlayer.Builder(this,factory).build();
            try{
                p.addAnalyticsListener(new androidx.media3.exoplayer.analytics.AnalyticsListener(){
                    public void onVideoDecoderInitialized(EventTime t,String n,long i,long d){actual[0]=n;}
                });
                p.addListener(new Player.Listener(){
                    public void onPlaybackStateChanged(int s){if(s==Player.STATE_ENDED)ended.countDown();}
                    public void onPlayerError(PlaybackException e){error[0]=e;ended.countDown();}
                });
                p.setVideoSurface(surface);p.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(normalized)));p.prepare();p.play();return p;
            }catch(RuntimeException e){p.release();throw e;}
        });
        try{
            if(!ended.await(18,TimeUnit.SECONDS))throw new IOException("Media3 timeout");if(error[0]!=null)throw error[0];
            return onMain(()->{var counters=player.getVideoDecoderCounters();if(counters==null)throw new IOException("No decoder counters");
                counters.ensureUpdated();return new JSONObject().put("decoded",counters.renderedOutputBufferCount).put("actual",actual[0]);});
        }finally{onMain(()->{player.release();return null;});}
    }
    private int thermal(){android.os.PowerManager p=getSystemService(android.os.PowerManager.class);return p==null?-1:p.getCurrentThermalStatus();}
    private static String sha(File file)throws Exception{
        java.security.MessageDigest d=java.security.MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){byte[] b=new byte[65536];for(int n;(n=in.read(b))!=-1;)d.update(b,0,n);}
        StringBuilder out=new StringBuilder();for(byte b:d.digest())out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return out.toString();
    }
    private synchronized void abort(String reason){
        if(!finished.compareAndSet(false,true))return;
        try{
            JSONObject partial=new JSONObject(snapshot).put("result","INCOMPLETE").put("reason",reason).put("lastStage",stage);
            android.util.AtomicFile file=new android.util.AtomicFile(reportFile);FileOutputStream out=file.startWrite();
            try{out.write(partial.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));file.finishWrite(out);}
            catch(Exception e){file.failWrite(out);}
        }catch(Exception ignored){}
        cleanup();
        new Thread(()->{SystemClock.sleep(3000);android.os.Process.killProcess(android.os.Process.myPid());},"a23-hard-stop").start();
        exportReport();android.os.Process.killProcess(android.os.Process.myPid());
    }
    private void cleanup(){if(raw!=null)raw.delete();if(normalized!=null)normalized.delete();}
    private void exportReport(){
        try{
            android.content.ContentValues v=new android.content.ContentValues();
            v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,"GrandVisor-A23-player-"+SystemClock.elapsedRealtime()+".zip");
            v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"application/zip");v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,"Download/Pitwall/Benchmark/PlanR/");
            v.put(android.provider.MediaStore.MediaColumns.IS_PENDING,1);
            android.net.Uri uri=getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);
            if(uri==null)return;
            try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(getContentResolver().openOutputStream(uri))){
                for(File file:new File[]{reportFile,events})if(file.isFile()){
                    zip.putNextEntry(new java.util.zip.ZipEntry(file.equals(reportFile)?"summary.json":"events.log"));
                    try(InputStream in=new FileInputStream(file)){byte[] b=new byte[8192];for(int n;(n=in.read(b))!=-1;)zip.write(b,0,n);}zip.closeEntry();
                }
            }catch(Exception e){getContentResolver().delete(uri,null,null);return;}
            android.content.ContentValues ready=new android.content.ContentValues();ready.put(android.provider.MediaStore.MediaColumns.IS_PENDING,0);getContentResolver().update(uri,ready,null,null);
        }catch(Exception ignored){}
    }
    @Override protected void onDestroy(){if(admitted&&!finished.get())abort("ACTIVITY_DESTROYED");super.onDestroy();}
}
