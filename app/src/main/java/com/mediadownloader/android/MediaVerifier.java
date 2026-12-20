package com.mediadownloader.android;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import com.mediadownloader.core.Rules;
import java.io.*;

final class MediaVerifier {
    static final class Result {
        private final int height; private final boolean audio; private final long durationUs;
        Result(int height,boolean audio,long durationUs){this.height=height;this.audio=audio;this.durationUs=durationUs;}
        int height(){return height;} boolean audio(){return audio;} long durationUs(){return durationUs;}
    }
    static Result verify(File f,Job job)throws IOException{
        if(!f.isFile()||f.length()==0)throw new IOException("Empty output");
        MediaExtractor extractor=new MediaExtractor();
        try{
            extractor.setDataSource(f.getAbsolutePath());
            return inspect(extractor,job);
        }catch(RuntimeException e){throw new IOException("Output cannot be opened",e);}
        finally{extractor.release();}
    }
    static Result verify(Context c,Uri uri,Job job)throws IOException{
        MediaExtractor extractor=new MediaExtractor();
        try{
            extractor.setDataSource(c,uri,null);
            return inspect(extractor,job);
        }catch(RuntimeException e){throw new IOException("Saved media cannot be opened",e);}
        finally{extractor.release();}
    }
    private static Result inspect(MediaExtractor ex,Job job)throws IOException{
        int height=0;boolean audio=false;long duration=0;
        for(int i=0;i<ex.getTrackCount();i++){
            MediaFormat f=ex.getTrackFormat(i);
            String mime=f.getString(MediaFormat.KEY_MIME);
            if(mime!=null&&mime.startsWith("video/")&&f.containsKey(MediaFormat.KEY_HEIGHT))height=Math.max(height,f.getInteger(MediaFormat.KEY_HEIGHT));
            if(mime!=null&&mime.startsWith("audio/"))audio=true;
            if(f.containsKey(MediaFormat.KEY_DURATION))duration=Math.max(duration,f.getLong(MediaFormat.KEY_DURATION));
        }
        boolean valid=job.kind==Rules.Kind.AUDIO ? audio&&height==0 :
                job.kind!=Rules.Kind.IMAGE && height>0 && (job.height==0||height==job.height) && (audio||!job.requiresAudio);
        if(duration<=0 || !valid)
            throw new IOException("File does not match requested playable quality");
        return new Result(height,audio,duration);
    }
}
