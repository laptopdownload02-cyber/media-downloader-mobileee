package com.mediadownloader.android;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class GalleryActivity extends Activity {
    private final ExecutorService loader=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private ArrayList<String> images;
    private ImageView image;
    private TextView label;
    private int current,request;
    private Bitmap bitmap;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);images=getIntent().getStringArrayListExtra("images");
        if(images==null)images=new ArrayList<>();current=state==null?0:state.getInt("current");
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(StudioAppearance.of(this).background);
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,w)->{android.graphics.Insets b=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(b.left,b.top,b.right,b.bottom);return w;});
        Button back=new Button(this);back.setText("Back");back.setOnClickListener(v->finish());root.addView(back);
        label=new TextView(this);label.setTextColor(StudioAppearance.of(this).ink);label.setGravity(Gravity.CENTER);root.addView(label);
        image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);root.addView(image,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER);
        Button prev=new Button(this);prev.setText("Previous");prev.setOnClickListener(v->{if(current>0){current--;load();}});
        Button next=new Button(this);next.setText("Next");next.setOnClickListener(v->{if(current+1<images.size()){current++;load();}});
        Button share=new Button(this);share.setText("Share");share.setOnClickListener(v->share());
        controls.addView(prev);controls.addView(next);controls.addView(share);root.addView(controls);
        setContentView(root);load();
    }
    private void load(){
        if(images.isEmpty()){label.setText("No saved image");return;}
        current=Math.max(0,Math.min(current,images.size()-1));int ticket=++request;
        final Uri uri=Uri.parse(images.get(current));label.setText((current+1)+" / "+images.size()+" • Loading");
        loader.execute(()->{
            Bitmap result=null;
            try{
                BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
                try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException();BitmapFactory.decodeStream(in,null,o);}
                if(o.outWidth<=0||o.outHeight<=0)throw new IOException();
                o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>1800)o.inSampleSize*=2;
                o.inJustDecodeBounds=false;
                try(InputStream in=getContentResolver().openInputStream(uri)){if(in!=null)result=BitmapFactory.decodeStream(in,null,o);}
            }catch(Exception ignored){}
            final Bitmap decoded=result;
            main.post(()->{
                if(isDestroyed()||ticket!=request){if(decoded!=null)decoded.recycle();return;}
                image.setImageDrawable(null);if(bitmap!=null)bitmap.recycle();bitmap=decoded;
                if(decoded!=null){image.setImageBitmap(decoded);label.setText((current+1)+" / "+images.size());}
                else label.setText("Image unavailable");
            });
        });
    }
    private void share(){
        if(images.isEmpty())return;Uri uri=Uri.parse(images.get(current));
        Intent i=new Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i,"Share image"));
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("current",current);}
    @Override protected void onDestroy(){loader.shutdownNow();main.removeCallbacksAndMessages(null);image.setImageDrawable(null);if(bitmap!=null)bitmap.recycle();super.onDestroy();}
}
