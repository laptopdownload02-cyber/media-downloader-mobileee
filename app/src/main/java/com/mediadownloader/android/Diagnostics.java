package com.mediadownloader.android;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/** Local bounded events only. Never record URLs, raw exceptions, cookie data or command lines. */
final class Diagnostics {
    private final File file, old;
    private final Settings settings;
    Diagnostics(Context c,Settings settings) {
        file=new File(c.getFilesDir(),"diagnostics.log"); old=new File(c.getFilesDir(),"diagnostics.previous.log");
        this.settings=settings;
    }
    synchronized void event(String code) {
        if(!settings.logging()) return;
        try {
            if(file.length()>256*1024) { if(old.exists()) old.delete(); if(!file.renameTo(old)) return; }
            try(FileOutputStream f=new FileOutputStream(file,true)) {
                String safe=code.replaceAll("[^a-zA-Z0-9_. :/-]","_");
                if(safe.length()>180) safe=safe.substring(0,180);
                f.write((Instant.now()+" "+safe+"\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch(IOException ignored) {}
    }
    synchronized String read() {
        StringBuilder s=new StringBuilder("Media Downloader Android build "+BuildConfig.VERSION_NAME+"\n");
        for(File p:new File[]{old,file}) {
            if(!p.isFile()) continue;
            try(BufferedReader r=new BufferedReader(new InputStreamReader(new FileInputStream(p),StandardCharsets.UTF_8))) {
                String line; while((line=r.readLine())!=null) s.append(line).append('\n');
            } catch(IOException ignored) {}
        }
        return s.toString();
    }
    synchronized void clear(){ old.delete(); file.delete(); }
}
