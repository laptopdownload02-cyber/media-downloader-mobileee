package com.mediadownloader.android;

import android.content.*;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.AtomicFile;
import com.mediadownloader.core.Rules;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

final class GalleryEngine {
    private static final int LIMIT=500;
    private final MediaApp app;
    GalleryEngine(MediaApp app){this.app=app;}
    void run(Job job,CancelToken token){
        File stage=new File(app.getFilesDir(),"jobs/"+job.id), images=new File(stage,"images");
        try{
            if(!images.isDirectory()&&!images.mkdirs())throw new IOException("Cannot prepare gallery");
            app.jobs.progress(job.id,0,"Preparing image extractor");
            File auth=null;
            try{
                for(int layer=0;layer<2;layer++){
                    if(token.stopped())break;
                    if(layer==1&&!app.settings.cookies().isFile())break;
                    ArrayList<String> args=new ArrayList<>(Arrays.asList("--config-ignore","--directory",images.getAbsolutePath(),"--range","1-"+LIMIT));
                    if(layer==1){
                        auth=new File(stage,"gallery.cookies.txt");
                        try(InputStream in=new FileInputStream(app.settings.cookies());OutputStream out=new FileOutputStream(auth)){NativeRuntime.copy(in,out);}
                        Collections.addAll(args,"--cookies",auth.getAbsolutePath());
                    }
                    args.add("--");args.add(job.url);
                    int status=app.runtime.gallery(args,stage,token,line->{if(!line.isEmpty())app.jobs.progress(job.id,10,"Retrieving gallery");});
                    app.diagnostics.event("gallery.exit "+status);
                    List<File> valid=images(images);
                    if(!valid.isEmpty()){
                        if(status!=0&&!token.stopped())throw new IOException("Incomplete gallery; retained for retry");
                        publish(job,stage,valid,token);return;
                    }
                    if(status==0)throw new IOException("No supported images");
                }
            }finally{if(auth!=null)auth.delete();}
            app.jobs.transition(job.id,token.stopped()?Rules.State.STOPPED:Rules.State.FAILED,token.stopped()?"Stopped":"No supported images could be verified");
        }catch(Exception e){
            app.diagnostics.event("gallery.failure "+e.getClass().getSimpleName());
            try{
                Job current=app.jobs.get(job.id);
                if(current!=null&&current.state==Rules.State.STOPPING)app.jobs.transition(job.id,Rules.State.STOPPED,"Stopped; retained images");
                else if(current!=null&&current.state==Rules.State.RUNNING)app.jobs.transition(job.id,Rules.State.FAILED,"Gallery failed; retained files for retry");
            }catch(IOException ignored){}
        }
    }

    private static List<File> images(File root)throws IOException{
        ArrayList<File> found=new ArrayList<>();collect(root,found);found.sort(Comparator.comparing(File::getName));
        if(found.size()>LIMIT)throw new IOException("Gallery exceeds the supported limit");
        return found;
    }
    private static void collect(File root,List<File> out){
        File[] files=root.listFiles();if(files==null)return;
        for(File f:files){
            if(f.isDirectory())collect(f,out);
            else if(f.isFile()&&f.length()>0&&mime(f)!=null)out.add(f);
        }
    }
    private static String mime(File file){
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getAbsolutePath(),options);
        if(options.outWidth<=0||options.outHeight<=0)return null;
        String mime=options.outMimeType;
        return Arrays.asList("image/jpeg","image/png","image/webp","image/gif","image/bmp","image/heif").contains(mime)?mime:null;
    }
    private static String ext(String mime){
        switch(mime){case "image/jpeg":return "jpg";case "image/png":return "png";case "image/webp":return "webp";case "image/gif":return "gif";case "image/heif":return "heic";default:return "bmp";}
    }
    private static String digest(File path)throws Exception{
        MessageDigest m=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(path)){byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)m.update(buf,0,n);}
        StringBuilder out=new StringBuilder();for(byte b:m.digest())out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();
    }
    private void publish(Job job,File stage,List<File> files,CancelToken token)throws Exception{
        AtomicFile journal=new AtomicFile(new File(stage,"gallery-receipts.json"));
        JSONObject receipts=journal.getBaseFile().exists()?new JSONObject(new String(journal.readFully(),StandardCharsets.UTF_8)):new JSONObject();
        LinkedHashSet<String> published=new LinkedHashSet<>();
        for(int i=0;i<files.size();i++){
            File f=files.get(i);String mime=mime(f);if(mime==null)continue;
            String key=digest(f);JSONObject old=receipts.optJSONObject(key);
            Uri uri=old==null?null:recover(old,f.length());
            if(uri==null){
                ContentValues v=new ContentValues();
                String source=f.getName();int dot=source.lastIndexOf('.');String name=Rules.safeName(dot<0?source:source.substring(0,dot));
                v.put(MediaStore.MediaColumns.DISPLAY_NAME,name+"."+ext(mime));
                v.put(MediaStore.MediaColumns.MIME_TYPE,mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/"+Rules.destination(job.scope,job.kind,job.url,job.options.enabled("platformFolders")));
                v.put(MediaStore.MediaColumns.IS_PENDING,1);
                uri=app.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);
                if(uri==null)throw new IOException("Output unavailable");
                try{receipts.put(key,new JSONObject().put("uri",uri.toString()).put("bytes",f.length()));write(journal,receipts);}
                catch(Exception e){app.getContentResolver().delete(uri,null,null);throw e;}
                try(InputStream in=new FileInputStream(f);OutputStream out=app.getContentResolver().openOutputStream(uri)){
                    if(out==null)throw new IOException("Output unavailable");NativeRuntime.copy(in,out);
                }
                try(ParcelFileDescriptor ref=app.getContentResolver().openFileDescriptor(uri,"r")){
                    if(ref==null||ref.getStatSize()!=f.length())throw new IOException("Image byte verification failed");
                }
                verifyImage(uri);makeVisible(uri);
            }
            published.add(uri.toString());app.jobs.progress(job.id,10+(int)(89L*(i+1)/files.size()),"Saving verified images");
        }
        if(published.isEmpty())throw new IOException("No verified image");
        app.jobs.completeGallery(job.id,new ArrayList<>(published));
        DownloadEngine.deleteTree(stage);
    }
    private void verifyImage(Uri uri)throws IOException{
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        try(InputStream in=app.getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Image unavailable");BitmapFactory.decodeStream(in,null,o);}
        if(o.outWidth<=0||o.outHeight<=0)throw new IOException("Image cannot be opened");
    }
    private Uri recover(JSONObject receipt,long bytes)throws Exception{
        Uri uri=Uri.parse(receipt.getString("uri"));
        if(!"content".equals(uri.getScheme())||!"media".equals(uri.getAuthority()))throw new IOException("Invalid image receipt");
        boolean pending;long size;
        try(Cursor cursor=app.getContentResolver().query(uri,new String[]{MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.SIZE},null,null,null)){
            if(cursor==null||!cursor.moveToFirst())return null;
            pending=cursor.getInt(0)!=0;size=cursor.getLong(1);
        }
        if(size!=bytes){if(pending){app.getContentResolver().delete(uri,null,null);return null;}throw new IOException("Previously saved image changed");}
        verifyImage(uri);if(pending)makeVisible(uri);return uri;
    }
    private void makeVisible(Uri uri)throws IOException{
        ContentValues ready=new ContentValues();ready.put(MediaStore.MediaColumns.IS_PENDING,0);
        if(app.getContentResolver().update(uri,ready,null,null)!=1)throw new IOException("Could not publish image");
    }
    private static void write(AtomicFile file,JSONObject json)throws Exception{
        FileOutputStream out=null;
        try{out=file.startWrite();out.write(json.toString().getBytes(StandardCharsets.UTF_8));file.finishWrite(out);out=null;}
        catch(Exception e){if(out!=null)file.failWrite(out);throw e;}
    }
}
