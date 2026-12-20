package com.mediadownloader.android;

import com.mediadownloader.core.Rules;
import java.io.*;
import java.util.*;
import java.util.regex.*;

final class DownloadEngine {
    private static final Pattern PERCENT=Pattern.compile("^MDP:\\s*(\\d+(?:\\.\\d+)?)%");
    private final MediaApp app;
    private final MediaPublisher publisher;
    DownloadEngine(MediaApp app){this.app=app;publisher=new MediaPublisher(app);}

    void run(Job job,CancelToken token){
        if(job.kind==Rules.Kind.IMAGE){new GalleryEngine(app).run(job,token);return;}
        File stage=new File(app.getFilesDir(),"jobs/"+job.id);
        try{
            if(!stage.isDirectory()&&!stage.mkdirs())throw new IOException("Could not prepare task storage");
            MediaPublisher.Published previously=publisher.recover(stage,job);
            if(previously!=null){complete(job,stage,previously);return;}
            File existing=verifiedCandidate(stage,job,true);
            if(existing!=null){publish(job,stage,existing);return;}
            if(job.kind==Rules.Kind.LIVE&&LiveProvider.supported(job.url)){
                File direct=new DirectRecorder(app).capture(job,stage,token);
                if(direct!=null){publish(job,stage,direct);return;}
            }
            for(Rules.Layer layer:Rules.nativeLayers(app.settings.cookies().isFile())){
                if(token.stopped())break;
                app.diagnostics.event("download.layer "+layer.name());
                app.jobs.progress(job.id,0,"Preparing "+layer.name().toLowerCase(Locale.ROOT).replace('_',' '));
                File attempt=new File(stage,layer.name().toLowerCase(Locale.ROOT));
                if(!attempt.isDirectory()&&!attempt.mkdirs())throw new IOException("Could not prepare work area");
                File auth=null;
                try{
                    ArrayList<String> args=new ArrayList<>(Arrays.asList("--no-playlist","--newline","--no-mtime",
                            "--socket-timeout","15","--retries","2","--fragment-retries","2","--continue",
                            "--progress","--progress-template","download:MDP:%(progress._percent_str)s",
                            "--print","after_move:MD_FILE:%(filepath)s","--no-simulate","--trim-filenames","140",
                            "-o",new File(attempt,"%(title).120B [%(id)s].%(ext)s").getAbsolutePath(),
                            "-f",Rules.selector(job.kind,job.height)));
                    if(job.kind==Rules.Kind.AUDIO)Collections.addAll(args,"--extract-audio","--audio-format","m4a");
                    else Collections.addAll(args,"--merge-output-format","mp4/mkv");
                    if(layer==Rules.Layer.COOKIES||((layer==Rules.Layer.NATIVE_RECOVERY||layer==Rules.Layer.ALTERNATE_NATIVE)&&app.settings.cookies().isFile())){
                        auth=new File(attempt,"attempt.cookies.txt");
                        try(InputStream in=new FileInputStream(app.settings.cookies());OutputStream out=new FileOutputStream(auth)){NativeRuntime.copy(in,out);}
                        Collections.addAll(args,"--cookies",auth.getAbsolutePath());
                    }
                    if(layer==Rules.Layer.NATIVE_RECOVERY)Collections.addAll(args,"--force-ipv4","--downloader","native","--concurrent-fragments","1");
                    if(layer==Rules.Layer.ALTERNATE_NATIVE)Collections.addAll(args,"--format-sort","proto:https,vcodec:h264,acodec:aac");
                    String inputUrl=job.url;
                    if(job.kind==Rules.Kind.LIVE&&LiveProvider.supported(job.url)){
                        try{
                            org.json.JSONObject publicStream=LiveProvider.lookup(app,"resolve",job.url,job.height,auth!=null,token);
                            if("live".equals(publicStream.optString("state"))){
                                inputUrl=Rules.validatedUrl(publicStream.getString("url"));
                                // A direct selected rendition may omit height metadata in yt-dlp.
                                // Keep the exact post-download height verification unchanged.
                                if(job.height==0||publicStream.optInt("height")==job.height)
                                    args.set(args.indexOf("-f")+1,Rules.selector(job.kind,0));
                                String referer=publicStream.optString("referer","");
                                if(!referer.isEmpty())Collections.addAll(args,"--referer",Rules.validatedUrl(referer));
                            }
                        }catch(Exception resolverError){app.diagnostics.event("download.public_live_fallback");}
                    }
                    if(token.stopped())break;
                    args.add("--");args.add(inputUrl);
                    int exit=app.runtime.yt(args,attempt,token,line->{
                        Matcher m=PERCENT.matcher(line);
                        if(m.find()){
                            try{app.jobs.progress(job.id,(int)Float.parseFloat(m.group(1)),"Downloading");}catch(NumberFormatException ignored){}
                        }else if(line.startsWith("[Merger]")||line.startsWith("[ExtractAudio]"))app.jobs.progress(job.id,99,"Processing");
                    });
                    app.diagnostics.event("download.exit "+exit);
                    // Never start the next layer behind a valid result, regardless of exit code.
                    File candidate=verifiedCandidate(stage,job,true);
                    if(candidate!=null){publish(job,stage,candidate);return;}
                    if(exit==0)throw new IOException("Downloader returned no verified output; check diagnostics and staging");
                }finally{if(auth!=null)auth.delete();}
            }
            if(token.stopped())app.jobs.transition(job.id,Rules.State.STOPPED,"Stopped. Partial data retained.");
            else app.jobs.transition(job.id,Rules.State.FAILED,"No verified output. Check access, quality or network.");
        }catch(Exception error){
            app.diagnostics.event("download.failure "+error.getClass().getSimpleName());
            try{
                Job state=app.jobs.get(job.id);
                if(state!=null&&state.state==Rules.State.STOPPING)
                    app.jobs.transition(job.id,Rules.State.STOPPED,"Stopped. Review or retry.");
                else if(state!=null&&state.state==Rules.State.RUNNING)
                    app.jobs.transition(job.id,Rules.State.FAILED,"Could not finish safely. Staging retained for retry.");
            }catch(IOException ignored){}
        }
    }

    private void publish(Job job,File stage,File candidate)throws Exception{
        app.jobs.progress(job.id,99,"Verifying and saving");
        MediaVerifier.Result info=MediaVerifier.verify(candidate,job);
        complete(job,stage,publisher.publish(candidate,stage,job,info));
    }

    private void complete(Job job,File stage,MediaPublisher.Published saved)throws IOException{
        app.jobs.complete(job.id,saved.uri(),saved.height());
        app.diagnostics.event("download.complete");
        // Only remove app-managed staging after the durable queue receipt is saved.
        deleteTree(stage);
    }

    private File verifiedCandidate(File root,Job job,boolean afterAttempt)throws IOException{
        List<File> candidates=new ArrayList<>();
        collect(root,candidates);
        List<File> verified=new ArrayList<>();
        for(File file:candidates){
            try{MediaVerifier.verify(file,job);verified.add(file);}catch(IOException skipped){}
        }
        if(verified.size()==1)return verified.get(0);
        if(verified.size()>1)throw new IOException("Multiple verified outputs; refusing a duplicate");
        // If a purported completed file contains both tracks but violates the height,
        // preserve it rather than silently promoting lower quality.
        if(afterAttempt)for(File f:candidates){
            Job best=new Job(job.url,job.name,job.scope,job.kind,0);
            try{MediaVerifier.verify(f,best);}catch(IOException unplayable){continue;}
            throw new IOException("Actual quality does not match requested quality");
        }
        return null;
    }

    private static void collect(File root,List<File> files){
        File[] entries=root.listFiles();if(entries==null)return;
        for(File f:entries){
            if(f.isDirectory()&&!f.getName().equals("direct-live-segments"))collect(f,files);
            else if(MediaPublisher.isMedia(f)&&!f.getName().contains(".temp.")&&!f.getName().matches(".*\\.f[0-9]+\\..*"))files.add(f);
        }
    }
    static void deleteTree(File f){
        if(f.isDirectory()){File[] children=f.listFiles();if(children!=null)for(File c:children)deleteTree(c);}
        f.delete();
    }
}
