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
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=EXPORT||result!=RESULT_OK||data==null||data.getData()==null)return;
        new Thread(()->{
            try(OutputStream out=getContentResolver().openOutputStream(data.getData());
                ZipOutputStream zip=new ZipOutputStream(out)){
                File directory=new File(getFilesDir(),"pilot-run");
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
