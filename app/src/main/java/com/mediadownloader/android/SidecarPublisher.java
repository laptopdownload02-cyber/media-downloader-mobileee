package com.mediadownloader.android;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.AtomicFile;
import com.mediadownloader.core.Rules;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Publish only subtitle/artwork/lyric files associated with the verified source. */
final class SidecarPublisher {
    private final ContentResolver resolver;
    SidecarPublisher(Context context){resolver=context.getContentResolver();}
    List<String> publish(File stage,Job job,MediaPublisher.Published media)throws Exception{
        ArrayList<String> saved=new ArrayList<>();
        File source=media.source();
        if(source==null||!source.isFile())return saved;
        String stem=stem(source.getName()),publishedStem=stem(display(Uri.parse(media.uri()),source.getName()));
        File[] candidates=source.getParentFile().listFiles();
        if(candidates==null)return saved;
        for(File side:candidates){
            if(saved.size()>=40)break;
            String name=side.getName(),ext=MediaPublisher.extension(name);
            if(!side.isFile()||side.length()<=0||side.length()>10L*1024*1024||!name.startsWith(stem+"."))continue;
            if(!Arrays.asList("srt","vtt","ass","ssa","lrc","jpg","png","webp").contains(ext))continue;
            String suffix=name.substring(stem.length());
            if(!suffix.matches("\\.[A-Za-z0-9_.-]{1,80}"))continue;
            String finalName=Rules.safeName(publishedStem)+suffix;
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(name.getBytes(StandardCharsets.UTF_8));
            StringBuilder id=new StringBuilder();for(byte b:hash)id.append(String.format(Locale.ROOT,"%02x",b&255));
            AtomicFile journal=new AtomicFile(new File(stage,"sidecar-"+id+".json"));
            Uri uri=null;
            if(journal.getBaseFile().isFile()){
                JSONObject receipt=new JSONObject(new String(journal.readFully(),StandardCharsets.UTF_8));
                uri=Uri.parse(receipt.getString("uri"));
                if(!"content".equals(uri.getScheme())||!"media".equals(uri.getAuthority()))throw new IOException("Invalid sidecar receipt");
                try(Cursor c=resolver.query(uri,new String[]{MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.IS_PENDING},null,null,null)){
                    if(c!=null&&c.moveToFirst()&&c.getLong(0)==side.length()){
                        if(c.getInt(1)!=0)visible(uri);
                        saved.add(uri.toString());continue;
                    }
                    if(c!=null&&c.getCount()>0&&c.moveToFirst()&&c.getInt(1)==0)throw new IOException("Existing subtitle or artwork changed");
                }
                resolver.delete(uri,null,null);journal.delete();
            }
            ContentValues v=new ContentValues();v.put(MediaStore.MediaColumns.DISPLAY_NAME,finalName);
            v.put(MediaStore.MediaColumns.MIME_TYPE,ext.equals("jpg")?"image/jpeg":ext.equals("png")?"image/png":ext.equals("webp")?"image/webp":"text/plain");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/"+Rules.destination(job.scope,job.kind,job.url,job.options.enabled("platformFolders")));
            v.put(MediaStore.MediaColumns.IS_PENDING,1);
            uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);if(uri==null)throw new IOException("Cannot publish companion file");
            FileOutputStream record=null;
            try{
                record=journal.startWrite();record.write(new JSONObject().put("uri",uri.toString()).toString().getBytes(StandardCharsets.UTF_8));journal.finishWrite(record);record=null;
            }catch(Exception e){if(record!=null)journal.failWrite(record);resolver.delete(uri,null,null);throw e;}
            try(InputStream in=new FileInputStream(side);OutputStream out=resolver.openOutputStream(uri,"w")){
                if(out==null)throw new IOException("Companion file storage unavailable");NativeRuntime.copy(in,out);
            }
            try(android.os.ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"r")){
                if(fd==null||fd.getStatSize()!=side.length())throw new IOException("Companion file size mismatch");
            }
            visible(uri);saved.add(uri.toString());
        }
        return saved;
    }
    private String display(Uri uri,String fallback){
        try(Cursor c=resolver.query(uri,new String[]{MediaStore.MediaColumns.DISPLAY_NAME},null,null,null)){
            return c!=null&&c.moveToFirst()?c.getString(0):fallback;
        }catch(RuntimeException e){return fallback;}
    }
    private static String stem(String name){int dot=name.lastIndexOf('.');return dot>0?name.substring(0,dot):name;}
    private void visible(Uri uri)throws IOException{
        ContentValues v=new ContentValues();v.put(MediaStore.MediaColumns.IS_PENDING,0);
        if(resolver.update(uri,v,null,null)!=1)throw new IOException("Companion file publication failed");
    }
}
