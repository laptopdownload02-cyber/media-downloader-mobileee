package com.mediadownloader.android;

import com.mediadownloader.core.Rules;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;

final class BatchPlanner {
    static final int LIMIT=100;
    static final class Entry {
        final String url,title;
        Entry(String url,String title){this.url=Rules.validatedUrl(url);this.title=Rules.safeName(title);}
    }
    static List<Entry> batch(String input){
        LinkedHashMap<String,Entry> results=new LinkedHashMap<>();
        for(String line:input.split("\\r?\\n")){
            if(line.trim().isEmpty())continue;
            String url=Rules.validatedUrl(line);
            results.putIfAbsent(url,new Entry(url,Rules.platform(url)+" media"));
            if(results.size()>LIMIT)throw new IllegalArgumentException("Maximum 100 links per batch");
        }
        if(results.isEmpty())throw new IllegalArgumentException("Paste at least one link");
        return new ArrayList<>(results.values());
    }
    static List<Entry> playlist(MediaApp app,String url,CancelToken token,File work)throws Exception{
        Rules.validatedUrl(url);
        AtomicReference<String> json=new AtomicReference<>();
        ArrayList<String> args=new ArrayList<>(Arrays.asList("--flat-playlist","--dump-single-json","--skip-download","--yes-playlist","--playlist-end",String.valueOf(LIMIT),"--socket-timeout","15","--retries","1","--",url));
        int exit=app.runtime.yt(args,work,token,line->{if(line.startsWith("{")&&line.endsWith("}"))json.set(line);});
        if(exit!=0||json.get()==null)throw new IOException("Could not resolve playlist");
        JSONObject root=new JSONObject(json.get());JSONArray entries=root.optJSONArray("entries");
        if(entries==null||entries.length()==0)throw new IOException("No available playlist items");
        LinkedHashMap<String,Entry> results=new LinkedHashMap<>();
        for(int i=0;i<Math.min(entries.length(),LIMIT);i++){
            JSONObject item=entries.optJSONObject(i);if(item==null||item.optBoolean("is_live",false))continue;
            String candidate=item.optString("webpage_url",item.optString("url",""));
            if(!candidate.startsWith("https://")){
                String id=item.optString("id","");
                if("YouTube".equals(Rules.platform(url))&&id.matches("[A-Za-z0-9_-]{11}"))candidate="https://www.youtube.com/watch?v="+id;
            }
            try{
                candidate=Rules.validatedUrl(candidate);
                results.putIfAbsent(candidate,new Entry(candidate,item.optString("title","Media")));
            }catch(IllegalArgumentException ignored){}
        }
        if(results.isEmpty())throw new IOException("Playlist returned no usable public item links");
        return new ArrayList<>(results.values());
    }
}
