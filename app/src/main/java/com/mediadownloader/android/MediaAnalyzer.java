package com.mediadownloader.android;

import android.content.Context;
import com.mediadownloader.core.Rules;
import org.json.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.atomic.AtomicReference;

final class MediaAnalyzer {
    static final class Preview {
        private final String title,thumbnail; private final List<Integer> heights;
        private final boolean audio,live;
        Preview(String title,String thumbnail,List<Integer> heights,boolean audio,boolean live){
            this.title=title;this.thumbnail=thumbnail;this.heights=Collections.unmodifiableList(new ArrayList<>(heights));this.audio=audio;this.live=live;
        }
        String title(){return title;} String thumbnail(){return thumbnail;} List<Integer> heights(){return heights;}
        boolean audio(){return audio;} boolean live(){return live;}
    }
    private final MediaApp app;
    MediaAnalyzer(MediaApp app){this.app=app;}
    Preview analyze(String url,CancelToken token,File cwd)throws Exception{
        Rules.validatedUrl(url);
        if(LiveProvider.supported(url)){
            try{
                Preview publicRoom=LiveProvider.preview(app,url,token);
                if(publicRoom!=null)return publicRoom;
            }catch(Exception e){app.diagnostics.event("analysis.public_live_fallback");}
        }
        for(Rules.Layer layer:Rules.nativeLayers(app.settings.cookies().isFile())){
            if(token.stopped())throw new IOException("Cancelled");
            if(layer==Rules.Layer.NATIVE_RECOVERY||layer==Rules.Layer.ALTERNATE_NATIVE)break;
            ArrayList<String> args=new ArrayList<>(Arrays.asList("--dump-single-json","--skip-download","--no-playlist","--no-warnings","--socket-timeout","15","--retries","1"));
            File cookieCopy=null;
            try{
                if(layer==Rules.Layer.COOKIES){
                    cookieCopy=new File(cwd,"analysis-cookies.txt");
                    try(InputStream in=new FileInputStream(app.settings.cookies());OutputStream out=new FileOutputStream(cookieCopy)){NativeRuntime.copy(in,out);}
                    Collections.addAll(args,"--cookies",cookieCopy.getAbsolutePath());
                }
                args.add("--");args.add(url);
                AtomicReference<String> info=new AtomicReference<>();
                int exit=app.runtime.yt(args,cwd,token,line->{if(line.startsWith("{")&&line.endsWith("}"))info.set(line);});
                if(exit!=0||info.get()==null)continue;
                JSONObject json=new JSONObject(info.get());
                ArrayList<Integer> h=new ArrayList<>();
                boolean audio=false;
                JSONArray formats=json.optJSONArray("formats");
                if(formats!=null){
                    for(int i=0;i<formats.length();i++){
                        JSONObject f=formats.optJSONObject(i);if(f==null)continue;
                        String v=f.optString("vcodec","none"),a=f.optString("acodec","none");
                        if(!"none".equals(v))h.add(f.optInt("height"));
                        if(!"none".equals(a)&&!a.isEmpty())audio=true;
                    }
                }
                if(formats==null){h.add(json.optInt("height")); audio=!"none".equals(json.optString("acodec","none"));}
                return new Preview(Rules.safeName(json.optString("title","Media")),json.optString("thumbnail"),
                        new ArrayList<>(Rules.validHeights(h)),audio,json.optBoolean("is_live",false));
            }finally{if(cookieCopy!=null)cookieCopy.delete();}
        }
        throw new IOException("Media analysis failed. Check access or the connection.");
    }
}
