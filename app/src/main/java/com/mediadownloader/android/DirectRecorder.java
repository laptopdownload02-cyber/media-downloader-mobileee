package com.mediadownloader.android;

import android.os.SystemClock;
import com.mediadownloader.core.Rules;
import org.json.JSONObject;
import java.io.*;
import java.util.*;

/** Public, muxed HLS or room-bound FLV. Failure without data defers to the normal downloader. */
final class DirectRecorder {
    private final MediaApp app;
    private static final String UA="Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36";
    DirectRecorder(MediaApp app){this.app=app;}
    File capture(Job job,File stage,CancelToken stop)throws Exception{
        if(job.kind!=Rules.Kind.LIVE||!LiveProvider.supported(job.url))return null;
        File raw=new File(stage,"direct-live-segments");
        File resultDir=new File(stage,"direct-live");
        File output=new File(resultDir,"recording.mp4");
        if(output.isFile())return output;
        if(raw.isDirectory()&&!segments(raw).isEmpty())return finalizeSegments(raw,resultDir,job,stop.finalization());
        if(stop.stopped())return null;
        JSONObject stream;
        try{stream=LiveProvider.lookup(app,"resolve",job.url,job.height,false,stop);}
        catch(Exception failure){app.diagnostics.event("live.direct_lookup_failed");return null;}
        if(!"live".equals(stream.optString("state")))return null;
        if(!raw.isDirectory()&&!raw.mkdirs())throw new IOException("Cannot prepare live staging");
        int number=0,attempts=0;
        long failureSince=0;
        CancelToken chatToken=new CancelToken();
        Thread chatThread=null;
        try{
        while(!stop.stopped()){
            if(!"live".equals(stream.optString("state"))){
                if("ended".equals(stream.optString("state")))break;
                if(failureSince==0)failureSince=SystemClock.elapsedRealtime();
                if(SystemClock.elapsedRealtime()-failureSince>=app.settings.recoverySeconds()*1000L||attempts++>=6)break;
                app.jobs.progress(job.id,0,"Reconnecting");
                if(!delay(stop,1500))break;
                stream=reconnect(job,stop);
                continue;
            }
            String media=Rules.validatedUrl(stream.getString("url"));
            String referer=stream.optString("referer",job.url);
            File target=new File(raw,String.format(Locale.ROOT,"segment-%05d.ts",++number));
            ArrayList<String> args=new ArrayList<>(Arrays.asList("-rw_timeout","7000000","-user_agent",UA,"-referer",referer,
                    "-i",media,"-map","0:v:0","-map","0:a:0","-c","copy","-f","mpegts",target.getAbsolutePath()));
            app.diagnostics.event("live.direct_start");
            app.jobs.progress(job.id,0,"Recording live stream");
            if(chatThread==null&&number==1&&app.settings.captureChat()&&Rules.platform(job.url).equalsIgnoreCase("SHOWROOM")){
                File root=new File(app.getNoBackupFilesDir(),"chat");
                File chat=new File(root,job.id+".jsonl");
                if((root.isDirectory()||root.mkdirs())&&!chat.exists()){
                    chatThread=new Thread(()->{try{app.runtime.showroomChat(job.url,chat,chatToken);}catch(Exception ignored){app.diagnostics.event("live.chat_unavailable");}},"showroom-chat");
                    chatThread.setDaemon(true);chatThread.start();
                }
            }
            int exit;
            try{exit=app.runtime.ffmpeg(args,raw,stop,line->{});}
            catch(Exception e){
                if(target.length()<4096)target.delete();
                if(segments(raw).isEmpty())return null;
                break;
            }
            app.diagnostics.event("live.direct_exit "+exit);
            if(target.length()<4096){target.delete();if(failureSince==0)failureSince=SystemClock.elapsedRealtime();attempts++;}
            else{failureSince=SystemClock.elapsedRealtime();attempts=0;}
            if(stop.stopped())break;
            if(attempts>=6)break;
            if(!delay(stop,800))break;
            stream=reconnect(job,stop);
            if(SystemClock.elapsedRealtime()-failureSince>=app.settings.recoverySeconds()*1000L&&!"live".equals(stream.optString("state")))break;
        }
        }finally{
            chatToken.stop();
            if(chatThread!=null)try{chatThread.join(3000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        }
        if(segments(raw).isEmpty())return null;
        app.jobs.progress(job.id,99,"Finalizing live recording");
        return finalizeSegments(raw,resultDir,job,stop.finalization());
    }
    private JSONObject reconnect(Job job,CancelToken token)throws Exception{
        try{return LiveProvider.lookup(app,"reconnect",job.url,job.height,false,token);}
        catch(Exception e){return new JSONObject().put("state","unknown");}
    }
    private static boolean delay(CancelToken token,long ms){
        long end=SystemClock.elapsedRealtime()+ms;
        while(!token.stopped()&&SystemClock.elapsedRealtime()<end)try{Thread.sleep(100);}catch(InterruptedException e){Thread.currentThread().interrupt();return false;}
        return !token.stopped();
    }
    private static List<File> segments(File root){
        ArrayList<File> out=new ArrayList<>();File[] files=root.listFiles();
        if(files!=null)for(File f:files)if(f.isFile()&&f.getName().matches("segment-[0-9]+\\.ts")&&f.length()>=4096)out.add(f);
        out.sort(Comparator.comparing(File::getName));return out;
    }
    private File finalizeSegments(File raw,File resultDir,Job job,CancelToken token)throws Exception{
        if(token.stopped())throw new IOException("Finalization interrupted");
        if(!resultDir.isDirectory()&&!resultDir.mkdirs())throw new IOException("Cannot prepare recording output");
        List<File> parts=segments(raw);if(parts.isEmpty())throw new IOException("No recorded segment");
        File list=new File(raw,"concat.txt");
        try(Writer writer=new OutputStreamWriter(new FileOutputStream(list),java.nio.charset.StandardCharsets.UTF_8)){
            // Fixed generated filenames, relative to this app-owned directory; no media metadata is injected.
            for(File part:parts)writer.write("file '"+part.getName()+"'\n");
        }
        File target=new File(resultDir,"recording.mp4");
        int exit=app.runtime.ffmpeg(Arrays.asList("-f","concat","-safe","1","-i",list.getAbsolutePath(),"-map","0:v:0","-map","0:a:0",
                "-c","copy","-movflags","+faststart",target.getAbsolutePath()),raw,token,line->{});
        if(exit!=0||token.stopped()){
            target.delete();throw new IOException("Recording finalization failed; original segments retained");
        }
        MediaVerifier.verify(target,job);return target;
    }
}
