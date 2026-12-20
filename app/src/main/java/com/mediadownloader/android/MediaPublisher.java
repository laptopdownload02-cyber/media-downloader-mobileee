package com.mediadownloader.android;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.AtomicFile;
import com.mediadownloader.core.Rules;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Publish only verified files; persist the MediaStore receipt before a visible result.
 * A retry recovers an existing published result instead of creating a duplicate. */
final class MediaPublisher {
    static final class Published {
        private final String uri; private final int height; private final File source;
        Published(String uri,int height,File source){this.uri=uri;this.height=height;this.source=source;}
        String uri(){return uri;} int height(){return height;} File source(){return source;}
    }
    private final Context context;
    MediaPublisher(Context c){context=c;}
    Published recover(File staging,Job job)throws Exception{
        AtomicFile journal=new AtomicFile(new File(staging,"publication.json"));
        if(!journal.getBaseFile().exists())return null;
        JSONObject meta=new JSONObject(new String(journal.readFully(),StandardCharsets.UTF_8));
        Uri uri=Uri.parse(meta.getString("uri"));
        if(!"content".equals(uri.getScheme())||!"media".equals(uri.getAuthority()))
            throw new IOException("Invalid publication receipt");
        long expected=meta.getLong("bytes");
        boolean pending;
        long size;
        try(Cursor c=context.getContentResolver().query(uri,new String[]{MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.SIZE},null,null,null)){
            if(c==null||!c.moveToFirst()){journal.delete();return null;}
            pending=c.getInt(0)!=0; size=c.getLong(1);
        }
        if(size!=expected){
            if(pending){context.getContentResolver().delete(uri,null,null);journal.delete();return null;}
            throw new IOException("Published file changed; review it before retrying");
        }
        MediaVerifier.Result info;
        try{info=MediaVerifier.verify(context,uri,job);}
        catch(IOException bad){
            if(pending){context.getContentResolver().delete(uri,null,null);journal.delete();return null;}
            throw bad;
        }
        if(pending)commitVisible(uri);
        File source=null;
        String relative=meta.optString("source");
        if(!relative.isEmpty()){
            File candidate=new File(staging,relative);
            if(candidate.isFile()&&candidate.getCanonicalPath().startsWith(staging.getCanonicalPath()+File.separator))source=candidate;
        }
        return new Published(uri.toString(),info.height(),source);
    }

    Published publish(File source,File staging,Job job,MediaVerifier.Result info)throws Exception{
        Published previous=recover(staging,job);if(previous!=null)return previous;
        String ext=extension(source.getName());
        ContentValues values=new ContentValues();
        String filename=source.getName();
        String stem=filename.substring(0,filename.length()-ext.length()-1);
        if("recording".equals(stem))stem=job.name+" "+new java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss",Locale.ROOT).format(new java.util.Date(job.created));
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,Rules.safeName(stem)+"."+ext);
        values.put(MediaStore.MediaColumns.MIME_TYPE,mime(ext));
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/"+Rules.destination(job.scope,job.kind,job.url,job.options.enabled("platformFolders")));
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        ContentResolver resolver=context.getContentResolver();
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        if(uri==null)throw new IOException("Could not create output");
        AtomicFile journal=new AtomicFile(new File(staging,"publication.json"));
        FileOutputStream record=null;
        try{
            record=journal.startWrite();record.write(new JSONObject().put("uri",uri.toString()).put("bytes",source.length()).put("source",staging.getCanonicalFile().toPath().relativize(source.getCanonicalFile().toPath()).toString()).toString().getBytes(StandardCharsets.UTF_8));
            journal.finishWrite(record);record=null;
        }catch(Exception e){
            if(record!=null)journal.failWrite(record);
            resolver.delete(uri,null,null);throw e;
        }
        // Pending row stays invisible if copy fails, and is recovered on next retry.
        try(InputStream in=new FileInputStream(source);OutputStream out=resolver.openOutputStream(uri,"w")){
            if(out==null)throw new IOException("Storage unavailable");
            NativeRuntime.copy(in,out);out.flush();
        }
        // Re-open through MediaStore before publishing; don't trust only the staging file.
        try(android.os.ParcelFileDescriptor descriptor=resolver.openFileDescriptor(uri,"r")){
            if(descriptor==null||descriptor.getStatSize()!=source.length())
                throw new IOException("Saved file byte count does not match staging");
        }
        MediaVerifier.Result saved=MediaVerifier.verify(context,uri,job);
        commitVisible(uri);
        return new Published(uri.toString(),saved.height(),source);
    }

    private void commitVisible(Uri uri)throws IOException{
        ContentValues ready=new ContentValues();ready.put(MediaStore.MediaColumns.IS_PENDING,0);
        if(context.getContentResolver().update(uri,ready,null,null)!=1)throw new IOException("Could not finalize public output");
    }
    static String extension(String filename){
        int dot=filename.lastIndexOf('.');
        return dot<0?"":filename.substring(dot+1).toLowerCase(Locale.ROOT);
    }
    static boolean isMedia(File f){
        return f.isFile()&&f.length()>0&&java.util.Arrays.asList("mp4","mkv","webm","m4a","mp3","aac","opus","flac","ogg","wav","mov","ts").contains(extension(f.getName()));
    }
    private static String mime(String ext){
        switch(ext){
            case "m4a":return "audio/mp4";case "mp3":return "audio/mpeg";case "aac":return "audio/aac";
            case "flac":return "audio/flac";case "opus":case "ogg":return "audio/ogg";case "wav":return "audio/wav";
            case "mkv":return "video/x-matroska";case "webm":return "video/webm";case "mov":return "video/quicktime";case "ts":return "video/mp2t";
            default:return "video/mp4";
        }
    }
}
