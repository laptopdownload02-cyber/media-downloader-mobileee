package com.mediadownloader.android;

import android.app.Activity;
import android.content.*;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import com.mediadownloader.core.Lyrics;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public final class PlayerActivity extends Activity {
    private static final int LRC=900;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private VideoView video;
    private MediaPlayer media;
    private int position,active=-2,offset;
    private float speed=1f;
    private boolean muted,playing,lifecycleActive;
    private long lineStarted;
    private String style="smooth";
    private Uri source;
    private TextView lyric,nextLyric,offsetLabel,status;
    private List<Lyrics.Row> rows=Collections.emptyList();
    private final Runnable ticker=new Runnable(){
        @Override public void run(){
            if(!lifecycleActive||video==null)return;
            updateLyrics();
            if(!rows.isEmpty())handler.postDelayed(this,video.isPlaying()?("off".equals(style)?200:70):400);
        }
    };
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff101111);
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
        });
        LinearLayout top=row();
        top.addView(control("Back",this::finish));top.addView(control("Snapshot",this::snapshot));
        top.addView(control("Tools",()->{if(source!=null)startActivity(new Intent(this,MediaToolsActivity.class).setData(source).putExtra("title",getIntent().getStringExtra("title")));}));
        top.addView(control("Lyrics",()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),LRC)));
        root.addView(top);
        status=label(getIntent().getStringExtra("title"),16);root.addView(status);
        FrameLayout frame=new FrameLayout(this);root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        video=new VideoView(this);frame.addView(video,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        MediaController controller=new MediaController(this);controller.setAnchorView(video);video.setMediaController(controller);
        LinearLayout playback=row();
        playback.addView(control("-10s",()->seek(-10000)));
        playback.addView(control("Play/Pause",()->{if(video.isPlaying()){video.pause();playing=false;}else{video.start();playing=true;scheduleLyrics();}}));
        playback.addView(control("+10s",()->seek(10000)));
        root.addView(playback);
        LinearLayout audio=row();
        audio.addView(control("Mute",()->{muted=!muted;if(media!=null)media.setVolume(muted?0:1,muted?0:1);}));
        Spinner rate=new Spinner(this);
        ArrayAdapter<String> rates=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,Arrays.asList("0.75×","1×","1.25×","1.5×","2×"));
        rate.setAdapter(rates);rate.setSelection(1);rate.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int index,long id){
                speed=new float[]{.75f,1f,1.25f,1.5f,2f}[index];
                if(media!=null)try{media.setPlaybackParams(media.getPlaybackParams().setSpeed(speed));}catch(RuntimeException ignored){}
            }
        });
        audio.addView(rate,new LinearLayout.LayoutParams(0,-2,1));root.addView(audio);
        lyric=label("",19);lyric.setGravity(Gravity.CENTER);nextLyric=label("",13);nextLyric.setGravity(Gravity.CENTER);
        nextLyric.setTextColor(0xffa6b2a7);root.addView(lyric);root.addView(nextLyric);
        LinearLayout sync=row();
        sync.addView(control("-100 ms",()->changeOffset(-100)));
        offsetLabel=label("0 ms",13);offsetLabel.setGravity(Gravity.CENTER);sync.addView(offsetLabel,new LinearLayout.LayoutParams(0,-2,1));
        sync.addView(control("+100 ms",()->changeOffset(100)));
        sync.addView(control("Reset",()->{offset=0;saveOffset();updateLyrics();}));
        root.addView(sync);
        Spinner animation=new Spinner(this);
        animation.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,Arrays.asList("Smooth","Typewriter","Words","Off")));
        animation.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int index,long id){style=new String[]{"smooth","typewriter","words","off"}[index];active=-2;updateLyrics();}
        });
        root.addView(animation,new LinearLayout.LayoutParams(-1,-2));
        setContentView(root);
        source=getIntent().getData();
        if(source==null||!"content".equals(source.getScheme())){status.setText("Media is unavailable");return;}
        offset=getSharedPreferences("lyric-offset",MODE_PRIVATE).getInt(source.toString(),0);saveOffset();
        video.setOnErrorListener((mp,what,extra)->{status.setText("Playback unavailable on this device");playing=false;return true;});
        video.setOnPreparedListener(mp->{media=mp;if(position>0)video.seekTo(position);video.start();playing=true;scheduleLyrics();});
        video.setOnCompletionListener(mp->{playing=false;updateLyrics();});
        if(b!=null)position=b.getInt("position",0);
        video.setVideoURI(source);
    }
    private LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);return r;}
    private TextView label(String text,int size){TextView t=new TextView(this);t.setText(text==null?"":text);t.setTextSize(size);t.setTextColor(0xffe3e6e2);t.setPadding(16,6,16,6);return t;}
    private Button control(String text,Runnable click){Button b=new Button(this);b.setAllCaps(false);b.setText(text);b.setTextSize(12);b.setOnClickListener(v->click.run());return b;}
    private void seek(int delta){if(video!=null){video.seekTo(Math.max(0,Math.min(video.getDuration(),video.getCurrentPosition()+delta)));active=-2;updateLyrics();}}
    private void scheduleLyrics(){handler.removeCallbacks(ticker);if(lifecycleActive&&!rows.isEmpty())handler.post(ticker);}
    private void changeOffset(int delta){offset=Math.max(-600000,Math.min(600000,offset+delta));active=-2;saveOffset();updateLyrics();}
    private void saveOffset(){if(source!=null)getSharedPreferences("lyric-offset",MODE_PRIVATE).edit().putInt(source.toString(),offset).apply();if(offsetLabel!=null)offsetLabel.setText((offset>=0?"+":"")+offset+" ms");}
    private void updateLyrics(){
        if(video==null||lyric==null||rows.isEmpty())return;
        int index=Lyrics.active(rows,video.getCurrentPosition(),offset);
        if(index!=active){active=index;lineStarted=SystemClock.elapsedRealtime();nextLyric.setText(index+1<rows.size()?rows.get(index+1).text:"");}
        if(index<0){lyric.setText("");return;}
        String line=rows.get(index).text;
        float progress=Math.min(1f,(SystemClock.elapsedRealtime()-lineStarted)/Math.max(120f,Math.min(1800f,line.length()*30f)));
        lyric.setText(Lyrics.reveal(line,style,progress));
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=LRC||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        worker.execute(()->{
            try(InputStream in=getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException("File unavailable");
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
                while((n=in.read(buf))!=-1){if(bytes.size()+n>1000000)throw new IOException("Lyrics too large");bytes.write(buf,0,n);}
                List<Lyrics.Row> parsed=Lyrics.parse(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
                handler.post(()->{if(!isDestroyed()){rows=parsed;active=-2;updateLyrics();scheduleLyrics();if(rows.isEmpty())toast("No timed LRC lines found");}});
            }catch(Exception e){handler.post(()->toast("Could not read LRC lyrics"));}
        });
    }
    private void snapshot(){
        if(source==null||video==null)return;
        final long at=video.getCurrentPosition()*1000L;
        worker.execute(()->{
            MediaMetadataRetriever r=new MediaMetadataRetriever();Uri output=null;
            try{
                r.setDataSource(this,source);
                Bitmap image=r.getFrameAtTime(at,MediaMetadataRetriever.OPTION_CLOSEST);
                if(image==null)throw new IOException("No decoded frame");
                ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.DISPLAY_NAME,"Snapshot "+System.currentTimeMillis()+".png");
                values.put(MediaStore.MediaColumns.MIME_TYPE,"image/png");values.put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/Media Downloader/Screenshots");
                values.put(MediaStore.MediaColumns.IS_PENDING,1);
                output=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
                if(output==null)throw new IOException("No storage");
                try(OutputStream out=getContentResolver().openOutputStream(output)){
                    if(out==null||!image.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("PNG write failed");
                }finally{image.recycle();}
                ContentValues visible=new ContentValues();visible.put(MediaStore.MediaColumns.IS_PENDING,0);
                if(getContentResolver().update(output,visible,null,null)!=1)throw new IOException("Publish failed");
                handler.post(()->toast("Snapshot saved"));
            }catch(Exception e){
                if(output!=null)getContentResolver().delete(output,null,null);handler.post(()->toast("Snapshot unavailable"));
            }finally{try{r.release();}catch(Exception ignored){}}
        });
    }
    private void toast(String t){if(!isDestroyed())Toast.makeText(this,t,Toast.LENGTH_SHORT).show();}
    @Override protected void onPause(){lifecycleActive=false;handler.removeCallbacks(ticker);super.onPause();if(video!=null){position=video.getCurrentPosition();video.pause();playing=false;}}
    @Override protected void onResume(){super.onResume();lifecycleActive=true;if(video!=null&&position>0)video.seekTo(position);scheduleLyrics();}
    @Override protected void onSaveInstanceState(Bundle b){if(video!=null)b.putInt("position",video.getCurrentPosition());super.onSaveInstanceState(b);}
    @Override protected void onDestroy(){worker.shutdown();handler.removeCallbacksAndMessages(null);if(video!=null)video.stopPlayback();super.onDestroy();}
}
