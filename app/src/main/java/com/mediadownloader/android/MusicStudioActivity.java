package com.mediadownloader.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import com.mediadownloader.core.Rules;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** PC Music Studio search policy, native Android layout and verified shared download queue. */
public final class MusicStudioActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private MediaApp app;private StudioAppearance palette;
    private EditText query;private TextView status;private LinearLayout results;
    private Spinner format;private CheckBox cover,lyrics;private Button search;
    private CancelToken token;private long generation;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);app=(MediaApp)getApplication();palette=StudioAppearance.of(this);
        LinearLayout root=column();root.setBackgroundColor(palette.background);root.setPadding(dp(14),dp(12),dp(14),dp(12));
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(dp(14)+b.left,dp(12)+b.top,dp(14)+b.right,dp(12)+b.bottom);return insets;});
        LinearLayout controls=new LinearLayout(this);
        controls.addView(button("Back",this::finish),new LinearLayout.LayoutParams(0,-2,1));
        controls.addView(button("Saved music",this::library),new LinearLayout.LayoutParams(0,-2,1));root.addView(controls);
        root.addView(label("Music Studio",24));
        query=new EditText(this);query.setSingleLine(true);query.setTextColor(palette.ink);query.setHintTextColor(palette.muted);query.setHint("Song, artist or YouTube link");root.addView(query,new LinearLayout.LayoutParams(-1,dp(52)));
        format=new Spinner(this);format.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,Arrays.asList("M4A","MP3","Opus","FLAC","WAV")));root.addView(format);
        cover=new CheckBox(this);cover.setTextColor(palette.ink);cover.setText("Download cover artwork");cover.setChecked(true);root.addView(cover);
        lyrics=new CheckBox(this);lyrics.setTextColor(palette.ink);lyrics.setText("Find synced lyrics (LRCLIB)");lyrics.setChecked(true);root.addView(lyrics);
        search=button("Search",this::search);root.addView(search);
        status=label("",13);root.addView(status);
        ScrollView scroll=new ScrollView(this);results=column();scroll.addView(results);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
    }
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.VERTICAL);return x;}
    private TextView label(String text,int size){TextView t=new TextView(this);t.setText(text);t.setTextColor(palette.ink);t.setTextSize(size);t.setPadding(dp(4),dp(5),dp(4),dp(5));return t;}
    private Button button(String text,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(text);b.setOnClickListener(v->action.run());return b;}
    private void search(){
        String q=query.getText().toString().trim();if(q.isEmpty()||q.length()>500){status.setText("Type a song, artist or YouTube link.");return;}
        if(token!=null)token.stop();token=new CancelToken();CancelToken current=token;long ticket=++generation;
        status.setText("Searching…");results.removeAllViews();search.setEnabled(false);
        worker.execute(()->{
            File work=new File(getCacheDir(),"music-search/"+UUID.randomUUID());EngineFailure failure=new EngineFailure();
            try{
                if(!work.mkdirs())throw new IOException("Search workspace unavailable");
                JSONArray found=null;
                for(int layer=0;layer<2&&!current.stopped();layer++){
                    if(layer==1&&!app.settings.cookies().isFile())break;
                    JSONObject request=new JSONObject().put("query",q);File auth=null;
                    try{
                        if(layer==1){auth=new File(work,"search.cookies.txt");try(InputStream in=new FileInputStream(app.settings.cookies());OutputStream out=new FileOutputStream(auth)){NativeRuntime.copy(in,out);}request.put("cookie",auth.getAbsolutePath());}
                        AtomicReference<String> output=new AtomicReference<>();
                        int exit=app.runtime.desktop("music_search",request,work,current,line->{if(line.startsWith("[")&&line.endsWith("]"))output.set(line);else failure.inspect(line);});
                        if(exit==0&&output.get()!=null){found=new JSONArray(output.get());break;}
                    }finally{if(auth!=null)auth.delete();}
                }
                JSONArray rows=found;
                runOnUiThread(()->{
                    if(isDestroyed()||ticket!=generation)return;search.setEnabled(true);
                    if(rows==null){status.setText(failure.message());return;}
                    status.setText(rows.length()+" results");
                    for(int i=0;i<Math.min(100,rows.length());i++){
                        JSONObject item=rows.optJSONObject(i);if(item==null)continue;
                        LinearLayout card=column();card.setBackgroundColor(palette.panel);card.addView(label(item.optString("title"),16));
                        card.addView(label(item.optString("artist"),13));card.addView(button("Download",()->enqueue(item)));
                        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);results.addView(card,p);
                    }
                });
            }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()&&ticket==generation){search.setEnabled(true);status.setText(failure.message());}});}
            finally{DownloadEngine.deleteTree(work);}
        });
    }
    private void enqueue(JSONObject item){
        try{
            Job job=new Job(item.getString("url"),item.optString("title"),Rules.Scope.MAIN,Rules.Kind.AUDIO,0);
            JSONObject opt=new JSONObject(app.settings.desktopOptions().data.toString()).put("musicStudio",true).put("musicFormat",String.valueOf(format.getSelectedItem())).put("musicCover",cover.isChecked()).put("musicLyrics",lyrics.isChecked());
            job.options=new DesktopOptions(opt);
            if(app.jobs.enqueue(job)){
                startForegroundService(new Intent(this,DownloadService.class).setAction(DownloadService.ACTION_RUN));status.setText("Added to download queue");
            }else status.setText("This track already exists in the queue or history");
        }catch(Exception e){status.setText("Could not add track");}
    }
    private void library(){
        ArrayList<Job> saved=new ArrayList<>();ArrayList<String> names=new ArrayList<>();
        for(Job j:app.jobs.list())if(j.kind==Rules.Kind.AUDIO&&j.state==Rules.State.COMPLETE&&!j.uri.isEmpty()){saved.add(j);names.add(j.name);}
        if(saved.isEmpty()){status.setText("No saved audio yet");return;}
        new AlertDialog.Builder(this).setTitle("Saved music").setItems(names.toArray(new String[0]),(d,i)->{Job j=saved.get(i);startActivity(new Intent(this,PlayerActivity.class).setData(Uri.parse(j.uri)).putExtra("title",j.name).putExtra("jobId",j.id));}).setNegativeButton("Close",null).show();
    }
    @Override protected void onDestroy(){generation++;if(token!=null)token.stop();worker.shutdown();super.onDestroy();}
}
