package com.mediadownloader.android;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import com.mediadownloader.core.Rules;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService analysisWorker=Executors.newSingleThreadExecutor();
    private final ExecutorService ioWorker=Executors.newSingleThreadExecutor();
    private MediaApp app; private LinearLayout root,body,nav;
    private int tab,background,panel,ink,muted,accent,outline;
    private EditText input,search;
    private TextView previewText,status;
    private ImageView thumbnail;
    private Spinner mode,quality;
    private Button analyzeBtn,downloadBtn;
    private ListView list; private QueueAdapter adapter;
    private MediaAnalyzer.Preview preview;
    private String previewUrl="",draft="";
    private CancelToken analyzeToken;
    private long generation;
    private final Runnable updateRows=()->{if(adapter!=null)adapter.refresh();};
    private final Runnable dataListener=()->handler.post(()->{
        handler.removeCallbacks(updateRows);handler.postDelayed(updateRows,180);
    });
    private static final int COOKIE_REQUEST=801,LOG_REQUEST=802,BACKUP_REQUEST=803,RESTORE_REQUEST=804,RELINK_REQUEST=805;
    private String relinkJob="";

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);app=(MediaApp)getApplication();
        if(saved!=null){tab=saved.getInt("tab",0);draft=saved.getString("draft","");relinkJob=saved.getString("relinkJob","");}
        acceptShare(getIntent());build();
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},800);
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);acceptShare(intent);build();}
    private void acceptShare(Intent intent){
        if(intent!=null&&Intent.ACTION_SEND.equals(intent.getAction())){
            String text=intent.getStringExtra(Intent.EXTRA_TEXT);
            if(text!=null){draft=text.trim();tab=0;}
        }
    }
    @Override public void onStart(){super.onStart();app.jobs.subscribe(dataListener);updateRows.run();}
    @Override public void onStop(){app.jobs.unsubscribe(dataListener);super.onStop();}
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putInt("tab",tab);b.putString("draft",draft);b.putString("relinkJob",relinkJob);
    }
    @Override protected void onDestroy(){
        cancelAnalysis();analysisWorker.shutdown();ioWorker.shutdown();handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private GradientDrawable rounded(int color,int radius,int border){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setTypeface(getResources().getFont(bold?R.font.geist_bold:R.font.geist_regular));return t;
    }
    private Button button(String value,boolean primary,Runnable click){
        Button b=new Button(this);b.setAllCaps(false);b.setText(value);b.setTextSize(13);
        b.setTextColor(primary?(app.settings.light()?Color.WHITE:0xff14161c):ink);b.setBackground(rounded(primary?accent:panel,16,primary?0:outline));
        b.setPadding(dp(12),dp(8),dp(12),dp(8));b.setMinHeight(dp(44));b.setMinimumHeight(dp(44));b.setOnClickListener(v->click.run());return b;
    }
    private void pad(View view,int horizontal,int vertical){view.setPadding(dp(horizontal),dp(vertical),dp(horizontal),dp(vertical));}
    private LinearLayout.LayoutParams margins(int w,int h,int top,int bottom){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h);p.topMargin=dp(top);p.bottomMargin=dp(bottom);return p;
    }
    private void colors(){
        StudioAppearance appearance=StudioAppearance.of(this);
        background=appearance.background;panel=appearance.panel;ink=appearance.ink;muted=appearance.muted;accent=appearance.accent;outline=appearance.outline;
    }
    private void build(){
        cancelAnalysis();preview=null;previewUrl="";adapter=null;input=null;search=null;
        colors();root=column();root.setBackgroundColor(background);pad(root,14,8);
        setContentView(root);
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((view,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            view.setPadding(dp(14)+bars.left,dp(8)+bars.top,dp(14)+bars.right,dp(8)+bars.bottom);return insets;
        });
        getWindow().setStatusBarColor(background);getWindow().setNavigationBarColor(background);
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController ctl=getWindow().getInsetsController();
            if(ctl!=null)ctl.setSystemBarsAppearance(app.settings.light()?WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS:0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
        LinearLayout header=row();
        ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_matrix);
        header.addView(icon,new LinearLayout.LayoutParams(dp(36),dp(36)));
        LinearLayout brand=column();
        TextView title=text("Media Downloader",20,ink,true);brand.addView(title);
        status=text("Android • "+BuildConfig.VERSION_NAME,11,muted,false);brand.addView(status);
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,-2,1);bp.leftMargin=dp(10);header.addView(brand,bp);
        root.addView(header,margins(-1,-2,0,12));
        HorizontalScrollView scroller=new HorizontalScrollView(this);scroller.setHorizontalScrollBarEnabled(false);
        nav=row();scroller.addView(nav);
        String[] labels={"Downloads","Other Media","Music Studio","History","Settings","Statistics"};
        for(int i=0;i<labels.length;i++){
            final int page=i<2?i:i-1;Button b=button(labels[i],i!=2&&tab==page,i==2?()->startActivity(new Intent(this,MusicStudioActivity.class)):()->{if(tab!=page){tab=page;build();}});
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,dp(44));p.rightMargin=dp(6);nav.addView(b,p);
        }
        root.addView(scroller,margins(-1,-2,0,12));
        body=column();root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        if(!app.jobs.healthy()){
            TextView message=text("Queue storage could not be restored. Your files have not been overwritten.",14,muted,true);
            body.addView(message);
        }
        if(tab==0||tab==1) downloads();
        else if(tab==2) history();
        else if(tab==3)settings();
        else statistics();
    }
    private void downloads(){
        LinearLayout composer=column();composer.setBackground(rounded(panel,20,outline));pad(composer,12,12);
        input=new EditText(this);input.setTextColor(ink);input.setHintTextColor(muted);
        input.setTextSize(14);input.setSingleLine(true);input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("Paste a media link");input.setText(draft);input.setSelectAllOnFocus(false);input.setPadding(dp(12),dp(8),dp(12),dp(8));
        input.setBackground(rounded(background,12,outline));composer.addView(input,margins(-1,dp(48),0,8));
        LinearLayout actions=row();
        Button paste=button("Paste",false,()->{
            android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if(clipboard.hasPrimaryClip()&&clipboard.getPrimaryClip()!=null&&clipboard.getPrimaryClip().getItemCount()>0){
                CharSequence content=clipboard.getPrimaryClip().getItemAt(0).coerceToText(this);
                if(content!=null){input.setText(content.toString().trim());input.setSelection(input.length());}
            }else toast("Clipboard is empty");
        });
        analyzeBtn=button("Analyze",false,this::analyze);
        actions.addView(paste,new LinearLayout.LayoutParams(0,dp(44),1));
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(0,dp(44),1);ap.leftMargin=dp(8);actions.addView(analyzeBtn,ap);
        composer.addView(actions);
        LinearLayout extra=row();
        extra.addView(button("Batch links",false,this::batchDialog),new LinearLayout.LayoutParams(0,dp(44),1));
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(0,dp(44),1);pp.leftMargin=dp(8);
        extra.addView(button("Playlist",false,this::playlistDialog),pp);
        composer.addView(extra,margins(-1,-2,6,0));
        if(tab==1)composer.addView(button("Download image gallery",false,()->{
            try{
                String url=Rules.validatedUrl(input.getText().toString());
                new AlertDialog.Builder(this).setTitle("Image gallery")
                    .setMessage("Download supported images from this authorized link (up to 500 images)?")
                    .setNegativeButton("Cancel",null).setPositiveButton("Download",(d,w)->{
                        try{
                            Job job=new Job(url,Rules.platform(url)+" gallery",Rules.Scope.OTHER,Rules.Kind.IMAGE,0);
                            if(app.jobs.enqueue(job)){startTransfer(DownloadService.ACTION_RUN,null);toast("Gallery added");}
                            else toast("Identical gallery already exists");
                        }catch(Exception ex){toast("Cannot add gallery safely");}
                    }).show();
            }catch(Exception ex){toast("Paste a valid HTTPS gallery link");}
        }),margins(-1,dp(44),6,0));
        previewText=text("Paste a link, then Download or Analyze for available quality.",13,muted,false);previewText.setMaxLines(2);
        LinearLayout previewRow=row();
        thumbnail=new ImageView(this);thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbnail.setBackground(rounded(background,8,outline));thumbnail.setVisibility(View.GONE);
        LinearLayout.LayoutParams thumbParams=new LinearLayout.LayoutParams(dp(88),dp(56));thumbParams.rightMargin=dp(8);
        previewRow.addView(thumbnail,thumbParams);previewRow.addView(previewText,new LinearLayout.LayoutParams(0,-2,1));
        composer.addView(previewRow,margins(-1,-2,12,6));
        LinearLayout selects=row();
        mode=spinner(Arrays.asList("Video","Audio","Live recording","Image gallery"));quality=spinner(defaultQualities());
        selects.addView(mode,new LinearLayout.LayoutParams(0,dp(48),1));
        LinearLayout.LayoutParams qp=new LinearLayout.LayoutParams(0,dp(48),1);qp.leftMargin=dp(8);selects.addView(quality,qp);
        composer.addView(selects);
        downloadBtn=button("Download",true,this::enqueue);
        setDownloadEnabled(validInput());
        composer.addView(downloadBtn,margins(-1,dp(48),8,0));
        body.addView(composer,margins(-1,-2,0,10));
        input.addTextChangedListener(new SimpleWatcher(){
            @Override public void afterTextChanged(Editable e){
                draft=e.toString();cancelAnalysis();preview=null;previewUrl="";
                previewText.setText("Analyze for available quality, or download directly.");thumbnail.setImageDrawable(null);thumbnail.setVisibility(View.GONE);
                spinnerValues(mode,Arrays.asList("Video","Audio","Live recording","Image gallery"));spinnerValues(quality,defaultQualities());setDownloadEnabled(validInput());
                analyzeBtn.setEnabled(true);
            }
        });
        mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){quality.setEnabled(!"Audio".equals(String.valueOf(mode.getSelectedItem())));}
        });
        LinearLayout listHeader=row();listHeader.addView(text("Queue",16,ink,true),new LinearLayout.LayoutParams(0,-2,1));
        Button resume=button("Resume",false,()->startTransfer(DownloadService.ACTION_RUN,null));listHeader.addView(resume);
        body.addView(listHeader,margins(-1,-2,0,4));makeList(false);
    }
    private Spinner spinner(List<String> values){
        Spinner s=new Spinner(this,Spinner.MODE_DROPDOWN);s.setBackground(rounded(background,12,outline));s.setPadding(dp(8),0,dp(8),0);
        spinnerValues(s,values);return s;
    }
    private void spinnerValues(Spinner s,List<String> values){
        ArrayAdapter<String> a=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,values){
            private View tint(View v){if(v instanceof TextView){((TextView)v).setTextColor(ink);((TextView)v).setTextSize(13);v.setBackgroundColor(background);}return v;}
            @Override public View getView(int p,View v,android.view.ViewGroup parent){return tint(super.getView(p,v,parent));}
            @Override public View getDropDownView(int p,View v,android.view.ViewGroup parent){return tint(super.getDropDownView(p,v,parent));}
        };
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);
    }
    private List<String> defaultQualities(){return Arrays.asList("Best available","4320p","2160p","1440p","1080p","720p","480p","360p");}
    private boolean validInput(){try{if(input==null)return false;Rules.validatedUrl(input.getText().toString());return true;}catch(RuntimeException e){return false;}}
    private void setDownloadEnabled(boolean enabled){if(downloadBtn!=null){downloadBtn.setEnabled(enabled);downloadBtn.setAlpha(enabled?1f:.5f);}}
    private void cancelAnalysis(){generation++;if(analyzeToken!=null)analyzeToken.stop();analyzeToken=null;}

    private void analyze(){
        final String url;
        try{url=Rules.validatedUrl(input.getText().toString());}catch(IllegalArgumentException e){toast(e.getMessage());return;}
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);
        cancelAnalysis();long ticket=generation;CancelToken token=new CancelToken();analyzeToken=token;
        analyzeBtn.setEnabled(false);setDownloadEnabled(true);previewText.setText("Reading media information…");
        analysisWorker.execute(()->{
            File work=new File(getCacheDir(),"analysis/"+UUID.randomUUID());
            try{
                if(token.stopped())return;
                if(!work.mkdirs())throw new IOException("Could not prepare analyzer");
                MediaAnalyzer.Preview result=new MediaAnalyzer(app).analyze(url,token,work);
                handler.post(()->{
                    if(ticket!=generation||isDestroyed()||input==null)return;
                    preview=result;previewUrl=url;previewText.setText(result.title()+(result.live()?" • LIVE":"")+(result.uploader().isEmpty()?"":" • "+result.uploader()));
                    ArrayList<String> modes=new ArrayList<>();
                    if(result.live())modes.add("Live recording");
                    else if(result.video())modes.add("Video");
                    if(result.audio()&&!result.live())modes.add("Audio");
                    modes.add("Image gallery");
                    ArrayList<String> qualities=new ArrayList<>();qualities.add("Best available");
                    for(int n:result.heights())qualities.add(n+"p");
                    spinnerValues(mode,modes);spinnerValues(quality,qualities);
                    analyzeBtn.setEnabled(true);setDownloadEnabled(true);
                    loadThumbnail(result.thumbnail(),ticket);
                });
            }catch(Exception e){
                app.diagnostics.event("analysis.failure "+e.getClass().getSimpleName());
                handler.post(()->{
                    if(ticket!=generation||isDestroyed()||input==null)return;
                    previewText.setText("Analyze failed. Check Diagnostics for the cause, or try direct Download.");
                    analyzeBtn.setEnabled(true);setDownloadEnabled(validInput());
                });
            }finally{DownloadEngine.deleteTree(work);}
        });
    }
    private void loadThumbnail(String address,long ticket){
        if(address==null||!address.startsWith("https://"))return;
        ioWorker.execute(()->{
            javax.net.ssl.HttpsURLConnection connection=null;
            try{
                connection=(javax.net.ssl.HttpsURLConnection)new java.net.URL(address).openConnection();
                connection.setConnectTimeout(5000);connection.setReadTimeout(5000);connection.setInstanceFollowRedirects(false);
                if(connection.getResponseCode()!=200)return;
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                try(InputStream in=connection.getInputStream()){
                    byte[] buf=new byte[8192];int n;
                    while((n=in.read(buf))!=-1){if(bytes.size()+n>1500000)return;bytes.write(buf,0,n);}
                }
                byte[] data=bytes.toByteArray();
                android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();
                opts.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,opts);
                if(opts.outWidth<=0||opts.outHeight<=0)return;
                opts.inJustDecodeBounds=false;opts.inSampleSize=1;
                while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>512)opts.inSampleSize*=2;
                android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,opts);
                if(bitmap!=null)handler.post(()->{if(ticket==generation&&!isDestroyed()&&thumbnail!=null){thumbnail.setImageBitmap(bitmap);thumbnail.setVisibility(View.VISIBLE);}});
            }catch(Exception ignored){}finally{if(connection!=null)connection.disconnect();}
        });
    }
    private void batchDialog(){
        EditText multi=new EditText(this);multi.setMinLines(4);multi.setMaxLines(8);multi.setHint("One HTTPS link per line");
        new AlertDialog.Builder(this).setTitle("Batch links").setView(multi).setNegativeButton("Cancel",null)
            .setPositiveButton("Review",(d,w)->{
                try{reviewBatch(BatchPlanner.batch(multi.getText().toString()));}
                catch(IllegalArgumentException e){toast(e.getMessage());}
            }).show();
    }
    private void playlistDialog(){
        final String url;
        try{url=Rules.validatedUrl(input.getText().toString());}catch(IllegalArgumentException e){toast(e.getMessage());return;}
        cancelAnalysis();long ticket=generation;CancelToken token=new CancelToken();analyzeToken=token;
        previewText.setText("Reading up to 100 playlist items…");
        analyzeBtn.setEnabled(false);setDownloadEnabled(false);
        analysisWorker.execute(()->{
            File work=new File(getCacheDir(),"playlist/"+UUID.randomUUID());
            try{
                List<BatchPlanner.Entry> entries=BatchPlanner.playlist(app,url,token,work);
                handler.post(()->{if(ticket==generation&&!isDestroyed()){previewText.setText(entries.size()+" playlist items found");analyzeBtn.setEnabled(true);reviewBatch(entries);}});
            }catch(Exception e){
                handler.post(()->{if(ticket==generation&&!isDestroyed()){previewText.setText("Could not resolve playlist");analyzeBtn.setEnabled(true);}});
            }finally{DownloadEngine.deleteTree(work);}
        });
    }
    private void reviewBatch(List<BatchPlanner.Entry> entries){
        LinearLayout layout=column();pad(layout,16,8);
        layout.addView(text(entries.size()+" individual tasks. Each file is verified separately. Maximum 100 items.",14,ink,false));
        Spinner format=spinner(Arrays.asList("Video","Audio"));
        Spinner h=spinner(Arrays.asList("Best available","2160p","1440p","1080p","720p","480p","360p"));
        layout.addView(format);layout.addView(h);
        final Rules.Scope scope=tab==1?Rules.Scope.OTHER:Rules.Scope.MAIN;
        new AlertDialog.Builder(this).setTitle("Add batch").setView(layout).setNegativeButton("Cancel",null)
            .setPositiveButton("Download",(d,w)->{
                Rules.Kind kind="Audio".equals(String.valueOf(format.getSelectedItem()))?Rules.Kind.AUDIO:Rules.Kind.VIDEO;
                String val=String.valueOf(h.getSelectedItem());int height=kind==Rules.Kind.AUDIO||"Best available".equals(val)?0:Integer.parseInt(val.replace("p",""));
                ioWorker.execute(()->{
                    int added=0;
                    try{
                        for(BatchPlanner.Entry item:entries){Job itemJob=new Job(item.url,item.title,scope,kind,height);itemJob.options=app.settings.desktopOptions();if(app.jobs.enqueue(itemJob))added++;}
                        final int count=added;
                        handler.post(()->{if(!isDestroyed()){if(count>0)startTransfer(DownloadService.ACTION_RUN,null);toast(count+" tasks added");}});
                    }catch(Exception e){
                        final int count=added;
                        handler.post(()->{if(!isDestroyed())toast(count+" tasks saved; queue storage needs attention");});
                    }
                });
            }).show();
    }

    private void enqueue(){
        try{
            String url=Rules.validatedUrl(input.getText().toString());
            boolean analyzed=preview!=null&&url.equals(previewUrl);
            String choice=String.valueOf(mode.getSelectedItem());
            Rules.Kind kind="Audio".equals(choice)?Rules.Kind.AUDIO:"Live recording".equals(choice)?Rules.Kind.LIVE:"Image gallery".equals(choice)?Rules.Kind.IMAGE:Rules.Kind.VIDEO;
            String selected=String.valueOf(quality.getSelectedItem());
            int h=kind==Rules.Kind.AUDIO||kind==Rules.Kind.IMAGE||"Best available".equals(selected)?0:Integer.parseInt(selected.replace("p",""));
            Job j=new Job(url,analyzed?preview.title():Rules.platform(url)+" media",tab==1?Rules.Scope.OTHER:Rules.Scope.MAIN,kind,h);
            j.options=app.settings.desktopOptions();j.requiresAudio=!analyzed||preview.audio();
            if(!app.jobs.enqueue(j)){toast("An identical task already exists in queue or history");return;}
            startTransfer(DownloadService.ACTION_RUN,null);toast("Added to queue");
        }catch(Exception e){toast("Cannot add task safely");app.diagnostics.event("queue.enqueue_failed");}
    }
    private void startTransfer(String action,String id){
        try{
            Intent intent=new Intent(this,DownloadService.class).setAction(action);
            if(id!=null)intent.putExtra(DownloadService.JOB,id);
            startForegroundService(intent);
        }catch(RuntimeException e){app.diagnostics.event("service.start_failed");toast("Transfer could not start. Reopen the app and tap Resume.");}
    }
    private void history(){
        search=new EditText(this);search.setTextColor(ink);search.setHintTextColor(muted);search.setHint("Search title or website");search.setSingleLine(true);search.setTextSize(14);pad(search,12,6);
        search.setBackground(rounded(panel,14,outline));body.addView(search,margins(-1,dp(48),0,10));
        search.addTextChangedListener(new SimpleWatcher(){@Override public void afterTextChanged(Editable e){if(adapter!=null)adapter.refresh();}});
        makeList(true);
    }
    private void makeList(boolean history){
        list=new ListView(this);list.setDivider(null);list.setDividerHeight(dp(6));list.setCacheColorHint(Color.TRANSPARENT);
        adapter=new QueueAdapter(history);list.setAdapter(adapter);body.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        TextView empty=text(history?"No finished or interrupted tasks":"No pending tasks",14,muted,false);
        empty.setGravity(Gravity.CENTER);body.addView(empty,new LinearLayout.LayoutParams(-1,dp(58)));list.setEmptyView(empty);
    }
    private final class QueueAdapter extends BaseAdapter {
        private final boolean history;
        private final ArrayList<Job> visible=new ArrayList<>();
        QueueAdapter(boolean history){this.history=history;refresh();}
        void refresh(){
            visible.clear();List<Job> all=app.jobs.list();Collections.reverse(all);
            String q=search==null?"":search.getText().toString().trim().toLowerCase(Locale.ROOT);
            for(Job j:all){
                if(history==Rules.active(j.state))continue;
                if(!history&&j.scope!=(tab==1?Rules.Scope.OTHER:Rules.Scope.MAIN))continue;
                if(history&&!q.isEmpty()&&!(j.name+" "+Rules.platform(j.url)).toLowerCase(Locale.ROOT).contains(q))continue;
                visible.add(j);
            }
            notifyDataSetChanged();
        }
        @Override public int getCount(){return visible.size();}
        @Override public Job getItem(int p){return visible.get(p);}
        @Override public long getItemId(int p){return visible.get(p).id.hashCode();}
        @Override public boolean hasStableIds(){return true;}
        @Override public View getView(int p,View old,ViewGroup parent){
            Job j=getItem(p);
            LinearLayout card=old instanceof LinearLayout?(LinearLayout)old:column();card.removeAllViews();pad(card,12,10);card.setBackground(rounded(panel,16,outline));
            card.addView(text(j.name,15,ink,true));
            String quality=j.kind==Rules.Kind.IMAGE?"Images":j.height==0?"Best":j.height+"p";
            card.addView(text(Rules.platform(j.url)+" • "+j.kind+" • "+quality+" • "+j.state,12,muted,false));
            card.addView(text(j.detail+(j.state==Rules.State.COMPLETE&&j.actualHeight>0?" • "+j.actualHeight+"p":""),12,muted,false),margins(-1,-2,5,4));
            if(Rules.active(j.state)){
                MatrixProgressView progress=new MatrixProgressView(MainActivity.this,j.progress,accent,outline);
                LinearLayout meter=row();
                meter.addView(progress,new LinearLayout.LayoutParams(0,dp(10),1));
                MatrixNumberView number=new MatrixNumberView(MainActivity.this,j.progress,accent);
                meter.addView(number,new LinearLayout.LayoutParams(dp(66),dp(19)));
                card.addView(meter,margins(-1,dp(24),2,6));
            }
            LinearLayout actions=row();
            if(j.state==Rules.State.COMPLETE){actions.addView(button("Play",true,()->play(j)));}
            else if(Rules.active(j.state)){actions.addView(button("Stop",false,()->{
                if(j.state==Rules.State.QUEUED){try{app.jobs.transition(j.id,Rules.State.STOPPED,"Stopped before start");}catch(IOException e){toast("Cannot save queue");}}
                else startTransfer(DownloadService.ACTION_STOP,j.id);
            }));}
            else {actions.addView(button("Retry",true,()->{try{
                app.jobs.transition(j.id,Rules.State.QUEUED,"Waiting");startTransfer(DownloadService.ACTION_RUN,null);
            }catch(IOException e){toast("Cannot save queue");}}));}
            if(!Rules.active(j.state)){
                Button more=button("More",false,()->{});more.setOnClickListener(v->{
                    PopupMenu menu=new PopupMenu(MainActivity.this,more);
                    if(j.state==Rules.State.COMPLETE){
                        menu.getMenu().add("Share").setOnMenuItemClickListener(item->{share(j);return true;});
                        if(j.kind!=Rules.Kind.IMAGE)menu.getMenu().add("Relink moved file").setOnMenuItemClickListener(item->{chooseRelink(j);return true;});
                    }
                    menu.getMenu().add("Remove record").setOnMenuItemClickListener(item->{
                        new AlertDialog.Builder(MainActivity.this).setMessage("Remove this history record? The saved media file will not be deleted.").setNegativeButton("Cancel",null)
                            .setPositiveButton("Remove",(d,w)->{try{app.jobs.removeRecord(j.id);new File(getNoBackupFilesDir(),"chat/"+j.id+".jsonl").delete();}catch(IOException e){toast("Cannot save queue");}}).show();
                        return true;
                    });menu.show();
                });actions.addView(more);
            }
            card.addView(actions);return card;
        }
    }
    private void chooseRelink(Job job){
        relinkJob=job.id;
        Intent choose=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(job.kind==Rules.Kind.AUDIO?"audio/*":"video/*").addCategory(Intent.CATEGORY_OPENABLE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(choose,RELINK_REQUEST);
    }
    private void play(Job job){
        if(job.uri.isEmpty()){toast("File unavailable");return;}
        if(job.kind==Rules.Kind.IMAGE){
            Intent gallery=new Intent(this,GalleryActivity.class).putStringArrayListExtra("images",new ArrayList<>(job.mediaUris));
            startActivity(gallery);return;
        }
        Intent i=new Intent(this,PlayerActivity.class).setData(Uri.parse(job.uri));i.putExtra("title",job.name).putExtra("jobId",job.id);startActivity(i);
    }
    private void share(Job j){
        if(j.uri.isEmpty()){toast("File unavailable");return;}
        Uri uri=Uri.parse(j.uri);
        Intent i=new Intent(Intent.ACTION_SEND).setType(j.kind==Rules.Kind.IMAGE?"image/*":j.kind==Rules.Kind.AUDIO?"audio/*":"video/*")
                .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivity(Intent.createChooser(i,"Share media"));}catch(RuntimeException e){toast("File unavailable");}
    }

    private void statistics(){
        ScrollView scroll=new ScrollView(this);LinearLayout content=column();scroll.addView(content);body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView result=text("Calculating saved media…",14,muted,false);content.addView(result);
        List<Job> snapshot=app.jobs.list();
        ioWorker.execute(()->{
            int done=0,failed=0,pending=0,interrupted=0,available=0;long known=0;
            Map<String,Integer> sites=new TreeMap<>();
            for(Job job:snapshot){
                if(job.state==Rules.State.COMPLETE){
                    done++;sites.put(Rules.platform(job.url),sites.getOrDefault(Rules.platform(job.url),0)+1);
                    try(android.database.Cursor cursor=getContentResolver().query(Uri.parse(job.uri),new String[]{android.provider.MediaStore.MediaColumns.SIZE},null,null,null)){
                        if(cursor!=null&&cursor.moveToFirst()){available++;known+=Math.max(0,cursor.getLong(0));}
                    }catch(RuntimeException ignored){}
                }else if(job.state==Rules.State.FAILED)failed++;
                else if(Rules.active(job.state))pending++;
                else interrupted++;
            }
            StringBuilder stat=new StringBuilder();
            stat.append("Completed: ").append(done).append("\n")
                .append("Available in storage: ").append(available).append("\n")
                .append("Stored media size: ").append(android.text.format.Formatter.formatFileSize(this,known)).append("\n")
                .append("Queued or running: ").append(pending).append("\n")
                .append("Failed: ").append(failed).append("\n")
                .append("Stopped or interrupted: ").append(interrupted).append("\n\nDownloads by source\n");
            for(Map.Entry<String,Integer> e:sites.entrySet())stat.append(e.getKey()).append(": ").append(e.getValue()).append("\n");
            handler.post(()->{if(!isDestroyed()&&tab==4)result.setText(stat.toString());});
        });
    }
    private void desktopOptionsDialog(){
        DesktopOptions old=app.settings.desktopOptions();
        ScrollView scroll=new ScrollView(this);LinearLayout form=column();pad(form,16,8);scroll.addView(form);
        String[][] labels={{"Audio format","M4A","MP3"},{"Audio language","Default","Indonesian","English","Japanese"},
            {"File naming","Title [ID]","Title","Date - Title","Title [Quality]","Account - Title","Title - Account","Date - Account - Title"},
            {"Subtitle language","Indonesian + English","Indonesian","English","Japanese + English","All languages"},
            {"Speed limit","Unlimited","500 KB/s","1 MB/s","2 MB/s","5 MB/s","10 MB/s"}};
        String[][] values={{"audioFormat","m4a","mp3"},{"audioLanguage","default","id","en","ja"},
            {"naming","title_id","title","date","quality","account_title","title_account","date_account_title"},
            {"subtitleLanguage","id_en","id","en","ja_en","all"},{"speedLimit","unlimited","500k","1m","2m","5m","10m"}};
        List<Spinner> choices=new ArrayList<>();
        for(int i=0;i<labels.length;i++){
            form.addView(text(labels[i][0],14,ink,true));
            Spinner field=spinner(Arrays.asList(Arrays.copyOfRange(labels[i],1,labels[i].length)));
            field.setSelection(Math.max(0,Arrays.asList(Arrays.copyOfRange(values[i],1,values[i].length)).indexOf(old.string(values[i][0]))));
            form.addView(field,margins(-1,dp(48),0,8));choices.add(field);
        }
        form.addView(text("Parallel stream fragments",14,ink,true));
        Spinner fragments=spinner(Arrays.asList("1 (recommended)","2","3","4"));fragments.setSelection(old.number("fragments")-1);form.addView(fragments,margins(-1,dp(48),0,8));
        String[] keys={"subtitles","embedSubtitles","automaticSubtitles","metadata","compatibleBest","liveFromStart","platformFolders","dupLiveHistory"};
        String[] names={"Save subtitle files","Embed subtitles","Include automatic captions","Embed metadata","Compatible best quality (up to 1080p)","YouTube live from start","Separate platform folders","Check completed live recording duplicates"};
        ArrayList<Switch> switches=new ArrayList<>();
        for(int i=0;i<keys.length;i++){
            Switch v=new Switch(this);v.setText(names[i]);v.setTextColor(ink);v.setChecked(old.enabled(keys[i]));
            form.addView(v,margins(-1,dp(48),0,4));switches.add(v);
        }
        new AlertDialog.Builder(this).setTitle("Download preferences").setView(scroll).setNegativeButton("Cancel",null)
            .setPositiveButton("Save",(d,w)->{
                try{
                    org.json.JSONObject next=new org.json.JSONObject();
                    for(int i=0;i<values.length;i++)next.put(values[i][0],values[i][1+choices.get(i).getSelectedItemPosition()]);
                    for(int i=0;i<keys.length;i++)next.put(keys[i],switches.get(i).isChecked());
                    next.put("fragments",fragments.getSelectedItemPosition()+1);
                    app.settings.desktopOptions(new DesktopOptions(next));toast("Preferences saved");
                }catch(org.json.JSONException ex){toast("Preferences could not be saved");}
            }).show();
    }
    private void settings(){
        ScrollView scroll=new ScrollView(this);LinearLayout content=column();scroll.addView(content);body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        content.addView(button("Local media tools",false,()->startActivity(new Intent(this,MediaToolsActivity.class))),margins(-1,dp(48),0,8));
        content.addView(text("Downloads",17,ink,true),margins(-1,-2,0,8));
        content.addView(button("Download preferences",false,this::desktopOptionsDialog),margins(-1,dp(48),0,8));
        content.addView(text("Simultaneous transfers",14,ink,false));
        Spinner parallel=spinner(Arrays.asList("1 (recommended)","2","3"));parallel.setSelection(app.settings.parallel()-1);
        parallel.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){app.settings.parallel(pos+1);}
        });content.addView(parallel,margins(-1,dp(48),3,10));
        content.addView(text("Live disconnect recovery",14,ink,false));
        Spinner timeout=spinner(Arrays.asList("10 seconds","30 seconds"));timeout.setSelection(app.settings.recoverySeconds()==10?0:1);
        timeout.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){app.settings.recoverySeconds(pos==0?10:30);}
        });content.addView(timeout,margins(-1,dp(48),3,10));
        Switch captureChat=new Switch(this);captureChat.setText("Save SHOWROOM public chat locally");captureChat.setTextColor(ink);
        captureChat.setChecked(app.settings.captureChat());captureChat.setOnCheckedChangeListener((v,on)->app.settings.captureChat(on));
        content.addView(captureChat,margins(-1,dp(48),0,10));
        content.addView(button("Import authorized cookies",false,()->{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(intent,COOKIE_REQUEST);
        }),margins(-1,dp(48),2,6));
        content.addView(button("Remove imported cookies",false,()->{app.settings.cookies().delete();toast("Imported cookies removed");}),margins(-1,dp(48),2,12));
        content.addView(text("Appearance",17,ink,true),margins(-1,-2,6,8));
        Spinner theme=spinner(Arrays.asList(StudioAppearance.names()));theme.setSelection(Arrays.asList(StudioAppearance.names()).indexOf(app.settings.theme()));
        theme.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int position,long id){String name=StudioAppearance.names()[position];if(!name.equals(app.settings.theme())){app.settings.theme(name);build();}}
        });content.addView(theme,margins(-1,dp(48),0,8));
        content.addView(text("Backup and restore",17,ink,true),margins(-1,-2,12,8));
        content.addView(button("Export settings backup",false,()->{
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE,"media-downloader-settings.json");startActivityForResult(intent,BACKUP_REQUEST);
        }),margins(-1,dp(48),2,6));
        content.addView(button("Restore settings",false,()->{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent,RESTORE_REQUEST);
        }),margins(-1,dp(48),2,6));
        content.addView(text("Diagnostics",17,ink,true),margins(-1,-2,12,8));
        Switch logs=new Switch(this);logs.setText("Record local diagnostic events");logs.setTextColor(ink);logs.setChecked(app.settings.logging());
        logs.setOnCheckedChangeListener((v,on)->app.settings.logging(on));content.addView(logs,margins(-1,dp(48),0,4));
        content.addView(button("Show diagnostic log",false,()->new AlertDialog.Builder(this).setTitle("Diagnostics").setMessage(app.diagnostics.read()).setPositiveButton("Close",null).show()),margins(-1,dp(48),2,6));
        content.addView(button("Export diagnostic log",false,()->{
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"media-downloader-diagnostics.txt");
            startActivityForResult(intent,LOG_REQUEST);
        }),margins(-1,dp(48),2,6));
        content.addView(button("Clear diagnostics",false,()->new AlertDialog.Builder(this).setMessage("Clear local diagnostic events?")
                .setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{app.diagnostics.clear();toast("Cleared");}).show()),margins(-1,dp(48),2,6));
        content.addView(button("Check download engine",true,()->{
            toast("Checking engine…");
            ioWorker.execute(()->{
                try{
                    StringBuilder output=new StringBuilder();
                    int code=app.runtime.selfCheck(new CancelToken(),line->{if(output.length()<180)output.append(line).append(' ');});
                    handler.post(()->toast(code==0?"Engine ready: "+output:"Engine check failed"));
                }catch(Exception e){app.diagnostics.event("runtime.self_check_failed");handler.post(()->toast("Engine check failed"));}
            });
        }),margins(-1,dp(48),8,8));
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(request==RELINK_REQUEST){
            String id=relinkJob;relinkJob="";Job job=app.jobs.get(id);if(job==null)return;
            try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
            catch(SecurityException e){toast("Selected file does not permit persistent access");return;}
            ioWorker.execute(()->{
                try{
                    Job expected=new Job(job.url,job.name,job.scope,job.kind,job.actualHeight);expected.requiresAudio=job.requiresAudio;
                    MediaVerifier.Result checked=MediaVerifier.verify(this,uri,expected);
                    app.jobs.relink(job.id,uri.toString(),checked.height());
                    handler.post(()->toast("Media relinked"));
                }catch(Exception e){handler.post(()->toast("Selected file could not be verified. Original record unchanged."));}
            });
        }else if(request==COOKIE_REQUEST){
            ioWorker.execute(()->{
                File tmp=new File(app.getNoBackupFilesDir(),"cookies-import.tmp");
                try(InputStream stream=getContentResolver().openInputStream(uri)){
                    if(stream==null)throw new IOException("No file");
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    byte[] buf=new byte[8192];int n;
                    while((n=stream.read(buf))!=-1){if(bytes.size()+n>2*1024*1024)throw new IOException("Too large");bytes.write(buf,0,n);}
                    String head=new String(bytes.toByteArray(),0,Math.min(256,bytes.size()),StandardCharsets.UTF_8);
                    if(!head.contains("Netscape HTTP Cookie File"))throw new IOException("Not Netscape cookies");
                    try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes.toByteArray());out.getFD().sync();}
                    if(!tmp.renameTo(app.settings.cookies()))throw new IOException("Could not save cookie file");
                    handler.post(()->toast("Cookies stored privately"));
                }catch(Exception e){tmp.delete();handler.post(()->toast("Invalid cookie file or import failed"));}
            });
        }else if(request==BACKUP_REQUEST){
            ioWorker.execute(()->{
                try(OutputStream out=getContentResolver().openOutputStream(uri)){
                    if(out==null)throw new IOException("No destination");
                    out.write(app.settings.backup().toString(2).getBytes(StandardCharsets.UTF_8));
                    handler.post(()->toast("Settings backed up (cookies excluded)"));
                }catch(Exception e){handler.post(()->toast("Settings export failed"));}
            });
        }else if(request==RESTORE_REQUEST){
            ioWorker.execute(()->{
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new IOException("No backup");
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;
                    while((n=in.read(buffer))!=-1){if(bytes.size()+n>65536)throw new IOException("Backup too large");bytes.write(buffer,0,n);}
                    org.json.JSONObject json=new org.json.JSONObject(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
                    if(json.optInt("schema")!=1||!"media-downloader-android-settings".equals(json.optString("format")))throw new IOException("Unsupported backup");
                    handler.post(()->{if(!isDestroyed())new AlertDialog.Builder(this).setMessage("Restore app settings from this backup? Cookies and existing media will not be changed.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Restore",(d,w)->{
                            try{app.settings.restore(json);build();toast("Settings restored");}catch(Exception e){toast("Settings backup is invalid");}
                        }).show();});
                }catch(Exception e){handler.post(()->toast("Backup could not be read"));}
            });
        }else if(request==LOG_REQUEST){
            ioWorker.execute(()->{
                try(OutputStream out=getContentResolver().openOutputStream(uri)){
                    if(out==null)throw new IOException("No destination");out.write(app.diagnostics.read().getBytes(StandardCharsets.UTF_8));
                    handler.post(()->toast("Log exported"));
                }catch(IOException e){handler.post(()->toast("Export failed"));}
            });
        }
    }
    private void toast(String value){if(!isDestroyed())Toast.makeText(this,value,Toast.LENGTH_SHORT).show();}
    private abstract static class SimpleWatcher implements TextWatcher {
        @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
        @Override public void onTextChanged(CharSequence s,int start,int before,int count){}
    }
}
