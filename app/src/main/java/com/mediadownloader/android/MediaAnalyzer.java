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
        private final boolean audio,live,video; private final String uploader; private final long duration;
        Preview(String title,String thumbnail,List<Integer> heights,boolean audio,boolean live){
            this(title,thumbnail,heights,audio,live,true,"",0);
        }
        Preview(String title,String thumbnail,List<Integer> heights,boolean audio,boolean live,boolean video,String uploader,long duration){
            this.title=title;this.thumbnail=thumbnail;this.heights=Collections.unmodifiableList(new ArrayList<>(heights));this.audio=audio;this.live=live;this.video=video;this.uploader=uploader;this.duration=duration;
        }
        String title(){return title;} String thumbnail(){return thumbnail;} List<Integer> heights(){return heights;}
        boolean audio(){return audio;} boolean live(){return live;} boolean video(){return video;} String uploader(){return uploader;} long duration(){return duration;}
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
        EngineFailure problem=new EngineFailure();
        for(Rules.Layer layer:Rules.nativeLayers(app.settings.cookies().isFile())){
            if(token.stopped())throw new IOException("Cancelled");
            if(layer==Rules.Layer.NATIVE_RECOVERY||layer==Rules.Layer.ALTERNATE_NATIVE)break;
            File cookieCopy=null;
            try{
                JSONObject request=new JSONObject().put("url",url);
                if(layer==Rules.Layer.COOKIES){
                    cookieCopy=new File(cwd,"analysis-cookies.txt");
                    try(InputStream in=new FileInputStream(app.settings.cookies());OutputStream out=new FileOutputStream(cookieCopy)){NativeRuntime.copy(in,out);}
                    request.put("cookie",cookieCopy.getAbsolutePath());
                }
                AtomicReference<String> info=new AtomicReference<>();
                int exit=app.runtime.desktop("preview",request,cwd,token,line->{
                    if(line.startsWith("{")&&line.endsWith("}"))info.set(line);
                    else problem.inspect(line);
                });
                if(exit!=0||info.get()==null)continue;
                JSONObject json=new JSONObject(info.get());
                ArrayList<Integer> h=new ArrayList<>();
                JSONArray formats=json.optJSONArray("options");
                if(formats!=null)for(int i=0;i<formats.length();i++){JSONObject f=formats.optJSONObject(i);if(f!=null)h.add(f.optInt("h"));}
                boolean audio=json.optBoolean("audio"),video=json.optBoolean("video"),live=json.optBoolean("live");
                // Generic direct files have no track descriptors until opened.
                if(json.optBoolean("direct")){audio=true;video=true;}
                if(!audio&&!video&&!live)continue;
                return new Preview(Rules.safeName(json.optString("title","Media")),json.optString("thumb"),
                        new ArrayList<>(Rules.validHeights(h)),audio,live,video,json.optString("uploader"),json.optLong("duration"));
            }finally{if(cookieCopy!=null)cookieCopy.delete();}
        }
        app.diagnostics.event("analysis.reason "+problem.message());
        throw new IOException(problem.message());
    }
}
