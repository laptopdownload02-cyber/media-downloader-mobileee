package com.mediadownloader.android;

import android.media.MediaMetadataRetriever;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/** PC LRCLIB exact-version matching; uses only verified local track metadata. */
final class MusicEnricher {
    static void lyrics(MediaApp app,Job job,File media,CancelToken token){
        if(job.kind!=com.mediadownloader.core.Rules.Kind.AUDIO||!job.options.enabled("musicStudio")||!job.options.enabled("musicLyrics")||token.stopped())return;
        MediaMetadataRetriever r=new MediaMetadataRetriever();
        try{
            r.setDataSource(media.getAbsolutePath());
            String title=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),artist=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            String album=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),duration=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if(title==null||artist==null||duration==null||title.isEmpty()||artist.isEmpty())return;
            String m=media.getName();File lrc=new File(media.getParentFile(),m.substring(0,m.lastIndexOf('.'))+".lrc");
            if(lrc.isFile()&&lrc.length()>0)return;
            app.jobs.progress(job.id,99,"Finding synchronized lyrics");
            JSONObject request=new JSONObject().put("title",title).put("artist",artist).put("album",album==null?"":album).put("duration",Double.parseDouble(duration)/1000d);
            AtomicReference<String> output=new AtomicReference<>();
            int exit=app.runtime.desktop("music_lyrics",request,media.getParentFile(),token,line->{if(line.startsWith("{")&&line.endsWith("}"))output.set(line);});
            if(exit!=0||output.get()==null||token.stopped())return;
            String text=new JSONObject(output.get()).optString("synced");
            if(text.isEmpty()||text.length()>1_000_000)return;
            android.util.AtomicFile file=new android.util.AtomicFile(lrc);FileOutputStream out=file.startWrite();
            try{out.write(text.getBytes(StandardCharsets.UTF_8));file.finishWrite(out);}catch(Exception e){file.failWrite(out);throw e;}
        }catch(Exception e){app.diagnostics.event("music.lyrics_unavailable");}
        finally{try{r.release();}catch(Exception ignored){}}
    }
}
