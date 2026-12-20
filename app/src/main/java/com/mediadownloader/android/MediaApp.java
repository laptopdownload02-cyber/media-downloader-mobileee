package com.mediadownloader.android;

import android.app.Application;

public class MediaApp extends Application {
    Settings settings;
    Diagnostics diagnostics;
    JobStore jobs;
    NativeRuntime runtime;
    @Override public void onCreate(){
        super.onCreate();
        settings=new Settings(this);diagnostics=new Diagnostics(this,settings);jobs=new JobStore(this,diagnostics);
        runtime=new NativeRuntime(this,diagnostics);
        Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            diagnostics.event("fatal."+error.getClass().getSimpleName());
            StackTraceElement[] frames=error.getStackTrace();
            for(int i=0;i<Math.min(frames.length,18);i++){
                StackTraceElement frame=frames[i];
                diagnostics.event("frame "+frame.getClassName()+"."+frame.getMethodName()+":"+frame.getLineNumber());
            }
            if(previous!=null)previous.uncaughtException(thread,error);
        });
        diagnostics.event("app.start "+BuildConfig.VERSION_NAME);
    }
}
