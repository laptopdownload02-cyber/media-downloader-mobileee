package com.mediadownloader.android;

import android.content.Context;
import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

/**
 * Independent process adapter. Upstream modules are only used to install their pinned
 * Python and FFmpeg runtime; execution/termination is controlled by our own supervisor.
 * The layout is verified against the upstream 0.18.1 source and checked at runtime.
 */
final class NativeRuntime {
    private final Context context;
    private final Diagnostics diagnostics;
    private File base,bin,python,yt,ffmpeg,quickjs,supervisor,helpers,gallery;
    private boolean ready;
    NativeRuntime(Context c,Diagnostics d){context=c.getApplicationContext();diagnostics=d;}

    synchronized void ensure() throws Exception {
        if(ready)return;
        diagnostics.event("runtime.initialize");
        YoutubeDL.getInstance().init(context);
        FFmpeg.getInstance().init(context);
        base=new File(context.getNoBackupFilesDir(),"youtubedl-android");
        bin=new File(context.getApplicationInfo().nativeLibraryDir);
        python=new File(bin,"libpython.so");
        ffmpeg=new File(bin,"libffmpeg.so");
        quickjs=new File(bin,"libqjs.so");
        yt=new File(base,"yt-dlp/yt-dlp");
        supervisor=new File(context.getNoBackupFilesDir(),"supervise-v1.py");
        try(InputStream in=context.getAssets().open("supervise.py");OutputStream out=new FileOutputStream(supervisor)){
            copy(in,out);
        }
        helpers=new File(context.getNoBackupFilesDir(),"helpers-v1");
        if(!helpers.isDirectory()&&!helpers.mkdirs())throw new IOException("Cannot install provider helpers");
        installAssets("desktop_live",new File(helpers,"desktop_live"));
        installAssets("desktop_core",new File(helpers,"desktop_core"));
        for(File f:new File[]{python,ffmpeg,quickjs,yt,supervisor})if(!f.isFile()||f.length()==0)
            throw new IOException("Runtime installation incomplete");
        ready=true;diagnostics.event("runtime.ready");
    }

    int desktop(String operation,org.json.JSONObject request,File working,CancelToken cancel,Consumer<String> lines)throws Exception{
        ensure();
        if(!working.isDirectory()&&!working.mkdirs())throw new IOException("Cannot create desktop engine workspace");
        request.put("work",working.getAbsolutePath()).put("python",python.getAbsolutePath()).put("yt",yt.getAbsolutePath()).put("ffmpeg",ffmpeg.getAbsolutePath()).put("quickjs",quickjs.getAbsolutePath());
        File config=new File(working,"desktop-request-"+UUID.randomUUID()+".json");
        try{
            try(FileOutputStream out=new FileOutputStream(config)){out.write(request.toString().getBytes(StandardCharsets.UTF_8));}
            return supervise(Arrays.asList(python.getAbsolutePath(),"-m","desktop_core.bridge",operation,config.getAbsolutePath()),helpers,cancel,lines);
        }finally{config.delete();}
    }

    int yt(List<String> args,File working,CancelToken cancel,Consumer<String> lines)throws Exception{
        ensure();
        ArrayList<String> cmd=new ArrayList<>();
        cmd.add(python.getAbsolutePath());cmd.add(yt.getAbsolutePath());
        Collections.addAll(cmd,"--ignore-config","--no-cache-dir","--no-color",
                "--ffmpeg-location",ffmpeg.getAbsolutePath(),"--js-runtimes","quickjs:"+quickjs.getAbsolutePath());
        cmd.addAll(args);
        return supervise(cmd,working,cancel,lines);
    }

    private synchronized void ensureGallery()throws Exception{
        ensure();
        gallery=new File(context.getNoBackupFilesDir(),"gallery-python-1.30.10");
        File marker=new File(gallery,".complete");
        if(marker.isFile())return;
        DownloadEngine.deleteTree(gallery);
        if(!gallery.mkdirs())throw new IOException("Gallery extractors could not be installed");
        long total=0;int count=0;String root=gallery.getCanonicalPath()+File.separator;
        try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(context.getAssets().open("gallery-python.zip"))){
            java.util.zip.ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){
                if(++count>15000)throw new IOException("Excessive gallery package");
                File out=new File(gallery,entry.getName());
                if(!out.getCanonicalPath().startsWith(root))throw new IOException("Invalid gallery package path");
                if(entry.isDirectory()){if(!out.isDirectory()&&!out.mkdirs())throw new IOException("Cannot create gallery directory");continue;}
                File parent=out.getParentFile();
                if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Cannot create gallery directory");
                try(OutputStream stream=new FileOutputStream(out)){
                    byte[] buf=new byte[65536];int n;
                    while((n=zip.read(buf))!=-1){total+=n;if(total>64L*1024*1024)throw new IOException("Gallery package too large");stream.write(buf,0,n);}
                }
            }
            if(!new File(gallery,"gallery_dl/__main__.py").isFile()||!marker.createNewFile())throw new IOException("Missing gallery runtime");
        }catch(Exception e){DownloadEngine.deleteTree(gallery);throw e;}
    }
    int gallery(List<String> args,File working,CancelToken cancel,Consumer<String> lines)throws Exception{
        ensureGallery();
        ArrayList<String> cmd=new ArrayList<>(Arrays.asList(python.getAbsolutePath(),"-c",
            "import sys,runpy; sys.path.insert(0,sys.argv.pop(1)); runpy.run_module('gallery_dl',run_name='__main__')",gallery.getAbsolutePath()));
        cmd.addAll(args);
        return supervise(cmd,working,cancel,lines);
    }

    int showroomChat(String url,File target,CancelToken token)throws Exception{
        ensure();
        return supervise(Arrays.asList(python.getAbsolutePath(),"-m","desktop_live.chat",url,target.getAbsolutePath()),helpers,token,line->{});
    }
    int liveBridge(List<String> args,CancelToken cancel,Consumer<String> lines)throws Exception{
        ensure();
        ArrayList<String> cmd=new ArrayList<>(Arrays.asList(python.getAbsolutePath(),"-m","desktop_live.bridge"));
        cmd.addAll(args);
        return supervise(cmd,helpers,cancel,lines);
    }
    private void installAssets(String asset,File out)throws IOException{
        String[] children=context.getAssets().list(asset);
        if(children!=null&&children.length>0){
            if(!out.isDirectory()&&!out.mkdirs())throw new IOException("Cannot install helper directory");
            for(String child:children)installAssets(asset+"/"+child,new File(out,child));
        }else{
            try(InputStream in=context.getAssets().open(asset);OutputStream stream=new FileOutputStream(out)){copy(in,stream);}
        }
    }

    int selfCheck(CancelToken cancel,Consumer<String> lines)throws Exception{
        ensure();
        return supervise(Arrays.asList(python.getAbsolutePath(),yt.getAbsolutePath(),"--version"),
                context.getCacheDir(),cancel,lines);
    }

    int ffmpeg(List<String> args,File working,CancelToken cancel,Consumer<String> lines)throws Exception{
        ensure();
        ArrayList<String> cmd=new ArrayList<>(Arrays.asList(ffmpeg.getAbsolutePath(),"-hide_banner","-nostdin","-loglevel","error","-y"));
        cmd.addAll(args);
        return supervise(cmd,working,cancel,lines);
    }

    int ffmpegCheck(CancelToken cancel,Consumer<String> lines)throws Exception{
        ensure();
        return supervise(Arrays.asList(ffmpeg.getAbsolutePath(),"-version"),context.getCacheDir(),cancel,lines);
    }

    private int supervise(List<String> command,File working,CancelToken cancel,Consumer<String> lines)throws Exception{
        if(cancel.stopped())return 130;
        if(!working.isDirectory()&&!working.mkdirs())throw new IOException("Cannot create work directory");
        File marker=new File(context.getCacheDir(),"stop-"+UUID.randomUUID());
        cancel.attach(marker);
        Process process=null;
        try{
            if(cancel.stopped())return 130;
            ArrayList<String> argv=new ArrayList<>(Arrays.asList(python.getAbsolutePath(),supervisor.getAbsolutePath(),marker.getAbsolutePath()));
            argv.addAll(command);
            ProcessBuilder builder=new ProcessBuilder(argv).directory(working).redirectErrorStream(true);
            Map<String,String> env=builder.environment();
            File pyHome=new File(base,"packages/python/usr");
            env.put("PYTHONHOME",pyHome.getAbsolutePath());
            env.put("HOME",context.getNoBackupFilesDir().getAbsolutePath());
            env.put("TMPDIR",context.getCacheDir().getAbsolutePath());
            env.put("SSL_CERT_FILE",new File(pyHome,"etc/tls/cert.pem").getAbsolutePath());
            env.put("LD_LIBRARY_PATH",new File(pyHome,"lib").getAbsolutePath()+":"+new File(base,"packages/ffmpeg/usr/lib").getAbsolutePath());
            env.put("PATH",env.getOrDefault("PATH","/system/bin")+":"+bin.getAbsolutePath());
            process=builder.start();
            // A malformed extractor response must not grow memory without bound.
            try(Reader reader=new BufferedReader(new InputStreamReader(process.getInputStream(),StandardCharsets.UTF_8))){
                StringBuilder line=new StringBuilder();
                char[] buf=new char[8192];int n;boolean dropped=false;
                while((n=reader.read(buf))!=-1){
                    for(int i=0;i<n;i++){
                        char ch=buf[i];
                        if(ch=='\n'||ch=='\r'){if(!dropped&&line.length()>0)lines.accept(line.toString());line.setLength(0);dropped=false;}
                        else if(!dropped){if(line.length()<8*1024*1024)line.append(ch);else{line.setLength(0);dropped=true;}}
                    }
                }
                if(!dropped&&line.length()>0)lines.accept(line.toString());
            }
            return process.waitFor();
        }catch(Exception e){
            cancel.stop();
            if(process!=null){
                process.destroy(); // Supervisor handles SIGTERM and kills its child group.
                try{process.waitFor(8,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException ignored){Thread.currentThread().interrupt();}
            }
            throw e;
        }finally{
            cancel.detach(marker);marker.delete();
        }
    }
    static void copy(InputStream in,OutputStream out)throws IOException{
        byte[] bytes=new byte[65536];int count;while((count=in.read(bytes))!=-1)out.write(bytes,0,count);
    }
}
