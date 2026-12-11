package app.grandvisor.playerpilot;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Remains outside the playback process. Can export the last partial result
 * even if a blocked codec had to be retired by the worker watchdog. */
public final class PilotLauncherActivity extends Activity {
    private TextView status;
    private static final int EXPORT=22;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        status=new TextView(this);root.addView(status);
        Button run=new Button(this);run.setText("Run automatic benchmark");root.addView(run);
        run.setOnClickListener(v->startActivity(new Intent(this,PilotActivity.class)));
        Button resume=new Button(this);resume.setText("Resume incomplete benchmark");root.addView(resume);
        resume.setOnClickListener(v->startActivity(new Intent(this,PilotActivity.class).putExtra("resume",true)));
        Button export=new Button(this);export.setText("Export last benchmark ZIP");root.addView(export);
        export.setOnClickListener(v->{
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"GrandVisor-A22-Player-Pilot.zip");
            startActivityForResult(intent,EXPORT);
        });
        setContentView(root);
    }
    @Override protected void onResume(){
        super.onResume();
        File report=new File(getFilesDir(),"pilot-run/player-pilot-summary.json");
        status.setText(report.isFile()?"Previous benchmark report available (complete or interrupted).":"Ready for synthetic Media3 / Rust comparison.");
    }
    private static String readReport(InputStream in)throws java.io.IOException {
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        byte[] b=new byte[8192];int n;
        while((n=in.read(b))!=-1){
            if(out.size()+n>2_000_000)throw new java.io.IOException("Report too large");
            out.write(b,0,n);
        }
        return out.toString("UTF-8");
    }
    private static void entry(ZipOutputStream zip,String name,String text) throws java.io.IOException {
        zip.putNextEntry(new ZipEntry(name));zip.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=EXPORT||result!=RESULT_OK||data==null||data.getData()==null)return;
        new Thread(()->{
            try(OutputStream out=getContentResolver().openOutputStream(data.getData());
                ZipOutputStream zip=new ZipOutputStream(out)){
                File directory=new File(getFilesDir(),"pilot-run");
                File summary=new File(directory,"player-pilot-summary.json");
                if(summary.isFile()){
                    try(InputStream in=new android.util.AtomicFile(summary).openRead()){
                        org.json.JSONObject report=new org.json.JSONObject(readReport(in));
                        entry(zip,"player-pilot-errors.log","result="+report.optString("result")+"\nreason="+report.optString("reason")+"\nlastStage="+report.optString("lastStage")+"\nlastNativeStage="+report.optString("lastNativeStage")+"\n");
                        entry(zip,"player-pilot-arms.json",report.optJSONArray("arms")==null?"[]":report.getJSONArray("arms").toString(2));
                        entry(zip,"player-pilot-device.json",new org.json.JSONObject()
                            .put("device",report.opt("device")).put("sdk",report.opt("sdk")).put("abi",report.opt("abi")).toString(2));
                        entry(zip,"player-pilot-build.json",new org.json.JSONObject()
                            .put("sourceSha",report.opt("sourceSha")).put("apkSha256",report.opt("apkSha256")).toString(2));
                        if(!"COMPLETE_SCREEN_ONLY".equals(report.optString("result")))
                            entry(zip,"player-pilot-partial.json",report.toString(2));
                    }
                }
                for(String name:new String[]{"player-pilot-summary.json","player-pilot-events.log"}){
                    File file=new File(directory,name);
                    if(!file.isFile())continue;
                    zip.putNextEntry(new ZipEntry(name));
                    try(InputStream in=name.endsWith(".json")?new android.util.AtomicFile(file).openRead():new java.io.FileInputStream(file)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)zip.write(b,0,n);}
                    zip.closeEntry();
                }
                runOnUiThread(()->status.setText("Benchmark ZIP exported"));
            }catch(Exception error){runOnUiThread(()->status.setText("Export failed: "+error.getClass().getSimpleName()));}
        },"pilot-export").start();
    }
}
