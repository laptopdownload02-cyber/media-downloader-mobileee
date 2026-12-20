package com.mediadownloader.android;

import android.content.*;
import android.net.Uri;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.mediadownloader.core.Rules;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AndroidSmokeTest {
    private MediaApp app(){return (MediaApp)InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();}
    @Test public void actualPackagedRuntimeStarts() throws Exception {
        StringBuilder output=new StringBuilder();
        assertEquals(0,app().runtime.selfCheck(new CancelToken(),line->output.append(line).append('\n')));
        assertTrue("yt-dlp version was missing",output.toString().matches("(?s).*\\d{4}\\.\\d{2}\\.\\d{2}.*"));
        StringBuilder ffmpeg=new StringBuilder();
        assertEquals(0,app().runtime.ffmpegCheck(new CancelToken(),line->ffmpeg.append(line).append('\n')));
        assertTrue("FFmpeg version was missing",ffmpeg.toString().toLowerCase(Locale.ROOT).contains("ffmpeg version"));
        StringBuilder gallery=new StringBuilder();
        assertEquals(0,app().runtime.gallery(java.util.Arrays.asList("--version"),app().getCacheDir(),new CancelToken(),line->gallery.append(line)));
        assertTrue("Gallery-dl version was missing",gallery.toString().contains("1.30.10"));
    }
    @Test public void actualMediaQualityAndPublicationRecovery() throws Exception {
        MediaApp app=app();
        File staging=new File(app.getCacheDir(),"android-test-"+UUID.randomUUID());
        assertTrue(staging.mkdirs());
        File sample=new File(staging,"sample.mp4");
        Job job=new Job("https://example.invalid/test-"+UUID.randomUUID(),"MD test",Rules.Scope.MAIN,Rules.Kind.VIDEO,720);
        Job wrong=new Job(job.url,job.name,job.scope,job.kind,1080);
        Uri published=null;
        try {
            try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("sample-720.mp4");
                OutputStream out=new FileOutputStream(sample)){NativeRuntime.copy(in,out);}
            MediaVerifier.Result result=MediaVerifier.verify(sample,job);
            assertEquals(720,result.height());assertTrue(result.audio());
            try{MediaVerifier.verify(sample,wrong);fail("720p must not satisfy 1080p");}catch(IOException expected){}
            MediaPublisher publisher=new MediaPublisher(app);
            MediaPublisher.Published first=publisher.publish(sample,staging,job,result);
            published=Uri.parse(first.uri());
            assertEquals(720,MediaVerifier.verify(app,published,job).height());
            assertEquals(first.uri(),publisher.recover(staging,job).uri());
            assertEquals(first.uri(),publisher.publish(sample,staging,job,result).uri());
        } finally {
            if(published!=null)app.getContentResolver().delete(published,null,null);
            DownloadEngine.deleteTree(staging);
        }
    }
    @Test public void durableQueueAndDeduplication() throws Exception {
        MediaApp app=app();
        Job job=new Job("https://example.invalid/test-"+UUID.randomUUID(),"Queue test",Rules.Scope.MAIN,Rules.Kind.VIDEO,720);
        try{
            assertTrue(app.jobs.enqueue(job));
            assertFalse(app.jobs.enqueue(new Job(job.url,job.name,job.scope,job.kind,job.height)));
            app.jobs.transition(job.id,Rules.State.RUNNING,"Testing");
            app.jobs.transition(job.id,Rules.State.INTERRUPTED,"Testing recovery");
            JobStore restored=new JobStore(app,app.diagnostics);
            assertEquals(Rules.State.INTERRUPTED,restored.get(job.id).state);
            app.jobs.transition(job.id,Rules.State.QUEUED,"Retry");
            assertEquals(Rules.State.QUEUED,app.jobs.get(job.id).state);
            app.jobs.transition(job.id,Rules.State.STOPPED,"Test done");
        }finally{
            Job current=app.jobs.get(job.id);
            if(current!=null&&Rules.active(current.state))app.jobs.transition(job.id,Rules.State.STOPPED,"Cleanup");
            app.jobs.removeRecord(job.id);
        }
    }
}
