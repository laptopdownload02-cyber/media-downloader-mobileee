package com.mediadownloader.android;

import org.json.JSONObject;
import org.json.JSONException;

/** PC download choices, snapshotted when a task is queued. */
final class DesktopOptions {
    final JSONObject data=new JSONObject();
    DesktopOptions(){this(null);}
    DesktopOptions(JSONObject raw){
        if(raw==null)raw=new JSONObject();
        try{
            data.put("audioFormat",choice(raw,"audioFormat","m4a","mp3"))
                .put("audioLanguage",choice(raw,"audioLanguage","default","id","en","ja"))
                .put("musicFormat",choice(raw,"musicFormat","M4A","MP3","Opus","FLAC","WAV"))
                .put("naming",choice(raw,"naming","title_id","title","date","quality","account_title","title_account","date_account_title"))
                .put("subtitleLanguage",choice(raw,"subtitleLanguage","id_en","id","en","ja_en","all"))
                .put("speedLimit",choice(raw,"speedLimit","unlimited","500k","1m","2m","5m","10m"))
                .put("fragments",Math.max(1,Math.min(4,raw.optInt("fragments",1))));
            for(String k:new String[]{"subtitles","embedSubtitles","automaticSubtitles","metadata","compatibleBest","liveFromStart","platformFolders","musicStudio","musicCover","musicLyrics","dupLiveHistory"})
                data.put(k,raw.optBoolean(k,k.equals("platformFolders")));
        }catch(JSONException impossible){throw new IllegalArgumentException(impossible);}
    }
    private static String choice(JSONObject raw,String key,String... options){
        String s=raw.optString(key,options[0]);
        for(String o:options)if(o.equals(s))return s;
        return options[0];
    }
    String string(String k){return data.optString(k);}
    int number(String k){return data.optInt(k);}
    boolean enabled(String k){return data.optBoolean(k);}
}
