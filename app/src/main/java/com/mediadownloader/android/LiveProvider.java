package com.mediadownloader.android;

import com.mediadownloader.core.Rules;
import java.net.URI;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.json.JSONArray;

/** Independent Android adapter for the portable desktop public room lookup. */
final class LiveProvider {
    static boolean supported(String url){
        URI uri=URI.create(Rules.validatedUrl(url));
        String host=uri.getHost().toLowerCase(Locale.ROOT);
        return host.equals("idn.app")||host.equals("www.idn.app")||host.equals("showroom-live.com")
                ||host.equals("www.showroom-live.com")||((host.equals("tiktok.com")||host.equals("www.tiktok.com")||host.equals("m.tiktok.com"))&&uri.getPath().matches("/@[A-Za-z0-9_.-]+/live/?"))||uri.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8");
    }
    static JSONObject lookup(MediaApp app,String mode,String url,int height,boolean cookie,CancelToken token)throws Exception{
        if(!supported(url)||token.stopped())return new JSONObject().put("state","unknown");
        ArrayList<String> args=new ArrayList<>(Arrays.asList(mode,url,String.valueOf(height)));
        if(cookie&&app.settings.cookies().isFile())args.add(app.settings.cookies().getAbsolutePath());
        AtomicReference<String> result=new AtomicReference<>();
        int exit=app.runtime.liveBridge(args,token,line->{if(line.startsWith("{")&&line.endsWith("}"))result.set(line);});
        if(exit!=0||result.get()==null)return new JSONObject().put("state","unknown");
        return new JSONObject(result.get());
    }
    static MediaAnalyzer.Preview preview(MediaApp app,String url,CancelToken token)throws Exception{
        if(!supported(url))return null;
        JSONObject info=lookup(app,"inspect",url,0,false,token);
        if(!"live".equals(info.optString("state"))&&app.settings.cookies().isFile()&&!token.stopped())
            info=lookup(app,"inspect",url,0,true,token);
        if(!"live".equals(info.optString("state")))return null;
        ArrayList<Integer> h=new ArrayList<>();JSONArray list=info.optJSONArray("heights");
        if(list!=null)for(int i=0;i<list.length();i++)h.add(list.optInt(i));
        return new MediaAnalyzer.Preview(Rules.safeName(info.optString("title","Live")),info.optString("thumbnail"),
                new ArrayList<>(Rules.validHeights(h)),true,true);
    }
}
