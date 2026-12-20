package com.mediadownloader.android;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;

final class Settings {
    private final SharedPreferences prefs;
    private final Context context;
    Settings(Context c){context=c.getApplicationContext();prefs=context.getSharedPreferences("settings",Context.MODE_PRIVATE);}
    int parallel(){ return Math.max(1,Math.min(3,prefs.getInt("parallel",1))); }
    void parallel(int n){prefs.edit().putInt("parallel",Math.max(1,Math.min(3,n))).apply();}
    int recoverySeconds(){return prefs.getInt("recoverySeconds",30)==10?10:30;}
    void recoverySeconds(int seconds){prefs.edit().putInt("recoverySeconds",seconds==10?10:30).apply();}
    boolean captureChat(){return prefs.getBoolean("captureChat",false);}
    void captureChat(boolean on){prefs.edit().putBoolean("captureChat",on).apply();}
    boolean logging(){return prefs.getBoolean("logging",true);}
    void logging(boolean on){prefs.edit().putBoolean("logging",on).apply();}
    String theme(){String chosen=prefs.getString("theme",prefs.getBoolean("light",false)?"Studio Paper":"Studio Carbon");return StudioAppearance.known(chosen)?chosen:"Studio Carbon";}
    void theme(String name){if(StudioAppearance.known(name))prefs.edit().putString("theme",name).putBoolean("light",!StudioAppearance.get(name).dark).apply();}
    boolean light(){return !StudioAppearance.get(theme()).dark;}
    void light(boolean on){theme(on?"Studio Paper":"Studio Carbon");}
    DesktopOptions desktopOptions(){try{return new DesktopOptions(new org.json.JSONObject(prefs.getString("desktopOptions","{}")));}catch(org.json.JSONException e){return new DesktopOptions();}}
    void desktopOptions(DesktopOptions options){prefs.edit().putString("desktopOptions",options.data.toString()).apply();}
    org.json.JSONObject backup()throws org.json.JSONException{
        return new org.json.JSONObject().put("schema",1).put("format","media-downloader-android-settings")
                .put("parallel",parallel()).put("logging",logging()).put("light",light()).put("theme",theme()).put("recoverySeconds",recoverySeconds()).put("captureChat",captureChat()).put("desktopOptions",desktopOptions().data);
    }
    void restore(org.json.JSONObject data)throws org.json.JSONException{
        if(data.getInt("schema")!=1||!"media-downloader-android-settings".equals(data.getString("format")))
            throw new org.json.JSONException("Unsupported settings backup");
        int n=data.getInt("parallel");
        if(n<1||n>3)throw new org.json.JSONException("Invalid concurrency");
        boolean enabled=data.getBoolean("logging"),paper=data.getBoolean("light");
        if(!prefs.edit().putInt("parallel",n).putBoolean("logging",enabled).putBoolean("light",paper).putString("theme",StudioAppearance.known(data.optString("theme"))?data.optString("theme"):(paper?"Studio Paper":"Studio Carbon")).putInt("recoverySeconds",data.optInt("recoverySeconds",30)==10?10:30).putBoolean("captureChat",data.optBoolean("captureChat",false)).putString("desktopOptions",new DesktopOptions(data.optJSONObject("desktopOptions")).data.toString()).commit())
            throw new org.json.JSONException("Settings could not be committed");
    }
    File cookies(){return new File(context.getNoBackupFilesDir(),"authorized.cookies.txt");}
}
