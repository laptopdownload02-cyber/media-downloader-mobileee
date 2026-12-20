package com.mediadownloader.android;

import android.app.*;
import android.content.*;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import com.mediadownloader.core.Rules;
import com.mediadownloader.core.ToolPlan;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Explicit local operations. Source files are never overwritten. */
public final class MediaToolsActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private MediaApp app;
    private Uri source,saved;
    private TextView sourceLabel,status;
    private EditText start,end,shift;
    private Spinner operation,quality,dimension;
    private Button run,stop,open;
    private CancelToken token;
    private static final int SELECT=910;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);app=(MediaApp)getApplication();
        ScrollView scroll=new ScrollView(this);LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16),dp(12),dp(16),dp(12));content.setBackgroundColor(StudioAppearance.of(this).background);scroll.addView(content);
        if(Build.VERSION.SDK_INT>=35)content.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(dp(16)+bars.left,dp(12)+bars.top,dp(16)+bars.right,dp(12)+bars.bottom);return insets;
        });
        content.addView(label("Media tools",22));
        content.addView(button("Back",this::finish));
        source=getIntent().getData();
        sourceLabel=label(source==null?"Choose a local video or audio file":getIntent().getStringExtra("title"),14);
        content.addView(sourceLabel);content.addView(button("Choose local media",()->{
            if(token!=null)return;
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
            i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"video/*","audio/*"});
            startActivityForResult(i,SELECT);
        }));
        content.addView(label("Operation",14));
        ArrayList<String> labels=new ArrayList<>();for(ToolPlan.Operation op:ToolPlan.Operation.values())labels.add(op.name().replace('_',' '));
        operation=spinner(labels);content.addView(operation);
        content.addView(label("Quality",14));quality=spinner(Arrays.asList("High","Balanced","Small"));quality.setSelection(1);content.addView(quality);
        content.addView(label("Maximum dimension",14));dimension=spinner(Arrays.asList("Original","480","720","1080","1440","1920"));content.addView(dimension);
        start=number("Clip start in seconds","0");end=number("Clip end in seconds","10");shift=number("Audio shift in seconds (+ advances, - delays)","0.5");
        content.addView(start);content.addView(end);content.addView(shift);
        status=label("The original is preserved; output is saved to Downloads / Media Downloader / Conversions.",14);content.addView(status);
        run=button("Run media tool",this::startOperation);stop=button("Cancel",()->{if(token!=null){token.stop();status.setText("Stopping…");}});
        open=button("Play saved result",()->{if(saved!=null)startActivity(new Intent(this,PlayerActivity.class).setData(saved).putExtra("title","Converted media"));});
        stop.setEnabled(false);open.setEnabled(false);content.addView(run);content.addView(stop);content.addView(open);
        setContentView(scroll);
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(String value,int size){TextView t=new TextView(this);t.setText(value==null?"Local media":value);t.setTextSize(size);t.setTextColor(StudioAppearance.of(this).ink);t.setPadding(0,dp(8),0,dp(8));return t;}
    private Button button(String name,Runnable click){Button b=new Button(this);b.setAllCaps(false);b.setText(name);b.setOnClickListener(v->click.run());return b;}
    private Spinner spinner(List<String> values){Spinner s=new Spinner(this);s.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,values));return s;}
    private EditText number(String title,String value){EditText e=new EditText(this);e.setHint(title);e.setContentDescription(title);e.setText(value);e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);return e;}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==SELECT&&result==RESULT_OK&&data!=null&&data.getData()!=null){source=data.getData();sourceLabel.setText("Local media selected");}
    }
    private void startOperation(){
        if(token!=null||source==null){status.setText("Choose a media file first");return;}
        final ToolPlan plan;
        final ToolPlan.Operation op=ToolPlan.Operation.values()[operation.getSelectedItemPosition()];
        try{
            int side=dimension.getSelectedItemPosition()==0?0:Integer.parseInt(String.valueOf(dimension.getSelectedItem()));
            plan=ToolPlan.create(op,quality.getSelectedItemPosition(),side,Double.parseDouble(start.getText().toString()),Double.parseDouble(end.getText().toString()),Double.parseDouble(shift.getText().toString()));
        }catch(Exception ex){status.setText("Check operation settings");return;}
        final Uri selected=source;CancelToken active=new CancelToken();token=active;saved=null;
        run.setEnabled(false);stop.setEnabled(true);open.setEnabled(false);status.setText("Copying local input…");
        worker.execute(()->{
            File stage=new File(getCacheDir(),"media-tools/"+UUID.randomUUID());
            try{
                if(!stage.mkdirs())throw new IOException("Cannot create working directory");
                File in=new File(stage,"source.media"),out=new File(stage,"result."+plan.extension);
                try(InputStream stream=getContentResolver().openInputStream(selected);OutputStream file=new FileOutputStream(in)){
                    if(stream==null)throw new IOException("Input unavailable");
                    copy(stream,file,active);
                }
                if(active.stopped())throw new IOException("Stopped");
                main.post(()->setStatus("Processing media…"));
                ArrayList<String> args=new ArrayList<>(Arrays.asList("-i",in.getAbsolutePath()));args.addAll(plan.options);args.add(out.getAbsolutePath());
                int exit=app.runtime.ffmpeg(args,stage,active,line->{});
                if(exit!=0||active.stopped())throw new IOException("Could not process media");
                validate(out,plan.audioOnly);
                Uri result=publish(out,op,plan,active);
                main.post(()->{if(!isDestroyed()){saved=result;open.setEnabled(true);status.setText("Saved and verified in Downloads / Media Downloader / Conversions");}});
            }catch(Exception error){
                app.diagnostics.event("tools.failure "+error.getClass().getSimpleName());
                main.post(()->setStatus(active.stopped()?"Stopped. Original file preserved.":"Operation failed or is unsupported on this device. Original file preserved."));
            }finally{
                DownloadEngine.deleteTree(stage);
                main.post(()->{token=null;if(!isDestroyed()){run.setEnabled(true);stop.setEnabled(false);}});
            }
        });
    }
    private void setStatus(String message){if(!isDestroyed())status.setText(message);}
    private static void copy(InputStream in,OutputStream out,CancelToken token)throws IOException{
        byte[] buf=new byte[65536];int n;
        while((n=in.read(buf))!=-1){if(token.stopped())throw new IOException("Stopped");out.write(buf,0,n);}
    }
    private static void validate(File out,boolean audioOnly)throws IOException{
        if(!out.isFile()||out.length()==0)throw new IOException("Missing output");
        MediaExtractor ex=new MediaExtractor();boolean audio=false,video=false;long duration=0;
        try{
            ex.setDataSource(out.getAbsolutePath());
            for(int i=0;i<ex.getTrackCount();i++){
                MediaFormat format=ex.getTrackFormat(i);String m=format.getString(MediaFormat.KEY_MIME);
                if(m!=null){audio|=m.startsWith("audio/");video|=m.startsWith("video/");}
                if(format.containsKey(MediaFormat.KEY_DURATION))duration=Math.max(duration,format.getLong(MediaFormat.KEY_DURATION));
            }
        }catch(RuntimeException e){throw new IOException("Output is not recognized",e);}finally{ex.release();}
        if(duration<=0||(audioOnly?!audio:!video))throw new IOException("Output verification failed");
    }
    private Uri publish(File out,ToolPlan.Operation op,ToolPlan plan,CancelToken active)throws Exception{
        ContentValues v=new ContentValues();String title=getIntent().getStringExtra("title");
        v.put(MediaStore.MediaColumns.DISPLAY_NAME,Rules.safeName(title==null?"Media":title)+" ("+op.name().toLowerCase(Locale.ROOT)+")."+plan.extension);
        String mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(plan.extension);
        v.put(MediaStore.MediaColumns.MIME_TYPE,mime==null?(plan.audioOnly?"audio/*":"video/*"):mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/Media Downloader/Conversions");v.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);
        if(uri==null)throw new IOException("Storage unavailable");
        try{
            try(InputStream in=new FileInputStream(out);OutputStream stream=getContentResolver().openOutputStream(uri,"w")){
                if(stream==null)throw new IOException("Output unavailable");copy(in,stream,active);
            }
            try(ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(uri,"r")){
                if(fd==null||fd.getStatSize()!=out.length())throw new IOException("Output changed during copy");
            }
            if(active.stopped())throw new IOException("Stopped");
            ContentValues visible=new ContentValues();visible.put(MediaStore.MediaColumns.IS_PENDING,0);
            if(getContentResolver().update(uri,visible,null,null)!=1)throw new IOException("Could not publish");
            return uri;
        }catch(Exception e){getContentResolver().delete(uri,null,null);throw e;}
    }
    @Override protected void onDestroy(){if(token!=null)token.stop();worker.shutdown();main.removeCallbacksAndMessages(null);super.onDestroy();}
}
