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
    private static native long[] nativeSeek(int fd,long length,Surface surface,String codec,String logPath,long durationUs);
    private static native long[] nativeHttp(int fd,long length,Surface surface,String codec,String logPath,String url);
    private long sampleDurationUs;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicBoolean finished=new AtomicBoolean();
    private volatile long deadline;
    private volatile String stage="SETUP";
    private volatile Observation current;
    private volatile int armThermal;
    private volatile boolean thermalChanged;
    private android.os.PowerManager power;
    private android.os.PowerManager.OnThermalStatusChangedListener thermalListener;
    private File raw,normalized,extraRaw,extraNormalized,events,reportFile;
    private TextView status;
    private String snapshot="{}";
    private boolean started,admitted;
    private static class Observation {
        final long start=SystemClock.elapsedRealtime();
        volatile long first=-1,last=Long.MIN_VALUE;
        volatile long lastUpdateMs=-1, maxTextureUpdateGapMs;
        volatile int frames;
        void update(long timestamp){
            if(timestamp<=0||timestamp==last)return;
            long now=SystemClock.elapsedRealtime();
            last=timestamp;
            if(first<0)first=now-start;
            if(lastUpdateMs>=0)maxTextureUpdateGapMs=Math.max(maxTextureUpdateGapMs,now-lastUpdateMs);
            lastUpdateMs=now;
            frames++;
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
        extraRaw=new File(getCacheDir(),"a23-"+token+"-extra.fmp4");
        extraNormalized=new File(getCacheDir(),"a23-"+token+"-extra.mp4");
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
        power=getSystemService(android.os.PowerManager.class);
        if(power!=null){
            thermalListener=value->{if(current!=null&&value!=armThermal)thermalChanged=true;};
            power.addThermalStatusListener(thermalListener);
        }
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
    private int normalize(File input,File output)throws Exception{
        sampleDurationUs=0;
        MediaExtractor ex=new MediaExtractor();MediaMuxer mux=null;boolean begun=false;
        try{
            ex.setDataSource(input.getAbsolutePath());
            if(ex.getTrackCount()!=1)throw new IOException("Expected video-only composed sample");
            MediaFormat format=ex.getTrackFormat(0);
            if(!"video/hevc".equals(format.getString(MediaFormat.KEY_MIME)))throw new IOException("Not clear HEVC video");
            if(format.containsKey("drm-init-data"))throw new IOException("Protected sample not admitted");
            ex.selectTrack(0);
            mux=new MediaMuxer(output.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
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
                sampleDurationUs=Math.max(sampleDurationUs,relative);
                if(count>1200||output.length()>32_000_000)throw new IOException("Sample budget exceeded");
                if(!ex.advance())break;
            }
            mux.stop();begun=false;
            if(count<10||output.length()>32_000_000)throw new IOException("Incomplete sample");
            return count;
        }finally{ex.release();if(mux!=null){if(begun)try{mux.stop();}catch(Exception ignored){}mux.release();}}
    }
    private void campaign(Surface surface,String codec){
        try{
            phase("Preparing actual clear replay sample",20000);
            System.loadLibrary("pitwall_g0");
            int count=normalize(raw,normalized);raw.delete();
            JSONObject report=new JSONObject(snapshot).put("apkSha256",sha(new File(getApplicationInfo().sourceDir))).put("sampleFrames",count)
                .put("sampleBytes",normalized.length()).put("sampleSha256",sha(normalized));
            JSONArray rows=new JSONArray();
            report.put("arms",rows).put("sampleDurationUs",sampleDurationUs);
            boolean rustFirst=(report.getString("token").hashCode()&1)!=0;
            boolean[] order=PlanA25PlayerComparison.order(rustFirst,5);
            for(int i=0;i<order.length;i++){
                boolean rust=order[i];
                phase("Decode arm "+(i+1)+"/"+order.length+" "+(rust?"Rust NDK":"Media3"),35000);
                report.put("activeArm",i+1);checkpoint(report);
                rows.put(runArm(surface,codec,rust,count,false,null).put("cohort",i<2?"INITIAL_PAIR":"WARM"));
                report.put("pairs",pairedRows(rows,false,true));
                checkpoint(report);
            }
            JSONArray pairs=pairedRows(rows,false,true);
            report.put("pairs",pairs);
            JSONArray seekRows=new JSONArray();
            report.put("seekArms",seekRows).put("seekScope","IN_SESSION_CLEAR_LOCAL_VIDEO_FRAME_SUBMISSION");
            if(sampleDurationUs>=2_000_000){
                boolean[] seekOrder=PlanA25PlayerComparison.order(!rustFirst,2);
                for(int i=0;i<seekOrder.length;i++){
                    boolean rust=seekOrder[i];
                    phase("Seek arm "+(i+1)+"/"+seekOrder.length+" "+(rust?"Rust NDK":"Media3"),35000);
                    checkpoint(report);
                    seekRows.put(runArm(surface,codec,rust,count,true,null));
                    checkpoint(report);
                }
                report.put("seekPairs",pairedRows(seekRows,true,false));
            }else report.put("seekUnavailableReason","SAMPLE_SHORTER_THAN_TWO_SECONDS");
            JSONArray httpPairs=runHttpPhase(report,surface,codec,count,rustFirst,false);
            JSONArray recoveryPairs=runHttpPhase(report,surface,codec,count,!rustFirst,true);
            if(extraRaw.isFile()){
                phase("Preparing second cached replay sample",20000);
                JSONObject extra=new JSONObject();
                int extraCount=0;
                try{
                    extraCount=normalize(extraRaw,extraNormalized);
                }catch(Exception rejected){
                    extra.put("availability","CACHED_SAMPLE_REMUX_REJECTED").put("reason",rejected.getClass().getSimpleName());
                }finally{extraRaw.delete();}
                report.put("secondSample",extra);
                if(extraCount>0){
                    String extraSha=sha(extraNormalized);
                    if(extraSha.equals(report.getString("sampleSha256")))extra.put("availability","DUPLICATE_SAMPLE");
                    else{
                        normalized.delete();
                        normalized=extraNormalized;
                        JSONArray extraRows=new JSONArray();
                        extra.put("availability","AVAILABLE").put("sampleSha256",extraSha)
                            .put("sampleFrames",extraCount).put("sampleDurationUs",sampleDurationUs).put("arms",extraRows);
                        boolean[] extraOrder=PlanA25PlayerComparison.order(!rustFirst,2);
                        for(int i=0;i<extraOrder.length;i++){
                            phase("Second sample arm "+(i+1)+"/"+extraOrder.length,35000);
                            extraRows.put(runArm(surface,codec,extraOrder[i],extraCount,false,null));
                            checkpoint(report);
                        }
                        extra.put("pairs",pairedRows(extraRows,false,false));
                    }
                }
            }else report.put("secondSample",new JSONObject().put("availability","NO_CACHED_NEIGHBOUR"));
            report.put("playerCapabilityGaps",new JSONArray().put("FEED_SWITCH").put("PROGRAMME_AUDIO")
                .put("AUTHORISED_STREAMING").put("DRM").put("CAST"));
            boolean qualified=seekRows.length()==4;
            for(int i=1;i<pairs.length();i++)qualified&=pairs.getJSONObject(i).optString("status").equals("MATCHED_SCREEN_ONLY");
            JSONArray seekPairs=report.optJSONArray("seekPairs");
            if(seekPairs!=null)for(int i=0;i<seekPairs.length();i++)qualified&=seekPairs.getJSONObject(i).optString("status").equals("MATCHED_SCREEN_ONLY");
            for(JSONArray transportPairs:new JSONArray[]{httpPairs,recoveryPairs})
                for(int i=0;i<transportPairs.length();i++)
                    qualified&=transportPairs.getJSONObject(i).optString("status").equals("MATCHED_SCREEN_ONLY");
            report.put("result",qualified?"COMPLETE_SCREEN_ONLY":"COMPLETE_WITH_UNVERIFIED_PAIRS");
            phase("Retiring output",10000);surface.release();checkpoint(report);
            if(finished.compareAndSet(false,true)){cleanup();
                new Thread(()->{SystemClock.sleep(10_000);if(!isFinishing())android.os.Process.killProcess(android.os.Process.myPid());},"a23-export-watchdog").start();
                exportReport();main.post(()->{
                finish();
            });}
        }catch(Throwable error){abort(error.getClass().getSimpleName()+": "+String.valueOf(error.getMessage()));}
    }
    private JSONArray runHttpPhase(JSONObject report,Surface surface,String codec,int count,boolean rustFirst,boolean disconnect)throws Exception{
        String key=disconnect?"httpRecovery":"http";
        JSONArray rows=new JSONArray();
        report.put(key+"Arms",rows).put(key+"Scope",disconnect?
            "LOOPBACK_PROGRESSIVE_CLEAR_VIDEO_TRUNCATED_RESPONSE_AND_RETRY":
            "LOOPBACK_PROGRESSIVE_CLEAR_VIDEO_RANGE_WITH_600_MS_SEND_PAUSE");
        boolean[] order=PlanA25PlayerComparison.order(rustFirst,2);
        JSONArray pairs=new JSONArray();
        for(int i=0;i<order.length;i++){
            boolean rust=order[i];
            phase((disconnect?"HTTP recovery arm ":"HTTP arm ")+(i+1)+"/"+order.length+" "+(rust?"Rust NDK":"Media3"),35000);
            try(PlanA25LoopbackOrigin origin=new PlanA25LoopbackOrigin(normalized,disconnect)){
                rows.put(runArm(surface,codec,rust,count,false,origin));
            }
            pairs=pairedRows(rows,false,false);
            report.put(key+"Pairs",pairs);
            checkpoint(report);
        }
        return pairs;
    }

    private JSONObject runArm(Surface surface,String codec,boolean rust,int count,boolean seek,PlanA25LoopbackOrigin origin)throws Exception{
        if(finished.get())throw new InterruptedException("Comparison stopped");
        Thread.sleep(300);
        long pssBefore=android.os.Debug.getPss();
        armThermal=thermal();
        thermalChanged=false;
        Observation observation=new Observation();
        long cpu=android.os.Process.getElapsedCpuTime();
        current=observation;
        long decoded;
        String actual;
        long firstRelease=-1;
        long[] seekTiming={-1,-1};
        long[] seekPts={-1,-1};
        try {
            if(rust){
                long[] nativeResult;
                try(android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(normalized,android.os.ParcelFileDescriptor.MODE_READ_ONLY)){
                    nativeResult=origin!=null?nativeHttp(fd.getFd(),normalized.length(),surface,codec,events.getAbsolutePath(),origin.getUrl()):
                        seek?nativeSeek(fd.getFd(),normalized.length(),surface,codec,events.getAbsolutePath(),sampleDurationUs):
                        nativePlay(fd.getFd(),normalized.length(),surface,codec,events.getAbsolutePath());
                }
                if(origin!=null&&nativeResult!=null&&nativeResult.length==4&&nativeResult[0]==-3)
                    return transportEvidence(new JSONObject().put("arm","RUST_NDK").put("result","UNVERIFIED")
                        .put("reason","NDK_EXTRACTOR_DID_NOT_OPEN_LOOPBACK_SOURCE"),origin);
                if(nativeResult==null||nativeResult.length!=(seek?8:4)||nativeResult[0]!=0)
                    throw new IOException("Rust decoder failed "+java.util.Arrays.toString(nativeResult));
                decoded=nativeResult[2];actual=codec;firstRelease=nativeResult[1];
                if(seek){
                    System.arraycopy(nativeResult,4,seekTiming,0,2);
                    System.arraycopy(nativeResult,6,seekPts,0,2);
                }
            }else{
                JSONObject result=media3(surface,codec,seek,seekTiming,seekPts,origin!=null?origin.getUrl():null);
                decoded=result.getLong("decoded");actual=result.optString("actual");
            }
        }catch(PlaybackException error){
            JSONObject failure=new JSONObject().put("arm",rust?"RUST_NDK":"MEDIA3").put("result","UNVERIFIED")
                .put("reason",error.getErrorCodeName());
            return origin==null?failure:transportEvidence(failure,origin);
        }finally{current=null;}
        long elapsed=SystemClock.elapsedRealtime()-observation.start;
        long cpuMs=android.os.Process.getElapsedCpuTime()-cpu;
        JSONObject row=new JSONObject().put("arm",rust?"RUST_NDK":"MEDIA3").put("codecActual",actual)
            .put("decodedFrames",decoded).put("textureUpdates",observation.frames).put("firstTextureUpdateMs",observation.first)
            .put("elapsedMs",elapsed).put("processCpuMs",cpuMs)
            .put("maxTextureUpdateGapMs",observation.maxTextureUpdateGapMs)
            .put("processCpuPercent",100.0*cpuMs/Math.max(1,elapsed))
            .put("thermalStart",armThermal).put("thermalEnd",thermal()).put("thermalChangedDuringArm",thermalChanged)
            .put("pssBeforeKiB",pssBefore).put("pssAfterKiB",android.os.Debug.getPss()).put("nativeFirstReleaseRequestMs",firstRelease);
        boolean observed=codec.equals(actual)&&observation.first>=0;
        if(seek){
            JSONArray steps=new JSONArray();
            long[] targets=PlanA25PlayerComparison.seekTargets(sampleDurationUs);
            for(int i=0;i<targets.length;i++){
                boolean correct=seekTiming[i]>=0&&PlanA25PlayerComparison.targetFrame(targets[i],seekPts[i]);
                observed&=correct;
                steps.put(new JSONObject().put("targetUs",targets[i]).put("firstSubmittedPtsUs",seekPts[i])
                    .put("dispatchToSubmissionMs",seekTiming[i]).put("targetVerified",correct));
            }
            row.put("seekSteps",steps);
        }else observed&=decoded>=count*9/10&&observation.frames>=count*9/10;
        if(origin!=null){
            transportEvidence(row,origin);
            if(!origin.getGapInjected()||origin.getServedBytes()<=origin.getGapAtBytes()){
                observed=false;
                row.put("reason","INCOMPLETE_HTTP_INTERRUPTION_EVIDENCE");
            }else if(origin.getFaultOffset()>=0&&origin.getFirstResumeOffset()<0){
                observed=false;
                row.put("reason","NO_REQUEST_RESUMED_TRUNCATED_RESPONSE");
            }
        }
        return row.put("result",observed?"OBSERVED":"UNVERIFIED");
    }

    private static JSONObject transportEvidence(JSONObject row,PlanA25LoopbackOrigin origin)throws Exception{
        return row.put("httpBytes",origin.getServedBytes()).put("httpRequests",origin.getRequestCount())
            .put("httpOriginErrors",origin.getFailureCount()).put("httpInterruptionReached",origin.getGapInjected())
            .put("httpInterruptionAtBytes",origin.getGapAtBytes()).put("httpTruncatedFileOffset",origin.getFaultOffset())
            .put("httpFirstRequestCoveringTruncationOffset",origin.getFirstResumeOffset());
    }

    private JSONArray pairedRows(JSONArray rows,boolean seek,boolean initialPair)throws Exception{
        JSONArray pairs=new JSONArray();
        for(int i=0;i+1<rows.length();i+=2){
            JSONObject first=rows.getJSONObject(i),second=rows.getJSONObject(i+1);
            JSONObject media="MEDIA3".equals(first.optString("arm"))?first:second;
            JSONObject rust=media==first?second:first;
            String reason=PlanA25PlayerComparison.rejection(media,rust);
            if("ARM_EVIDENCE_INCOMPLETE".equals(reason)){
                String specific=rust.optString("reason",media.optString("reason"));
                if(!specific.isEmpty())reason=specific;
            }
            if(initialPair&&i==0&&reason==null)reason="INITIAL_PROCESS_PAIR_REPORTED_SEPARATELY";
            JSONObject pair=new JSONObject().put("firstEngine",first.getString("arm"))
                .put("status",reason==null?"MATCHED_SCREEN_ONLY":"UNVERIFIED")
                .put("reason",reason==null?JSONObject.NULL:reason);
            if(reason==null){
                if(seek){
                    JSONArray deltas=new JSONArray();
                    for(int step=0;step<2;step++)deltas.put(
                        rust.getJSONArray("seekSteps").getJSONObject(step).getLong("dispatchToSubmissionMs")-
                        media.getJSONArray("seekSteps").getJSONObject(step).getLong("dispatchToSubmissionMs"));
                    pair.put("seekSubmissionDeltaMs",deltas);
                }else pair.put("firstTextureUpdateDeltaMs",rust.getLong("firstTextureUpdateMs")-media.getLong("firstTextureUpdateMs"))
                    .put("cpuPercentagePointDelta",rust.getDouble("processCpuPercent")-media.getDouble("processCpuPercent"));
            }
            pairs.put(pair);
        }
        return pairs;
    }

    /** Runs the same forward/backward commands based on programme PTS on each engine.
     * Capture a verified target-range submission, not a position callback or physical frame. */
    private final class Media3SeekScript {
        private final long[] triggers=PlanA25PlayerComparison.seekTriggers(sampleDurationUs);
        private final long[] targets=PlanA25PlayerComparison.seekTargets(sampleDurationUs);
        private final long[] timing;
        private final long[] pts;
        private int next;
        private long dispatchMs=-1;

        Media3SeekScript(long[] timing,long[] pts){
            this.timing=timing;
            this.pts=pts;
        }

        synchronized void frame(ExoPlayer player,long presentationUs){
            if(dispatchMs>=0&&dispatchMs!=Long.MAX_VALUE&&PlanA25PlayerComparison.targetFrame(targets[next-1],presentationUs)){
                timing[next-1]=SystemClock.elapsedRealtime()-dispatchMs;
                pts[next-1]=presentationUs;
                dispatchMs=-1;
            }
            if(dispatchMs>=0||next>=triggers.length||presentationUs<triggers[next])return;
            long target=targets[next++];
            // Reset the timer at actual dispatch on the player application thread.
            dispatchMs=Long.MAX_VALUE;
            main.post(()->{
                synchronized(this){
                    dispatchMs=SystemClock.elapsedRealtime();
                    player.seekTo((target+999)/1000);
                }
            });
        }
    }

    private JSONObject media3(Surface surface,String codec,boolean seek,long[] seekTiming,long[] seekPts,String url)throws Exception{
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
                if(seek){
                    Media3SeekScript script=new Media3SeekScript(seekTiming,seekPts);
                    p.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT);
                    p.setVideoFrameMetadataListener((pts,release,format,mediaFormat)->script.frame(p,pts));
                }
                p.addAnalyticsListener(new androidx.media3.exoplayer.analytics.AnalyticsListener(){
                    public void onVideoDecoderInitialized(EventTime t,String n,long i,long d){actual[0]=n;}
                });
                p.addListener(new Player.Listener(){
                    public void onPlaybackStateChanged(int s){if(s==Player.STATE_ENDED)ended.countDown();}
                    public void onPlayerError(PlaybackException e){error[0]=e;ended.countDown();}
                });
                p.setVideoSurface(surface);p.setMediaItem(MediaItem.fromUri(url==null?android.net.Uri.fromFile(normalized):android.net.Uri.parse(url)));p.prepare();p.play();return p;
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
    private void cleanup(){
        for(File file:new File[]{raw,normalized,extraRaw,extraNormalized}) if(file!=null)file.delete();
    }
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
    @Override protected void onDestroy(){
        if(power!=null&&thermalListener!=null)power.removeThermalStatusListener(thermalListener);
        if(admitted&&!finished.get())abort("ACTIVITY_DESTROYED");
        super.onDestroy();
    }
}
